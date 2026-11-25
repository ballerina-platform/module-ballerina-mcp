"""Cold-start and tools/list timings. Usage: python perf.py <results-dir> <runs> <mode> [<mode> ...]"""
import os
import statistics
import sys
import time

from bench import rpc, start

results, runs = sys.argv[1], int(sys.argv[2])
for mode in sys.argv[3:]:
    startups, lists = [], []
    for _ in range(runs):
        process, startup = start(os.path.join(results, f"{mode}.jar"))
        began = time.perf_counter()
        for _ in range(100):
            rpc("tools/list", {})
        lists.append((time.perf_counter() - began) * 10)
        process.terminate()
        process.wait()
        startups.append(startup)
    print(f"{mode}: cold start median {statistics.median(startups) * 1000:.0f}ms "
          f"(min {min(startups) * 1000:.0f}, max {max(startups) * 1000:.0f}); "
          f"tools/list median {statistics.median(lists):.2f}ms")
