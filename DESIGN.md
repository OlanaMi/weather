# Weather Station v1.1 — Architecture & Design Document

**Status:** Approved v1.1 (incorporates clean-room Principal Architect review)  
**Repository:** `c:\Users\L\Documents\Projects\weather-station` (standalone sibling to `clock`)  
**Units:** Strictly metric (`°C`, `km/h`, `mm`, `hPa`)  
**Date:** 2026-12-26

---

## 1. Goals, Non-Goals & Target Hardware

### Goals
1. **Dedicated desk weather appliance** running on an older Samsung Galaxy Tab (`minSdk 21`, Android 5.0+, zero AndroidX/Compose/Play Services dependencies).
2. **Decoupled lightweight LAN-only backend** running on an existing Android tablet under **Termux + Python** over home Wi-Fi, terminating modern TLS upstream and insulating the old display tablet from CA/TLS rot and API churn.
3. **Hyperlocal probe ready:** Sensor-agnostic HTTP ingest endpoint (`POST /api/ingest`) with automatic per-field promotion over synoptic API values, staleness fallback, MSL pressure reduction, and hourly `probe − API` bias computation on read.
4. **Longitudinal statistics:** Continuous 24/7 storage with raw, hourly, and daily rollups plus one-time stitched hourly backfill so multi-granularity charts (`24h`, `7d`, `30d`, `1y`) populate on day one.
5. **Pluggable diorama scenes:** Adding a new living scene (`rooftop`, `garden`, future `harbor`/`alpine`) requires one self-contained scene file + registry entry—zero edits to weather physics, particles, HUD, charts, palettes, or networking.
6. **Split ambient view + on-demand details:** Calm glanceable Split layout by default at `640px` logical width; tap bottom deck to inspect multi-window history (`24H`, `7D`, `30D`, `1Y`).

### Non-Goals (v1.1)
- No FastAPI/uvicorn/Docker/InfluxDB/Grafana or native C-extension pip dependencies on Termux.
- No public internet exposure or TLS certificate ops on Termux (home Wi-Fi LAN only).
- No tablet-side SQL, statistical aggregation, or direct upstream HTTPS polling.
- No Air Quality API (`aqi`/`pm2_5`), indoor sensor fields, unused `vis_km`/`uv_index`/`cloud_pct` DB columns, or speculative audio chimes in v1.1.
- No `SLEET`/`HAIL`, animated windsock, or dedicated `PROBE` diagnostics tab in v1.1 (keep `POST /api/ingest` + `PROBE`/`API`/`STALE` pill active now).

### Target Hardware Profile
| Role | Device | Constraints |
|---|---|---|
| **Display Client** | Older Samsung Galaxy Tab (exact model/resolution TBD; likely 16:10 `1280×800`/`1920×1200`/`2560×1600` or 4:3 `2048×1536`) | API 21+, 1–3 GB RAM, possible OLED burn-in risk, `usesCleartextTraffic="true"` for Android 9+ LAN HTTP, Wi-Fi LAN access. |
| **Backend Host** | Existing Termux/Python Android tablet on LAN | Always-on/plugged in, `termux-wake-lock`, `pkg install tzdata`, DB strictly in Termux internal `$HOME` (never `/sdcard`). |
| **Future Probe** | Unspecified outdoor sensor (e.g., ESP32 + SHT45/BME280, or gateway script relaying RuuviTag/Ecowitt/433 MHz) | Battery/solar sleep cycles; intermittent HTTP POST pushes over home Wi-Fi; may omit NTP/RTC. |

---

## 2. System Architecture

```mermaid
flowchart LR
    OM["Open-Meteo APIs (HTTPS: forecast & archive)"] -->|poller 15m| BE["Termux Python Backend (stdlib ThreadingHTTPServer)"]
    PR["Future Outdoor Probe (HTTP POST + Bearer Token)"] -->|/api/ingest| BE
    BE -->|WAL writes & rollups| DB[("SQLite ($HOME/.../weather.db)")]
    DB --> BE
    BE -->|"Plain Wi-Fi LAN HTTP JSON (schema_version: 1)"| TAB["Galaxy Tab Client (Pure Kotlin, minSdk 21)"]
    TAB -->|settings + last snapshot| PREFS["SharedPreferences (cache fallback)"]
    TAB -->|"PixelBuffer 640 x virtualH (Nx nearest-neighbor)"| UI["Plain View + Interactive DreamService"]
```

