"""Latency, throughput, startup and memory of built corpus jars. Usage: perf.py <results-dir> <label=jar[:ENV=1]>...

Each label runs `java -jar <results-dir>/<jar>.jar`, optionally with an environment variable set."""
import json, os, statistics, subprocess, sys, threading, time, urllib.request
from bench import rpc, JAVA, PAYLOADS

CALLS = {"call: 5 primitives": "primitives", "call: nested records": "crossModule", "call: union of records": "unions"}


def launch(jar, env):
    began = time.perf_counter()
    process = subprocess.Popen([JAVA, "-jar", jar], cwd=os.path.dirname(jar), stdout=subprocess.DEVNULL,
                               stderr=subprocess.STDOUT, env={**os.environ, **env})
    while True:
        try:
            rpc("tools/list", {})
            return process, time.perf_counter() - began
        except Exception:
            if process.poll() is not None:
                raise RuntimeError(f"{jar} exited")
            time.sleep(0.01)


def timed(fn, n):
    samples = []
    for _ in range(n):
        start = time.perf_counter()
        response = fn()
        samples.append((time.perf_counter() - start) * 1000)
        assert "result" in response and not response["result"].get("isError"), response
    samples.sort()
    return {"median": statistics.median(samples), "p95": samples[int(len(samples) * 0.95)]}


def throughput(fn, threads=8, seconds=5):
    count, stop = [0] * threads, time.perf_counter() + seconds
    def work(i):
        while time.perf_counter() < stop:
            fn(); count[i] += 1
    pool = [threading.Thread(target=work, args=(i,)) for i in range(threads)]
    [t.start() for t in pool]; [t.join() for t in pool]
    return sum(count) / seconds


def rss_mb(pid):
    return int(subprocess.check_output(["ps", "-o", "rss=", "-p", str(pid)]).strip()) / 1024


def measure(jar, env, n):
    startups = []
    for _ in range(3):
        process, seconds = launch(jar, env)
        startups.append(seconds); process.terminate(); process.wait()
    process, _ = launch(jar, env)
    try:
        listing = lambda: rpc("tools/list", {})
        calls = {label: (lambda t=tool: rpc("tools/call", {"name": t, "arguments": PAYLOADS[t][0][1]}, t))
                 for label, tool in CALLS.items()}
        for fn in [listing, *calls.values()]:
            timed(fn, 300)  # warm-up (JIT)
        result = {"startup s": statistics.median(startups), "tools/list": timed(listing, n)}
        for label, fn in calls.items():
            result[label] = timed(fn, n)
        result["tools/list req/s (8 threads)"] = throughput(listing)
        result["call req/s (8 threads)"] = throughput(calls["call: nested records"])
        result["RSS MB"] = rss_mb(process.pid)
        return result
    finally:
        process.terminate(); process.wait()


if __name__ == "__main__":
    results, n = sys.argv[1], 1000
    report = {}
    for spec in sys.argv[2:]:
        label, rest = spec.split("=", 1)
        jar, _, envvar = rest.partition(":")
        env = dict([envvar.split("=", 1)]) if envvar else {}
        report[label] = measure(os.path.join(results, f"{jar}.jar"), env, n)
        print(label, json.dumps(report[label]), flush=True)
    json.dump(report, open(os.path.join(results, "perf.json"), "w"), indent=2)
