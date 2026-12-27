"""SQLite (WAL) time-series store for Weather Station.

Strictly stdlib sqlite3 + zoneinfo (requires Termux `pkg install tzdata`).
Keep db_path on Termux internal storage ($HOME), never on /sdcard or FUSE.
"""

from __future__ import annotations

import json
import sqlite3
import threading
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any
from zoneinfo import ZoneInfo

from . import fusion

RAW_RETENTION_SEC = 30 * 86400
HOURLY_RETENTION_SEC = 5 * 365 * 86400

_SCHEMA_SQL = """
CREATE TABLE IF NOT EXISTS raw_obs (
    ts_utc            INTEGER NOT NULL,
    source            TEXT    NOT NULL,
    temp_c            REAL,
    rh_pct            REAL,
    pressure_hpa      REAL,
    wind_kmh          REAL,
    gust_kmh          REAL,
    wind_deg          INTEGER,
    precip_delta_mm   REAL,
    precip_counter_mm REAL,
    battery_v         REAL,
    rssi_dbm          INTEGER,
    PRIMARY KEY (ts_utc, source)
);

CREATE TABLE IF NOT EXISTS hourly_rollup (
    hour_ts_utc   INTEGER NOT NULL,
    source        TEXT    NOT NULL,
    temp_min      REAL,
    temp_mean     REAL,
    temp_max      REAL,
    rh_mean       REAL,
    pressure_mean REAL,
    wind_mean     REAL,
    gust_max      REAL,
    precip_sum    REAL,
    sample_count  INTEGER NOT NULL,
    PRIMARY KEY (hour_ts_utc, source)
);

CREATE TABLE IF NOT EXISTS daily_rollup (
    day_key       TEXT    NOT NULL,
    source        TEXT    NOT NULL,
    temp_min      REAL,
    temp_mean     REAL,
    temp_max      REAL,
    precip_sum    REAL,
    pressure_min  REAL,
    pressure_max  REAL,
    gust_max      REAL,
    sample_count  INTEGER NOT NULL,
    PRIMARY KEY (day_key, source)
);

CREATE TABLE IF NOT EXISTS forecast_cache (
    kind           TEXT PRIMARY KEY,
    fetched_ts_utc INTEGER NOT NULL,
    payload_json   TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS meta (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
"""


