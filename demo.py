#!/usr/bin/env python3
"""Exercise the Compose application and print the evidence for the report."""
import argparse
import base64
import json
import os
from pathlib import Path
import subprocess
import time
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, urlopen
import uuid

HERE = Path(__file__).resolve().parent
QUEUE = "delivery.order-created"
REQUEST_ID = "X-Request-ID"


def eventually(check, *, timeout=42):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        try:
            result = check()
            if result:
                return result
        except (URLError, TimeoutError):
            pass
        time.sleep(0.35)
    raise RuntimeError(f"Timed out after {timeout} seconds")


def require(condition, description):
    if not condition:
        raise RuntimeError(description)


def exchange(url, *, token=None, authorization=None, payload=None, method=None, headers=None):
    outgoing = dict(headers or {})
    body = None
    if isinstance(payload, dict):
        body = json.dumps(payload).encode()
        outgoing["Content-Type"] = "application/json"
    elif payload is not None:
        body = urlencode(payload).encode()
        outgoing["Content-Type"] = "application/x-www-form-urlencoded"
    if token:
        outgoing["Authorization"] = "Bearer " + token
    if authorization:
        outgoing["Authorization"] = authorization
    request = Request(url, data=body, headers=outgoing, method=method)
    try:
        with urlopen(request, timeout=9) as response:
            value = response.read()
            return response.status, json.loads(value) if value else None, response.headers
    except HTTPError as error:
        return error.code, None, error.headers


def token(base):
    status, data, _ = exchange(base + "/auth/realms/practice8/protocol/openid-connect/token",
                               payload=[("grant_type", "client_credentials"), ("client_id", "practice8-demo"),
                                        ("client_secret", "practice8-demo-local")])
    return data["access_token"] if status == 200 else None


class Compose:
    def command(self, *args, quiet=False):
        result = subprocess.run(["docker", "compose", *args], cwd=HERE, check=True,
                                stdout=subprocess.PIPE if quiet else None, text=True)
        return result.stdout

    def stop(self, service):
        self.command("stop", service)

    def start(self, service):
        self.command("start", service)

    def scale(self):
        self.command("up", "-d", "--no-deps", "--scale", "delivery-service=2", "delivery-service")

    def describe(self):
        self.command("ps")

    def logs(self):
        return self.command("logs", "--no-color", "api-gateway", "supplier-service", "order-service", "delivery-service",
                            quiet=True)


def next_status(response):
    while line := response.readline():
        if line.startswith(b"data:"):
            return json.loads(line[5:])["status"]
    raise RuntimeError("The SSE stream closed before the expected status")


