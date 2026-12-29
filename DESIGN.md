# Weather Station — Architecture & Design Document

**Status:** Shipped (v1.1 core + Details redesign + Diorama/sprite upgrades)  
**Repository:** `c:\Users\L\Documents\Projects\weather-station` (standalone sibling to `clock`)  
**Units:** Strictly metric (`°C`, `km/h`, `mm`, `hPa`)  
**Updated:** 2026-12-29

---

## 1. Goals, Non-Goals & Deployed Hardware

### Goals
1. **Dedicated desk weather appliance** running on older Android tablets (`minSdk 21`, Android 5.0+, zero AndroidX/Compose/Play Services dependencies).
2. **Decoupled lightweight LAN-only backend** running on an existing Android device under **Termux + Python** over home Wi-Fi, terminating modern TLS upstream and insulating the display tablet from CA/TLS rot and API churn.
3. **Hyperlocal probe ready:** Sensor-agnostic HTTP ingest endpoint (`POST /api/ingest`) with automatic per-field promotion over synoptic API values, staleness fallback, MSL pressure reduction, and hourly `probe − API` bias computation on read.
4. **Longitudinal statistics:** Continuous 24/7 SQLite storage with raw, hourly, and daily rollups plus one-time stitched hourly backfill powering `FRONT` (`24h`), `WEEK` (`7d`), `REGIME` (`30d`), and `CLIMATE` (`1y`) charts on day one.
5. **Pluggable diorama scenes & rotating backdrops:** Adding a new living scene (`rooftop`, `garden`, future scenes) requires one self-contained scene file + registry entry; horizon backdrops (`Mountains`, `Village`, `Skyline`) are scene-independent and rotate at midnight.
6. **Split ambient view + on-demand details:** Calm glanceable Hairline Grid Split layout at `640px` logical width; tap bottom deck to inspect multi-window analytics.

### Non-Goals
- No FastAPI/uvicorn/Docker/InfluxDB/Grafana or native C-extension pip dependencies on Termux.
- No public internet exposure or TLS certificate ops on Termux (home Wi-Fi LAN only).
- No tablet-side SQL, statistical aggregation, or direct upstream HTTPS polling.
- No Air Quality API (`aqi`/`pm2_5`), indoor sensor fields, or speculative audio chimes yet.
- Non-`WORKSHOP_DAY` palettes (`Night Amber`, `Night Red`, `Phosphor`) are kept functional and palette-safe but deferred for visual rework.

### Hardware Profile
| Role | Device | Notes |
|---|---|---|
| **Display Client (deployed)** | **Google Nexus 10 (`GT-P8110`, `R32CB038R4J`)** | Android 5.1.1 (API 22), 10.1" **`2560×1600`** PLS LCD → exact **`4×` integer scale** of `640×400`. Connects directly over home Wi-Fi (no Tailscale needed). |
| **Backend Host** | Existing Termux/Python Android device on LAN | `termux-wake-lock`, `pip install tzdata`, DB under Termux internal `$HOME` (never `/sdcard`), `host: "0.0.0.0"`, port `8597` in live config (`8080` in example). |
| **Planned Probe** | EU `868 MHz` Ecowitt (`GW2000`/`GW1200` + `WN32/WH32` + shield, optional `WH40`/`WS68`) | See [GARDEN_PROBE_SHOPPING_LIST.md](GARDEN_PROBE_SHOPPING_LIST.md). Will use a small `POST /api/ingest/ecowitt` form-POST adapter in `backend/server.py`. |

---

## 2. System Architecture

```mermaid
flowchart LR
    OM["Open-Meteo APIs (HTTPS: forecast & archive)"] -->|poller 15m| BE["Termux Python Backend (HTTP/1.1 ThreadingHTTPServer)"]
    PR["Future Outdoor Probe (HTTP POST + Bearer Token)"] -->|/api/ingest| BE
    BE -->|WAL writes & rollups| DB[("SQLite ($HOME/.../weather.db)")]
    DB --> BE
    BE -->|"Plain Wi-Fi LAN HTTP/1.1 JSON (schema_version: 1)"| TAB["Nexus 10 Client (Pure Kotlin, minSdk 21)"]
    TAB -->|settings + last snapshot| PREFS["SharedPreferences (cache fallback)"]
    TAB -->|"PixelBuffer 640 x virtualH (Nx nearest-neighbor)"| UI["Plain View + Interactive DreamService"]
```

