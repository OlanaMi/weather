"""Physics helpers, probe payload validation, and fusion calculations.

Pure stdlib module with zero I/O so all calculations are directly unit-testable.
Units are strictly metric: deg C, % RH, hPa (MSL), km/h, mm.
"""

from __future__ import annotations

import math
from typing import Any, Mapping

SCHEMA_VERSION = 1
PROBE_STALE_SEC = 900
MAX_FUTURE_SKEW_SEC = 60
MAX_BACKFILL_AGE_SEC = 30 * 86400

# Physical sanity bounds (inclusive).
FIELD_BOUNDS: dict[str, tuple[float, float]] = {
    "temp_c": (-50.0, 60.0),
    "rh_pct": (0.0, 100.0),
    "pressure_hpa": (870.0, 1085.0),
    "wind_kmh": (0.0, 250.0),
    "gust_kmh": (0.0, 320.0),
    "wind_deg": (0.0, 360.0),
    "precip_delta_mm": (0.0, 300.0),
    "precip_counter_mm": (0.0, 100_000.0),
    "battery_v": (0.0, 15.0),
    "rssi_dbm": (-140.0, 10.0),
}

# Known New Moon epoch (2000-01-06 18:14:00 UTC) and mean synodic month length.
_NEW_MOON_EPOCH_UTC = 947182440.0
_SYNODIC_MONTH_SEC = 29.530588853 * 86400.0


def is_finite_number(value: Any) -> bool:
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return False
    return math.isfinite(float(value))


def station_to_msl(
    pressure_hpa: float,
    elevation_m: float,
    temp_c: float | None = None,
) -> float:
    """Reduce station pressure (hPa) to mean sea-level pressure (hPa).

    Uses the standard hypsometric barometric formula. When outdoor temperature is
    available it is converted to Kelvin; otherwise 15 C ISA standard is assumed.
    """
    if elevation_m == 0.0:
        return round(pressure_hpa, 2)
    t_c = temp_c if temp_c is not None and math.isfinite(temp_c) else 15.0
    t_k = max(t_c + 273.15, 200.0)
    factor = 1.0 - (0.0065 * elevation_m) / (t_k + 0.0065 * elevation_m)
    if factor <= 0.0:
        return round(pressure_hpa, 2)
    return round(pressure_hpa * (factor ** -5.257), 2)


def validate_probe_payload(
    raw: Mapping[str, Any],
    now_utc: int,
    elevation_m: float = 0.0,
) -> tuple[dict[str, Any], list[str], list[str]]:
    """Validate and normalize a sensor-agnostic probe JSON payload.

    Returns (normalized_row, accepted_fields, rejected_fields).
    """
    if not isinstance(raw, Mapping):
        raise ValueError("Payload must be a JSON object")

    raw_ts = raw.get("ts_utc")
    if raw_ts is None:
        ts_utc = int(now_utc)
    else:
        if not is_finite_number(raw_ts):
            raise ValueError("ts_utc must be a finite number")
        ts_utc = int(raw_ts)
        if ts_utc > now_utc + MAX_FUTURE_SKEW_SEC:
            raise ValueError("ts_utc is too far in the future")
        if ts_utc < now_utc - MAX_BACKFILL_AGE_SEC:
            raise ValueError("ts_utc is older than 30-day raw retention")

    accepted: list[str] = []
    rejected: list[str] = []
    row: dict[str, Any] = {"ts_utc": ts_utc}

    for field, (lo, hi) in FIELD_BOUNDS.items():
        if field not in raw or raw[field] is None:
            continue
        val = raw[field]
        if not is_finite_number(val):
            rejected.append(field)
            continue
        fval = float(val)
        if fval < lo or fval > hi:
            rejected.append(field)
            continue
        if field in ("wind_deg", "rssi_dbm"):
            row[field] = int(round(fval)) % 360 if field == "wind_deg" else int(round(fval))
        else:
            row[field] = fval
        accepted.append(field)

    # Normalize station pressure to MSL if flagged (default True for local probes).
    if "pressure_hpa" in row:
        is_station = raw.get("pressure_is_station", True)
        if isinstance(is_station, bool) and is_station:
            # Verify raw station pressure yields sane MSL pressure.
            msl = station_to_msl(row["pressure_hpa"], elevation_m, row.get("temp_c"))
            if 870.0 <= msl <= 1085.0:
                row["pressure_hpa"] = msl
            else:
                del row["pressure_hpa"]
                accepted.remove("pressure_hpa")
                rejected.append("pressure_hpa")

    return row, accepted, rejected