def _floor_hour(ts_utc: int) -> int:
    return (int(ts_utc) // 3600) * 3600


class WeatherStore:
    def __init__(self, db_path: str | Path, tz_name: str, probe_stale_sec: int = 900) -> None:
        self.db_path = Path(db_path).expanduser()
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self.tz_name = tz_name
        self.tz = timezone.utc if tz_name.upper() == "UTC" else ZoneInfo(tz_name)
        self.probe_stale_sec = probe_stale_sec
        self._write_lock = threading.Lock()
        self._init_schema()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(str(self.db_path), timeout=5.0)
        conn.row_factory = sqlite3.Row
        # Per-connection pragmas must be applied on every open.
        conn.execute("PRAGMA busy_timeout=5000;")
        conn.execute("PRAGMA synchronous=NORMAL;")
        return conn

    def _init_schema(self) -> None:
        with self._write_lock:
            conn = self._connect()
            try:
                conn.execute("PRAGMA journal_mode=WAL;")
                conn.executescript(_SCHEMA_SQL)
                conn.execute("PRAGMA user_version=1;")
                conn.commit()
            finally:
                conn.close()

    def close(self) -> None:
        """Truncate WAL checkpoint on clean shutdown."""
        with self._write_lock:
            conn = self._connect()
            try:
                conn.execute("PRAGMA wal_checkpoint(TRUNCATE);")
            finally:
                conn.close()

    def _day_key_for_ts(self, ts_utc: int) -> str:
        return datetime.fromtimestamp(ts_utc, tz=self.tz).strftime("%Y-%m-%d")

    def get_meta(self, key: str) -> str | None:
        conn = self._connect()
        try:
            row = conn.execute("SELECT value FROM meta WHERE key = ?", (key,)).fetchone()
            return row["value"] if row else None
        finally:
            conn.close()

    def set_meta(self, key: str, value: str) -> None:
        with self._write_lock:
            conn = self._connect()
            try:
                conn.execute(
                    "INSERT INTO meta(key, value) VALUES(?, ?) "
                    "ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                    (key, value),
                )
                conn.commit()
            finally:
                conn.close()

    def db_size_bytes(self) -> int:
        total = 0
        for suffix in ("", "-wal", "-shm"):
            p = Path(str(self.db_path) + suffix)
            if p.exists():
                total += p.stat().st_size
        return total

    # ------------------------------------------------------------------
    # Probe ingest (COALESCE merge + counter delta + idempotent rollups)
    # ------------------------------------------------------------------
    def ingest_probe(self, row: dict[str, Any]) -> None:
        ts_utc = int(row["ts_utc"])
        hour_ts = _floor_hour(ts_utc)
        day_key = self._day_key_for_ts(ts_utc)

        with self._write_lock:
            conn = self._connect()
            try:
                # Derive precip_delta_mm from monotonic counter if caller did not send delta.
                precip_delta = row.get("precip_delta_mm")
                precip_counter = row.get("precip_counter_mm")
                if precip_delta is None and precip_counter is not None:
                    prev = conn.execute(
                        "SELECT precip_counter_mm FROM raw_obs "
                        "WHERE source = 'probe' AND ts_utc < ? AND precip_counter_mm IS NOT NULL "
                        "ORDER BY ts_utc DESC LIMIT 1",
                        (ts_utc,),
                    ).fetchone()
                    if prev is not None:
                        prev_val = float(prev["precip_counter_mm"])
                        if precip_counter >= prev_val:
                            precip_delta = round(precip_counter - prev_val, 3)
                        else:
                            # Counter reset (reboot or midnight clear): treat current reading as delta.
                            precip_delta = round(precip_counter, 3)

                conn.execute(
                    """
                    INSERT INTO raw_obs (
                        ts_utc, source, temp_c, rh_pct, pressure_hpa,
                        wind_kmh, gust_kmh, wind_deg,
                        precip_delta_mm, precip_counter_mm, battery_v, rssi_dbm
                    ) VALUES (?, 'probe', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(ts_utc, source) DO UPDATE SET
                        temp_c            = COALESCE(excluded.temp_c, raw_obs.temp_c),
                        rh_pct            = COALESCE(excluded.rh_pct, raw_obs.rh_pct),
                        pressure_hpa      = COALESCE(excluded.pressure_hpa, raw_obs.pressure_hpa),
                        wind_kmh          = COALESCE(excluded.wind_kmh, raw_obs.wind_kmh),
                        gust_kmh          = COALESCE(excluded.gust_kmh, raw_obs.gust_kmh),
                        wind_deg          = COALESCE(excluded.wind_deg, raw_obs.wind_deg),
                        precip_delta_mm   = COALESCE(excluded.precip_delta_mm, raw_obs.precip_delta_mm),
                        precip_counter_mm = COALESCE(excluded.precip_counter_mm, raw_obs.precip_counter_mm),
                        battery_v         = COALESCE(excluded.battery_v, raw_obs.battery_v),
                        rssi_dbm          = COALESCE(excluded.rssi_dbm, raw_obs.rssi_dbm)
                    """,
                    (
                        ts_utc,
                        row.get("temp_c"),
                        row.get("rh_pct"),
                        row.get("pressure_hpa"),
                        row.get("wind_kmh"),
                        row.get("gust_kmh"),
                        row.get("wind_deg"),
                        precip_delta,
                        precip_counter,
                        row.get("battery_v"),
                        row.get("rssi_dbm"),
                    ),
                )
                self._recompute_probe_hourly_tx(conn, hour_ts)
                self._recompute_daily_from_hourly_tx(conn, day_key, "probe")
                conn.commit()
            finally:
                conn.close()

    def _recompute_probe_hourly_tx(self, conn: sqlite3.Connection, hour_ts: int) -> None:
        agg = conn.execute(
            """
            SELECT
                MIN(temp_c)          AS temp_min,
                AVG(temp_c)          AS temp_mean,
                MAX(temp_c)          AS temp_max,
                AVG(rh_pct)          AS rh_mean,
                AVG(pressure_hpa)    AS pressure_mean,
                AVG(wind_kmh)        AS wind_mean,
                MAX(gust_kmh)        AS gust_max,
                SUM(precip_delta_mm) AS precip_sum,
                COUNT(*)             AS sample_count
            FROM raw_obs
            WHERE source = 'probe' AND ts_utc >= ? AND ts_utc < ?
            """,
            (hour_ts, hour_ts + 3600),
        ).fetchone()
        if not agg or agg["sample_count"] == 0:
            return
        conn.execute(
            """
            INSERT INTO hourly_rollup (
                hour_ts_utc, source, temp_min, temp_mean, temp_max,
                rh_mean, pressure_mean, wind_mean, gust_max, precip_sum, sample_count
            ) VALUES (?, 'probe', ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(hour_ts_utc, source) DO UPDATE SET
                temp_min      = excluded.temp_min,
                temp_mean     = excluded.temp_mean,
                temp_max      = excluded.temp_max,
                rh_mean       = excluded.rh_mean,
                pressure_mean = excluded.pressure_mean,
                wind_mean     = excluded.wind_mean,
                gust_max      = excluded.gust_max,
                precip_sum    = excluded.precip_sum,
                sample_count  = excluded.sample_count
            """,
            (
                hour_ts,
                agg["temp_min"],
                agg["temp_mean"],
                agg["temp_max"],
                agg["rh_mean"],
                agg["pressure_mean"],
                agg["wind_mean"],
                agg["gust_max"],
                agg["precip_sum"],
                agg["sample_count"],
            ),
        )

    def _recompute_daily_from_hourly_tx(
        self,
        conn: sqlite3.Connection,
        day_key: str,
        source: str,
    ) -> None:
        local_start = datetime.strptime(day_key, "%Y-%m-%d").replace(tzinfo=self.tz)
        local_end = local_start + timedelta(days=1)
        start_utc = int(local_start.astimezone(timezone.utc).timestamp())
        end_utc = int(local_end.astimezone(timezone.utc).timestamp())

        agg = conn.execute(
            """
            SELECT
                MIN(COALESCE(temp_min, temp_mean)) AS temp_min,
                AVG(temp_mean)                     AS temp_mean,
                MAX(COALESCE(temp_max, temp_mean)) AS temp_max,
                SUM(precip_sum)                    AS precip_sum,
                MIN(pressure_mean)                 AS pressure_min,
                MAX(pressure_mean)                 AS pressure_max,
                MAX(gust_max)                      AS gust_max,
                COUNT(*)                           AS sample_count
            FROM hourly_rollup
            WHERE source = ? AND hour_ts_utc >= ? AND hour_ts_utc < ?
            """,
            (source, start_utc, end_utc),
        ).fetchone()
        if not agg or agg["sample_count"] == 0:
            return
        conn.execute(
            """
            INSERT INTO daily_rollup (
                day_key, source, temp_min, temp_mean, temp_max,
                precip_sum, pressure_min, pressure_max, gust_max, sample_count
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(day_key, source) DO UPDATE SET
                temp_min     = excluded.temp_min,
                temp_mean    = excluded.temp_mean,
                temp_max     = excluded.temp_max,
                precip_sum   = excluded.precip_sum,
                pressure_min = excluded.pressure_min,
                pressure_max = excluded.pressure_max,
                gust_max     = excluded.gust_max,
                sample_count = excluded.sample_count
            """,
            (
                day_key,
                source,
                agg["temp_min"],
                agg["temp_mean"],
                agg["temp_max"],
                agg["precip_sum"],
                agg["pressure_min"],
                agg["pressure_max"],
                agg["gust_max"],
                agg["sample_count"],
            ),
        )

    # ------------------------------------------------------------------
    # API hourly upsert + forecast cache + retention
    # ------------------------------------------------------------------
    def upsert_api_hourly(
        self,
        hourly_rows: list[dict[str, Any]],
        recompute_days: bool = True,
    ) -> int:
        """Upsert Open-Meteo hourly rows directly by epoch timestamp (no 4x inflation)."""
        if not hourly_rows:
            return 0
        affected_days: set[str] = set()
        with self._write_lock:
            conn = self._connect()
            try:
                for row in hourly_rows:
                    ts = _floor_hour(int(row["hour_ts_utc"]))
                    t = row.get("temp_mean")
                    conn.execute(
                        """
                        INSERT INTO hourly_rollup (
                            hour_ts_utc, source, temp_min, temp_mean, temp_max,
                            rh_mean, pressure_mean, wind_mean, gust_max, precip_sum, sample_count
                        ) VALUES (?, 'api', ?, ?, ?, ?, ?, ?, ?, ?, 1)
                        ON CONFLICT(hour_ts_utc, source) DO UPDATE SET
                            temp_min      = excluded.temp_min,
                            temp_mean     = excluded.temp_mean,
                            temp_max      = excluded.temp_max,
                            rh_mean       = excluded.rh_mean,
                            pressure_mean = excluded.pressure_mean,
                            wind_mean     = excluded.wind_mean,
                            gust_max      = excluded.gust_max,
                            precip_sum    = excluded.precip_sum,
                            sample_count  = 1
                        """,
                        (
                            ts,
                            row.get("temp_min", t),
                            t,
                            row.get("temp_max", t),
                            row.get("rh_mean"),
                            row.get("pressure_mean"),
                            row.get("wind_mean"),
                            row.get("gust_max"),
                            row.get("precip_sum"),
                        ),
                    )
                    if recompute_days:
                        affected_days.add(self._day_key_for_ts(ts))
                if recompute_days:
                    for dk in sorted(affected_days):
                        self._recompute_daily_from_hourly_tx(conn, dk, "api")
                conn.commit()
            finally:
                conn.close()
        return len(hourly_rows)

    def save_forecast_cache(self, payload: dict[str, Any], fetched_ts_utc: int) -> None:
        with self._write_lock:
            conn = self._connect()
            try:
                conn.execute(
                    """
                    INSERT INTO forecast_cache(kind, fetched_ts_utc, payload_json)
                    VALUES ('forecast', ?, ?)
                    ON CONFLICT(kind) DO UPDATE SET
                        fetched_ts_utc = excluded.fetched_ts_utc,
                        payload_json   = excluded.payload_json
                    """,
                    (int(fetched_ts_utc), json.dumps(payload, separators=(",", ":"))),
                )
                conn.commit()
            finally:
                conn.close()

    def load_forecast_cache(self) -> tuple[int | None, dict[str, Any] | None]:
        conn = self._connect()
        try:
            row = conn.execute(
                "SELECT fetched_ts_utc, payload_json FROM forecast_cache WHERE kind = 'forecast'"
            ).fetchone()
            if not row:
                return None, None
            return int(row["fetched_ts_utc"]), json.loads(row["payload_json"])
        finally:
            conn.close()

    def prune_old(self, now_utc: int | None = None) -> None:
        now = int(now_utc if now_utc is not None else time.time())
        with self._write_lock:
            conn = self._connect()
            try:
                conn.execute("DELETE FROM raw_obs WHERE ts_utc < ?", (now - RAW_RETENTION_SEC,))
                conn.execute(
                    "DELETE FROM hourly_rollup WHERE hour_ts_utc < ?",
                    (now - HOURLY_RETENTION_SEC,),
                )
                conn.commit()
            finally:
                conn.close()

    # ------------------------------------------------------------------
    # Read / Fusion helpers (shared 24h builder for snapshot + history)
    # ------------------------------------------------------------------
    def _latest_probe_row(self, conn: sqlite3.Connection, now_utc: int) -> dict[str, Any] | None:
        cutoff = now_utc - self.probe_stale_sec
        row = conn.execute(
            "SELECT * FROM raw_obs WHERE source = 'probe' AND ts_utc >= ? ORDER BY ts_utc DESC LIMIT 1",
            (cutoff,),
        ).fetchone()
        return dict(row) if row else None

    def _last_probe_ts(self, conn: sqlite3.Connection) -> int | None:
        row = conn.execute(
            "SELECT MAX(ts_utc) AS ts FROM raw_obs WHERE source = 'probe'"
        ).fetchone()
        return int(row["ts"]) if row and row["ts"] is not None else None

    def _fused_hourly_series(
        self,
        conn: sqlite3.Connection,
        start_ts: int,
        end_ts: int,
    ) -> list[dict[str, Any]]:
        rows = conn.execute(
            """
            SELECT hour_ts_utc, source, temp_min, temp_mean, temp_max,
                   rh_mean, pressure_mean, wind_mean, gust_max, precip_sum
            FROM hourly_rollup
            WHERE hour_ts_utc >= ? AND hour_ts_utc <= ?
            ORDER BY hour_ts_utc ASC
            """,
            (start_ts, end_ts),
        ).fetchall()
        by_hour: dict[int, dict[str, dict[str, Any]]] = {}
        for r in rows:
            by_hour.setdefault(int(r["hour_ts_utc"]), {})[r["source"]] = dict(r)
        result: list[dict[str, Any]] = []
        for ts in sorted(by_hour.keys()):
            p = by_hour[ts].get("probe")
            a = by_hour[ts].get("api")
            primary = p or a
            assert primary is not None
            temp = (p["temp_mean"] if p and p["temp_mean"] is not None else (a["temp_mean"] if a else None))
            rh = (p["rh_mean"] if p and p["rh_mean"] is not None else (a["rh_mean"] if a else None))
            pres = (p["pressure_mean"] if p and p["pressure_mean"] is not None else (a["pressure_mean"] if a else None))
            wind = (p["wind_mean"] if p and p["wind_mean"] is not None else (a["wind_mean"] if a else None))
            gust = (p["gust_max"] if p and p["gust_max"] is not None else (a["gust_max"] if a else None))
            prcp = (p["precip_sum"] if p and p["precip_sum"] is not None else (a["precip_sum"] if a else None))
            bias = None
            if p and a and p["temp_mean"] is not None and a["temp_mean"] is not None:
                bias = round(p["temp_mean"] - a["temp_mean"], 2)
            result.append({
                "ts_utc": ts,
                "temp_c": round(temp, 2) if temp is not None else None,
                "rh_pct": round(rh, 1) if rh is not None else None,
                "pressure_hpa": round(pres, 2) if pres is not None else None,
                "wind_kmh": round(wind, 1) if wind is not None else None,
                "gust_kmh": round(gust, 1) if gust is not None else None,
                "precip_mm": round(prcp, 2) if prcp is not None else 0.0,
                "bias_temp_c": bias,
                "source": "probe" if p else "api",
            })
        return result

    def _cloud_cover_by_hour(self, fc: dict[str, Any] | None) -> dict[int, int]:
        if not fc:
            return {}
        hourly = fc.get("hourly") or {}
        times = hourly.get("time") or []
        clouds = hourly.get("cloud_cover") or []
        out: dict[int, int] = {}
        for t, c in zip(times, clouds):
            if c is not None:
                out[_floor_hour(int(t))] = int(round(float(c)))
        return out

    def _build_24h_curve(
        self,
        conn: sqlite3.Connection,
        now_utc: int,
        fc: dict[str, Any] | None = None,
    ) -> dict[str, Any]:
        """Single source of truth for both /api/snapshot and /api/history?window=24h."""
        now_hr = _floor_hour(now_utc)
        start_hr = now_hr - 8 * 3600
        end_hr = now_hr + 16 * 3600
        cur_rows = self._fused_hourly_series(conn, start_hr, end_hr)
        yest_rows = self._fused_hourly_series(conn, start_hr - 86400, end_hr - 86400)
        yest_by_offset = {r["ts_utc"] + 86400: r["temp_c"] for r in yest_rows}
        cloud_map = self._cloud_cover_by_hour(fc)

        points: list[dict[str, Any]] = []
        temps: list[float] = []
        pressures: list[float] = []
        winds: list[float] = []
        gusts: list[float] = []
        rhs: list[float] = []
        precip_sum = 0.0
        for r in cur_rows:
            ts = r["ts_utc"]
            local_hr = datetime.fromtimestamp(ts, tz=self.tz).strftime("%H")
            t = r["temp_c"]
            rh = r["rh_pct"]
            p = r["pressure_hpa"]
            w = r["wind_kmh"]
            g = r["gust_kmh"]
            pr = r["precip_mm"] or 0.0
            dp = fusion.dew_point_c(t, rh)
            if t is not None:
                temps.append(t)
            if p is not None:
                pressures.append(p)
            if w is not None:
                winds.append(w)
            if g is not None:
                gusts.append(g)
            if rh is not None:
                rhs.append(rh)
            precip_sum += pr
            points.append({
                "ts_utc": ts,
                "label": local_hr,
                "temp_c": t,
                "yest_c": yest_by_offset.get(ts),
                "rh_pct": rh,
                "dew_point_c": dp,
                "pressure_hpa": p,
                "wind_kmh": w,
                "gust_kmh": g,
                "cloud_pct": cloud_map.get(ts),
                "precip_mm": pr,
                "is_forecast": ts > now_hr,
                "bias_temp_c": r["bias_temp_c"],
            })

        # 24h barometric delta (api-only fallback for consistency).
        baro_delta_24h = None
        cur_p_row = conn.execute(
            "SELECT pressure_mean FROM hourly_rollup WHERE source = 'api' AND hour_ts_utc <= ? "
            "AND pressure_mean IS NOT NULL ORDER BY hour_ts_utc DESC LIMIT 1",
            (now_hr,),
        ).fetchone()
        old_p_row = conn.execute(
            "SELECT pressure_mean FROM hourly_rollup WHERE source = 'api' AND hour_ts_utc BETWEEN ? AND ? "
            "AND pressure_mean IS NOT NULL ORDER BY ABS(hour_ts_utc - ?) ASC LIMIT 1",
            (now_hr - 86400 - 3600, now_hr - 86400 + 3600, now_hr - 86400),
        ).fetchone()
        if cur_p_row and old_p_row:
            baro_delta_24h = round(float(cur_p_row["pressure_mean"]) - float(old_p_row["pressure_mean"]), 1)

        return {
            "window": "24h",
            "now_ts_utc": now_hr,
            "points": points,
            "summary": {
                "hi_c": round(max(temps), 1) if temps else None,
                "lo_c": round(min(temps), 1) if temps else None,
                "mean_c": round(sum(temps) / len(temps), 1) if temps else None,
                "precip_sum_mm": round(precip_sum, 1),
                "pressure_min": round(min(pressures), 1) if pressures else None,
                "pressure_max": round(max(pressures), 1) if pressures else None,
                "baro_delta_24h": baro_delta_24h,
                "wind_mean_kmh": round(sum(winds) / len(winds), 1) if winds else None,
                "gust_max_kmh": round(max(gusts), 1) if gusts else None,
                "rh_min": int(round(min(rhs))) if rhs else None,
                "rh_max": int(round(max(rhs))) if rhs else None,
            },
        }

    def build_snapshot(self, now_utc: int | None = None) -> dict[str, Any]:
        now = int(now_utc if now_utc is not None else time.time())
        fetched_ts, fc = self.load_forecast_cache()
        conn = self._connect()
        try:
            probe = self._latest_probe_row(conn, now)
            last_probe_ts = self._last_probe_ts(conn)
            curve_24h = self._build_24h_curve(conn, now, fc)

            cur_api = (fc or {}).get("current", {})
            api_temp = cur_api.get("temperature_2m")
            api_rh = cur_api.get("relative_humidity_2m")
            api_pres = cur_api.get("pressure_msl")
            api_wind = cur_api.get("wind_speed_10m")
            api_gust = cur_api.get("wind_gusts_10m")
            api_deg = cur_api.get("wind_direction_10m")
            api_cloud = cur_api.get("cloud_cover", 0)
            wmo_code = cur_api.get("weather_code", 0)

            sources: dict[str, str] = {}

            def pick(field: str, probe_key: str, api_val: Any) -> Any:
                if probe and probe.get(probe_key) is not None:
                    sources[field] = "probe"
                    return probe[probe_key]
                sources[field] = "api"
                return api_val

            temp_c = pick("temp_c", "temp_c", api_temp)
            rh_pct = pick("rh_pct", "rh_pct", api_rh)
            pressure_hpa = pick("pressure_hpa", "pressure_hpa", api_pres)
            wind_kmh = pick("wind_kmh", "wind_kmh", api_wind)
            gust_kmh = pick("gust_kmh", "gust_kmh", api_gust)
            wind_deg = pick("wind_deg", "wind_deg", api_deg)

            # Same-source dew point and feels-like (clamped if fallback mixed).
            if probe and probe.get("temp_c") is not None and probe.get("rh_pct") is not None:
                dp_c = fusion.dew_point_c(probe["temp_c"], probe["rh_pct"])
            else:
                dp_c = fusion.dew_point_c(temp_c, rh_pct)

            if probe and probe.get("temp_c") is not None and probe.get("wind_kmh") is not None:
                fl_c = fusion.feels_like_c(probe["temp_c"], probe.get("rh_pct", rh_pct), probe["wind_kmh"])
            else:
                fl_c = fusion.feels_like_c(temp_c, rh_pct, wind_kmh)

            # Single-source 3h pressure tendency (no cross-sensor jumps).
            target_3h = now - 3 * 3600
            baro_delta, baro_arrow = None, "E"
            if probe and probe.get("pressure_hpa") is not None:
                old_p = conn.execute(
                    "SELECT pressure_hpa FROM raw_obs WHERE source = 'probe' "
                    "AND pressure_hpa IS NOT NULL AND ts_utc BETWEEN ? AND ? "
                    "ORDER BY ABS(ts_utc - ?) ASC LIMIT 1",
                    (target_3h - 1800, target_3h + 1800, target_3h),
                ).fetchone()
                if old_p is not None:
                    baro_delta, baro_arrow = fusion.pressure_tendency_3h(
                        float(probe["pressure_hpa"]), float(old_p["pressure_hpa"])
                    )
            if baro_delta is None and api_pres is not None:
                old_a = conn.execute(
                    "SELECT pressure_mean FROM hourly_rollup WHERE source = 'api' "
                    "AND pressure_mean IS NOT NULL AND hour_ts_utc BETWEEN ? AND ? "
                    "ORDER BY ABS(hour_ts_utc - ?) ASC LIMIT 1",
                    (target_3h - 3600, target_3h + 3600, target_3h),
                ).fetchone()
                if old_a is not None:
                    baro_delta, baro_arrow = fusion.pressure_tendency_3h(
                        float(api_pres), float(old_a["pressure_mean"])
                    )

            # Delta vs yesterday (same hour).
            yest_hr = _floor_hour(now) - 86400
            yest_row = conn.execute(
                "SELECT temp_mean FROM hourly_rollup WHERE source = 'api' AND hour_ts_utc = ?",
                (yest_hr,),
            ).fetchone()
            yest_delta = None
            if temp_c is not None and yest_row and yest_row["temp_mean"] is not None:
                yest_delta = round(float(temp_c) - float(yest_row["temp_mean"]), 1)

            # Daylight / astronomy from forecast daily block (matched by local day_key).
            daily = (fc or {}).get("daily", {})
            d_times = daily.get("time", [])
            sunrise_list = daily.get("sunrise", [])
            sunset_list = daily.get("sunset", [])
            now_local = datetime.fromtimestamp(now, tz=self.tz)
            today_key = now_local.strftime("%Y-%m-%d")
            today_label = now_local.strftime("%b %d").upper()
            yest_date = now_local.date() - timedelta(days=1)
            yest_key = yest_date.strftime("%Y-%m-%d")
            yest_label = yest_date.strftime("%b %d").upper()
            tom_date = now_local.date() + timedelta(days=1)
            tom_key = tom_date.strftime("%Y-%m-%d")
            tom_label = tom_date.strftime("%b %d").upper()
            tom_min_c: float | None = None
            tom_max_c: float | None = None
            d_mins = daily.get("temperature_2m_min", [])
            d_maxs = daily.get("temperature_2m_max", [])
            if d_times and len(d_times) == len(d_mins) == len(d_maxs):
                for dt_val, mn_val, mx_val in zip(d_times, d_mins, d_maxs):
                    if self._day_key_for_ts(int(dt_val)) == tom_key:
                        if mn_val is not None:
                            tom_min_c = round(float(mn_val), 1)
                        if mx_val is not None:
                            tom_max_c = round(float(mx_val), 1)
                        break

            # Yesterday daily min/max range (prefer probe, fallback api).
            yest_range_row = conn.execute(
                "SELECT temp_min, temp_max FROM daily_rollup "
                "WHERE day_key = ? AND source IN ('probe', 'api') "
                "ORDER BY CASE source WHEN 'probe' THEN 0 ELSE 1 END LIMIT 1",
                (yest_key,),
            ).fetchone()
            yest_min_c = (
                round(float(yest_range_row["temp_min"]), 1)
                if yest_range_row and yest_range_row["temp_min"] is not None
                else None
            )
            yest_max_c = (
                round(float(yest_range_row["temp_max"]), 1)
                if yest_range_row and yest_range_row["temp_max"] is not None
                else None
            )
            sunrise_ts = int(sunrise_list[0]) if sunrise_list else None
            sunset_ts = int(sunset_list[0]) if sunset_list else None
            daylight_delta_sec: int | None = None
            if d_times and len(d_times) == len(sunrise_list) == len(sunset_list):
                day_len_by_key: dict[str, int] = {}
                for dt_val, sr_val, ss_val in zip(d_times, sunrise_list, sunset_list):
                    if sr_val is None or ss_val is None:
                        continue
                    dk = self._day_key_for_ts(int(dt_val))
                    day_len_by_key[dk] = int(ss_val) - int(sr_val)
                    if dk == today_key:
                        sunrise_ts = int(sr_val)
                        sunset_ts = int(ss_val)
                if today_key in day_len_by_key and yest_key in day_len_by_key:
                    daylight_delta_sec = day_len_by_key[today_key] - day_len_by_key[yest_key]
            if sunrise_ts and sunset_ts and sunset_ts > sunrise_ts:
                sun_frac = (now - sunrise_ts) / float(sunset_ts - sunrise_ts)
                is_night = now < sunrise_ts or now > sunset_ts
                sun_frac = max(0.0, min(1.0, sun_frac))
                day_len_min = (sunset_ts - sunrise_ts) // 60
                day_left_min = max(0, (sunset_ts - now) // 60) if not is_night else 0
                sr_str = datetime.fromtimestamp(sunrise_ts, tz=self.tz).strftime("%H:%M")
                ss_str = datetime.fromtimestamp(sunset_ts, tz=self.tz).strftime("%H:%M")
            else:
                hr = now_local.hour + now_local.minute / 60.0
                is_night = hr < 6.5 or hr > 19.5
                sun_frac = max(0.0, min(1.0, (hr - 6.5) / 13.0))
                day_len_min, day_left_min = 780, 0
                sr_str, ss_str = "06:30", "19:30"

            # Next-6h 15-min precipitation radar bins (24 bins).
            radar_15m = self._extract_radar_15m(fc, now)
            rain_cue = fusion.rain_onset_cue(radar_15m, temp_c)
            radar_6h_total_mm, rain_window_text = fusion.rain_window_summary(radar_15m, temp_c)
            m_phase = fusion.moon_phase(now)
            probe_bias_c = None
            if probe and probe.get("temp_c") is not None and api_temp is not None:
                probe_bias_c = round(float(probe["temp_c"]) - float(api_temp), 1)
            baro_delta_24h = curve_24h["summary"].get("baro_delta_24h")
            baro_trend = fusion.baro_trend_label(
                baro_delta,
                float(pressure_hpa) if pressure_hpa is not None else None,
            )

            probe_age = int(now - probe["ts_utc"]) if probe else None
            api_age = int(now - fetched_ts) if fetched_ts is not None else None
            primary_source = "probe" if (probe and probe.get("temp_c") is not None) else "api"

            return {
                "schema_version": fusion.SCHEMA_VERSION,
                "generated_ts_utc": now,
                "local_time": now_local.strftime("%H:%M"),
                "today_label": today_label,
                "timezone": self.tz_name,
                "primary_source": primary_source,
                "sources": sources,
                "probe_age_sec": probe_age,
                "last_probe_ts_utc": last_probe_ts,
                "api_age_sec": api_age,
                "probe_bias_c": probe_bias_c,
                "temp_c": round(float(temp_c), 1) if temp_c is not None else None,
                "api_temp_c": round(float(api_temp), 1) if api_temp is not None else None,
                "feels_like_c": fl_c,
                "dew_point_c": dp_c,
                "yest_delta_c": yest_delta,
                "yest_min_c": yest_min_c,
                "yest_max_c": yest_max_c,
                "yest_label": yest_label,
                "tom_min_c": tom_min_c,
                "tom_max_c": tom_max_c,
                "tom_label": tom_label,
                "rh_pct": round(float(rh_pct), 0) if rh_pct is not None else None,
                "pressure_hpa": round(float(pressure_hpa), 1) if pressure_hpa is not None else None,
                "baro_delta_3h": baro_delta,
                "baro_delta_24h": baro_delta_24h,
                "baro_arrow": baro_arrow,
                "baro_trend_label": baro_trend,
                "wind_kmh": round(float(wind_kmh), 1) if wind_kmh is not None else None,
                "gust_kmh": round(float(gust_kmh), 1) if gust_kmh is not None else None,
                "wind_deg": int(wind_deg) if wind_deg is not None else 0,
                "wind_dir": fusion.wind_cardinal(int(wind_deg) if wind_deg is not None else None),
                "cloud_pct": int(api_cloud) if api_cloud is not None else 0,
                "weather_code": int(wmo_code) if wmo_code is not None else 0,
                "condition_label": fusion.wmo_label(int(wmo_code) if wmo_code is not None else 0),
                "sunrise": sr_str,
                "sunset": ss_str,
                "sun_frac": round(sun_frac, 3),
                "is_night": is_night,
                "day_length_min": day_len_min,
                "daylight_left_min": day_left_min,
                "daylight_delta_sec": daylight_delta_sec,
                "moon_phase": round(m_phase, 4),
                "moon_name": fusion.moon_phase_name(m_phase),
                "moon_illum_pct": fusion.moon_illumination_pct(m_phase),
                "rain_cue": rain_cue,
                "radar_6h_total_mm": radar_6h_total_mm,
                "rain_window_text": rain_window_text,
                "radar_15m": radar_15m,
                "curve_24h": curve_24h,
            }
        finally:
            conn.close()

    def _extract_radar_15m(self, fc: dict[str, Any] | None, now_utc: int) -> list[float]:
        if not fc:
            return [0.0] * 24
        m15 = fc.get("minutely_15")
        if m15 and m15.get("time") and m15.get("precipitation"):
            times = m15["time"]
            vals = m15["precipitation"]
            out: list[float] = []
            for t, v in zip(times, vals):
                if t >= now_utc - 900:
                    out.append(round(float(v or 0.0), 2))
                if len(out) == 24:
                    break
            while len(out) < 24:
                out.append(0.0)
            return out
        # Fallback: distribute hourly precipitation evenly into 15-min bins.
        hourly = fc.get("hourly", {})
        h_times = hourly.get("time", [])
        h_prcp = hourly.get("precipitation", [])
        out = []
        base = _floor_hour(now_utc)
        h_map = {int(t): float(v or 0.0) for t, v in zip(h_times, h_prcp)}
        for i in range(24):
            hr = _floor_hour(base + i * 900)
            out.append(round(h_map.get(hr, 0.0) / 4.0, 2))
        return out

    def _stitch_hourly_window(
        self,
        conn: sqlite3.Connection,
        fc: dict[str, Any] | None,
        start_hr: int,
        end_hr: int,
        now_hr: int,
    ) -> list[dict[str, Any]]:
        """Stitch fused hourly_rollup + forecast_cache hourly fallback across [start_hr, end_hr]."""
        db_rows = {r["ts_utc"]: r for r in self._fused_hourly_series(conn, start_hr, end_hr)}
        cloud_map = self._cloud_cover_by_hour(fc)
        fc_by_hr: dict[int, dict[str, Any]] = {}
        if fc:
            hourly = fc.get("hourly") or {}
            times = hourly.get("time") or []
            temps = hourly.get("temperature_2m") or []
            rhs = hourly.get("relative_humidity_2m") or []
            pres = hourly.get("pressure_msl") or []
            winds = hourly.get("wind_speed_10m") or []
            gusts = hourly.get("wind_gusts_10m") or []
            prcps = hourly.get("precipitation") or []
            for idx, t_raw in enumerate(times):
                ts = _floor_hour(int(t_raw))
                if start_hr <= ts <= end_hr:
                    fc_by_hr[ts] = {
                        "temp_c": float(temps[idx]) if idx < len(temps) and temps[idx] is not None else None,
                        "rh_pct": float(rhs[idx]) if idx < len(rhs) and rhs[idx] is not None else None,
                        "pressure_hpa": float(pres[idx]) if idx < len(pres) and pres[idx] is not None else None,
                        "wind_kmh": float(winds[idx]) if idx < len(winds) and winds[idx] is not None else None,
                        "gust_kmh": float(gusts[idx]) if idx < len(gusts) and gusts[idx] is not None else None,
                        "precip_mm": float(prcps[idx]) if idx < len(prcps) and prcps[idx] is not None else 0.0,
                    }

        out: list[dict[str, Any]] = []
        for ts in range(start_hr, end_hr + 1, 3600):
            r = db_rows.get(ts) or fc_by_hr.get(ts)
            if not r:
                continue
            t = r.get("temp_c")
            rh = r.get("rh_pct")
            p = r.get("pressure_hpa")
            w = r.get("wind_kmh")
            g = r.get("gust_kmh")
            pr = r.get("precip_mm") or 0.0
            dp = fusion.dew_point_c(t, rh)
            local_hr = datetime.fromtimestamp(ts, tz=self.tz).strftime("%H")
            out.append({
                "ts_utc": ts,
                "rel_h": int(round((ts - now_hr) / 3600.0)),
                "label": local_hr,
                "temp_c": round(float(t), 1) if t is not None else None,
                "rh_pct": round(float(rh), 0) if rh is not None else None,
                "dew_point_c": dp,
                "pressure_hpa": round(float(p), 1) if p is not None else None,
                "wind_kmh": round(float(w), 1) if w is not None else None,
                "gust_kmh": round(float(g), 1) if g is not None else None,
                "cloud_pct": cloud_map.get(ts),
                "precip_mm": round(float(pr), 2),
                "is_forecast": ts > now_hr,
            })
        return out

    def _trailing_30d_temp_quantiles(
        self,
        conn: sqlite3.Connection,
        now_hr: int,
    ) -> tuple[float | None, float | None, float | None]:
        rows = conn.execute(
            "SELECT temp_mean FROM hourly_rollup "
            "WHERE source = 'api' AND hour_ts_utc >= ? AND hour_ts_utc <= ? AND temp_mean IS NOT NULL "
            "ORDER BY temp_mean ASC",
            (now_hr - 30 * 86400, now_hr),
        ).fetchall()
        vals = [float(r["temp_mean"]) for r in rows]
        if not vals:
            return None, None, None
        n = len(vals)
        p10 = round(vals[min(n - 1, int(round(0.10 * (n - 1))))], 1)
        p50 = round(vals[min(n - 1, int(round(0.50 * (n - 1))))], 1)
        p90 = round(vals[min(n - 1, int(round(0.90 * (n - 1))))], 1)
        return p10, p50, p90

    def _build_front_extras(
        self,
        conn: sqlite3.Connection,
        now_utc: int,
        fc: dict[str, Any] | None,
    ) -> dict[str, Any]:
        now_hr = _floor_hour(now_utc)
        front_pts = self._stitch_hourly_window(conn, fc, now_hr - 12 * 3600, now_hr + 48 * 3600, now_hr)
        phase_src = self._stitch_hourly_window(conn, fc, now_hr - 48 * 3600, now_hr + 48 * 3600, now_hr)
        phase_pts = [
            {
                "rel_h": p["rel_h"],
                "temp_c": p["temp_c"],
                "pressure_hpa": p["pressure_hpa"],
                "is_forecast": p["is_forecast"],
            }
            for p in phase_src
            if p["rel_h"] % 3 == 0 and p["temp_c"] is not None and p["pressure_hpa"] is not None
        ]

        # Empirical 30d Baro x Temp density cloud (sampled every 8th hour, max ~90 dots).
        cloud_rows = conn.execute(
            "SELECT temp_mean, pressure_mean FROM hourly_rollup "
            "WHERE source = 'api' AND hour_ts_utc >= ? AND hour_ts_utc <= ? "
            "AND temp_mean IS NOT NULL AND pressure_mean IS NOT NULL "
            "ORDER BY hour_ts_utc ASC",
            (now_hr - 30 * 86400, now_hr),
        ).fetchall()
        step = max(1, len(cloud_rows) // 90)
        phase_cloud = [
            {"temp_c": round(float(r["temp_mean"]), 1), "pressure_hpa": round(float(r["pressure_mean"]), 1)}
            for r in cloud_rows[::step]
        ]

        # Compute 3h & 24h baro deltas directly from stitched series around now.
        now_p = next((p["pressure_hpa"] for p in phase_src if p["rel_h"] == 0), None)
        p_3h = next((p["pressure_hpa"] for p in phase_src if p["rel_h"] == -3), None)
        p_24h = next((p["pressure_hpa"] for p in phase_src if p["rel_h"] == -24), None)
        d3 = round(now_p - p_3h, 1) if (now_p is not None and p_3h is not None) else None
        d24 = round(now_p - p_24h, 1) if (now_p is not None and p_24h is not None) else None
        _, med_t, _ = self._trailing_30d_temp_quantiles(conn, now_hr)
        banner = fusion.synoptic_headline(front_pts, d3, d24, now_hr)
        return {
            "front_points": front_pts,
            "phase_points": phase_pts,
            "phase_cloud": phase_cloud,
            "phase_ref_temp_c": med_t,
            "phase_ref_pres_hpa": 1013.25,
            "synoptic_banner": banner,
        }

    def build_history(self, window: str, now_utc: int | None = None) -> dict[str, Any]:
        now = int(now_utc if now_utc is not None else time.time())
        _, fc = self.load_forecast_cache()
        conn = self._connect()
        try:
            if window == "24h":
                data = self._build_24h_curve(conn, now, fc)
                extras = self._build_front_extras(conn, now, fc)
                data["schema_version"] = fusion.SCHEMA_VERSION
                data["front_points"] = extras["front_points"]
                data["phase_points"] = extras["phase_points"]
                data["phase_cloud"] = extras["phase_cloud"]
                data["synoptic_banner"] = extras["synoptic_banner"]
                data["summary"]["phase_ref_temp_c"] = extras["phase_ref_temp_c"]
                data["summary"]["phase_ref_pres_hpa"] = extras["phase_ref_pres_hpa"]
                return data
            if window == "7d":
                return self._build_7d_outlook(conn, fc, now)
            days = {"30d": 30, "1y": 365}.get(window)
            if days is None:
                raise ValueError(f"Unsupported window: {window}")
            return self._build_daily_history(conn, window, days, now)
        finally:
            conn.close()

    def _build_7d_outlook(
        self,
        conn: sqlite3.Connection,
        fc: dict[str, Any] | None,
        now_utc: int,
    ) -> dict[str, Any]:
        today_local = datetime.fromtimestamp(now_utc, tz=self.tz).date()
        today_key = today_local.strftime("%Y-%m-%d")
        daily = (fc or {}).get("daily") or {}
        d_times = daily.get("time") or []
        d_codes = daily.get("weather_code") or []
        d_max = daily.get("temperature_2m_max") or []
        d_min = daily.get("temperature_2m_min") or []
        d_prcp = daily.get("precipitation_sum") or []
        d_prob = daily.get("precipitation_probability_max") or []
        d_gust = daily.get("wind_gusts_10m_max") or []

        forecast_days: list[dict[str, Any]] = []
        if d_times and d_max and d_min:
            for i, dt_val in enumerate(d_times):
                dk = self._day_key_for_ts(int(dt_val))
                if dk < today_key:
                    continue
                if len(forecast_days) >= 7:
                    break
                code = int(d_codes[i]) if i < len(d_codes) and d_codes[i] is not None else 0
                tmax = float(d_max[i]) if i < len(d_max) and d_max[i] is not None else None
                tmin = float(d_min[i]) if i < len(d_min) and d_min[i] is not None else None
                prcp = float(d_prcp[i]) if i < len(d_prcp) and d_prcp[i] is not None else 0.0
                prob = int(d_prob[i]) if i < len(d_prob) and d_prob[i] is not None else 0
                gust = float(d_gust[i]) if i < len(d_gust) and d_gust[i] is not None else None
                dt_obj = datetime.strptime(dk, "%Y-%m-%d").date()
                lbl = "TOD" if dt_obj == today_local else dt_obj.strftime("%a").upper()[:3]
                forecast_days.append({
                    "day_key": dk,
                    "label": lbl,
                    "weather_code": code,
                    "condition_label": fusion.wmo_label(code),
                    "temp_min": round(tmin, 1) if tmin is not None else None,
                    "temp_max": round(tmax, 1) if tmax is not None else None,
                    "precip_mm": round(prcp, 1),
                    "precip_prob_pct": prob,
                    "gust_max_kmh": round(gust, 1) if gust is not None else None,
                })

        if not forecast_days:
            return self._build_daily_history(conn, "7d", 7, now_utc)

        warmest = max((d for d in forecast_days if d["temp_max"] is not None), key=lambda d: d["temp_max"], default=None)
        coldest = min((d for d in forecast_days if d["temp_min"] is not None), key=lambda d: d["temp_min"], default=None)
        wettest = max(forecast_days, key=lambda d: d["precip_mm"], default=None)
        windiest = max((d for d in forecast_days if d["gust_max_kmh"] is not None), key=lambda d: d["gust_max_kmh"], default=None)
        total_p = sum(d["precip_mm"] for d in forecast_days)
        bars = [
            {
                "day_key": d["day_key"],
                "label": d["label"],
                "temp_min": d["temp_min"],
                "temp_mean": round((d["temp_min"] + d["temp_max"]) * 0.5, 1) if d["temp_min"] is not None and d["temp_max"] is not None else None,
                "temp_max": d["temp_max"],
                "precip_mm": d["precip_mm"],
                "source": "api",
            }
            for d in forecast_days
        ]
        now_hr = _floor_hour(now_utc)
        ribbon_src = self._stitch_hourly_window(conn, fc, now_hr - 48 * 3600, now_hr + 168 * 3600, now_hr)
        ribbon_3h = [
            {
                "rel_h": p["rel_h"],
                "temp_c": p["temp_c"],
                "dew_point_c": p["dew_point_c"],
                "pressure_hpa": p["pressure_hpa"],
                "precip_mm": p["precip_mm"],
                "gust_kmh": p["gust_kmh"],
                "is_forecast": p["is_forecast"],
            }
            for p in ribbon_src
            if p["rel_h"] % 3 == 0
        ]
        ref_p10, _, ref_p90 = self._trailing_30d_temp_quantiles(conn, now_hr)

        return {
            "schema_version": fusion.SCHEMA_VERSION,
            "window": "7d",
            "bars": bars,
            "forecast_days": forecast_days,
            "ribbon_3h": ribbon_3h,
            "summary": {
                "hi_c": warmest["temp_max"] if warmest else None,
                "hi_label": warmest["label"] if warmest else None,
                "lo_c": coldest["temp_min"] if coldest else None,
                "lo_label": coldest["label"] if coldest else None,
                "mean_c": round(sum(b["temp_mean"] for b in bars if b["temp_mean"] is not None) / max(1, sum(1 for b in bars if b["temp_mean"] is not None)), 1),
                "precip_sum_mm": round(total_p, 1),
                "wettest_label": wettest["label"] if wettest and wettest["precip_mm"] > 0 else None,
                "wettest_mm": wettest["precip_mm"] if wettest else 0.0,
                "gust_max_kmh": windiest["gust_max_kmh"] if windiest else None,
                "windiest_label": windiest["label"] if windiest else None,
                "hdd_18": 0,
                "cdd_24": 0,
                "frost_days": sum(1 for d in forecast_days if d["temp_min"] is not None and d["temp_min"] <= 0.0),
                "ref_30d_p10_c": ref_p10,
                "ref_30d_p90_c": ref_p90,
            },
        }

    def _compute_diurnal_30d(self, conn: sqlite3.Connection, now_utc: int) -> list[dict[str, Any]]:
        now_hr = _floor_hour(now_utc)
        start_ts = now_hr - 30 * 86400
        rows = conn.execute(
            """
            SELECT hour_ts_utc, temp_mean
            FROM hourly_rollup
            WHERE source = 'api' AND hour_ts_utc >= ? AND hour_ts_utc <= ? AND temp_mean IS NOT NULL
            ORDER BY hour_ts_utc ASC
            """,
            (start_ts, now_hr),
        ).fetchall()
        by_local_hr: dict[int, list[float]] = {h: [] for h in range(24)}
        today_key = self._day_key_for_ts(now_utc)
        today_by_hr: dict[int, float] = {}
        for r in rows:
            dt = datetime.fromtimestamp(int(r["hour_ts_utc"]), tz=self.tz)
            hr = dt.hour
            val = float(r["temp_mean"])
            by_local_hr[hr].append(val)
            if dt.strftime("%Y-%m-%d") == today_key:
                today_by_hr[hr] = val

        out: list[dict[str, Any]] = []
        for hr in range(24):
            vals = sorted(by_local_hr[hr])
            if not vals:
                continue
            n = len(vals)
            p10 = vals[min(n - 1, int(round(0.10 * (n - 1))))]
            p90 = vals[min(n - 1, int(round(0.90 * (n - 1))))]
            mean = sum(vals) / n
            out.append({
                "hour": hr,
                "p10_c": round(p10, 1),
                "mean_c": round(mean, 1),
                "p90_c": round(p90, 1),
                "today_c": round(today_by_hr[hr], 1) if hr in today_by_hr else None,
            })
        return out

    def _compute_regime_extras(
        self,
        conn: sqlite3.Connection,
        now_utc: int,
        daily_bars: list[dict[str, Any]],
    ) -> dict[str, Any]:
        today_local = datetime.fromtimestamp(now_utc, tz=self.tz).date()
        start_local = today_local - timedelta(days=29)
        start_utc = int(datetime(start_local.year, start_local.month, start_local.day, tzinfo=self.tz).astimezone(timezone.utc).timestamp())
        end_utc = _floor_hour(now_utc) + 3600

        rows = conn.execute(
            "SELECT hour_ts_utc, source, temp_mean, rh_mean FROM hourly_rollup "
            "WHERE hour_ts_utc >= ? AND hour_ts_utc < ? ORDER BY hour_ts_utc ASC",
            (start_utc, end_utc),
        ).fetchall()
        by_hr: dict[int, dict[str, dict[str, Any]]] = {}
        for r in rows:
            by_hr.setdefault(int(r["hour_ts_utc"]), {})[r["source"]] = dict(r)

        matrix: list[list[float | None]] = [[None] * 24 for _ in range(30)]
        bias_buckets: list[list[float]] = [[] for _ in range(24)]
        dp_dry = dp_comf = dp_mug = 0
        probe_hrs = 0

        for ts, srcs in by_hr.items():
            dt = datetime.fromtimestamp(ts, tz=self.tz)
            d_idx = (dt.date() - start_local).days
            hr = dt.hour
            p = srcs.get("probe")
            a = srcs.get("api")
            prim = p or a
            if prim and prim.get("temp_mean") is not None and 0 <= d_idx < 30:
                matrix[d_idx][hr] = round(float(prim["temp_mean"]), 1)
                dp = fusion.dew_point_c(prim["temp_mean"], prim.get("rh_mean"))
                if dp is not None:
                    if dp < 8.0:
                        dp_dry += 1
                    elif dp <= 16.0:
                        dp_comf += 1
                    else:
                        dp_mug += 1
            if p and p.get("temp_mean") is not None:
                probe_hrs += 1
                if a and a.get("temp_mean") is not None:
                    bias_buckets[hr].append(float(p["temp_mean"]) - float(a["temp_mean"]))

        dp_total = max(1, dp_dry + dp_comf + dp_mug)
        dtrs = sorted(
            b["temp_max"] - b["temp_min"]
            for b in daily_bars
            if b.get("temp_max") is not None and b.get("temp_min") is not None
        )
        med_dtr = round(dtrs[len(dtrs) // 2], 1) if dtrs else None

        # Current dry/wet streaks walking backward from latest bar.
        dry_streak = 0
        wet_streak = 0
        for b in reversed(daily_bars):
            if (b.get("precip_mm") or 0.0) >= 0.5:
                if dry_streak > 0:
                    break
                wet_streak += 1
            else:
                if wet_streak > 0:
                    break
                dry_streak += 1

        probe_bias_24h: list[float | None] = []
        if any(bias_buckets):
            probe_bias_24h = [
                round(sum(bk) / len(bk), 2) if bk else None for bk in bias_buckets
            ]

        probe_health: dict[str, Any] | None = None
        if probe_hrs > 0:
            last_p = conn.execute(
                "SELECT battery_v, rssi_dbm FROM raw_obs WHERE source = 'probe' "
                "ORDER BY ts_utc DESC LIMIT 1"
            ).fetchone()
            cov = round(min(100.0, (probe_hrs / (30.0 * 24.0)) * 100.0), 1)
            probe_health = {
                "battery_v": round(float(last_p["battery_v"]), 2) if last_p and last_p["battery_v"] is not None else None,
                "rssi_dbm": int(round(float(last_p["rssi_dbm"]))) if last_p and last_p["rssi_dbm"] is not None else None,
                "coverage_pct": cov,
            }

        return {
            "matrix_30x24": matrix,
            "regime_stats": {
                "dry_streak_days": dry_streak,
                "wet_streak_days": wet_streak,
                "dp_dry_pct": int(round(100.0 * dp_dry / dp_total)),
                "dp_comf_pct": int(round(100.0 * dp_comf / dp_total)),
                "dp_muggy_pct": int(round(100.0 * dp_mug / dp_total)),
                "median_dtr_c": med_dtr,
            },
            "probe_bias_24h": probe_bias_24h,
            "probe_health": probe_health,
        }

    def _fit_archive_harmonic(
        self,
        conn: sqlite3.Connection,
        end_key: str,
    ) -> tuple[float, float, float, float] | None:
        start_key = (datetime.strptime(end_key, "%Y-%m-%d").date() - timedelta(days=365)).strftime("%Y-%m-%d")
        rows = conn.execute(
            "SELECT day_key, temp_mean FROM daily_rollup "
            "WHERE source = 'api' AND day_key >= ? AND day_key <= ? AND temp_mean IS NOT NULL",
            (start_key, end_key),
        ).fetchall()
        doy_means = [
            (datetime.strptime(r["day_key"], "%Y-%m-%d").timetuple().tm_yday, float(r["temp_mean"]))
            for r in rows
        ]
        return fusion.fit_seasonal_harmonic(doy_means)

    def _build_daily_history(
        self,
        conn: sqlite3.Connection,
        window: str,
        days: int,
        now_utc: int,
    ) -> dict[str, Any]:
        today_local = datetime.fromtimestamp(now_utc, tz=self.tz).date()
        start_key = (today_local - timedelta(days=days - 1)).strftime("%Y-%m-%d")
        end_key = today_local.strftime("%Y-%m-%d")
        harmonic = self._fit_archive_harmonic(conn, end_key)
        rows = conn.execute(
            """
            SELECT day_key, source, temp_min, temp_mean, temp_max,
                   precip_sum, pressure_min, pressure_max, gust_max
            FROM daily_rollup
            WHERE day_key >= ? AND day_key <= ?
            ORDER BY day_key ASC
            """,
            (start_key, end_key),
        ).fetchall()
        by_day: dict[str, dict[str, dict[str, Any]]] = {}
        for r in rows:
            by_day.setdefault(r["day_key"], {})[r["source"]] = dict(r)

        daily_bars: list[dict[str, Any]] = []
        means: list[float] = []
        gusts: list[float] = []
        p_mins: list[float] = []
        p_maxs: list[float] = []
        hi_val: float | None = None
        hi_date: str | None = None
        lo_val: float | None = None
        lo_date: str | None = None
        precip_total = 0.0
        wet_days = 0
        hdd_18 = 0.0
        cdd_24 = 0.0
        frost_days = 0
        monthly_acc: dict[str, dict[str, Any]] = {}

        for dk in sorted(by_day.keys()):
            p = by_day[dk].get("probe")
            a = by_day[dk].get("api")
            primary = p or a
            assert primary is not None
            tmin = primary["temp_min"] if primary["temp_min"] is not None else (a["temp_min"] if a else None)
            tmean = primary["temp_mean"] if primary["temp_mean"] is not None else (a["temp_mean"] if a else None)
            tmax = primary["temp_max"] if primary["temp_max"] is not None else (a["temp_max"] if a else None)
            prcp = primary["precip_sum"] if primary["precip_sum"] is not None else (a["precip_sum"] if a else 0.0)
            gust = primary["gust_max"] if primary["gust_max"] is not None else (a["gust_max"] if a else None)
            pmin = primary["pressure_min"] if primary["pressure_min"] is not None else (a["pressure_min"] if a else None)
            pmax = primary["pressure_max"] if primary["pressure_max"] is not None else (a["pressure_max"] if a else None)
            prcp = float(prcp or 0.0)
            precip_total += prcp
            if prcp >= 0.5:
                wet_days += 1
            if tmean is not None:
                means.append(float(tmean))
                hdd_18 += max(0.0, 18.0 - float(tmean))
                cdd_24 += max(0.0, float(tmean) - 24.0)
            if tmin is not None:
                fmin = float(tmin)
                if lo_val is None or fmin < lo_val:
                    lo_val = fmin
                    lo_date = dk[5:]
                if fmin <= 0.0:
                    frost_days += 1
            if tmax is not None:
                fmax = float(tmax)
                if hi_val is None or fmax > hi_val:
                    hi_val = fmax
                    hi_date = dk[5:]
            if gust is not None:
                gusts.append(float(gust))
            if pmin is not None:
                p_mins.append(float(pmin))
            if pmax is not None:
                p_maxs.append(float(pmax))
            if window == "1y":
                mk = dk[:7]
                m_entry = monthly_acc.setdefault(mk, {"precip": 0.0, "means": []})
                m_entry["precip"] += prcp
                if tmean is not None:
                    m_entry["means"].append(float(tmean))
            dt_obj = datetime.strptime(dk, "%Y-%m-%d")
            norm_c = round(fusion.eval_seasonal_harmonic(dt_obj.timetuple().tm_yday, harmonic), 1) if harmonic else None
            anom_c = round(float(tmean) - norm_c, 1) if (tmean is not None and norm_c is not None) else None
            daily_bars.append({
                "day_key": dk,
                "label": dt_obj.strftime("%a" if days <= 7 else "%m-%d").upper()[:5],
                "temp_min": round(float(tmin), 1) if tmin is not None else None,
                "temp_mean": round(float(tmean), 1) if tmean is not None else None,
                "temp_max": round(float(tmax), 1) if tmax is not None else None,
                "precip_mm": round(prcp, 1),
                "norm_c": norm_c,
                "anom_c": anom_c,
                "cum_precip_mm": round(precip_total, 1),
                "source": "probe" if p else "api",
            })

        monthly_precip: list[dict[str, Any]] = []
        wettest_label: str | None = None
        wettest_mm = 0.0
        if window == "1y":
            for mk in sorted(monthly_acc.keys())[-12:]:
                dt_m = datetime.strptime(mk + "-01", "%Y-%m-%d")
                lbl = dt_m.strftime("%b").upper()
                pm = round(monthly_acc[mk]["precip"], 1)
                ms = monthly_acc[mk]["means"]
                if pm > wettest_mm:
                    wettest_mm = pm
                    wettest_label = lbl
                monthly_precip.append({
                    "month_key": mk,
                    "label": lbl,
                    "precip_mm": pm,
                    "mean_c": round(sum(ms) / len(ms), 1) if ms else None,
                })

        # Keep full daily resolution for 1Y Tufte thermal envelope & anomaly stripe.
        resp: dict[str, Any] = {
            "schema_version": fusion.SCHEMA_VERSION,
            "window": window,
            "bars": daily_bars,
            "summary": {
                "hi_c": round(hi_val, 1) if hi_val is not None else None,
                "hi_date": hi_date,
                "lo_c": round(lo_val, 1) if lo_val is not None else None,
                "lo_date": lo_date,
                "mean_c": round(sum(means) / len(means), 1) if means else None,
                "norm_sigma_c": round(harmonic[3], 1) if harmonic else None,
                "precip_sum_mm": round(precip_total, 1),
                "wet_days": wet_days,
                "wettest_label": wettest_label,
                "wettest_mm": wettest_mm,
                "pressure_min": round(min(p_mins), 1) if p_mins else None,
                "pressure_max": round(max(p_maxs), 1) if p_maxs else None,
                "gust_max_kmh": round(max(gusts), 1) if gusts else None,
                "hdd_18": round(hdd_18, 0),
                "cdd_24": round(cdd_24, 0),
                "frost_days": frost_days,
            },
        }
        if window == "30d":
            resp["diurnal_30d"] = self._compute_diurnal_30d(conn, now_utc)
            regime = self._compute_regime_extras(conn, now_utc, daily_bars)
            resp["matrix_30x24"] = regime["matrix_30x24"]
            resp["regime_stats"] = regime["regime_stats"]
            resp["probe_bias_24h"] = regime["probe_bias_24h"]
            resp["probe_health"] = regime["probe_health"]
        elif window == "1y":
            resp["monthly_precip"] = monthly_precip
        return resp

    def health(self, start_ts_utc: int, now_utc: int | None = None) -> dict[str, Any]:
        now = int(now_utc if now_utc is not None else time.time())
        fetched_ts, _ = self.load_forecast_cache()
        conn = self._connect()
        try:
            last_probe = self._last_probe_ts(conn)
        finally:
            conn.close()
        return {
            "status": "ok",
            "schema_version": fusion.SCHEMA_VERSION,
            "uptime_sec": max(0, now - start_ts_utc),
            "db_size_bytes": self.db_size_bytes(),
            "last_api_age_sec": (now - fetched_ts) if fetched_ts is not None else None,
            "last_probe_age_sec": (now - last_probe) if last_probe is not None else None,
            "backfill_done": self.get_meta("backfill_v1") == "done",
            "last_error": self.get_meta("last_poller_error"),
        }