---

## 3. Termux Pure-Python Backend (`backend/`)

### 3.1 Runtime & Transport Details
Python 3.10+ standard library only (RSS ~20–35 MB):
- `http.server.ThreadingHTTPServer` with `protocol_version = "HTTP/1.1"`, `allow_reuse_address = True`, handler socket timeout `10s`, and explicit `wfile.flush()` (prevents QEMU SLIRP / immediate-FIN truncation of the final response byte seen with `HTTP/1.0`).
- Logging configured at `WARNING` level to keep Termux logs quiet.
- `sqlite3` (WAL mode, parameterized queries, `threading.Lock` writer serialization, per-connection `PRAGMA busy_timeout=5000; PRAGMA synchronous=NORMAL;`, `PRAGMA wal_checkpoint(TRUNCATE)` on clean shutdown).
- `urllib.request` + `ssl` (modern TLS to Open-Meteo).
- `zoneinfo` (**use `pip install tzdata` on Termux**; `pkg install tzdata` is unavailable in current Termux repos).
- `hmac.compare_digest` for Bearer token verification; reject `NaN`/`Infinity` via `parse_constant`; cap POST body at `8 KB`.

### 3.2 SQLite Schema (`PRAGMA user_version = 1`)
Only `'api'` and `'probe'` rows are stored; fused series, `hdd_18`, `cdd_24`, `is_frost_day`, seasonal harmonic fits, regime extras, and hourly `probe − api` bias are computed **on read**.

- `raw_obs (ts_utc, source)` — raw observations (pressure normalized to MSL)
- `hourly_rollup (hour_ts_utc, source)` — hourly aggregates
- `daily_rollup (day_key, source)` — local IANA date aggregates
- `forecast_cache (kind)` — cached Open-Meteo forecast JSON
- `meta (key)` — backfill gate (`backfill_v1`) and metadata

### 3.3 Analytics & Fusion (`fusion.py`, `store.py`)
- **Forecast poll (every 15 min):** `/v1/forecast` (`metric`, `unixtime`, `UTC`), `past_days=6`, `forecast_days=7`, optional `minutely_15=precipitation&forecast_minutely_15=24` with graceful fallback.
- **One-time hourly backfill:** Archive `[today − 365, today − 6]` stitched with Forecast `past_days=6` hourly.
- **1st-harmonic seasonal normal (`fit_seasonal_harmonic`):** OLS fit of $\hat{T}(d) = a_0 + a_1 \cos(\omega d) + b_1 \sin(\omega d)$ ($\omega = 2\pi / 365.25$) solved via $3\times 3$ normal equations with residual $\hat{\sigma}$ (falls back to flat mean if $n < 45$ days). Used for the seasonal normal line, `±1σ` band, and warm/cold coloring on `REGIME` and `CLIMATE`.
- **Synoptic headline (`synoptic_headline`):** Compact rule-based regime banner (`APPROACHING TROUGH`, `BUILDING RIDGE`, `POST-DROP UNSETTLED`, `HIGH PRESSURE CALM`, `LOW PRESSURE AREA`, `STEADY ZONAL FLOW` + precip/gust timing).
- **Front extras (`_build_front_extras`):** Stitched `-48h..+48h` `phase_points`, ~90 trailing 30D `phase_cloud` points, `phase_ref_temp_c` (30D median), `phase_ref_pres_hpa` (`1013.25`), and shared-X `front_points` (`-12h..+48h`).
- **Regime extras (`_compute_regime_extras`):** `30×24` hourly thermal matrix, dew-point comfort breakdown (`DRY < 8°C`, `COMF 8–16°C`, `MUG > 16°C`), median diurnal temperature range (`med_dtr_c`), current wet/dry streaks (`≥ 0.5 mm` threshold), cumulative 30D precip, and hourly `probe_bias_24h` + `probe_health` (`battery_v`, `rssi_dbm`).
- **Probe ingest (`POST /api/ingest`):** `Authorization: Bearer <ingest_token>`, accepts `temp_c`, `rh_pct`, `pressure_hpa` (`pressure_is_station` default `True` → hypsometric MSL reduction), `wind_kmh`, `gust_kmh`, `wind_deg`, `precip_delta_mm`/`precip_counter_mm`, `battery_v`, `rssi_dbm`, optional `ts_utc`.

