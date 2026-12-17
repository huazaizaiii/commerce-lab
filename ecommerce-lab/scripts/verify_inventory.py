#!/usr/bin/env python3
"""Verify stock invariants and idempotency against the local inventory API."""

import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import json
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4


def run(port):
    def call(path, payload=None, key=None, method=None):
        headers = {"Content-Type": "application/json"}
        if key:
            headers["Idempotency-Key"] = key
        data = json.dumps(payload).encode() if payload is not None else None
        request = Request(f"http://127.0.0.1:{port}{path}", data, headers, method=method)
        try:
            with urlopen(request, timeout=8) as response:
                raw = response.read()
                return response.status, json.loads(raw) if raw else None
        except HTTPError as error:
            return error.code, error.read().decode()

    def expect(path, status, payload=None, key=None, method=None):
        outcome, body = call(path, payload, key, method)
        if outcome != status:
            raise AssertionError(f"{path}: expected {status}, got {outcome}: {body}")
        return body

    def stock(quantity):
        product_id = 1 + (uuid4().int % (10 ** 12))
        expect("/inventory", 201, {"productId": product_id, "quantity": quantity})
        return f"/inventory/{product_id}"

    expect("/health/ready", 200)
    third = stock(10)
    initial = expect(third, 200)
    expect(third + "/deductions", 204, {"quantity": 1})
    restored = expect(third, 200, {"quantity": 10, "expectedQuantity": 9,
                                  "expectedVersion": initial["version"] + 1,
                                  "reservedQuantity": 3, "reorderPoint": 10}, method="PUT")
    assert restored["onHand"] == 13 and restored["lowStock"]
    expect(third, 409, {"quantity": 50, "expectedQuantity": 10,
                        "expectedVersion": initial["version"]}, method="PUT")
    print("Restored quantity with newer version rejects stale edit")

    first = stock(10)
    with ThreadPoolExecutor(max_workers=12) as pool:
        outcomes = Counter(pool.map(
            lambda _: call(first + "/deductions", {"quantity": 1}, str(uuid4()))[0], range(25)
        ))
    assert outcomes == {204: 10, 409: 15}, outcomes
    assert expect(first, 200)["quantity"] == 0
    print(f"25 distinct requests for 10 units: {dict(outcomes)}, stock = 0")

    second = stock(10)
    key = str(uuid4())
    with ThreadPoolExecutor(max_workers=12) as pool:
        outcomes = Counter(pool.map(lambda _: call(second + "/deductions", {"quantity": 1}, key)[0], range(25)))
    assert outcomes == {204: 25}, outcomes
    assert expect(second, 200)["quantity"] == 9
    expect(second + "/deductions", 409, {"quantity": 2}, key)
    print("25 retries with the same key: one deduction, changed payload rejected")

    retry_key = str(uuid4())
    expect(second + "/deductions", 409, {"quantity": 10}, retry_key)
    expect(second + "/deductions", 204, {"quantity": 1}, retry_key)
    assert expect(second, 200)["quantity"] == 8
    expect(second + "/deductions", 204, {"quantity": 1})
    assert expect(second, 200)["quantity"] == 7
    print("Rejected deduction rolled back its key; unkeyed clients still work")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8083)
    run(parser.parse_args().port)
