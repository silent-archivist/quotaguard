"""Local closed-loop benchmark. Always starts isolated processes and a fresh Redis."""
import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from contextlib import ExitStack, contextmanager
from http.client import HTTPConnection
import json
from math import ceil
from pathlib import Path
import re
import subprocess
from threading import Barrier
from time import monotonic, sleep

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "target" / "benchmark"
IMAGE = "redis:7.4-alpine"
LIMIT = 20
WINDOW = 1000
WORKERS = 8


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def docker(*args):
    return subprocess.check_output(["docker", *args], text=True, timeout=60).strip()


@contextmanager
def redis():
    container = docker("run", "-d", "--rm", "-p", "127.0.0.1::6379", IMAGE,
                       "redis-server", "--appendonly", "yes", "--maxmemory-policy", "noeviction")
    try:
        port = int(docker("port", container, "6379/tcp").split(":")[-1])
        yield container, port
    finally:
        docker("rm", "-f", container)


@contextmanager
def replica(index, port):
    log = OUT / f"replica-{index}.log"
    args = ["java", "-Xmx256m", "-jar", str(ROOT / "target/quotaguard-0.0.1-SNAPSHOT.jar"),
            "--server.address=127.0.0.1", "--server.port=0", "--quotaguard.backend=redis",
            f"--quotaguard.redis-uri=redis://127.0.0.1:{port}", "--quotaguard.policies[0].key=bench",
            f"--quotaguard.policies[0].limit={LIMIT}", f"--quotaguard.policies[0].window-ms={WINDOW}"]
    with log.open("w") as output:
        app = subprocess.Popen(args, cwd=ROOT, stdout=output, stderr=subprocess.STDOUT)
        try:
            for _ in range(300):
                require(app.poll() is None, f"Startup failed, see {log}")
                text = log.read_text()
                match = re.search(r"Tomcat started on port (\d+)", text)
                if match and "Started QuotaguardApplication" in text:
                    break
                sleep(0.1)
            else:
                raise RuntimeError(f"Startup timed out, see {log}")
            port = int(match.group(1))
            conn = HTTPConnection("127.0.0.1", port, timeout=5)
            conn.request("GET", "/actuator/health")
            response = conn.getresponse()
            require(response.status == 200 and json.load(response)["status"] == "UP", "Unhealthy replica")
            conn.close()
            yield port
        finally:
            app.terminate()
            try:
                app.wait(timeout=10)
            except subprocess.TimeoutExpired:
                app.kill()
                app.wait()


def acquire(conn):
    conn.request("POST", "/api/v1/permits/acquire", '{"quotaKey":"bench"}',
                 {"Content-Type": "application/json"})
    response = conn.getresponse()
    body = json.load(response)
    if response.status == 503 and body.get("code") == "COORDINATION_UNAVAILABLE":
        return "unavailable"
    require(response.status == 200, f"Unexpected response {response.status}: {body}")
    if body["allowed"] is True:
        require(0 <= body["remaining"] < LIMIT and body["retryAfterMs"] == 0, "Invalid grant")
        return "granted"
    require(body["allowed"] is False and body["remaining"] == 0
            and 0 < body["retryAfterMs"] <= WINDOW, "Invalid denial")
    return "denied"


def percentile(ordered, percent):
    return round(ordered[ceil(len(ordered) * percent / 100) - 1], 3)


def load(ports, seconds, workers=WORKERS):
    # A zero-duration run issues exactly one synchronized request per worker.
    start = []
    barrier = Barrier(workers, action=lambda: start.append(monotonic()), timeout=10)

    def worker(index):
        conn = HTTPConnection("127.0.0.1", ports[index % len(ports)], timeout=5)
        samples = []
        try:
            barrier.wait()
            while True:
                before = monotonic()
                outcome = acquire(conn)
                end = monotonic()
                samples.append((outcome, (end - before) * 1000))
                if end >= start[0] + seconds:
                    return end, samples
        finally:
            conn.close()

    with ThreadPoolExecutor(workers) as pool:
        results = list(pool.map(worker, range(workers)))
    elapsed = max(end for end, _ in results) - start[0]
    samples = [sample for _, batch in results for sample in batch]
    counts = Counter(outcome for outcome, _ in samples)
    ordered = sorted(ms for _, ms in samples)
    return dict(requests=len(samples), seconds=round(elapsed, 4), rps=round(len(samples) / elapsed, 1),
                granted=counts["granted"], denied=counts["denied"], unavailable=counts["unavailable"],
                **{f"p{p}_ms": percentile(ordered, p) for p in (50, 95, 99)})


def audit(timestamps, granted):
    require(len(timestamps) == granted, "Incomplete grant capture or grant count mismatch")
    times = sorted(timestamps.values())
    # Any N+1 consecutive grants must span at least W milliseconds.
    return sum(new - old < WINDOW for old, new in zip(times, times[LIMIT:]))


def audited_load(container, ports):
    grants = {}
    with ThreadPoolExecutor(1) as pool:
        run = pool.submit(load, ports, 5)
        while True:
            final = run.done()
            rows = docker("exec", container, "redis-cli", "--raw", "ZRANGE",
                          "quotaguard:grants:bench", "0", "-1", "WITHSCORES").splitlines()
            require(len(rows) % 2 == 0, "Bad grant snapshot")
            grants.update((key, int(score)) for key, score in zip(rows[::2], rows[1::2]))
            if final:
                break
            sleep(0.15)
        result = run.result()
    result["violations"] = audit(grants, result["granted"])
    require(result["violations"] == 0, "Rolling quota exceeded")
    return result


def benchmark(seconds):
    report = {}

    def record(name, row, outage=False):
        print(name, row, flush=True)
        if outage:
            require(row["unavailable"] == row["requests"], "Expected only HTTP 503 during outage")
        else:
            require(row["unavailable"] == 0 and row["granted"] > 0, "Unexpected availability")
        report[name] = row

    with redis() as (container, port), ExitStack() as stack:
        ports = [stack.enter_context(replica(i, port)) for i in range(2)]
        require(load(ports, 0, 1)["unavailable"] == 1, "Expected a fresh Redis recovery guard")
        sleep(1.2)
        for name, targets in [("single", ports[:1]), ("dual", ports)]:
            load(targets, 3)
            sleep(1.2)
            record(name, load(targets, seconds))
        sleep(1.2)
        burst = load(ports, 0, 40)
        require(burst["seconds"] < 1 and burst["granted"] == LIMIT, "Burst check failed")
        record("burst", burst)
        sleep(1.2)
        record("audit", audited_load(container, ports))
        docker("pause", container)
        try:
            record("outage", load(ports, 2), outage=True)
        finally:
            docker("unpause", container)
        sleep(5.5)
        # Each breaker admits one probe. Concurrent peers may still receive 503.
        transition = load(ports, 0)
        require(transition["granted"] >= len(ports) and transition["denied"] == 0,
                "No successful recovery wave")
        report["transition"] = transition
        print("transition", transition, flush=True)
        record("recovered", load(ports, 3))
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--seconds", type=int, default=30, help="seconds per sustained run")
    args = parser.parse_args()
    if args.seconds < 1:
        parser.error("--seconds must be positive")
    OUT.mkdir(parents=True, exist_ok=True)
    report = benchmark(args.seconds)
    (OUT / "results.json").write_text(json.dumps(report, indent=2) + "\n")