---

## 3. Termux Pure-Python Backend (`backend/`)

### 3.1 Runtime & Zero-Dependency Rationale
No FastAPI/uvicorn/pydantic needed. Using **Python 3.10+ standard library only** avoids compiled Rust/C wheels on Termux and keeps RSS around ~20–35 MB:
- `http.server.ThreadingHTTPServer` (`allow_reuse_address = True`, handler socket timeout `10s`)
- `sqlite3` (WAL mode, parameterized queries, `threading.Lock` writer serialization, per-connection pragmas)
- `urllib.request` + `ssl` (modern TLS to Open-Meteo)
- `zoneinfo` (requires `pkg install tzdata` on Termux; no static `utc_offset_sec` fallback, preserving DST day boundaries)
- `hmac.compare_digest` for Bearer token verification
- Reject `NaN`/`Infinity` in JSON via `parse_constant`; cap POST body at `8 KB`.

### 3.2 Termux Operational Requirements
- Run `pkg install tzdata` once so `ZoneInfo` resolves IANA timezones from `$PREFIX/share/zoneinfo`.
- Store `weather.db` under Termux private internal storage (e.g., `~/.local/share/weather-station/weather.db`), **never** `/sdcard` or `~/storage` (POSIX WAL locking / `mmap` breaks on Android FUSE).
- Apply `PRAGMA busy_timeout=5000; PRAGMA synchronous=NORMAL;` on **every** connection; run `PRAGMA wal_checkpoint(TRUNCATE)` on clean `SIGINT`/`SIGTERM` shutdown.
- Run under `termux-wake-lock` with Android battery optimization disabled (and optional `termux-services` / `runit` or shell restart loop; note Android 12+ phantom process killer if the host tablet runs newer Android).
- Bind `0.0.0.0:8080`; assign a DHCP reservation on the router.

### 3.3 SQLite Schema (`PRAGMA user_version = 1`)
Only `'api'` and `'probe'` rows are stored; fused series, `hdd_18`, `cdd_24`, `is_frost_day`, and hourly `probe − api` bias are computed **on read** so thresholds and failover logic never require migrations.

```sql
CREATE TABLE raw_obs (
    ts_utc            INTEGER NOT NULL,
    source            TEXT    NOT NULL, -- 'probe' | 'api'
    temp_c            REAL,
    rh_pct            REAL,
    pressure_hpa      REAL,             -- normalized to Mean Sea Level (MSL)
    wind_kmh          REAL,
    gust_kmh          REAL,
    wind_deg          INTEGER,
    precip_delta_mm   REAL,             -- interval precipitation (never summed from counter)
    precip_counter_mm REAL,             -- optional monotonic gauge counter
    battery_v         REAL,
    rssi_dbm          INTEGER,
    PRIMARY KEY (ts_utc, source)
);

CREATE TABLE hourly_rollup (
    hour_ts_utc   INTEGER NOT NULL,
    source        TEXT    NOT NULL,     -- 'api' | 'probe'
    temp_min      REAL,
    temp_mean     REAL,
    temp_max      REAL,
    rh_mean       REAL,
    pressure_mean REAL,                 -- MSL
    wind_mean     REAL,
    gust_max      REAL,
    precip_sum    REAL,
    sample_count  INTEGER NOT NULL,
    PRIMARY KEY (hour_ts_utc, source)
);

CREATE TABLE daily_rollup (
    day_key       TEXT    NOT NULL,     -- 'YYYY-MM-DD' in local station IANA timezone
    source        TEXT    NOT NULL,     -- 'api' | 'probe'
    temp_min      REAL,
    temp_mean     REAL,
    temp_max      REAL,
    precip_sum    REAL,
    pressure_min  REAL,                 -- MSL
    pressure_max  REAL,                 -- MSL
    gust_max      REAL,
    sample_count  INTEGER NOT NULL,
    PRIMARY KEY (day_key, source)
);

CREATE TABLE forecast_cache (
    kind           TEXT PRIMARY KEY,    -- 'forecast'
    fetched_ts_utc INTEGER NOT NULL,
    payload_json   TEXT    NOT NULL
);

CREATE TABLE meta (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
```

