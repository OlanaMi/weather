"""Unit & integration tests for the pure-Python Weather Station backend."""

from __future__ import annotations

import json
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from backend import fusion
from backend.server import WeatherHTTPServer
from backend.store import WeatherStore


class FusionTests(unittest.TestCase):
    def test_station_to_msl_reduction(self) -> None:
        msl = fusion.station_to_msl(960.0, elevation_m=400.0, temp_c=15.0)
        self.assertGreater(msl, 1000.0)
        self.assertLess(msl, 1012.0)
        self.assertEqual(fusion.station_to_msl(1013.2, 0.0, 15.0), 1013.2)

    def test_dew_point_clamped(self) -> None:
        self.assertEqual(fusion.dew_point_c(10.0, 100.0), 10.0)
        dp = fusion.dew_point_c(11.4, 82.0)
        self.assertIsNotNone(dp)
        assert dp is not None
        self.assertLessEqual(dp, 11.4)
        self.assertAlmostEqual(dp, 8.4, delta=0.2)

    def test_feels_like_wind_chill_and_heat_index(self) -> None:
        wc = fusion.feels_like_c(0.0, 70.0, 30.0)
        assert wc is not None
        self.assertLess(wc, -4.0)
        hi = fusion.feels_like_c(32.0, 70.0, 5.0)
        assert hi is not None
        self.assertGreater(hi, 36.0)
        self.assertEqual(fusion.feels_like_c(18.0, 55.0, 10.0), 18.0)

    def test_pressure_tendency_arrows(self) -> None:
        self.assertEqual(fusion.pressure_tendency_3h(1000.0, 1004.0), (-4.0, "D"))
        self.assertEqual(fusion.pressure_tendency_3h(1002.0, 1004.0), (-2.0, "SE"))
        self.assertEqual(fusion.pressure_tendency_3h(1004.0, 1004.5), (-0.5, "E"))
        self.assertEqual(fusion.pressure_tendency_3h(1006.0, 1004.0), (2.0, "NE"))
        self.assertEqual(fusion.pressure_tendency_3h(1008.0, 1004.0), (4.0, "U"))

    def test_validate_probe_bounds_and_default_ts(self) -> None:
        now = 1_766_775_600
        row, acc, rej = fusion.validate_probe_payload(
            {
                "temp_c": 12.5,
                "rh_pct": 140.0,  # out of bounds
                "pressure_hpa": 980.0,
                "pressure_is_station": True,
                "wind_deg": 370,  # out of bounds
                "battery_v": 3.88,
            },
            now_utc=now,
            elevation_m=200.0,
        )
        self.assertEqual(row["ts_utc"], now)
        self.assertIn("temp_c", acc)
        self.assertIn("pressure_hpa", acc)
        self.assertGreater(row["pressure_hpa"], 980.0)
        self.assertIn("rh_pct", rej)
        self.assertIn("wind_deg", rej)

    def test_moon_phase_range(self) -> None:
        p = fusion.moon_phase(1_766_775_600)
        self.assertGreaterEqual(p, 0.0)
        self.assertLess(p, 1.0)

    def test_rain_onset_cue(self) -> None:
        self.assertEqual(fusion.rain_onset_cue([0.0] * 24, 10.0), "DRY 6H+")
        self.assertEqual(fusion.rain_onset_cue([0.2, 0.0], 10.0), "RAIN NOW")
        self.assertEqual(fusion.rain_onset_cue([0.0, 0.0, 0.0, 0.3], -2.0), "SNOW 45M")

    def test_moon_baro_and_rain_window_helpers(self) -> None:
        self.assertEqual(fusion.moon_phase_name(0.0), "NEW MOON")
        self.assertEqual(fusion.moon_phase_name(0.5), "FULL MOON")
        self.assertEqual(fusion.moon_illumination_pct(0.5), 100)
        self.assertEqual(fusion.moon_illumination_pct(0.0), 0)
        self.assertEqual(fusion.baro_trend_label(-3.5, 1002.0), "FALLING FAST")
        self.assertEqual(fusion.baro_trend_label(0.1, 1025.0), "STEADY HIGH")
        tot, txt = fusion.rain_window_summary([0.2, 0.4, 0.0, 0.0], 10.0)
        self.assertAlmostEqual(tot, 0.6, places=1)
        self.assertEqual(txt, "CLEARS +0H30M")

    def test_seasonal_harmonic_and_synoptic_headline(self) -> None:
        import math
        doy_pts = [(d, 10.0 - 9.0 * math.cos(2.0 * math.pi * d / 365.25)) for d in range(1, 366)]
        params = fusion.fit_seasonal_harmonic(doy_pts)
        assert params is not None
        self.assertAlmostEqual(fusion.eval_seasonal_harmonic(1, params), 1.0, delta=0.2)
        self.assertAlmostEqual(fusion.eval_seasonal_harmonic(183, params), 19.0, delta=0.2)
        front = [
            {"ts_utc": 1000, "pressure_hpa": 1018.0, "precip_mm": 0.0, "gust_kmh": 20.0},
            {"ts_utc": 1000 + 12 * 3600, "pressure_hpa": 1004.0, "precip_mm": 1.2, "gust_kmh": 42.0},
        ]
        banner = fusion.synoptic_headline(front, baro_delta_3h=-2.5, baro_delta_24h=-10.0, now_ts=1000)
        self.assertEqual(banner["tone"], "alert")
        self.assertIn("TROUGH", banner["text"])


class StoreAndServerTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmpdir = tempfile.TemporaryDirectory()
        self.db_path = Path(self.tmpdir.name) / "weather.db"
        self.store = WeatherStore(self.db_path, tz_name="UTC", probe_stale_sec=900)
        self.now = 1_766_775_600  # exact hour boundary

    def tearDown(self) -> None:
        self.store.close()
        self.tmpdir.cleanup()

    def test_api_hourly_upsert_no_quadruple_count(self) -> None:
        hr = (self.now // 3600) * 3600
        # Simulate 4 consecutive polls reporting the exact same hourly bar.
        for _ in range(4):
            self.store.upsert_api_hourly([
                {"hour_ts_utc": hr, "temp_mean": 11.0, "pressure_mean": 1005.0, "precip_sum": 1.2}
            ])
        hist = self.store.build_history("24h", now_utc=hr)
        self.assertAlmostEqual(hist["summary"]["precip_sum_mm"], 1.2, places=2)

    def test_probe_coalesce_merge_and_counter_reset(self) -> None:
        ts = (self.now // 3600) * 3600
        # Partial packet 1: temp + counter 10.0
        self.store.ingest_probe({"ts_utc": ts, "temp_c": 12.0, "precip_counter_mm": 10.0})
        # Partial packet 2 at same second: rh only (must not wipe temp_c!)
        self.store.ingest_probe({"ts_utc": ts, "rh_pct": 80.0})
        # Packet 3: counter advances by 0.5mm
        self.store.ingest_probe({"ts_utc": ts + 60, "temp_c": 12.4, "precip_counter_mm": 10.5})
        # Packet 4: counter resets to 0.2mm (reboot)
        self.store.ingest_probe({"ts_utc": ts + 120, "temp_c": 12.2, "precip_counter_mm": 0.2})

        snap = self.store.build_snapshot(now_utc=ts + 120)
        self.assertEqual(snap["primary_source"], "probe")
        self.assertEqual(snap["temp_c"], 12.2)
        self.assertEqual(snap["sources"]["temp_c"], "probe")
        # Hourly rain should be 0.5 + 0.2 = 0.7 mm
        hist = self.store.build_history("24h", now_utc=ts + 120)
        self.assertAlmostEqual(hist["summary"]["precip_sum_mm"], 0.7, places=2)

    def test_single_source_pressure_tendency_and_shared_24h(self) -> None:
        hr = (self.now // 3600) * 3600
        rows = []
        for i in range(-8, 17):
            rows.append({
                "hour_ts_utc": hr + i * 3600,
                "temp_mean": 10.0 + i * 0.2,
                "pressure_mean": 1012.0 - i * 0.5,
                "precip_sum": 0.4 if i == 0 else 0.0,
            })
        self.store.upsert_api_hourly(rows)
        self.store.save_forecast_cache({
            "current": {
                "temperature_2m": 10.0,
                "relative_humidity_2m": 75,
                "pressure_msl": 1009.0,
                "wind_speed_10m": 18.0,
                "wind_gusts_10m": 30.0,
                "wind_direction_10m": 250,
                "cloud_cover": 80,
                "weather_code": 61,
            },
            "daily": {"sunrise": [hr - 4 * 3600], "sunset": [hr + 4 * 3600]},
        }, fetched_ts_utc=hr)

        snap = self.store.build_snapshot(now_utc=hr)
        hist = self.store.build_history("24h", now_utc=hr)
        self.assertEqual(snap["curve_24h"]["points"], hist["points"])
        self.assertEqual(len(hist["points"]), 25)
        self.assertEqual(hist["points"][0]["ts_utc"], hr - 8 * 3600)
        self.assertEqual(hist["points"][-1]["ts_utc"], hr + 16 * 3600)
        self.assertEqual(snap["baro_arrow"], "D")  # 1009 - 1013.5 = -4.5

    def test_rich_detail_payloads_7d_30d_1y(self) -> None:
        hr = (self.now // 3600) * 3600
        # Populate 40 days of hourly api data for diurnal_30d and monthly_precip
        rows = []
        for d in range(-40, 1):
            for h in range(24):
                ts = hr + d * 86400 + (h - 12) * 3600
                if ts > hr:
                    continue
                rows.append({
                    "hour_ts_utc": ts,
                    "temp_mean": 5.0 + (h % 24) * 0.4 + (d % 5) * 0.3,
                    "rh_mean": 70.0,
                    "pressure_mean": 1010.0 + (d % 7),
                    "wind_mean": 12.0,
                    "gust_max": 22.0,
                    "precip_sum": 0.2 if (h == 10 and d % 3 == 0) else 0.0,
                })
        self.store.upsert_api_hourly(rows)
        # Forecast cache with 7 forward daily entries + daylight delta
        daily_times = [hr + d * 86400 for d in range(-1, 7)]
        self.store.save_forecast_cache({
            "current": {
                "temperature_2m": 10.0,
                "relative_humidity_2m": 70,
                "pressure_msl": 1012.0,
                "wind_speed_10m": 14.0,
                "wind_gusts_10m": 25.0,
                "wind_direction_10m": 220,
                "cloud_cover": 60,
                "weather_code": 3,
            },
            "daily": {
                "time": daily_times,
                "sunrise": [t - 4 * 3600 for t in daily_times],
                "sunset": [t + 4 * 3600 + (i * 60) for i, t in enumerate(daily_times)],
                "weather_code": [3, 61, 0, 2, 71, 63, 1, 0],
                "temperature_2m_max": [11, 10, 8, 9, 1, 6, 7, 9],
                "temperature_2m_min": [4, 3, 1, 2, -3, 0, 1, 2],
                "precipitation_sum": [0.0, 5.2, 0.0, 0.2, 3.1, 8.4, 0.0, 0.0],
                "precipitation_probability_max": [10, 80, 5, 20, 70, 90, 10, 5],
                "wind_gusts_10m_max": [22, 41, 18, 25, 33, 52, 20, 16],
            },
        }, fetched_ts_utc=hr)

        snap = self.store.build_snapshot(now_utc=hr)
        self.assertEqual(snap["daylight_delta_sec"], 60)
        self.assertIsNotNone(snap["yest_min_c"])
        self.assertIsNotNone(snap["yest_max_c"])
        self.assertLessEqual(snap["yest_min_c"], snap["yest_max_c"])
        self.assertRegex(snap["today_label"], r"^[A-Z]{3} \d{2}$")
        self.assertRegex(snap["yest_label"], r"^[A-Z]{3} \d{2}$")
        self.assertRegex(snap["tom_label"], r"^[A-Z]{3} \d{2}$")
        self.assertIsNotNone(snap["tom_min_c"])
        self.assertIsNotNone(snap["tom_max_c"])
        self.assertIn("moon_name", snap)
        self.assertIn("baro_trend_label", snap)
        self.assertIn("rain_window_text", snap)

        h24 = self.store.build_history("24h", now_utc=hr)
        self.assertIn("front_points", h24)
        self.assertIn("phase_points", h24)
        self.assertIn("synoptic_banner", h24)

        h7 = self.store.build_history("7d", now_utc=hr)
        self.assertEqual(len(h7["forecast_days"]), 7)
        self.assertEqual(h7["forecast_days"][0]["label"], "TOD")
        self.assertEqual(h7["summary"]["wettest_mm"], 8.4)
        self.assertIn("ribbon_3h", h7)
        self.assertIsNotNone(h7["summary"]["ref_30d_p10_c"])

        h30 = self.store.build_history("30d", now_utc=hr)
        self.assertEqual(len(h30["diurnal_30d"]), 24)
        self.assertEqual(len(h30["matrix_30x24"]), 30)
        self.assertEqual(len(h30["matrix_30x24"][0]), 24)
        self.assertIn("dry_streak_days", h30["regime_stats"])
        self.assertIsNotNone(h30["bars"][0]["norm_c"])
        self.assertIsNotNone(h30["bars"][0]["cum_precip_mm"])
        self.assertIsNotNone(h30["summary"]["hi_date"])
        self.assertIsNotNone(h30["summary"]["pressure_min"])

        h1y = self.store.build_history("1y", now_utc=hr)
        self.assertGreaterEqual(len(h1y["monthly_precip"]), 2)
        self.assertIsNotNone(h1y["summary"]["wettest_label"])
        self.assertGreater(len(h1y["bars"]), 30)
        self.assertIsNotNone(h1y["bars"][-1]["cum_precip_mm"])

    def test_http_server_auth_limits_and_nan(self) -> None:
        srv = WeatherHTTPServer(("127.0.0.1", 0), self.store, ingest_token="secret-tok", elevation_m=50.0)
        port = srv.server_address[1]
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        t = threading.Thread(target=srv.serve_forever, daemon=True)
        t.start()
        try:
            # Unauthorized POST -> 401
            req = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/ingest",
                data=b'{"temp_c": 10.0}',
                headers={"Content-Type": "application/json"},
                method="POST",
            )
            with self.assertRaises(urllib.error.HTTPError) as ctx:
                opener.open(req)
            self.assertEqual(ctx.exception.code, 401)
            ctx.exception.close()

            # NaN payload -> 400
            req_nan = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/ingest",
                data=b'{"temp_c": NaN}',
                headers={"Content-Type": "application/json", "Authorization": "Bearer secret-tok"},
                method="POST",
            )
            with self.assertRaises(urllib.error.HTTPError) as ctx:
                opener.open(req_nan)
            self.assertEqual(ctx.exception.code, 400)
            ctx.exception.close()

            # Oversized payload -> 413
            big = b'{"pad":"' + b"x" * 9000 + b'"}'
            req_big = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/ingest",
                data=big,
                headers={"Content-Type": "application/json", "Authorization": "Bearer secret-tok"},
                method="POST",
            )
            with self.assertRaises(urllib.error.HTTPError) as ctx:
                opener.open(req_big)
            self.assertEqual(ctx.exception.code, 413)
            ctx.exception.close()

            # Valid POST -> 202 + live snapshot sees probe
            req_ok = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/ingest",
                data=json.dumps({"temp_c": 13.7, "rh_pct": 66.0}).encode("utf-8"),
                headers={"Content-Type": "application/json", "Authorization": "Bearer secret-tok"},
                method="POST",
            )
            with opener.open(req_ok) as resp:
                self.assertEqual(resp.status, 202)
                body = json.loads(resp.read().decode("utf-8"))
                self.assertIn("temp_c", body["accepted"])

            with opener.open(f"http://127.0.0.1:{port}/api/snapshot") as resp:
                snap = json.loads(resp.read().decode("utf-8"))
                self.assertEqual(snap["schema_version"], 1)
                self.assertEqual(snap["primary_source"], "probe")
                self.assertEqual(snap["temp_c"], 13.7)

            with opener.open(f"http://127.0.0.1:{port}/api/history?window=30d") as resp:
                hist = json.loads(resp.read().decode("utf-8"))
                self.assertEqual(hist["window"], "30d")
                self.assertIn("summary", hist)
        finally:
            srv.shutdown()
            srv.server_close()


if __name__ == "__main__":
    unittest.main()
