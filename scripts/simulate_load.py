#!/usr/bin/env python3
"""Drive 200 orders across 100 riders against a running instance. Standard library only."""
import argparse, concurrent.futures as cf, hashlib, hmac, json, time, urllib.error, urllib.request, uuid

LAT, LNG = 25.242, 86.984


def call(base, method, path, token=None, body=None, headers=None):
    data = body if isinstance(body, bytes) else None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(base + path, data=data, method=method,
                                 headers={"Content-Type": "application/json", **(headers or {})})
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, json.loads(r.read() or b"null")
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read() or b"null")


def expect(result):
    status, body = result
    if status >= 300:
        raise RuntimeError(f"{status}: {body}")
    return body


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--base", default="http://localhost:8080")
    p.add_argument("--secret", default="whsec_aiopen_r2_test")
    p.add_argument("--orders", type=int, default=200)
    p.add_argument("--riders", type=int, default=100)
    p.add_argument("--timeout", type=int, default=120)
    a = p.parse_args()
    actors = expect(call(a.base, "POST", "/api/eval/actors", body={
        "riders": a.riders, "restaurants": 5, "customers": a.orders,
        "near": {"lat": LAT, "lng": LNG}, "rider_capacity": 2}))

    def ping(r):
        expect(call(a.base, "POST", f"/api/riders/{r['id']}/location", r["token"], {"lat": LAT, "lng": LNG}))

    def place(i):
        rest, cust = actors["restaurants"][i % 5], actors["customers"][i]
        order = expect(call(a.base, "POST", "/api/orders", cust["token"],
                            {"restaurant_id": rest["id"],
                             "items": [{"name": "Meal", "quantity": 1, "unit_price": 199}]},
                            {"Idempotency-Key": str(uuid.uuid4())}))
        raw = json.dumps({"id": "evt_" + str(uuid.uuid4()), "type": "payment.succeeded",
                          "data": {"order_id": order["id"], "amount": order["total"]}}).encode()
        t = str(int(time.time()))
        mac = hmac.new(a.secret.encode(), t.encode() + b"." + raw, hashlib.sha256).hexdigest()
        expect(call(a.base, "POST", "/api/payments/webhook", body=raw, headers={"X-Signature": f"t={t},v1={mac}"}))
        for status in ("ACCEPTED", "READY"):
            expect(call(a.base, "POST", f"/api/orders/{order['id']}/status", rest["token"], {"status": status}))
        return order["id"]

    accepted = {}

    def serve(rider):
        offers = expect(call(a.base, "GET", f"/api/riders/{rider['id']}/offers", rider["token"]))["offers"]
        for o in offers:
            status, _ = call(a.base, "POST", f"/api/riders/{rider['id']}/offers/{o['offer_id']}/accept",
                             rider["token"])
            if status == 200:
                accepted.setdefault(o["order_id"], []).append(rider["id"])

    start = time.time()
    with cf.ThreadPoolExecutor(32) as pool:
        list(pool.map(ping, actors["riders"]))
        orders = list(pool.map(place, range(a.orders)))
        target = min(a.orders, a.riders * 2)
        last_ping = time.time()
        while len(accepted) < target and time.time() - start < a.timeout:
            if time.time() - last_ping > 20:
                list(pool.map(ping, actors["riders"]))
                last_ping = time.time()
            list(pool.map(serve, actors["riders"]))
            time.sleep(1)
    loads = {}
    for riders in accepted.values():
        for r in riders:
            loads[r] = loads.get(r, 0) + 1
    double = sum(len(v) > 1 for v in accepted.values())
    worst = max(loads.values(), default=0)
    print(f"orders={len(orders)} assigned={len(accepted)}/{target} double={double} "
          f"max_load={worst} seconds={time.time() - start:.1f}")
    raise SystemExit(0 if len(accepted) == target and not double and worst <= 2 else 1)


if __name__ == "__main__":
    main()