def exercise(base, rabbit, runtime, *, rabbit_password):
    trace = "p8-" + uuid.uuid4().hex[:12]
    basic_auth = "Basic " + base64.b64encode(f"practice8:{rabbit_password}".encode()).decode()
    print("=== HEALTH AND OAUTH2 ===", flush=True)
    require(eventually(lambda: exchange(base + "/actuator/health")[0] == 200), "Gateway is unhealthy")
    status, _, _ = exchange(base + "/api/orders")
    require(status == 401, f"Expected 401 without a token, got {status}")
    auth_token = eventually(lambda: token(base))
    print("GET /actuator/health -> 200")
    print("GET /api/orders without token -> 401")
    print("OAuth2 client_credentials -> 200 (token omitted)")
    runtime.describe()

    def api(path, **kwargs):
        return exchange(base + path, token=auth_token, **kwargs)

    def mq(path, **kwargs):
        return exchange(rabbit + "/api/" + path, authorization=basic_auth, **kwargs)

    def queue():
        code, data, _ = mq(f"queues/%2F/{QUEUE}")
        return data if code == 200 else None

    print("\n=== ORDER AND RABBITMQ ===", flush=True)
    products = eventually(lambda: api("/api/suppliers/products")[1])
    require(products[0]["id"] == 101, "Seed products missing")
    print("GET /api/suppliers/products -> 200; product 101:", products[0]["name"])
    always_unavailable = {"productId": 103, "quantity": 1, "address": "Москва, учебный адрес"}
    require(api("/api/orders", payload=always_unavailable)[0] == 409, "Unavailable product must be rejected")
    print("POST /api/orders for unavailable product -> 409")
    eventually(queue)
    runtime.stop("delivery-service")
    try:
        request = {"productId": 101, "quantity": 2, "address": "Москва, учебный адрес"}
        status, order, headers = api("/api/orders", payload=request, headers={REQUEST_ID: trace})
        require(status == 201 and order["amount"] == 690 and headers.get(REQUEST_ID) == trace,
                f"Unexpected order response: {status}, {order}")
        order_id = order["id"]
        print(f"POST /api/orders -> 201; orderId={order_id}; amount={order['amount']}; requestId={trace}", flush=True)

        def queued_message():
            status, records, _ = mq(f"queues/%2F/{QUEUE}/get", payload={
                "count": 1, "ackmode": "ack_requeue_true", "encoding": "auto",
            })
            return records[0] if status == 200 and records else None

        record = eventually(queued_message)
        message = json.loads(record["payload"])
        require(message["orderId"] == order_id and record["properties"]["headers"][REQUEST_ID] == trace,
                "Unexpected message in queue. Use a stack without queued demo orders.")
        print(f"RabbitMQ exchange={record['exchange']} routingKey={record['routing_key']} queue={QUEUE}")
        print(f"Waiting event while Delivery Service is stopped: orderId={order_id}; eventId={message['eventId']}", flush=True)
    finally:
        runtime.start("delivery-service")

    def delivery():
        code, value, _ = api(f"/api/orders/{order_id}/delivery", headers={REQUEST_ID: trace})
        return value if code == 200 else None

    found = eventually(delivery, timeout=70)
    delivery_id = found["id"]
    print(f"GET /api/orders/{order_id}/delivery -> 200 via Feign; deliveryId={delivery_id}; {found['status']}")
    properties = {"content_type": "application/json", "delivery_mode": 2,
                  "message_id": message["eventId"], "headers": {REQUEST_ID: trace}}
    status, receipt, _ = mq("exchanges/%2F/orders.events/publish", payload={
        "properties": properties, "routing_key": "order.created", "payload": record["payload"],
        "payload_encoding": "string",
    })
    require(status == 200 and receipt["routed"], "Duplicate could not be published")
    eventually(lambda: any(trace in line and "delivery=duplicate" in line for line in runtime.logs().splitlines()))
    def delivery_list():
        status, items, _ = api("/api/deliveries")
        return items if status == 200 and items else None

    deliveries = eventually(delivery_list)
    count = sum(item["orderId"] == order_id for item in deliveries)
    require(count == 1, "More than one delivery exists for the order")
    print(f"Replayed OrderCreated with the same eventId; deliveries for order {order_id}: {count}")

    print("\n=== LIVE SERVER-SENT EVENTS ===", flush=True)
    stream = Request(base + f"/api/deliveries/{delivery_id}/stream",
                     headers={"Authorization": "Bearer " + auth_token, "Accept": "text/event-stream"})
    with urlopen(stream, timeout=12) as response:
        require(response.headers.get_content_type() == "text/event-stream", "Expected SSE")
        print(f"GET /api/deliveries/{delivery_id}/stream -> 200 text/event-stream")
        require(next_status(response) == "CREATED", "Expected CREATED history")
        print("SSE CREATED")
        for next_value in ("ACCEPTED", "IN_TRANSIT", "DELIVERED"):
            updated, _, _ = api(f"/api/deliveries/{delivery_id}", method="PUT", payload={"status": next_value})
            require(updated == 200 and next_status(response) == next_value, f"Expected SSE {next_value}")
            print(f"SSE {next_value}")
    print("\n=== CORRELATION ===", flush=True)
    traced = [line for line in runtime.logs().splitlines() if trace in line]
    require(any("product=101" in line for line in traced) and any("delivery=created" in line for line in traced)
            and any("saved" in line for line in traced) and any("method=POST" in line for line in traced),
            "Correlation must include the gateway, supplier, order and delivery")
    for line in traced:
        print(line)

    print("\n=== SUPPLIER FAILURE AND RECOVERY ===", flush=True)
    transition = "supplierCircuit=State transition from CLOSED to OPEN"
    previous_openings = runtime.logs().count(transition)
    runtime.stop("supplier-service")
    try:
        for _ in range(4):
            start = time.monotonic()
            status, _, _ = api("/api/orders", payload=request)
            elapsed = time.monotonic() - start
            require(status == 503 and elapsed < 5, f"Expected prompt 503, got {status} in {elapsed:.3f}s")
            print(f"POST /api/orders while Supplier Service is stopped -> {status} in {elapsed:.3f}s")
        require(api(f"/api/orders/{order_id}")[0] == 200, "Stored orders must remain readable")
        print(f"GET /api/orders/{order_id} while Supplier Service is stopped -> 200")
        require(runtime.logs().count(transition) > previous_openings, "Circuit breaker did not open")
        print("Order Service log: " + transition)
    finally:
        runtime.start("supplier-service")
    require(eventually(lambda: api("/api/suppliers/products")[0] == 200, timeout=70), "Supplier did not recover")
    time.sleep(4.2)
    require(api("/api/orders", payload=request)[0] == 201, "Order creation did not recover")
    print("POST /api/orders after Supplier Service recovery -> 201")

    print("\n=== DELIVERY LOAD BALANCING ===", flush=True)
    runtime.scale()
    instances = set()

    def replicas():
        status, _, headers = api(f"/api/deliveries/{delivery_id}")
        if status == 200 and headers.get("X-Service-Instance"):
            instances.add(headers.get("X-Service-Instance"))
        return len(instances) >= 2

    eventually(replicas, timeout=75)
    for instance in sorted(instances):
        print(f"GET /api/deliveries/{delivery_id} -> 200 via {instance}")
    runtime.describe()
    print("All checks passed.", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", default="http://localhost:8188")
    parser.add_argument("--rabbit", default="http://localhost:15688")
    parser.add_argument("--existing", action="store_true", help="reuse a running Compose project")
    args = parser.parse_args()
    runtime = Compose()
    if not args.existing:
        runtime.command("up", "-d", "--build", "--wait")
    exercise(args.base.rstrip("/"), args.rabbit.rstrip("/"), runtime,
             rabbit_password=os.getenv("RABBIT_PASSWORD", "practice8-local"))


if __name__ == "__main__":
    main()
