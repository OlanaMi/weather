# Garden Weather Probe Shopping List (EU / 868 MHz)

Target setup: off-the-shelf (no DIY), garden/human-level deployment (no rigid roof mast), zero-cloud local LAN push to the Termux Python backend (`backend/server.py`).

---

## Core Shopping List (~€90–115 total)

1. **Gateway Hub (pick one — `868 MHz EU`)**
   - **Ecowitt GW2000** (~€45–60) *(recommended)* — Wi-Fi + Ethernet LAN, built-in barometer + indoor T/RH.
   - **Ecowitt GW1200** (~€35–45) — compact USB-powered Wi-Fi gateway with built-in barometer + indoor T/RH.
2. **Outdoor Temperature & Humidity Probe (`868 MHz EU`)**
   - **Ecowitt WN32 / WH32 outdoor** (~€20–35; Froggit DP50/DP40 equivalent) — dedicated outdoor T/RH sensor (~60 s RF cadence, 2× AA).
3. **Solar Radiation Shield (pick one)**
   - **Ecowitt RS00001** (~€25) — louvered sun/rain shield sized for WN32/WH32.
   - **TFA Dostmann 98.1114.02** (~€10–13) — budget weather-protection housing (*Schutzhülle für Außensender*).
4. **Batteries**
   - 2× **Energizer Ultimate Lithium AA** (~€5–8) — reliable sub-zero winter operation without alkaline leakage or voltage sag.

---

## Optional Modular Add-Ons (same gateway, `868 MHz EU`)

- **Rain Gauge:** **Ecowitt WH40** (~€40–50) — tipping-bucket rain gauge; mounts cleanly on a fence post or garden stake with open sky clearance.
- **Local Sunshine / Irradiance:** **Ecowitt WS68** (~€55–70) — solar/UV sensor + anemometer; lets the backend read measured `solarradiation` (W/m²) directly without tapping the Enpal PV box (at garden height, ignore sheltered wind readings and use solar/UV).
- **Avoid without a rigid mast:** **WS90 Wittboy** (~€190–210) — piezoelectric rain triggers false events from mount vibration, and garden-level wind is heavily shadowed by fences/buildings.

---

## Where to Buy & Pre-Checkout Checks (Germany / EU)

- Retailers: **Ecowitt EU store** (DE warehouse), **Froggit.de**, **Amazon.de**, **Idealo.de**.
- Confirm **`868 MHz` EU frequency** (not 915 MHz US or 433 MHz).
- Confirm the **outdoor** `WN32` / `WH32` variant (not indoor-only `WN32P`).

---

## Siting & Backend Integration Notes

- **Temperature/RH placement:** 1.5–2 m above grass/soil inside the radiation shield, away from south-facing walls, paving, or dryer/exhaust vents.
- **Rain gauge placement (if added):** Level on a post/stake with clear sky above and away from roof eaves or tree canopies.
- **Pressure:** Comes from the indoor gateway's barometer (residential indoor/outdoor static pressure matches within ~0.1 hPa; `fusion.py` reduces station pressure to MSL using `elevation_m`).
- **Local LAN push setup:** In the **WS View Plus** app → *More → Weather Services → Customized*:
  - Protocol: `Ecowitt` (sends `application/x-www-form-urlencoded` HTTP POST, 16–60 s interval).
  - Target: Termux device LAN IP, port `8597`, path `/api/ingest/ecowitt`.
  - Note: Ecowitt custom upload sends `PASSKEY` in the form body (no `Authorization: Bearer` header). Add a ~40-line `POST /api/ingest/ecowitt` adapter to `backend/server.py` (plus optional `solar_wm2` / `uv_index` fields in `backend/fusion.py` if adding WS68) once hardware arrives.
