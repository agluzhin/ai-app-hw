"""Ограниченный по времени профиль HTTP-нагрузки для локального стенда."""
import argparse
import collections
import concurrent.futures
import http.client
import time

parser = argparse.ArgumentParser()
parser.add_argument("--port", type=int, default=18080)
parser.add_argument("--seconds", type=int, default=150)
parser.add_argument("--workers", type=int, default=12)
args = parser.parse_args()
end = time.monotonic() + args.seconds
samples = ["hello", "terrible", "invoice"]

def worker(index):
    counts = collections.Counter()
    conn = http.client.HTTPConnection("127.0.0.1", args.port, timeout=5)
    while time.monotonic() < end:
        try:
            word = samples[index % len(samples)]
            conn.request("GET", "/api/sentiment?text=" + word, headers={"Host": "tone.local"})
            response = conn.getresponse()
            response.read()
            counts[str(response.status)] += 1
            index += 1
        except OSError:
            counts["transport_error"] += 1
            conn.close()
    conn.close()
    return counts

with concurrent.futures.ThreadPoolExecutor(args.workers) as pool:
    print(dict(sum(pool.map(worker, range(args.workers)), collections.Counter())))
