"""Open-Meteo HTTP poller and stitched 365-day hourly backfill (stdlib only)."""

from __future__ import annotations

import json
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone
from typing import Any

from .store import WeatherStore

FORECAST_URL = "https://api.open-meteo.com/v1/forecast"
ARCHIVE_URL = "https://archive-api.open-meteo.com/v1/archive"
ARCHIVE_HOURLY_VARS = (
    "temperature_2m,relative_humidity_2m,pressure_msl,"
    "wind_speed_10m,wind_gusts_10m,precipitation"
)
FORECAST_HOURLY_VARS = f"{ARCHIVE_HOURLY_VARS},cloud_cover"
DAILY_VARS = (
    "sunrise,sunset,weather_code,temperature_2m_max,temperature_2m_min,"
    "precipitation_sum,precipitation_probability_max,wind_gusts_10m_max"
)
CURRENT_VARS = (
    "temperature_2m,relative_humidity_2m,pressure_msl,"
    "wind_speed_10m,wind_gusts_10m,wind_direction_10m,"
    "cloud_cover,weather_code"
)


def _fetch_json(base_url: str, params: dict[str, Any], timeout: float = 20.0) -> dict[str, Any]:
    url = f"{base_url}?{urllib.parse.urlencode(params)}"
    req = urllib.request.Request(url, headers={"User-Agent": "weather-station/1.1"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def parse_hourly_rows(payload: dict[str, Any]) -> list[dict[str, Any]]:
    hourly = payload.get("hourly") or {}
    times = hourly.get("time") or []
    temps = hourly.get("temperature_2m") or []
    rhs = hourly.get("relative_humidity_2m") or []
    pres = hourly.get("pressure_msl") or []
    winds = hourly.get("wind_speed_10m") or []
    gusts = hourly.get("wind_gusts_10m") or []
    prcps = hourly.get("precipitation") or []

    rows: list[dict[str, Any]] = []
    for i, ts in enumerate(times):
        t = temps[i] if i < len(temps) else None
        rows.append({
            "hour_ts_utc": int(ts),
            "temp_mean": float(t) if t is not None else None,
            "rh_mean": float(rhs[i]) if i < len(rhs) and rhs[i] is not None else None,
            "pressure_mean": float(pres[i]) if i < len(pres) and pres[i] is not None else None,
            "wind_mean": float(winds[i]) if i < len(winds) and winds[i] is not None else None,
            "gust_max": float(gusts[i]) if i < len(gusts) and gusts[i] is not None else None,
            "precip_sum": float(prcps[i]) if i < len(prcps) and prcps[i] is not None else None,
        })
    return rows


def poll_forecast(store: WeatherStore, lat: float, lon: float, now_utc: int) -> dict[str, Any]:
    base_params: dict[str, Any] = {
        "latitude": lat,
        "longitude": lon,
        "current": CURRENT_VARS,
        "hourly": FORECAST_HOURLY_VARS,
        "daily": DAILY_VARS,
        "past_days": 6,
        "forecast_days": 7,
        "temperature_unit": "celsius",
        "wind_speed_unit": "kmh",
        "precipitation_unit": "mm",
        "timeformat": "unixtime",
        "timezone": "UTC",
    }
    try:
        params_15 = dict(base_params, minutely_15="precipitation", forecast_minutely_15=24)
        payload = _fetch_json(FORECAST_URL, params_15)
    except urllib.error.HTTPError:
        # Fallback gracefully if regional model lacks minutely_15.
        payload = _fetch_json(FORECAST_URL, base_params)

    rows = parse_hourly_rows(payload)
    # Upsert only past + current + next 24h to keep forecast rows aligned with reality.
    cutoff = now_utc + 24 * 3600
    rows = [r for r in rows if r["hour_ts_utc"] <= cutoff]
    store.upsert_api_hourly(rows, recompute_days=True)
    store.save_forecast_cache(payload, now_utc)
    return payload


def run_initial_backfill(
    store: WeatherStore,
    lat: float,
    lon: float,
    now_utc: int,
) -> bool:
    """Stitch ERA5 Archive hourly [today-365, today-6] with Forecast past_days=6."""
    if store.get_meta("backfill_v1") == "done":
        return False
    today = datetime.fromtimestamp(now_utc, tz=timezone.utc).date()
    start_date = (today - timedelta(days=365)).strftime("%Y-%m-%d")
    end_date = (today - timedelta(days=6)).strftime("%Y-%m-%d")
    archive_params = {
        "latitude": lat,
        "longitude": lon,
        "start_date": start_date,
        "end_date": end_date,
        "hourly": ARCHIVE_HOURLY_VARS,
        "temperature_unit": "celsius",
        "wind_speed_unit": "kmh",
        "precipitation_unit": "mm",
        "timeformat": "unixtime",
        "timezone": "UTC",
    }
    archive_payload = _fetch_json(ARCHIVE_URL, archive_params, timeout=45.0)
    archive_rows = parse_hourly_rows(archive_payload)
    store.upsert_api_hourly(archive_rows, recompute_days=True)
    store.set_meta("backfill_v1", "done")
    return True
