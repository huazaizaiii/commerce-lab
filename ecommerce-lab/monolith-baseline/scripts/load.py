#!/usr/bin/env python3
"""Run a closed-loop load test against the local e-commerce lab."""

import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import http.client
import json
import math
import random
import time
import uuid


def run_worker(args, worker_id, deadline):
    randomizer = random.Random(worker_id)
    connection = http.client.HTTPConnection("127.0.0.1", args.port, timeout=5)
    results = Counter()
    latency_buckets = Counter()
    try:
        while time.monotonic() < deadline:
            operation = args.mode
            if operation == "mixed":
                operation = randomizer.choices(("product", "history", "buy"), (45, 45, 10))[0]

            started = time.monotonic()
            try:
                if operation == "buy":
                    body = json.dumps({"userId": worker_id + 1, "productId": 1, "quantity": 1})
                    connection.request("POST", "/orders", body, {
                        "Content-Type": "application/json",
                        "Idempotency-Key": str(uuid.uuid4()),
                    })
                elif operation == "history":
                    connection.request("GET", "/users/1/orders?limit=20")
                else:
                    connection.request("GET", "/products/1")
                response = connection.getresponse()
                response.read()
                status = response.status
            except (OSError, http.client.HTTPException):
                connection.close()
                status = "network-error"

            milliseconds = math.ceil((time.monotonic() - started) * 1000)
            results[operation, status] += 1
            latency_buckets[operation, milliseconds] += 1
    finally:
        connection.close()
    return results, latency_buckets


def percentile(buckets, quantile):
    rank = math.ceil(sum(buckets.values()) * quantile)
    for milliseconds, count in sorted(buckets.items()):
        rank -= count
        if rank <= 0:
            return milliseconds
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8080)
    parser.add_argument("--clients", type=int, default=32)
    parser.add_argument("--seconds", type=int, default=15)
    parser.add_argument("--mode", choices=("product", "history", "buy", "mixed"), default="mixed")
    args = parser.parse_args()
    if not (1 <= args.clients <= 256 and 1 <= args.seconds <= 3600 and 1 <= args.port <= 65535):
        parser.error("clients must be 1–256, seconds 1–3600, and port 1–65535")

    results = Counter()
    buckets = Counter()
    started = time.monotonic()
    with ThreadPoolExecutor(max_workers=args.clients) as pool:
        jobs = [pool.submit(run_worker, args, index, started + args.seconds) for index in range(args.clients)]
        for job in jobs:
            counts, latencies = job.result()
            results.update(counts)
            buckets.update(latencies)

    elapsed = time.monotonic() - started
    print(f"{sum(results.values()):,} responses or attempts in {elapsed:.2f}s ({sum(results.values())/elapsed:,.1f}/s)")
    accepted = {"product": {200}, "history": {200}, "buy": {201, 409}}
    failed = 0
    for operation in sorted({operation for operation, _ in results}):
        statuses = {status: count for (kind, status), count in results.items() if kind == operation}
        latencies = Counter({ms: count for (kind, ms), count in buckets.items() if kind == operation})
        print(f"{operation:8} {statuses} p50={percentile(latencies, 0.50)}ms "
              f"p95={percentile(latencies, 0.95)}ms p99={percentile(latencies, 0.99)}ms")
        failed += sum(count for status, count in statuses.items() if status not in accepted[operation])
    return int(failed > 0 or not results)


if __name__ == "__main__":
    raise SystemExit(main())
