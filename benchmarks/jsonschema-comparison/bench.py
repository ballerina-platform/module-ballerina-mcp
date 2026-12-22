"""Compares the tool schemas of the openapi (compile-time) and jsonschema (run-time) generators.

Usage: python bench.py <results-dir> <mode> [<mode> ...]
Each mode needs <results-dir>/<mode>.jar, built from ./corpus.
"""
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request

from jsonschema import Draft202012Validator
from payloads import PAYLOADS

PORT = 9191
URL = f"http://127.0.0.1:{PORT}/mcp"
VERSION = "2026-07-28"
META = {"io.modelcontextprotocol/protocolVersion": VERSION, "io.modelcontextprotocol/clientCapabilities": {}}
JAVA = os.path.join(os.environ["JAVA_HOME"], "bin", "java")
CORPUS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "corpus")


def rpc(method, params, name=None):
    headers = {"content-type": "application/json", "accept": "application/json, text/event-stream",
               "mcp-protocol-version": VERSION, "mcp-method": method}
    if name:
        headers["mcp-name"] = name
    body = json.dumps({"jsonrpc": "2.0", "id": 1, "method": method, "params": {**params, "_meta": META}})
    request = urllib.request.Request(URL, body.encode(), headers)
    try:
        with urllib.request.urlopen(request, timeout=10) as response:
            text = response.read().decode()
    except urllib.error.HTTPError as error:
        text = error.read().decode()
    if text.lstrip().startswith("{"):
        return json.loads(text)
    data = [line[5:].strip() for line in text.splitlines() if line.startswith("data:")]
    return json.loads(data[-1])


def start(jar):
    began = time.perf_counter()
    process = subprocess.Popen([JAVA, "-jar", jar], cwd=os.path.dirname(jar), stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    while True:
        try:
            rpc("tools/list", {})
            return process, time.perf_counter() - began
        except (urllib.error.URLError, ConnectionError):
            if process.poll() is not None:
                raise RuntimeError(process.stdout.read().decode())
            time.sleep(0.02)


def accepted(response):
    return "result" in response and not response["result"].get("isError", False)


def run(results, mode):
    process, startup = start(os.path.join(results, f"{mode}.jar"))
    try:
        tools = {tool["name"]: tool for tool in rpc("tools/list", {})["result"]["tools"]}
        began = time.perf_counter()
        for _ in range(200):
            rpc("tools/list", {})
        list_ms = (time.perf_counter() - began) / 200 * 1000
        probes = []
        for tool, payloads in PAYLOADS.items():
            if tool not in tools:
                continue
            for label, arguments in payloads:
                response = rpc("tools/call", {"name": tool, "arguments": arguments}, tool)
                probes.append({"tool": tool, "label": label, "arguments": arguments,
                               "runtime": accepted(response),
                               "error": None if accepted(response) else response.get("error", response.get("result"))})
        outputs = {}
        for name in tools:
            if name.startswith("out"):
                result = rpc("tools/call", {"name": name, "arguments": {}}, name).get("result", {})
                outputs[name] = {"structuredContent": result.get("structuredContent"), "isError": result.get("isError")}
    finally:
        process.terminate()
        process.wait()
    report = {"mode": mode, "startupSeconds": startup, "toolsListMs": list_ms, "tools": tools, "probes": probes}
    for probe in probes:
        schema = tools[probe["tool"]]["inputSchema"]
        probe["schema"] = Draft202012Validator(schema).is_valid(probe["arguments"])
    for name, output in outputs.items():
        schema = tools[name].get("outputSchema")
        output["conforms"] = None if schema is None else Draft202012Validator(schema).is_valid(
            output["structuredContent"])
    report["outputs"] = outputs
    report["metaschemaErrors"] = {}
    for name, tool in tools.items():
        for key in ("inputSchema", "outputSchema"):
            if key in tool:
                try:
                    Draft202012Validator.check_schema(tool[key])
                except Exception as error:  # noqa: BLE001
                    report["metaschemaErrors"][f"{name}.{key}"] = str(error).splitlines()[0]
    with open(os.path.join(results, f"{mode}.json"), "w") as out:
        json.dump(report, out, indent=2)
    agree = sum(p["schema"] == p["runtime"] for p in probes)
    loose = [p for p in probes if p["schema"] and not p["runtime"]]
    strict = [p for p in probes if not p["schema"] and p["runtime"]]
    conforming = sum(o["conforms"] is True for o in outputs.values())
    unschemed = [n for n, o in outputs.items() if o["conforms"] is None]
    failing = [n for n, o in outputs.items() if o["conforms"] is False]
    print(f"{mode}: startup {startup:.2f}s, tools/list {list_ms:.2f}ms, agree {agree}/{len(probes)}, "
          f"too loose {len(loose)}, too strict {len(strict)}, metaschema errors {len(report['metaschemaErrors'])}, "
          f"outputs conform {conforming}/{len(outputs)} (fail {failing}, no schema {unschemed})")


if __name__ == "__main__":
    for selected in sys.argv[2:]:
        run(sys.argv[1], selected)
