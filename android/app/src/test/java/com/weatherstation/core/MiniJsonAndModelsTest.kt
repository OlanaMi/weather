package com.weatherstation.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniJsonAndModelsTest {
    @Test
    fun `parses snapshot JSON including additive rich detail fields`() {
        val json = """
            {
              "schema_version": 1,
              "generated_ts_utc": 1766775600,
              "local_time": "14:32",
              "primary_source": "probe",
              "probe_age_sec": 120,
              "probe_bias_c": 0.4,
              "temp_c": 11.4,
              "feels_like_c": 8.2,
              "dew_point_c": 8.4,
              "yest_delta_c": -3.2,
              "yest_min_c": 10.1,
              "yest_max_c": 16.4,
              "yest_label": "DEC 25",
              "today_label": "DEC 26",
              "tom_min_c": 4.2,
              "tom_max_c": 9.1,
              "tom_label": "DEC 27",
              "rh_pct": 82,
              "pressure_hpa": 1004.2,
              "baro_delta_3h": -3.1,
              "baro_delta_24h": -7.5,
              "baro_arrow": "D",
              "baro_trend_label": "FALLING FAST",
              "wind_kmh": 24.0,
              "gust_kmh": 38.0,
              "wind_deg": 248,
              "wind_dir": "WSW",
              "cloud_pct": 92,
              "weather_code": 61,
              "condition_label": "RAIN",
              "sunrise": "07:54",
              "sunset": "16:31",
              "sun_frac": 0.76,
              "is_night": false,
              "day_length_min": 517,
              "daylight_left_min": 119,
              "daylight_delta_sec": 78,
              "moon_phase": 0.21,
              "moon_name": "WAX CRES",
              "moon_illum_pct": 36,
              "rain_cue": "RAIN NOW",
              "radar_6h_total_mm": 4.2,
              "rain_window_text": "CLEARS +2H30M",
              "future_unused_field": "ignored",
              "radar_15m": [0.2, 0.4, 0.0],
              "curve_24h": {
                "points": [
                  {
                    "ts_utc": 1, "label": "14", "temp_c": 11.4, "yest_c": 14.6,
                    "rh_pct": 82.0, "dew_point_c": 8.4, "pressure_hpa": 1004.2,
                    "wind_kmh": 22.0, "gust_kmh": 36.0, "cloud_pct": 90,
                    "precip_mm": 0.3, "is_forecast": false
                  }
                ],
                "summary": {
                  "hi_c": 13.0, "lo_c": 8.0, "mean_c": 10.5, "precip_sum_mm": 2.4,
                  "baro_delta_24h": -7.5, "wind_mean_kmh": 18.0, "gust_max_kmh": 36.0,
                  "rh_min": 65, "rh_max": 92
                }
              }
            }
        """.trimIndent()
        val snap = WeatherSnapshot.fromJson(json)
        assertEquals(1, snap.schemaVersion)
        assertEquals("PROBE 2M", snap.sourceBadge)
        assertEquals(11.4, snap.tempC, 1e-4)
        assertEquals(0.4, snap.probeBiasC ?: 0.0, 1e-4)
        assertEquals(-7.5, snap.baroDelta24h ?: 0.0, 1e-4)
        assertEquals("FALLING FAST", snap.baroTrendLabel)
        assertEquals(78, snap.daylightDeltaSec)
        assertEquals("WAX CRES", snap.moonName)
        assertEquals(36, snap.moonIllumPct)
        assertEquals("CLEARS +2H30M", snap.rainWindowText)
        assertEquals(8.4, snap.curve24h.first().dewPointC ?: 0.0, 1e-4)
        assertEquals(36.0, snap.curve24h.first().gustKmh ?: 0.0, 1e-4)
        assertEquals(90, snap.curve24h.first().cloudPct)
        assertEquals(10.1, snap.yestMinC ?: 0.0, 1e-4)
        assertEquals(16.4, snap.yestMaxC ?: 0.0, 1e-4)
        assertEquals("DEC 25", snap.yestLabel)
        assertEquals("DEC 26", snap.todayLabel)
        assertEquals("DEC 27", snap.tomLabel)
        assertEquals(4.2, snap.tomMinC ?: 0.0, 1e-4)
        assertEquals(9.1, snap.tomMaxC ?: 0.0, 1e-4)
    }

    @Test
    fun `falls back to 24h yesterday curve min max when yest range fields omitted`() {
        val json = """
            {
              "schema_version": 1,
              "generated_ts_utc": 1766759520,
              "timezone": "UTC",
              "temp_c": 9.0,
              "curve_24h": {
                "points": [
                  {"ts_utc": 1, "label": "08", "temp_c": 9.0, "yest_c": 11.2, "precip_mm": 0.0, "is_forecast": false},
                  {"ts_utc": 2, "label": "09", "temp_c": 9.5, "yest_c": 14.8, "precip_mm": 0.0, "is_forecast": false}
                ]
              }
            }
        """.trimIndent()
        val snap = WeatherSnapshot.fromJson(json)
        assertEquals(11.2, snap.yestMinC ?: 0.0, 1e-4)
        assertEquals(14.8, snap.yestMaxC ?: 0.0, 1e-4)
        assertEquals("DEC 25", snap.yestLabel)
        assertEquals("DEC 26", snap.todayLabel)
        assertEquals("DEC 27", snap.tomLabel)
    }

    @Test
    fun `parses rich 7d 30d and 1y history payloads`() {
        val j24 = """
            {"schema_version":1,"window":"24h","points":[],"front_points":[
              {"ts_utc":100,"rel_h":0,"label":"09","temp_c":5.8,"dew_point_c":3.1,"pressure_hpa":1019.0,"wind_kmh":10.0,"gust_kmh":18.0,"cloud_pct":80,"precip_mm":0.0,"is_forecast":false}
            ],"phase_points":[
              {"rel_h":0,"temp_c":5.8,"pressure_hpa":1019.0,"is_forecast":false}
            ],"phase_cloud":[{"temp_c":6.0,"pressure_hpa":1013.0}],"synoptic_banner":{"text":"APPROACHING TROUGH","tone":"alert"},"summary":{"phase_ref_temp_c":6.2,"phase_ref_pres_hpa":1013.25}}
        """.trimIndent()
        val h24 = WeatherSnapshot.historyFromJson(j24, HistoryWindow.H24)
        assertEquals(1, h24.frontPoints.size)
        assertEquals(1, h24.phasePoints.size)
        assertEquals("alert", h24.synopticBannerTone)

        val j7 = """
            {"schema_version":1,"window":"7d","forecast_days":[
              {"day_key":"2026-12-26","label":"TOD","weather_code":61,"condition_label":"RAIN","temp_min":6.0,"temp_max":11.0,"precip_mm":5.2,"precip_prob_pct":80,"gust_max_kmh":38.0}
            ],"ribbon_3h":[{"rel_h":0,"temp_c":6.0,"dew_point_c":3.0,"pressure_hpa":1012.0,"precip_mm":0.2,"gust_kmh":22.0,"is_forecast":false}],"summary":{"hi_c":11.0,"hi_label":"TOD","lo_c":6.0,"lo_label":"TOD","precip_sum_mm":5.2,"wettest_label":"TOD","wettest_mm":5.2,"gust_max_kmh":38.0,"windiest_label":"TOD","ref_30d_p10_c":1.5,"ref_30d_p90_c":9.2}}
        """.trimIndent()
        val h7 = WeatherSnapshot.historyFromJson(j7, HistoryWindow.D7)
        assertEquals(1, h7.forecastDays.size)
        assertEquals(80, h7.forecastDays.first().precipProbPct)
        assertEquals(1, h7.ribbon3h.size)
        assertEquals(1.5, h7.summary.ref30dP10C ?: 0.0, 1e-4)

        val j30 = """
            {"schema_version":1,"window":"30d","bars":[{"day_key":"2026-12-01","label":"12-01","temp_min":1.0,"temp_mean":4.0,"temp_max":7.0,"precip_mm":1.2,"norm_c":5.0,"anom_c":-1.0,"cum_precip_mm":1.2}],"diurnal_30d":[
              {"hour":12,"p10_c":5.0,"mean_c":8.0,"p90_c":11.0,"today_c":10.2}
            ],"matrix_30x24":[[2.0,3.0]],"regime_stats":{"dry_streak_days":3,"wet_streak_days":0,"dp_dry_pct":70,"dp_comf_pct":25,"dp_muggy_pct":5,"median_dtr_c":3.4},"probe_bias_24h":[-0.4,null,0.6],"probe_health":{"battery_v":3.92,"rssi_dbm":-68,"coverage_pct":98.5},"summary":{"hi_c":15.0,"hi_date":"12-12","lo_c":-1.0,"lo_date":"12-20","wet_days":9,"pressure_min":992.0,"pressure_max":1029.0,"norm_sigma_c":3.1}}
        """.trimIndent()
        val h30 = WeatherSnapshot.historyFromJson(j30, HistoryWindow.D30)
        assertEquals(1, h30.diurnal30d.size)
        assertEquals(1, h30.matrix30x24.size)
        assertEquals(3, h30.regimeStats?.dryStreakDays)
        assertEquals(3.92, h30.probeHealth?.batteryV ?: 0.0, 1e-4)
        assertEquals("12-12", h30.summary.hiDate)

        val j1y = """
            {"schema_version":1,"window":"1y","bars":[],"monthly_precip":[
              {"month_key":"2026-08","label":"AUG","precip_mm":86.0,"mean_c":19.4}
            ],"summary":{"precip_sum_mm":720.0,"wettest_label":"AUG","wettest_mm":86.0}}
        """.trimIndent()
        val h1y = WeatherSnapshot.historyFromJson(j1y, HistoryWindow.Y1)
        assertEquals(1, h1y.monthlyPrecip.size)
        assertEquals("AUG", h1y.summary.wettestLabel)
    }

    @Test
    fun `parses localMonth from todayLabel`() {
        val base = DemoWeatherFactory.snapshot()
        assertEquals(12, base.copy(todayLabel = "DEC 27").localMonth)
        assertEquals(4, base.copy(todayLabel = "APR 05").localMonth)
        assertEquals(1, base.copy(todayLabel = "jan 01").localMonth)
    }

    @Test(expected = IllegalStateException::class)
    fun `rejects invalid JSON token`() {
        MiniJson.parse("{bad}")
    }

    @Test
    fun `demo factory populates all rich detail windows`() {
        for (win in HistoryWindow.values()) {
            val h = DemoWeatherFactory.history(win)
            assertEquals(SUPPORTED_SCHEMA_VERSION, h.schemaVersion)
            when (win) {
                HistoryWindow.H24 -> {
                    assertTrue(h.frontPoints.size >= 48)
                    assertTrue(h.phasePoints.isNotEmpty())
                }
                HistoryWindow.D7 -> {
                    assertEquals(7, h.forecastDays.size)
                    assertTrue(h.ribbon3h.isNotEmpty())
                }
                HistoryWindow.D30 -> {
                    assertEquals(30, h.matrix30x24.size)
                    assertTrue(h.regimeStats != null)
                }
                HistoryWindow.Y1 -> {
                    assertEquals(12, h.monthlyPrecip.size)
                    assertEquals(365, h.bars.size)
                }
            }
        }
    }
}
