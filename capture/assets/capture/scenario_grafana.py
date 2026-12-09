"""부하(k6) 중 Grafana·Prometheus 캡처 — 앱은 이미 떠 있다."""
APP = {"ready": "http://localhost:3000/api/health", "timeout": 120}
BASE = "http://localhost:3000"
VIEWPORT = (1600, 900)
DASH = "/d/concert-ticketing/?orgId=1&from=now-5m&to=now&refresh=5s&kiosk"

SHOTS = {
    "grafana": {"url": DASH, "steps": [("wait", 6000)]},
    "prometheus_targets": {"url": "http://localhost:9090/targets", "steps": [("wait", 2500)]},
}
VIDEOS = {
    "grafana_live": {"url": DASH, "max_seconds": 25, "steps": [("wait", 4000), ("wait", 15000)]},
}
API = {}
