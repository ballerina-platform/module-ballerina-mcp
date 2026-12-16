import json, os, re, subprocess, sys, time, urllib.request, urllib.error, zipfile
jar = sys.argv[1]
JAVA = os.path.join(os.environ["JAVA_HOME"], "bin", "java")
V = "2026-07-28"; META = {"io.modelcontextprotocol/protocolVersion": V, "io.modelcontextprotocol/clientCapabilities": {}}
def rpc(url, method, params, name=None):
    h = {"content-type": "application/json", "accept": "application/json, text/event-stream", "mcp-protocol-version": V, "mcp-method": method}
    if name: h["mcp-name"] = name
    req = urllib.request.Request(url, json.dumps({"jsonrpc": "2.0", "id": 1, "method": method, "params": {**params, "_meta": META}}).encode(), h)
    try:
        with urllib.request.urlopen(req, timeout=10) as r: t = r.read().decode()
    except urllib.error.HTTPError as e: t = e.read().decode()
    if t.lstrip().startswith("{"): return json.loads(t)
    return json.loads([l[5:] for l in t.splitlines() if l.startswith("data:")][-1])
p = subprocess.Popen([JAVA, "-jar", jar], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
urls = ["http://127.0.0.1:9311/mcp", "http://127.0.0.1:9311/dyn", "http://127.0.0.1:9312/mcp"]
try:
    for _ in range(300):
        try: rpc(urls[0], "tools/list", {}); break
        except Exception:
            if p.poll() is not None: print(p.stdout.read().decode()); sys.exit(1)
            time.sleep(0.05)
    tools = {}
    for u in urls:
        r = rpc(u, "tools/list", {})
        if "result" not in r: print(u, r); continue
        for t in r["result"]["tools"]: tools[t["name"]] = t
    if "-v" in sys.argv:
        for n, t in tools.items(): print(n, json.dumps({k: t.get(k) for k in ("inputSchema", "outputSchema")}))
    seen = set()
    for n, t in tools.items():
        s = json.dumps({k: t.get(k) for k in ("inputSchema", "outputSchema")})
        m = sorted(set(re.findall(r"[EN]_[A-Z_]+[A-Z]", s))); seen |= set(m)
        print(f"{n:12} {m}")
finally:
    p.terminate(); p.wait()
src = open(os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(jar))), "main.bal")).read() + open(os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(jar))), "modules/shapes/shapes.bal")).read()
allm = sorted(set(re.findall(r"[EN]_[A-Z_]+[A-Z]", src)))
data = b"".join(zipfile.ZipFile(jar).read(i) for i in zipfile.ZipFile(jar).namelist() if i.startswith("edge/"))
print("E markers missing from schemas:", [m for m in allm if m.startswith("E_") and m not in seen])
print("N markers in jar:", [m for m in allm if m.startswith("N_") and m.encode() in data])