### 3.4 Open-Meteo Polling & Stitched Backfill
- **Forecast poll (every 15 min):** `/v1/forecast` with explicit `temperature_unit=celsius&wind_speed_unit=kmh&precipitation_unit=mm&timeformat=unixtime&timezone=UTC`, `past_days=6`, `forecast_days=7`, optional `minutely_15=precipitation&forecast_minutely_15=24` (graceful retry without `minutely_15` if regional model lacks it).
- **One-time hourly backfill (gated by `meta.backfill_v1`):** Archive hourly `[today − 365, today − 6]` stitched with Forecast `past_days=6` hourly, aggregated through `recompute_daily_from_hourly(day_key, 'api')`. Dashed reference line is labeled `MEAN` (window mean).

### 3.5 Sensor-Agnostic Probe Ingest & Fusion (`fusion.py`)
`POST /api/ingest` (`Authorization: Bearer <ingest_token>`, max `8 KB`, finite JSON only): optional `ts_utc`, `temp_c`, `rh_pct`, `pressure_hpa`, `pressure_is_station`, `wind_kmh`, `gust_kmh`, `wind_deg`, `precip_delta_mm` or `precip_counter_mm`, `battery_v`, `rssi_dbm`.

### 3.6 HTTP API Contract (`"schema_version": 1`)
- `GET /api/health`
- `GET /api/snapshot` (includes compact `24h` curve from the same builder as `/api/history?window=24h`)
- `GET /api/history?window=24h|7d|30d|1y`
- `POST /api/ingest`

---

## 4. Adaptive Integer Resolution & Scaling (`640px` Logical Width)

```kotlin
val scale = maxOf(1, minOf(screenW / 640, screenH / 360))
val virtualW = 640
val virtualH = (screenH / scale).coerceIn(360, 480)
```

Plain `android.view.View`, `IMMERSIVE_STICKY`, `5×7` minimum font floor, `15 fps` Split / idle Detail, dirty-cached bottom `136px` steel deck.

---

## 5. Pluggable Diorama Architecture (`com.weatherstation.render.diorama`)

4-layer separation (`AtmosphereRenderer`, `InstrumentProps`, `ActorRenderer`, `DioramaScene`) with `groundYAt(x)`, `rainHitAt(x): SurfaceHit(y, SOLID|ROOF|WATER|NONE)`, optional `shelterBounds`, immutable `SceneState` with shared signed `windX`, optional `actorAnchor`/`petAnchor`/`rainGaugeAnchor` + `petShelterAnchor`, split `heroHudRect` + `clockHudRect`, cached `createLayout(w, h)`, clipped `PixelBuffer`, and a clean 32-slot weather-native `Palette` with Bayer 4×4 sky dithering.

First-party scenes: `RooftopDiorama` (`rooftop`) and `GardenDiorama` (`garden`).

---

## 6. UX: Split View + On-Demand Detail View
- **Split View (default):** Top diorama (`virtualH - 136`) + fixed `136px` steel deck (`24H` meteogram + `Baro`, `Wind`, `RH/DP + 6h` cards).
- **Detail View (on-demand):** `44px` header (`← SPLIT`, live temp/source pill, `PIN` toggle, 90s auto-return), adaptive body (`24H` / `7D` / `30D` / `1Y`), `28px` tab bar.
- **Control Bar:** Auto-hiding palette-themed row (`Scene`, `Palette`, `Auto-Dim`, `Details`, `Server`).

---

## 7. Verification
- **Backend:** `python -m unittest discover -s backend/tests -v`
- **Android:** `gradle :app:testDebugUnitTest :app:assembleDebug` (scaling, `MiniJson`, palettes, `DioramaContractTest` across all scenes × heights, Split/Detail smoke renders).