### 3.4 HTTP API Contract (`"schema_version": 1`)
- `GET /api/health`
- `GET /api/snapshot` (includes rolling `-8h..+16h` `curve24h`, daylight metrics, yesterday delta/range, tomorrow range, and Option C baro fields)
- `GET /api/history?window=24h|7d|30d|1y`
- `POST /api/ingest`

---

## 4. Adaptive Integer Resolution & Scaling (`640px` Logical Width)

```kotlin
val scale = maxOf(1, minOf(screenW / 640, screenH / 360))
val virtualW = 640
val virtualH = (screenH / scale).coerceIn(360, 480)
```

Plain `android.view.View`, `IMMERSIVE_STICKY`, `BitmapFonts` `5×7` minimum floor (with crisp `×`, `±`, `Σ`/`σ`, `−`, `&`, `Δ`, `·`, arrow glyphs + beveled 7-segment numerals), `15 fps` Split / idle Detail, dirty-cached bottom `136px` telemetry deck.

---

## 5. Pluggable Diorama Architecture (`com.weatherstation.render.diorama`)

Fixed 10-step clipped pipeline orchestrated by `DioramaCompositor`:
1. Sky & celestials (`AtmosphereRenderer` — Bayer 4×4 dithering, hidden full sun behind heavy overcast).
2. Back clouds.
3. **Horizon backdrop (`HorizonBackdrops.kt`):** Scene-independent deterministic midnight rotation (`DioramaBackdrop.forLocalDay(...)`) cycling across:
   - **`MOUNTAINS`:** 2-depth asymmetric craggy alpine heightfields (`farH`, `midH`) with diagonal down-slope gully/rib snowfields, daytime aerial perspective, golden-hour tint, and pine foothills.
   - **`VILLAGE`:** Two-depth seasonal green valley hills, warm cream-stone cottages with terracotta pitched roofs, taller slate-spired church, cypress clusters, chimney smoke when chilly, and warm lit windows at dusk/night.
   - **`SKYLINE`:** Cool blue-steel far towers with blinking mast beacon; mid towers rotating across concrete/steel, warm brick-taupe, and blue-glass facades with setbacks, water tower, daytime sky-glint panes, and warm dusk/night windows.
4. Back precipitation layer (fluttering leaves gated strictly to Apr–Nov + high gusts + non-snow).
5. Primary midground (`GardenDiorama` glass A-frame greenhouse, brick kneewall, birdbath, bench, cut stump, seasonal calendar-month bare winter oak; `RooftopDiorama` corrugated workshop shed, stovepipe smoke, HVAC, supply crate, concrete parapet).
6. Shared station hardware (`InstrumentProps` — mast, anemometer, animated windsock, rain gauge).
7. **Stateful actors (`DioramaActorDirector` + `ActorRenderer`):**
   - Depth-ordered: `parkedMug → perched/jumping cat → watcher → ground cat → bird/feathers` so walkers pass cleanly in front of perched cats.
   - Interactions: wide patrol stopping beside perches; cat hopping onto perches (`CatPerch`); cat rushing to tree base and stretching up to startle a perched robin into upward flight with feathers (`BirdPerch`); gardener/worker parking a steaming tea mug on dry cool days (startling perched cats).
   - Hand-crafted ASCII sprites: clock-ported `16×11` tabby cat (`CAT_WALK/SIT/CURL/JUMP` + `16×15` `CAT_REACH_0/1`) and `16×28` modular Worker/Gardener sprites (hard-hat/headlamp + reflective band vs. beanie/zip/wind-reactive scarf, coffee sip, 4-frame slim-stride walk at `13–14 px/s` / `4.0 fps`, umbrella, night lantern, cold breath) with material-blended contours.
