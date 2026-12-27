"""HTTP LAN server and background Open-Meteo poller for Weather Station.

Run with:
    python -m backend.server --config backend/config.json
"""

from __future__ import annotations

import argparse
import hmac
import json
import logging
import signal
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, urlparse

from . import fusion, openmeteo
from .store import WeatherStore

LOG = logging.getLogger("weather_station")
MAX_POST_BYTES = 8 * 1024
BACKOFF_STEPS_SEC = (60, 120, 300, 900)


def _reject_non_finite(token: str) -> Any:
    raise ValueError(f"Non-finite JSON constant not allowed: {token}")


class WeatherHTTPServer(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(
        self,
        server_address: tuple[str, int],
        store: WeatherStore,
        ingest_token: str,
        elevation_m: float,
    ) -> None:
        self.store = store
        self.ingest_token = ingest_token
        self.elevation_m = elevation_m
        self.start_ts_utc = int(time.time())
        super().__init__(server_address, WeatherRequestHandler)


class WeatherRequestHandler(BaseHTTPRequestHandler):
    server: WeatherHTTPServer  # type: ignore[assignment]
    protocol_version = "HTTP/1.1"
    timeout = 15.0

    def log_message(self, fmt: str, *args: Any) -> None:
        return

    def _send_json(self, status: int, body: dict[str, Any]) -> None:
        raw = json.dumps(body, separators=(",", ":")).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(raw)
        self.wfile.flush()

    def do_GET(self) -> None:  # noqa: N802
        parsed = urlparse(self.path)
        path = parsed.path
        if path == "/api/health":
            self._send_json(200, self.server.store.health(self.server.start_ts_utc))
            return
        if path == "/api/snapshot":
            self._send_json(200, self.server.store.build_snapshot())
            return
        if path == "/api/history":
            qs = parse_qs(parsed.query)
            window = (qs.get("window") or ["24h"])[0]
            try:
                body = self.server.store.build_history(window)
            except ValueError as exc:
                self._send_json(400, {"error": str(exc), "schema_version": fusion.SCHEMA_VERSION})
                return
            self._send_json(200, body)
            return
        self._send_json(404, {"error": "not found", "schema_version": fusion.SCHEMA_VERSION})

    def do_POST(self) -> None:  # noqa: N802
        parsed = urlparse(self.path)
        if parsed.path != "/api/ingest":
            self._send_json(404, {"error": "not found", "schema_version": fusion.SCHEMA_VERSION})
            return

        expected = f"Bearer {self.server.ingest_token}"
        auth_header = self.headers.get("Authorization", "")
        if not self.server.ingest_token or not hmac.compare_digest(auth_header, expected):
            self._send_json(401, {"error": "unauthorized", "schema_version": fusion.SCHEMA_VERSION})
            return

        length_hdr = self.headers.get("Content-Length")
        if length_hdr is None:
            self._send_json(411, {"error": "missing content-length"})
            return
        try:
            length = int(length_hdr)
        except ValueError:
            self._send_json(400, {"error": "invalid content-length"})
            return
        if length < 0 or length > MAX_POST_BYTES:
            self._send_json(413, {"error": f"payload exceeds {MAX_POST_BYTES} bytes"})
            return

        raw_bytes = self.rfile.read(length)
        try:
            payload = json.loads(raw_bytes.decode("utf-8"), parse_constant=_reject_non_finite)
        except (UnicodeDecodeError, ValueError) as exc:
            self._send_json(400, {"error": f"invalid json: {exc}"})
            return

        now_utc = int(time.time())
        try:
            row, accepted, rejected = fusion.validate_probe_payload(
                payload, now_utc=now_utc, elevation_m=self.server.elevation_m
            )
        except ValueError as exc:
            self._send_json(400, {"error": str(exc)})
            return

        if accepted:
            self.server.store.ingest_probe(row)
        self._send_json(202, {
            "status": "accepted" if accepted else "ignored",
            "schema_version": fusion.SCHEMA_VERSION,
            "ts_utc": row["ts_utc"],
            "accepted": accepted,
            "rejected": rejected,
        })


class PollerThread(threading.Thread):
    def __init__(
        self,
        store: WeatherStore,
        lat: float,
        lon: float,
        poll_interval_sec: int,
        stop_event: threading.Event,
    ) -> None:
        super().__init__(daemon=True, name="openmeteo-poller")
        self.store = store
        self.lat = lat
        self.lon = lon
        self.poll_interval_sec = max(300, poll_interval_sec)
        self.stop_event = stop_event

    def run(self) -> None:
        fail_count = 0
        last_prune_day = ""
        while not self.stop_event.is_set():
            now = int(time.time())
            try:
                openmeteo.poll_forecast(self.store, self.lat, self.lon, now)
                openmeteo.run_initial_backfill(self.store, self.lat, self.lon, now)
                day_key = self.store._day_key_for_ts(now)
                if day_key != last_prune_day:
                    self.store.prune_old(now)
                    last_prune_day = day_key
                self.store.set_meta("last_poller_error", "")
                fail_count = 0
                wait_sec = self.poll_interval_sec
            except Exception as exc:  # noqa: BLE001
                LOG.warning("Poll error: %s", exc)
                self.store.set_meta("last_poller_error", str(exc)[:200])
                wait_sec = BACKOFF_STEPS_SEC[min(fail_count, len(BACKOFF_STEPS_SEC) - 1)]
                fail_count += 1
            self.stop_event.wait(wait_sec)


def load_config(path: str | Path) -> dict[str, Any]:
    with open(path, "r", encoding="utf-8") as f:
        return json.load(f)


def main(argv: list[str] | None = None) -> int:
    logging.basicConfig(level=logging.WARNING, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
    parser = argparse.ArgumentParser(description="Weather Station Termux Python backend")
    parser.add_argument("--config", required=True, help="Path to config.json")
    parser.add_argument("--no-poll", action="store_true", help="Disable upstream polling")
    args = parser.parse_args(argv)

    cfg = load_config(args.config)
    store = WeatherStore(
        db_path=cfg["db_path"],
        tz_name=cfg["timezone"],
        probe_stale_sec=int(cfg.get("probe_stale_sec", 900)),
    )
    server = WeatherHTTPServer(
        server_address=(cfg.get("host", "0.0.0.0"), int(cfg.get("port", 8080))),
        store=store,
        ingest_token=str(cfg.get("ingest_token", "")),
        elevation_m=float(cfg.get("elevation_m", 0.0)),
    )
    stop_event = threading.Event()
    poller: PollerThread | None = None
    if not args.no_poll:
        poller = PollerThread(
            store=store,
            lat=float(cfg["latitude"]),
            lon=float(cfg["longitude"]),
            poll_interval_sec=int(cfg.get("poll_interval_sec", 900)),
            stop_event=stop_event,
        )
        poller.start()

    def _shutdown(signum: int, _frame: Any) -> None:
        stop_event.set()
        threading.Thread(target=server.shutdown, daemon=True).start()

    signal.signal(signal.SIGINT, _shutdown)
    signal.signal(signal.SIGTERM, _shutdown)

    try:
        server.serve_forever()
    finally:
        stop_event.set()
        server.server_close()
        store.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