def dew_point_c(temp_c: float | None, rh_pct: float | None) -> float | None:
    """Magnus-Tetens dew point (C), clamped so DP <= temp_c."""
    if temp_c is None or rh_pct is None:
        return None
    rh = max(1.0, min(100.0, rh_pct))
    a, b = 17.625, 243.04
    gamma = math.log(rh / 100.0) + (a * temp_c) / (b + temp_c)
    dp = (b * gamma) / (a - gamma)
    return round(min(dp, temp_c), 1)


def feels_like_c(
    temp_c: float | None,
    rh_pct: float | None,
    wind_kmh: float | None,
) -> float | None:
    """Apparent temperature (C): Environment Canada wind chill or NOAA heat index."""
    if temp_c is None:
        return None
    wind = max(0.0, wind_kmh) if wind_kmh is not None else 0.0
    if temp_c <= 10.0 and wind > 4.8:
        v16 = wind ** 0.16
        wc = 13.12 + 0.6215 * temp_c - 11.37 * v16 + 0.3965 * temp_c * v16
        return round(wc, 1)
    if temp_c >= 27.0 and rh_pct is not None and rh_pct >= 40.0:
        t_f = temp_c * 9.0 / 5.0 + 32.0
        r = rh_pct
        hi_f = (
            -42.379
            + 2.04901523 * t_f
            + 10.14333127 * r
            - 0.22475541 * t_f * r
            - 0.00683783 * t_f * t_f
            - 0.05481717 * r * r
            + 0.00122874 * t_f * t_f * r
            + 0.00085282 * t_f * r * r
            - 0.00000199 * t_f * t_f * r * r
        )
        return round((hi_f - 32.0) * 5.0 / 9.0, 1)
    return round(temp_c, 1)


def pressure_tendency_3h(
    current_hpa: float | None,
    hpa_3h_ago: float | None,
) -> tuple[float | None, str]:
    """Compute 3-hour MSL pressure change and compact arrow."""
    if current_hpa is None or hpa_3h_ago is None:
        return None, "->"
    delta = round(current_hpa - hpa_3h_ago, 1)
    if delta <= -3.0:
        arrow = "D"   # rapid fall (client maps to down arrow glyph)
    elif delta < -1.0:
        arrow = "SE"  # falling
    elif delta >= 3.0:
        arrow = "U"   # rapid rise
    elif delta > 1.0:
        arrow = "NE"  # rising
    else:
        arrow = "E"   # steady
    return delta, arrow


def moon_phase(ts_utc: float) -> float:
    """Return moon phase fraction in [0.0, 1.0): 0=new, 0.25=first qtr, 0.5=full."""
    return ((ts_utc - _NEW_MOON_EPOCH_UTC) % _SYNODIC_MONTH_SEC) / _SYNODIC_MONTH_SEC


def moon_illumination_pct(phase: float) -> int:
    """Approximate illuminated disk percentage from moon phase in [0, 1)."""
    return int(round(50.0 * (1.0 - math.cos(2.0 * math.pi * phase))))


def moon_phase_name(phase: float) -> str:
    """Short uppercase moon phase label suitable for pixel UI cards."""
    p = phase % 1.0
    if p < 0.0625 or p >= 0.9375:
        return "NEW MOON"
    if p < 0.1875:
        return "WAX CRES"
    if p < 0.3125:
        return "FIRST QTR"
    if p < 0.4375:
        return "WAX GIBB"
    if p < 0.5625:
        return "FULL MOON"
    if p < 0.6875:
        return "WAN GIBB"
    if p < 0.8125:
        return "LAST QTR"
    return "WAN CRES"


def baro_trend_label(delta_3h: float | None, pressure_hpa: float | None) -> str:
    """Concise barometric trend descriptor for the 24H barometer diagnostic card."""
    if delta_3h is not None:
        if delta_3h <= -3.0:
            return "FALLING FAST"
        if delta_3h < -1.0:
            return "FALLING"
        if delta_3h >= 3.0:
            return "RISING FAST"
        if delta_3h > 1.0:
            return "RISING"
    if pressure_hpa is not None:
        if pressure_hpa >= 1020.0:
            return "STEADY HIGH"
        if pressure_hpa <= 1005.0:
            return "STEADY LOW"
    return "STEADY"


