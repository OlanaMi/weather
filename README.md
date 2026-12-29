# Weather Station

Dedicated pixel-art desk weather station for older Android tablets (`minSdk 21`, zero AndroidX/Compose/Play Services) paired with a zero-dependency pure-Python LAN backend running on Termux.

- [DESIGN.md](DESIGN.md) — Current system architecture, backend endpoints, rendering pipeline, and diorama contract.
- [GARDEN_PROBE_SHOPPING_LIST.md](GARDEN_PROBE_SHOPPING_LIST.md) — Planned off-the-shelf EU `868 MHz` Ecowitt garden probe setup.

## Features
- **Pure-Python Backend (`backend/`):** Stdlib-only HTTP/1.1 keep-alive server, SQLite (WAL) store under `$HOME`, 15-min Open-Meteo forecast polling + 365-day stitched hourly backfill, 1st-harmonic seasonal normal (`±1σ`), rule-based synoptic headline, `30×24` thermal matrix & hydrology stats, and sensor-agnostic `POST /api/ingest` with MSL pressure reduction.
- **Ambient Split View (`android/`):** Adaptive `640px`-wide nearest-neighbor integer scaling (exact `4×` on Nexus 10 `2560×1600`), Hairline Grid telemetry deck (`-8h..+16h` curve, daylight progress bar, 7-segment bar numerals + color-coded yesterday delta, Option C barometer, wind compass, RH/dew point + 6h rain cue).
- **Living Dioramas:** Pluggable `Garden` and `Rooftop` scenes with midnight-rotating horizon backdrops (`Mountains`, `Village`, `Skyline`), daytime ambient illumination, seasonal bare winter oak & leaf gating, animated windsock, stateful `DioramaActorDirector` interactions (cat perches, tree-bird stretch/startle, parked steaming mug startling cat), and crisp ASCII cat & 16×28 worker/gardener sprites.
- **On-Demand Details View:** 4 framed-card tabs (`FRONT` synoptic stack + `BARO/TEMP` phase space + Astro & Saturation, `WEEK` 7D ribbon vs 30D P10–P90, `REGIME` 30D temp range vs seasonal normal + `30D × 24H` thermal heatmap + `HYDROLOGY & AIR MASS` / `PROBE − API BIAS`, `CLIMATE` 365D envelope vs `±1σ` + monthly/cumulative precip + frost/HDD almanac). Includes 5-min stale-while-revalidate caching, 3-thread prefetch, `PIN` toggle, 10-min auto-return, and tap-to-return.

## Repository Layout
- `backend/` — Pure-Python 3.10+ server (`server.py`), SQLite store (`store.py`), physics/fusion (`fusion.py`), Open-Meteo client (`openmeteo.py`), and `backend/tests/`.
- `android/` — Standalone pure-Kotlin Android client (`com.weatherstation`), software `PixelBuffer` UI/diorama renderers, and JUnit tests.

## Quick Start: Termux Backend
```bash
pkg install python termux-api
pip install tzdata
termux-wake-lock
mkdir -p ~/.local/share/weather-station
cp backend/config.example.json backend/config.json
# Edit latitude, longitude, elevation_m, timezone, host ("0.0.0.0"), port,
# db_path (keep under $HOME, never /sdcard), and ingest_token
python -m backend.server --config backend/config.json
```

*Finding the Termux LAN IP on Android 11+ (where `ip addr` fails with netlink permission errors):*
```bash
python -c "import socket; s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM); s.connect(('192.168.86.1',80)); print(s.getsockname()[0])"
```
*(Or read it from Android **Settings → Wi-Fi → connected network → IP address**.)*

### Run Backend Tests
```bash
python -m unittest discover -s backend/tests -v
```

### Example Future Probe Push
```bash
curl -X POST http://<termux-lan-ip>:8597/api/ingest \
  -H "Authorization: Bearer <ingest_token>" \
  -H "Content-Type: application/json" \
  -d '{"temp_c": 11.4, "rh_pct": 82.0, "pressure_hpa": 982.1, "pressure_is_station": true, "battery_v": 3.94, "rssi_dbm": -68}'
```

## Quick Start: Android Client
Configure `android/local.properties` with your `sdk.dir`, then run:
```bash
gradle :app:testDebugUnitTest :app:assembleDebug
adb -s <device-serial> install -r android/app/build/outputs/apk/debug/app-debug.apk
adb -s <device-serial> shell am start -n com.weatherstation/.android.MainActivity
```
The app ships with `DEMO` fallback data so it renders immediately before configuring the backend URL via the auto-hiding top control bar (`Server` → `http://<termux-lan-ip>:<port>`).
