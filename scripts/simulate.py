import hashlib, hmac, json, time, urllib.request
from concurrent.futures import ThreadPoolExecutor

BASE_URL = "http://localhost:8080"
WEBHOOK_SECRET = "whsec_aiopen_r2_test"

def req(method, path, body=None, headers=None):
    data = json.dumps(body).encode() if body is not None else None
    hdrs = {"Content-Type": "application/json"}
    if headers:
        hdrs.update(headers)
    r = urllib.request.Request(BASE_URL + path, data=data, headers=hdrs, method=method)
    with urllib.request.urlopen(r, timeout=10) as resp:
        return json.loads(resp.read().decode())

def sign_webhook(raw_bytes):
    ts = str(int(time.time()))
    sig = hmac.new(WEBHOOK_SECRET.encode(), f"{ts}.".encode() + raw_bytes, hashlib.sha256).hexdigest()
    return f"t={ts},v1={sig}"

def main():
    print("Seeding 100 riders, 10 restaurants, 50 customers...")
    actors = req("POST", "/api/eval/actors", {
        "riders": 100, "restaurants": 10, "customers": 50,
        "near": {"lat": 28.6139, "lng": 77.2090}, "rider_capacity": 2
    })
    riders, restaurants, customers = actors["riders"], actors["restaurants"], actors["customers"]

    def run_order(i):
        c = customers[i % len(customers)]
        rest = restaurants[i % len(restaurants)]
        order = req("POST", "/api/orders", {
            "restaurant_id": rest["id"], "total": 299.0,
            "delivery_lat": 28.6200, "delivery_lng": 77.2150
        }, {"Authorization": f"Bearer {c['token']}", "Idempotency-Key": f"sim-ord-{i}"})

        wh_payload = json.dumps({"id": f"evt_{i}", "type": "payment.succeeded",
                                 "data": {"order_id": order["id"], "amount": 299.0}}).encode()
        r = urllib.request.Request(BASE_URL + "/api/payments/webhook", data=wh_payload,
                                   headers={"Content-Type": "application/json", "X-Signature": sign_webhook(wh_payload)}, method="POST")
        urllib.request.urlopen(r, timeout=10).read()

        req("POST", f"/api/orders/{order['id']}/status", {"status": "ACCEPTED"}, {"Authorization": f"Bearer {rest['token']}"})
        req("POST", f"/api/orders/{order['id']}/status", {"status": "READY"}, {"Authorization": f"Bearer {rest['token']}"})
        return order["id"]

    print("Dispatching 300 orders concurrently...")
    with ThreadPoolExecutor(max_workers=20) as ex:
        order_ids = list(ex.map(run_order, range(300)))
    print(f"Created & marked READY: {len(order_ids)} orders. Check /docs or rider offers to verify dispatch.")

if __name__ == "__main__":
    main()
