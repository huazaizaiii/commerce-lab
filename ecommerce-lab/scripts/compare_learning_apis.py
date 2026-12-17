#!/usr/bin/env python3
"""Run controlled Redis and order-idempotency comparisons on localhost."""

import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import json
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4


def call(port, path, payload=None, key=None):
    headers = {"Content-Type": "application/json"}
    if key is not None:
        headers["Idempotency-Key"] = key
    data = json.dumps(payload).encode() if payload is not None else None
    request = Request(f"http://127.0.0.1:{port}{path}", data, headers)
    try:
        with urlopen(request, timeout=10) as response:
            return response.status, json.load(response), response.headers
    except HTTPError as error:
        return error.code, error.read().decode(), error.headers


def compare_cache(port, attempts):
    status, product, _ = call(port, "/products", {"name": "Cache comparison", "priceCents": 3900, "brand": "Lab", "status": "DRAFT"})
    assert status == 201, (status, product)
    assert product["brand"] == "Lab" and product["status"] == "DRAFT"
    assert call(port, "/products", {"name": "Duplicate", "priceCents": 100, "sku": product["sku"].lower()})[0] == 409
    for variant in ("baseline", "cached"):
        sources = Counter()
        for _ in range(attempts):
            status, response, headers = call(port, f"/lab/products/{variant}/{product['id']}")
            assert (status, response) == (200, product), (status, response)
            sources[headers["X-Lab-Source"]] += 1
        expected = {"DATABASE": attempts} if variant == "baseline" else {"DATABASE": 1, "REDIS": attempts - 1}
        assert sources == expected, (variant, sources, expected)
        print(f"Catalog {variant}: identical responses, sources={dict(sources)}")


def compare_orders(port, attempts):
    for variant in ("baseline", "idempotent"):
        user = 1 + uuid4().int % 10**15
        key = str(uuid4())
        payload = {"userId": user, "productId": 1, "quantity": 2, "unitPriceCents": 199, "productName": "Beans"}
        path = f"/lab/orders/{variant}"
        with ThreadPoolExecutor(max_workers=min(attempts, 12)) as pool:
            replies = list(pool.map(lambda _: call(port, path, payload, key), range(attempts)))

        statuses = Counter(status for status, _, _ in replies)
        expected = {201: attempts} if variant == "baseline" else {201: 1, 200: attempts - 1}
        assert statuses == expected, (variant, statuses, replies)
        created = attempts if variant == "baseline" else 1
        assert len({order["id"] for _, order, _ in replies}) == created
        status, orders, _ = call(port, f"/orders?userId={user}&limit=100")
        assert status == 200 and len(orders) == created, (status, orders)
        assert all(order["totalCents"] == 398 for order in orders)
        if variant == "idempotent":
            assert call(port, path, {**payload, "unitPriceCents": 198}, key)[0] == 409
            status, _, _ = call(port, path, {**payload, "quantity": 3}, key)
            assert status == 409, status
        print(f"Order {variant}: statuses={dict(statuses)}, persisted orders={len(orders)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--experiment", choices=("all", "redis", "mysql"), default="all")
    parser.add_argument("--catalog-port", type=int, default=8081)
    parser.add_argument("--order-port", type=int, default=8082)
    parser.add_argument("--attempts", type=int, default=10)
    options = parser.parse_args()
    if not 2 <= options.attempts <= 100:
        parser.error("attempts must be in 2..100")
    if options.experiment in ("all", "redis"):
        compare_cache(options.catalog_port, options.attempts)
    if options.experiment in ("all", "mysql"):
        compare_orders(options.order_port, options.attempts)
