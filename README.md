# Weather Station

Dedicated pixel-art desk weather station designed for older Android tablets (`minSdk 21`, zero AndroidX) paired with a zero-dependency pure-Python LAN backend running on Termux.

See [DESIGN.md](DESIGN.md) for the full v1.1 architecture and design.

## Repository Layout
- `backend/` — Stdlib-only Python 3.10+ server, SQLite (WAL) store, Open-Meteo poller/backfill, and sensor-agnostic probe ingest (`POST /api/ingest`).
- `android/` — Standalone pure-Kotlin Android client with adaptive `640px`-wide integer scaling, pluggable `DioramaScene` architecture (`rooftop`, `garden`), Split ambient view, and on-demand `24H / 7D / 30D / 1Y` Detail view.

## Quick Start: Termux Backend
```bash
pkg install python tzdata termux-api
termux-wake-lock
mkdir -p ~/.local/share/weather-station
cp backend/config.example.json backend/config.json
# Edit lat, lon, elevation_m, timezone, db_path (keep under $HOME, never /sdcard), and ingest_token
python -m backend.server --config backend/config.json
```

### Run Backend Tests
```bash
python -m unittest discover -s backend/tests -v
```

### Example Future Probe Push
```bash
curl -X POST http://<termux-lan-ip>:8080/api/ingest \
  -H "Authorization: Bearer <ingest_token>" \
  -H "Content-Type: application/json" \
  -d '{"temp_c": 11.4, "rh_pct": 82.0, "pressure_hpa": 982.1, "pressure_is_station": true, "battery_v": 3.94, "rssi_dbm": -68}'
```

## Quick Start: Android Client
Configure `android/local.properties` with your `sdk.dir`, then run:
```bash
gradle :app:testDebugUnitTest :app:assembleDebug
```
The app ships with realistic `DEMO` fallback data so it renders immediately before a backend LAN URL is configured via the auto-hiding top control bar (`Server`).
