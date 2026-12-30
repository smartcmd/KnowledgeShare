#!/usr/bin/env python3
"""A bounded read-only load check. Run on the target host to isolate network latency."""
import argparse
import concurrent.futures
import json
import math
import time
import urllib.request

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--url", default="http://127.0.0.1:18630")
    parser.add_argument("--clients", type=int, default=8, choices=range(1,33))
    parser.add_argument("--requests", type=int, default=160)
    args = parser.parse_args()
    assert 1 <= args.requests <= 2000
    def read(i):
        started = time.perf_counter()
        try:
            with urllib.request.urlopen(args.url.rstrip("/")+"/api/feed?tab=recommend", timeout=12) as response:
                assert isinstance(json.load(response)["items"], list)
            return 1000*(time.perf_counter()-started)
        except Exception:
            return None

    assert read(0) is not None
    t = time.perf_counter()
    with concurrent.futures.ThreadPoolExecutor(args.clients) as pool:
        data = sorted(v for v in pool.map(read, range(args.requests)) if v is not None)
    elapsed = time.perf_counter()-t
    print(json.dumps(dict(ok=len(data),failed=args.requests-len(data),clients=args.clients,
        rps=round(len(data)/elapsed,1),**{"p"+str(p)+"_ms":round(data[math.ceil(p*len(data)/100)-1],1)
        for p in [50,95,99] if data})))
    if len(data)!=args.requests:
        raise SystemExit(1)

if __name__ == "__main__":
    main()