8. Foreground shelter/overhang mask.
9. Front precipitation, splashes, and fog.
10. High-contrast outlined HUD (`heroTemp` 7-seg temperature-colored + tomorrow range on left; industrial `11×19` pixel date + crisp amber `HH:MM` on right; subtle bottom-right `API`/`PROBE`/`STALE` label).

Daytime `illuminatePalette()` lifts `WORKSHOP_DAY` surfaces dynamically by solar elevation and cloud cover (with golden-hour warmth near sunrise/sunset) while preserving base unshifted HUD contrast.

---

## 6. UX: Split View + On-Demand Detail View

### Split View (Default)
- **Top Diorama:** `virtualH - 136` px.
- **Bottom `136px` Hairline Grid Deck:** Single matte `CARD_BG` surface with 1px `STRUCT_MID` top seam and thin `STRUCT_DARK` internal hairlines:
  - **Left top:** Rolling `-8h..+16h` temp + precip meteogram (consistent tone matching hero temp semantics).
  - **Left bottom:** `DAYLIGHT` length & progress bar (`remaining` or delta vs yesterday).
  - **Right 2×2 cells:**
    1. Yesterday delta vs now (color-coded 7-seg bar numerals) + yesterday min–max range.
    2. Wind compass + 7-seg speed + gust.
    3. **Barometer Option C** (trend arrow + plain-language cue like `FALLING / FRONT IN`, `HIGH CALM / STABLE` + 24h/3h deltas).
    4. 7-seg Humidity + Dew Point + 6h rain cue.

### Detail View (On-Demand, Framed Cards)
- `44px` header (`← SPLIT`, live temp/source pill, `PIN` toggle), `OUTLINE` gutter trough with framed `STRUCT_MID` cards (`PAD = 6`, `GAP = 6`), `28px` bottom tab bar:
  - **`FRONT` (`24h`):** Synoptic headline banner, shared-X (`-12h..+48h`) stacked chart, 4-quadrant **`BARO/TEMP`** phase space (age-graded continuous ice-blue `-48H` trail, continuous 1px amber `+48H` forecast + endpoint marker, `NOW` marker on top, 30D density cloud, `MED <T>°` crosshair), and Astro & Saturation cell (`SUN`, moon phase, `T−TD`, `6H` rain).
  - **`WEEK` (`7d`):** 7 aligned day headers over continuous 3h Temp/Rain vs 30D P10–P90 + MSLP/gust wave.
  - **`REGIME` (`30d`):** `30D TEMP RANGE` bars vs 1st-harmonic normal (`NORM / WARM / COLD` inline key, 5 `MMM DD` ticks, no precip clutter), `30D × 24H` thermal heatmap with `0°C` contour, and adaptive **`HYDROLOGY & AIR MASS`** (cumulative 30D precip, wet/dry streak, dew-point comfort bar, median DTR) switching automatically to **`PROBE − API BIAS`** when a local probe reports.
  - **`CLIMATE` (`1y`):** Full-res 365D thermal whiskers over `±1σ` harmonic normal + compact 5px anomaly stripe + month ticks, monthly/cumulative precip, and frost/HDD/daylength almanac footer.
- **Responsiveness & Navigation:** 5-min stale-while-revalidate history cache, 3-thread `ioPool` prefetch + retry, inline error surfacing on failed fetches, `10 min` auto-return (disabled by `PIN`), and tap-anywhere-on-body returns straight to Split without opening the menu bar.

### Control Bar (Split View Only)
Auto-hiding palette-themed row triggered by tapping the sky: `Scene`, `Theme`, `Auto-Dim`, `Details`, `Server`.

---

## 7. Verification
- **Backend:** `python -m unittest discover -s backend/tests -v`
- **Android:** `gradle :app:testDebugUnitTest :app:assembleDebug` (scaling, `MiniJson`, palettes, `DioramaContractTest` across all scenes × heights × all 3 horizon backdrops + midnight rotation, Split/Detail smoke renders).