def rain_window_summary(
    radar_mm_15m: list[float],
    temp_c: float | None,
) -> tuple[float, str]:
    """Return (total_6h_mm, compact_window_text) from 15-min precipitation bins."""
    if not radar_mm_15m:
        return 0.0, "DRY NEXT 6H"
    total = round(sum(max(0.0, float(v)) for v in radar_mm_15m[:24]), 1)
    first_wet = next((i for i, v in enumerate(radar_mm_15m[:24]) if v >= 0.1), None)
    if first_wet is None:
        return total, "DRY NEXT 6H"
    if first_wet == 0:
        first_dry = next((i for i in range(1, min(24, len(radar_mm_15m))) if radar_mm_15m[i] < 0.1), None)
        if first_dry is None:
            return total, "WET NEXT 6H+"
        mins = first_dry * 15
        hrs, rem = divmod(mins, 60)
        return total, f"CLEARS +{hrs}H{rem:02d}M"
    mins = first_wet * 15
    hrs, rem = divmod(mins, 60)
    prefix = "SNOW" if (temp_c is not None and temp_c <= 0.5) else "STARTS"
    if hrs > 0:
        return total, f"{prefix} +{hrs}H{rem:02d}M"
    return total, f"{prefix} +{rem}M"


def wind_cardinal(deg: int | None) -> str:
    if deg is None:
        return "--"
    dirs = ("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
    idx = int(((deg % 360) + 11.25) / 22.5) % 16
    return dirs[idx]


def rain_onset_cue(
    radar_mm_15m: list[float],
    temp_c: float | None,
) -> str:
    """Compact uppercase cue for the next 6h precipitation strip."""
    precip_word = "SNOW" if (temp_c is not None and temp_c <= 0.5) else "RAIN"
    if not radar_mm_15m:
        return "DRY 6H+"
    for idx, mm in enumerate(radar_mm_15m):
        if mm >= 0.1:
            if idx == 0:
                return f"{precip_word} NOW"
            mins = idx * 15
            if mins < 60:
                return f"{precip_word} {mins}M"
            hrs = round(mins / 60.0)
            return f"{precip_word} {hrs}H"
    return "DRY 6H+"


def wmo_label(code: int | None) -> str:
    if code is None:
        return "UNKNOWN"
    if code == 0:
        return "CLEAR"
    if code in (1, 2):
        return "PARTLY CLOUDY"
    if code == 3:
        return "OVERCAST"
    if code in (45, 48):
        return "FOG"
    if code in (51, 53, 55, 56, 57):
        return "DRIZZLE"
    if code in (61, 63, 66):
        return "RAIN"
    if code in (65, 67, 82):
        return "HEAVY RAIN"
    if code in (71, 73, 75, 77, 85, 86):
        return "SNOW"
    if code in (80, 81):
        return "SHOWERS"
    if code in (95, 96, 99):
        return "STORM"
    return "CLOUDY"


def fit_seasonal_harmonic(
    doy_means: list[tuple[int, float]],
) -> tuple[float, float, float, float] | None:
    """Fit 1st-harmonic seasonal normal: a0 + a1*cos(w*d) + b1*sin(w*d).

    Returns (a0, a1, b1, residual_sigma). Falls back to flat mean when fewer
    than 45 daily samples exist so early stations stay numerically stable.
    """
    if not doy_means:
        return None
    n = len(doy_means)
    mean_y = sum(v for _, v in doy_means) / n
    if n < 45:
        var = sum((v - mean_y) ** 2 for _, v in doy_means) / max(1, n)
        return (mean_y, 0.0, 0.0, max(1.0, math.sqrt(var)))

    w = 2.0 * math.pi / 365.25
    # Normal equations (X^T X) * beta = X^T y for 3x3 matrix.
    a = [[0.0, 0.0, 0.0], [0.0, 0.0, 0.0], [0.0, 0.0, 0.0]]
    b = [0.0, 0.0, 0.0]
    for doy, y in doy_means:
        ang = w * doy
        x = (1.0, math.cos(ang), math.sin(ang))
        for i in range(3):
            b[i] += x[i] * y
            for j in range(3):
                a[i][j] += x[i] * x[j]

    # Gaussian elimination with partial pivoting.
    m = [a[i] + [b[i]] for i in range(3)]
    for col in range(3):
        piv = max(range(col, 3), key=lambda r: abs(m[r][col]))
        if abs(m[piv][col]) < 1e-9:
            var = sum((v - mean_y) ** 2 for _, v in doy_means) / max(1, n)
            return (mean_y, 0.0, 0.0, max(1.0, math.sqrt(var)))
        m[col], m[piv] = m[piv], m[col]
        div = m[col][col]
        for j in range(col, 4):
            m[col][j] /= div
        for r in range(3):
            if r == col:
                continue
            factor = m[r][col]
            for j in range(col, 4):
                m[r][j] -= factor * m[col][j]

    a0, a1, b1 = m[0][3], m[1][3], m[2][3]
    ss_res = 0.0
    for doy, y in doy_means:
        pred = a0 + a1 * math.cos(w * doy) + b1 * math.sin(w * doy)
        ss_res += (y - pred) ** 2
    sigma = max(1.0, math.sqrt(ss_res / max(1, n - 3)))
    return (a0, a1, b1, sigma)


def eval_seasonal_harmonic(doy: int, params: tuple[float, float, float, float]) -> float:
    a0, a1, b1, _ = params
    ang = 2.0 * math.pi * doy / 365.25
    return a0 + a1 * math.cos(ang) + b1 * math.sin(ang)


def synoptic_headline(
    front_points: list[dict[str, Any]],
    baro_delta_3h: float | None,
    baro_delta_24h: float | None,
    now_ts: int,
) -> dict[str, str]:
    """Synthesize a compact rule-based synoptic regime banner for the FRONT tab."""
    fwd = [p for p in front_points if int(p.get("ts_utc", 0)) >= now_ts]
    if not fwd:
        return {"text": "WAITING FOR SYNOPTIC SERIES", "tone": "ok"}

    now_p = next((p.get("pressure_hpa") for p in fwd if p.get("pressure_hpa") is not None), None)
    min_p_pt = min((p for p in fwd if p.get("pressure_hpa") is not None), key=lambda p: p["pressure_hpa"], default=None)
    max_p_pt = max((p for p in fwd if p.get("pressure_hpa") is not None), key=lambda p: p["pressure_hpa"], default=None)
    wet_pt = next((p for p in fwd if (p.get("precip_mm") or 0.0) >= 0.2), None)
    peak_gust = max((p.get("gust_kmh") or 0.0 for p in fwd), default=0.0)

    parts: list[str] = []
    tone = "ok"
    if (baro_delta_3h is not None and baro_delta_3h <= -2.0) or (
        now_p is not None and min_p_pt is not None and (min_p_pt["pressure_hpa"] - now_p) <= -6.0
    ):
        hrs = max(0, int(round((int(min_p_pt["ts_utc"]) - now_ts) / 3600.0))) if min_p_pt else 0
        parts.append("APPROACHING TROUGH")
        if min_p_pt is not None:
            parts.append(f"MIN {round(min_p_pt['pressure_hpa'])} HPA +{hrs}H")
        tone = "alert"
    elif (baro_delta_3h is not None and baro_delta_3h >= 2.0) or (
        baro_delta_24h is not None and baro_delta_24h >= 6.0
    ):
        parts.append("BUILDING RIDGE")
        if max_p_pt is not None:
            parts.append(f"PEAK {round(max_p_pt['pressure_hpa'])} HPA")
        tone = "ok"
    elif baro_delta_24h is not None and baro_delta_24h <= -6.0:
        parts.append("POST-DROP UNSETTLED")
        tone = "warn"
    elif now_p is not None and now_p >= 1020.0:
        parts.append("HIGH PRESSURE CALM")
        tone = "ok"
    elif now_p is not None and now_p <= 1002.0:
        parts.append("LOW PRESSURE AREA")
        tone = "warn"
    else:
        parts.append("STEADY ZONAL FLOW")

    if wet_pt is not None:
        w_hrs = max(0, int(round((int(wet_pt["ts_utc"]) - now_ts) / 3600.0)))
        parts.append("PRECIP NOW" if w_hrs == 0 else f"RAIN +{w_hrs}H")
        if tone == "ok":
            tone = "warn"
    elif peak_gust >= 40.0:
        parts.append(f"GUSTS {round(peak_gust)} KMH")
        tone = "warn" if tone == "ok" else tone
    else:
        parts.append("MOSTLY DRY 48H")

    return {"text": " · ".join(parts)[:54], "tone": tone}
