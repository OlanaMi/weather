package com.weatherstation.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

const val SUPPORTED_SCHEMA_VERSION = 1

enum class PrecipKind {
    NONE,
    DRIZZLE,
    RAIN,
    STORM,
    SNOW
}

enum class HistoryWindow(val queryKey: String, val label: String) {
    H24("24h", "FRONT"),
    D7("7d", "WEEK"),
    D30("30d", "REGIME"),
    Y1("1y", "CLIMATE")
}

data class HourlyPoint(
    val tsUtc: Long,
    val label: String,
    val tempC: Double?,
    val yestC: Double?,
    val pressureHpa: Double?,
    val precipMm: Double,
    val isForecast: Boolean,
    val rhPct: Double? = null,
    val dewPointC: Double? = null,
    val windKmh: Double? = null,
    val gustKmh: Double? = null,
    val cloudPct: Int? = null,
    val relH: Int? = null
)

data class PhasePoint(
    val relH: Int,
    val tempC: Double,
    val pressureHpa: Double,
    val isForecast: Boolean
)

data class CloudDot(
    val tempC: Double,
    val pressureHpa: Double
)

data class RibbonPoint(
    val relH: Int,
    val tempC: Double?,
    val dewPointC: Double?,
    val pressureHpa: Double?,
    val precipMm: Double,
    val gustKmh: Double?,
    val isForecast: Boolean
)

data class RegimeStats(
    val dryStreakDays: Int,
    val wetStreakDays: Int,
    val dpDryPct: Int,
    val dpComfPct: Int,
    val dpMuggyPct: Int,
    val medianDtrC: Double?
)

data class ProbeHealth(
    val batteryV: Double?,
    val rssiDbm: Int?,
    val coveragePct: Double
)

data class DailyBar(
    val dayKey: String,
    val label: String,
    val tempMin: Double?,
    val tempMean: Double?,
    val tempMax: Double?,
    val precipMm: Double,
    val normC: Double? = null,
    val anomC: Double? = null,
    val cumPrecipMm: Double? = null
)

data class ForecastDay(
    val dayKey: String,
    val label: String,
    val weatherCode: Int,
    val conditionLabel: String,
    val tempMin: Double?,
    val tempMax: Double?,
    val precipMm: Double,
    val precipProbPct: Int,
    val gustMaxKmh: Double?
)

data class DiurnalHour(
    val hour: Int,
    val p10C: Double,
    val meanC: Double,
    val p90C: Double,
    val todayC: Double?
)

data class MonthlyPrecip(
    val monthKey: String,
    val label: String,
    val precipMm: Double,
    val meanC: Double?
)

data class HistorySummary(
    val hiC: Double?,
    val loC: Double?,
    val meanC: Double?,
    val precipSumMm: Double,
    val gustMaxKmh: Double?,
    val hdd18: Int,
    val cdd24: Int,
    val frostDays: Int,
    val hiDate: String? = null,
    val loDate: String? = null,
    val hiLabel: String? = null,
    val loLabel: String? = null,
    val wettestLabel: String? = null,
    val wettestMm: Double = 0.0,
    val windiestLabel: String? = null,
    val wetDays: Int = 0,
    val pressureMin: Double? = null,
    val pressureMax: Double? = null,
    val baroDelta24h: Double? = null,
    val windMeanKmh: Double? = null,
    val rhMin: Int? = null,
    val rhMax: Int? = null,
    val phaseRefTempC: Double? = null,
    val phaseRefPresHpa: Double? = null,
    val ref30dP10C: Double? = null,
    val ref30dP90C: Double? = null,
    val normSigmaC: Double? = null
)

data class HistoryPayload(
    val schemaVersion: Int,
    val window: HistoryWindow,
    val points24h: List<HourlyPoint>,
    val bars: List<DailyBar>,
    val summary: HistorySummary,
    val forecastDays: List<ForecastDay> = emptyList(),
    val diurnal30d: List<DiurnalHour> = emptyList(),
    val monthlyPrecip: List<MonthlyPrecip> = emptyList(),
    val frontPoints: List<HourlyPoint> = emptyList(),
    val phasePoints: List<PhasePoint> = emptyList(),
    val phaseCloud: List<CloudDot> = emptyList(),
    val synopticBannerText: String? = null,
    val synopticBannerTone: String? = null,
    val ribbon3h: List<RibbonPoint> = emptyList(),
    val matrix30x24: List<List<Double?>> = emptyList(),
    val regimeStats: RegimeStats? = null,
    val probeBias24h: List<Double?> = emptyList(),
    val probeHealth: ProbeHealth? = null
)

data class WeatherSnapshot(
    val schemaVersion: Int,
    val generatedTsUtc: Long,
    val localTime: String,
    val primarySource: String,       // "probe" | "api" | "demo"
    val probeAgeSec: Int?,
    val apiAgeSec: Int?,
    val tempC: Double,
    val feelsLikeC: Double,
    val dewPointC: Double,
    val yestDeltaC: Double?,
    val rhPct: Int,
    val pressureHpa: Double,
    val baroDelta3h: Double?,
    val baroArrow: String,           // "D" | "SE" | "E" | "NE" | "U"
    val windKmh: Double,
    val gustKmh: Double,
    val windDeg: Int,
    val windDir: String,
    val cloudPct: Int,
    val weatherCode: Int,
    val conditionLabel: String,
    val sunrise: String,
    val sunset: String,
    val sunFrac: Float,
    val isNight: Boolean,
    val dayLengthMin: Int,
    val daylightLeftMin: Int,
    val moonPhase: Float,
    val rainCue: String,
    val radar15m: List<Double>,
    val curve24h: List<HourlyPoint>,
    val summary24h: HistorySummary,
    val staleOverride: Boolean = false,
    val probeBiasC: Double? = null,
    val baroDelta24h: Double? = null,
    val baroTrendLabel: String = "STEADY",
    val daylightDeltaSec: Int? = null,
    val moonName: String = "MOON",
    val moonIllumPct: Int = 50,
    val radar6hTotalMm: Double = 0.0,
    val rainWindowText: String = "DRY NEXT 6H",
    val yestMinC: Double? = null,
    val yestMaxC: Double? = null,
    val yestLabel: String? = null,
    val todayLabel: String? = null,
    val tomMinC: Double? = null,
    val tomMaxC: Double? = null,
    val tomLabel: String? = null
) {
    val precipKind: PrecipKind
        get() = precipKindForWmo(weatherCode)

    val precipIntensity: Float
        get() = when (weatherCode) {
            51, 53, 55, 56, 57 -> 0.35f
            61, 80, 71 -> 0.55f
            63, 66, 73, 81 -> 0.78f
            65, 67, 75, 82, 95, 96, 99 -> 1.0f
            else -> if (radar15m.firstOrNull()?.let { it >= 0.1 } == true) 0.45f else 0f
        }

    val sourceBadge: String
        get() = when {
            staleOverride -> "STALE"
            primarySource == "demo" -> "DEMO"
            primarySource == "probe" -> {
                val mins = ((probeAgeSec ?: 0) / 60).coerceAtLeast(1)
                "PROBE ${mins}M"
            }
            else -> {
                val age = apiAgeSec ?: 0
                if (age >= 2_100) "STALE ${age / 60}M" else "API"
            }
        }

    val baroArrowGlyph: String
        get() = when (baroArrow) {
            "D" -> "↓"
            "SE" -> "↘"
            "U" -> "↑"
            "NE" -> "↗"
            else -> "→"
        }

    val isFoggy: Boolean
        get() = weatherCode == 45 || weatherCode == 48

    val snowCover: Float
        get() = if (precipKind == PrecipKind.SNOW || tempC <= 0.0 && precipIntensity > 0f) 0.9f else 0f

    val localMonth: Int
        get() {
            val prefix = todayLabel?.trim()?.take(3)?.uppercase(Locale.US)
            val idx = MONTH_ABBREVS.indexOf(prefix)
            if (idx >= 0) return idx + 1
            val cal = java.util.Calendar.getInstance()
            if (generatedTsUtc > 0L) cal.timeInMillis = generatedTsUtc * 1000L
            return cal.get(java.util.Calendar.MONTH) + 1
        }

    companion object {
        private val MONTH_ABBREVS = listOf(
            "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
            "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"
        )

        fun precipKindForWmo(code: Int): PrecipKind = when (code) {
            51, 53, 55, 56, 57 -> PrecipKind.DRIZZLE
            61, 63, 65, 66, 67, 80, 81, 82 -> PrecipKind.RAIN
            71, 73, 75, 77, 85, 86 -> PrecipKind.SNOW
            95, 96, 99 -> PrecipKind.STORM
            else -> PrecipKind.NONE
        }

        fun fromJson(json: String): WeatherSnapshot {
            val root = MiniJson.asObject(MiniJson.parse(json))
            val version = root.optInt("schema_version") ?: 0
            val curveObj = root.optObject("curve_24h")
            val points = parseHourlyPoints(curveObj?.optList("points"))
            val summary = parseSummary(curveObj?.optObject("summary"))
            val radar = root.optList("radar_15m")?.map { (it as? Number)?.toDouble() ?: 0.0 }
                ?: List(24) { 0.0 }
            val temp = root.optDouble("temp_c") ?: 0.0
            val mPhase = (root.optDouble("moon_phase") ?: 0.5).toFloat().coerceIn(0f, 1f)
            val yestCurveVals = points.mapNotNull { it.yestC }
            val yestMin = root.optDouble("yest_min_c") ?: yestCurveVals.minOrNull()
            val yestMax = root.optDouble("yest_max_c") ?: yestCurveVals.maxOrNull()
            val genTs = root.optLong("generated_ts_utc") ?: 0L
            val tzId = root.optString("timezone")
            val yestLabel = root.optString("yest_label") ?: if (genTs > 86400L) {
                val fmt = SimpleDateFormat("MMM dd", Locale.US)
                if (!tzId.isNullOrBlank()) fmt.timeZone = TimeZone.getTimeZone(tzId)
                fmt.format(Date((genTs - 86400L) * 1000L)).uppercase(Locale.US)
            } else null
            val todayLabel = root.optString("today_label") ?: if (genTs > 0L) {
                val fmt = SimpleDateFormat("MMM dd", Locale.US)
                if (!tzId.isNullOrBlank()) fmt.timeZone = TimeZone.getTimeZone(tzId)
                fmt.format(Date(genTs * 1000L)).uppercase(Locale.US)
            } else null
            val tomLabel = root.optString("tom_label") ?: if (genTs > 0L) {
                val fmt = SimpleDateFormat("MMM dd", Locale.US)
                if (!tzId.isNullOrBlank()) fmt.timeZone = TimeZone.getTimeZone(tzId)
                fmt.format(Date((genTs + 86400L) * 1000L)).uppercase(Locale.US)
            } else null
            return WeatherSnapshot(
                schemaVersion = version,
                generatedTsUtc = root.optLong("generated_ts_utc") ?: 0L,
                localTime = root.optString("local_time") ?: "--:--",
                primarySource = root.optString("primary_source") ?: "api",
                probeAgeSec = root.optInt("probe_age_sec"),
                apiAgeSec = root.optInt("api_age_sec"),
                tempC = temp,
                feelsLikeC = root.optDouble("feels_like_c") ?: temp,
                dewPointC = root.optDouble("dew_point_c") ?: temp,
                yestDeltaC = root.optDouble("yest_delta_c"),
                rhPct = root.optInt("rh_pct") ?: 0,
                pressureHpa = root.optDouble("pressure_hpa") ?: 1013.0,
                baroDelta3h = root.optDouble("baro_delta_3h"),
                baroArrow = root.optString("baro_arrow") ?: "E",
                windKmh = root.optDouble("wind_kmh") ?: 0.0,
                gustKmh = root.optDouble("gust_kmh") ?: 0.0,
                windDeg = root.optInt("wind_deg") ?: 0,
                windDir = root.optString("wind_dir") ?: "--",
                cloudPct = root.optInt("cloud_pct") ?: 0,
                weatherCode = root.optInt("weather_code") ?: 0,
                conditionLabel = root.optString("condition_label") ?: "CLOUDY",
                sunrise = root.optString("sunrise") ?: "06:30",
                sunset = root.optString("sunset") ?: "19:30",
                sunFrac = (root.optDouble("sun_frac") ?: 0.5).toFloat().coerceIn(0f, 1f),
                isNight = root.optBool("is_night") ?: false,
                dayLengthMin = root.optInt("day_length_min") ?: 720,
                daylightLeftMin = root.optInt("daylight_left_min") ?: 0,
                moonPhase = mPhase,
                rainCue = root.optString("rain_cue") ?: "DRY 6H+",
                radar15m = radar,
                curve24h = points,
                summary24h = summary,
                probeBiasC = root.optDouble("probe_bias_c"),
                baroDelta24h = root.optDouble("baro_delta_24h") ?: summary.baroDelta24h,
                baroTrendLabel = root.optString("baro_trend_label") ?: "STEADY",
                daylightDeltaSec = root.optInt("daylight_delta_sec"),
                moonName = root.optString("moon_name") ?: "MOON",
                moonIllumPct = root.optInt("moon_illum_pct")
                    ?: (50.0 * (1.0 - cos(2.0 * PI * mPhase))).roundToInt(),
                radar6hTotalMm = root.optDouble("radar_6h_total_mm") ?: radar.sum(),
                rainWindowText = root.optString("rain_window_text") ?: (root.optString("rain_cue") ?: "DRY NEXT 6H"),
                yestMinC = yestMin,
                yestMaxC = yestMax,
                yestLabel = yestLabel,
                todayLabel = todayLabel,
                tomMinC = root.optDouble("tom_min_c"),
                tomMaxC = root.optDouble("tom_max_c"),
                tomLabel = tomLabel
            )
        }

        fun historyFromJson(json: String, fallbackWindow: HistoryWindow): HistoryPayload {
            val root = MiniJson.asObject(MiniJson.parse(json))
            val version = root.optInt("schema_version") ?: 0
            val winKey = root.optString("window") ?: fallbackWindow.queryKey
            val win = HistoryWindow.values().firstOrNull { it.queryKey == winKey } ?: fallbackWindow
            val pts = parseHourlyPoints(root.optList("points"))
            val frontPts = parseHourlyPoints(root.optList("front_points"))
            val phasePts = parsePhasePoints(root.optList("phase_points"))
            val phaseCloud = parseCloudDots(root.optList("phase_cloud"))
            val bannerObj = root.optObject("synoptic_banner")
            val ribbon = parseRibbonPoints(root.optList("ribbon_3h"))
            val bars = parseDailyBars(root.optList("bars"))
            val summary = parseSummary(root.optObject("summary"))
            val fDays = parseForecastDays(root.optList("forecast_days"))
            val diurnal = parseDiurnalHours(root.optList("diurnal_30d"))
            val monthly = parseMonthlyPrecip(root.optList("monthly_precip"))
            val matrix = parseMatrix30x24(root.optList("matrix_30x24"))
            val regime = parseRegimeStats(root.optObject("regime_stats"))
            val probeBias = root.optList("probe_bias_24h")?.map { (it as? Number)?.toDouble() } ?: emptyList()
            val probeHealth = parseProbeHealth(root.optObject("probe_health"))
            return HistoryPayload(
                schemaVersion = version,
                window = win,
                points24h = pts,
                bars = bars,
                summary = summary,
                forecastDays = fDays,
                diurnal30d = diurnal,
                monthlyPrecip = monthly,
                frontPoints = frontPts,
                phasePoints = phasePts,
                phaseCloud = phaseCloud,
                synopticBannerText = bannerObj?.optString("text"),
                synopticBannerTone = bannerObj?.optString("tone"),
                ribbon3h = ribbon,
                matrix30x24 = matrix,
                regimeStats = regime,
                probeBias24h = probeBias,
                probeHealth = probeHealth
            )
        }

        private fun parseHourlyPoints(list: List<Any?>?): List<HourlyPoint> {
            if (list == null) return emptyList()
            return list.mapNotNull { item ->
                val o = item as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val m = o as Map<String, Any?>
                HourlyPoint(
                    tsUtc = m.optLong("ts_utc") ?: 0L,
                    label = m.optString("label") ?: "",
                    tempC = m.optDouble("temp_c"),
                    yestC = m.optDouble("yest_c"),
                    pressureHpa = m.optDouble("pressure_hpa"),
                    precipMm = m.optDouble("precip_mm") ?: 0.0,
                    isForecast = m.optBool("is_forecast") ?: false,
                    rhPct = m.optDouble("rh_pct"),
                    dewPointC = m.optDouble("dew_point_c"),
                    windKmh = m.optDouble("wind_kmh"),
                    gustKmh = m.optDouble("gust_kmh"),
                    cloudPct = m.optInt("cloud_pct"),
                    relH = m.optInt("rel_h")
                )
            }
        }

        private fun parsePhasePoints(list: List<Any?>?): List<PhasePoint> {
            if (list == null) return emptyList()
            return list.mapNotNull { item ->
                val o = item as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val m = o as Map<String, Any?>
                val t = m.optDouble("temp_c") ?: return@mapNotNull null
                val p = m.optDouble("pressure_hpa") ?: return@mapNotNull null
                PhasePoint(
                    relH = m.optInt("rel_h") ?: 0,
                    tempC = t,
                    pressureHpa = p,
                    isForecast = m.optBool("is_forecast") ?: false
                )
            }
        }

        private fun parseCloudDots(list: List<Any?>?): List<CloudDot> {
            if (list == null) return emptyList()
            return list.mapNotNull { item ->
                val o = item as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val m = o as Map<String, Any?>
                val t = m.optDouble("temp_c") ?: return@mapNotNull null
                val p = m.optDouble("pressure_hpa") ?: return@mapNotNull null
                CloudDot(t, p)
            }
        }

        private fun parseRibbonPoints(list: List<Any?>?): List<RibbonPoint> {
            if (list == null) return emptyList()
            return list.mapNotNull { item ->
                val o = item as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val m = o as Map<String, Any?>
                RibbonPoint(
                    relH = m.optInt("rel_h") ?: 0,
                    tempC = m.optDouble("temp_c"),
                    dewPointC = m.optDouble("dew_point_c"),
                    pressureHpa = m.optDouble("pressure_hpa"),
                    precipMm = m.optDouble("precip_mm") ?: 0.0,
                    gustKmh = m.optDouble("gust_kmh"),
                    isForecast = m.optBool("is_forecast") ?: false
                )
            }
        }

        private fun parseMatrix30x24(list: List<Any?>?): List<List<Double?>> {
            if (list == null) return emptyList()
            return list.mapNotNull { row ->
                val r = row as? List<*> ?: return@mapNotNull null
                r.map { (it as? Number)?.toDouble() }
            }
        }

        private fun parseRegimeStats(o: Map<String, Any?>?): RegimeStats? {
            if (o == null) return null
            return RegimeStats(
                dryStreakDays = o.optInt("dry_streak_days") ?: 0,
                wetStreakDays = o.optInt("wet_streak_days") ?: 0,
                dpDryPct = o.optInt("dp_dry_pct") ?: 0,
                dpComfPct = o.optInt("dp_comf_pct") ?: 0,
                dpMuggyPct = o.optInt("dp_muggy_pct") ?: 0,
                medianDtrC = o.optDouble("median_dtr_c")
            )
        }

        private fun parseProbeHealth(o: Map<String, Any?>?): ProbeHealth? {
            if (o == null) return null
            return ProbeHealth(
                batteryV = o.optDouble("battery_v"),
                rssiDbm = o.optInt("rssi_dbm"),
                coveragePct = o.optDouble("coverage_pct") ?: 0.0
            )
        }

        private fun parseDailyBars(list: List<Any?>?): List<DailyBar> {
            if (list == null) return emptyList()
            return list.mapNotNull { item ->
                val o = item as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val m = o as Map<String, Any?>
                DailyBar(
                    dayKey = m.optString("day_key") ?: "",
                    label = m.optString("label") ?: "",
                    tempMin = m.optDouble("temp_min"),
                    tempMean = m.optDouble("temp_mean"),
                    tempMax = m.optDouble("temp_max"),
                    precipMm = m.optDouble("precip_mm") ?: 0.0,
                    normC = m.optDouble("norm_c"),
                    anomC = m.optDouble("anom_c"),
                    cumPrecipMm = m.optDouble("cum_precip_mm")
                )
            }
        }

        private fun parseForecastDays(list: List<Any?>?): List<ForecastDay> {
            if (list == null) return emptyList()
            return list.mapNotNull { item ->
                val o = item as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val m = o as Map<String, Any?>
                ForecastDay(
                    dayKey = m.optString("day_key") ?: "",
                    label = m.optString("label") ?: "",
                    weatherCode = m.optInt("weather_code") ?: 0,
                    conditionLabel = m.optString("condition_label") ?: "CLOUDY",
                    tempMin = m.optDouble("temp_min"),
                    tempMax = m.optDouble("temp_max"),
                    precipMm = m.optDouble("precip_mm") ?: 0.0,
                    precipProbPct = m.optInt("precip_prob_pct") ?: 0,
                    gustMaxKmh = m.optDouble("gust_max_kmh")
                )
            }
        }

        private fun parseDiurnalHours(list: List<Any?>?): List<DiurnalHour> {
            if (list == null) return emptyList()
            return list.mapNotNull { item ->
                val o = item as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val m = o as Map<String, Any?>
                val p10 = m.optDouble("p10_c") ?: return@mapNotNull null
                val mean = m.optDouble("mean_c") ?: return@mapNotNull null
                val p90 = m.optDouble("p90_c") ?: return@mapNotNull null
                DiurnalHour(
                    hour = m.optInt("hour") ?: 0,
                    p10C = p10,
                    meanC = mean,
                    p90C = p90,
                    todayC = m.optDouble("today_c")
                )
            }
        }

        private fun parseMonthlyPrecip(list: List<Any?>?): List<MonthlyPrecip> {
            if (list == null) return emptyList()
            return list.mapNotNull { item ->
                val o = item as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val m = o as Map<String, Any?>
                MonthlyPrecip(
                    monthKey = m.optString("month_key") ?: "",
                    label = m.optString("label") ?: "",
                    precipMm = m.optDouble("precip_mm") ?: 0.0,
                    meanC = m.optDouble("mean_c")
                )
            }
        }

        private fun parseSummary(o: Map<String, Any?>?): HistorySummary = HistorySummary(
            hiC = o?.optDouble("hi_c"),
            loC = o?.optDouble("lo_c"),
            meanC = o?.optDouble("mean_c"),
            precipSumMm = o?.optDouble("precip_sum_mm") ?: 0.0,
            gustMaxKmh = o?.optDouble("gust_max_kmh"),
            hdd18 = (o?.optDouble("hdd_18") ?: 0.0).roundToInt(),
            cdd24 = (o?.optDouble("cdd_24") ?: 0.0).roundToInt(),
            frostDays = o?.optInt("frost_days") ?: 0,
            hiDate = o?.optString("hi_date"),
            loDate = o?.optString("lo_date"),
            hiLabel = o?.optString("hi_label"),
            loLabel = o?.optString("lo_label"),
            wettestLabel = o?.optString("wettest_label"),
            wettestMm = o?.optDouble("wettest_mm") ?: 0.0,
            windiestLabel = o?.optString("windiest_label"),
            wetDays = o?.optInt("wet_days") ?: 0,
            pressureMin = o?.optDouble("pressure_min"),
            pressureMax = o?.optDouble("pressure_max"),
            baroDelta24h = o?.optDouble("baro_delta_24h"),
            windMeanKmh = o?.optDouble("wind_mean_kmh"),
            rhMin = o?.optInt("rh_min"),
            rhMax = o?.optInt("rh_max"),
            phaseRefTempC = o?.optDouble("phase_ref_temp_c"),
            phaseRefPresHpa = o?.optDouble("phase_ref_pres_hpa"),
            ref30dP10C = o?.optDouble("ref_30d_p10_c"),
            ref30dP90C = o?.optDouble("ref_30d_p90_c"),
            normSigmaC = o?.optDouble("norm_sigma_c")
        )
    }
}

/**
 * Deterministic fallback data populating every rich Detail chart out of the box.
 */
object DemoWeatherFactory {
    fun snapshot(): WeatherSnapshot {
        val points = (0..24).map { i ->
            val hour = (6 + i) % 24
            val wave = sin(((hour - 8) / 24.0) * PI * 2.0)
            val t = 10.6 + wave * 2.7
            val yest = t + 3.1
            val pres = 1012.0 - i * 0.36 + sin(i * 0.45) * 0.9
            val prcp = if (i in 6..13) 0.3 + ((i % 3) * 0.25) else if (i == 3) 0.2 else 0.0
            val rh = (74.0 - wave * 12.0 + if (prcp > 0.0) 12.0 else 0.0).coerceIn(35.0, 98.0)
            val dp = t - ((100.0 - rh) / 5.0)
            val wind = (16.0 + sin(i * 0.38) * 6.0 + if (i in 7..12) 5.0 else 0.0).coerceAtLeast(4.0)
            val gust = wind * 1.55
            val cloud = (68 + (sin(i * 0.4) * 28.0).roundToInt()).coerceIn(5, 100)
            HourlyPoint(
                tsUtc = hour * 3600L,
                label = hour.toString().padStart(2, '0'),
                tempC = if (i == 8) 11.4 else t,
                yestC = yest,
                pressureHpa = pres,
                precipMm = prcp,
                isForecast = i > 8,
                rhPct = rh,
                dewPointC = dp,
                windKmh = wind,
                gustKmh = gust,
                cloudPct = cloud
            )
        }
        val radar = listOf(
            0.2, 0.4, 0.7, 1.1, 0.9, 0.6, 0.4, 0.3,
            0.1, 0.1, 0.0, 0.0, 0.0, 0.2, 0.5, 0.8,
            0.5, 0.2, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0
        )
        return WeatherSnapshot(
            schemaVersion = SUPPORTED_SCHEMA_VERSION,
            generatedTsUtc = 1766759520L,
            localTime = "14:32",
            primarySource = "demo",
            probeAgeSec = null,
            apiAgeSec = null,
            tempC = 11.4,
            feelsLikeC = 8.2,
            dewPointC = 8.4,
            yestDeltaC = -3.2,
            rhPct = 82,
            pressureHpa = 1004.2,
            baroDelta3h = -3.1,
            baroArrow = "D",
            windKmh = 24.0,
            gustKmh = 38.0,
            windDeg = 248,
            windDir = "WSW",
            cloudPct = 92,
            weatherCode = 61,
            conditionLabel = "RAIN",
            sunrise = "07:54",
            sunset = "16:31",
            sunFrac = 0.76f,
            isNight = false,
            dayLengthMin = 517,
            daylightLeftMin = 119,
            moonPhase = 0.21f,
            rainCue = "RAIN NOW",
            radar15m = radar,
            curve24h = points,
            summary24h = HistorySummary(
                hiC = 13.3, loC = 7.9, meanC = 10.6, precipSumMm = 4.9, gustMaxKmh = 38.0,
                hdd18 = 7, cdd24 = 0, frostDays = 0,
                pressureMin = 1003.4, pressureMax = 1012.2, baroDelta24h = -7.8,
                windMeanKmh = 18.4, rhMin = 62, rhMax = 94
            ),
            probeBiasC = 0.3,
            baroDelta24h = -7.8,
            baroTrendLabel = "FALLING FAST",
            daylightDeltaSec = 78,
            moonName = "WAX CRES",
            moonIllumPct = 36,
            radar6hTotalMm = 6.5,
            rainWindowText = "CLEARS +2H30M",
            yestMinC = 11.0,
            yestMaxC = 16.4,
            yestLabel = "DEC 25",
            todayLabel = "DEC 26",
            tomMinC = 4.1,
            tomMaxC = 8.9,
            tomLabel = "DEC 27"
        )
    }

    fun history(window: HistoryWindow): HistoryPayload {
        val snap = snapshot()
        if (window == HistoryWindow.H24) {
            val frontPts = (-12..48).map { rel ->
                val hr = ((9 + rel) % 24 + 24) % 24
                val trough = kotlin.math.exp(-((rel - 14.0) / 11.0) * ((rel - 14.0) / 11.0))
                val postDrop = if (rel > 12) minOf(1.0, (rel - 12.0) / 14.0) * 5.2 else 0.0
                val pres = 1020.0 - 22.8 * trough + if (rel < 0) -rel * 0.35 else if (rel > 22) (rel - 22) * 0.25 else 0.0
                val t = 6.2 - cos((hr - 3) / 24.0 * PI * 2.0) * 2.1 + 1.8 * kotlin.math.exp(-((rel - 8.0) / 9.0) * ((rel - 8.0) / 9.0)) - postDrop
                val cloud = (72 + 28 * trough - if (rel > 28) 55 * minOf(1.0, (rel - 28.0) / 18.0) else 0.0).roundToInt().coerceIn(10, 100)
                val rain = if (rel in 4..19) (1.8 * kotlin.math.exp(-((rel - 12.0) / 4.2) * ((rel - 12.0) / 4.2))).coerceAtLeast(0.0) else 0.0
                val wind = 9.0 + 18.0 * trough + if (rel in 12..26) 4.0 else 0.0
                val gust = wind * (1.48 + 0.28 * trough)
                HourlyPoint(
                    tsUtc = rel * 3600L,
                    label = hr.toString().padStart(2, '0'),
                    tempC = t,
                    yestC = t + 2.0,
                    pressureHpa = pres,
                    precipMm = rain,
                    isForecast = rel > 0,
                    rhPct = if (rain > 0.1) 92.0 else 76.0,
                    dewPointC = t - if (rain > 0.1) 0.9 else 3.2,
                    windKmh = wind,
                    gustKmh = gust,
                    cloudPct = cloud,
                    relH = rel
                )
            }
            val phasePts = (-48..48 step 3).map { rel ->
                val trough = kotlin.math.exp(-((rel - 14.0) / 12.0) * ((rel - 14.0) / 12.0))
                val postDrop = if (rel > 12) minOf(1.0, (rel - 12.0) / 16.0) * 5.0 else 0.0
                PhasePoint(
                    relH = rel,
                    tempC = 6.2 + sin(rel * 0.15) * 1.8 - postDrop,
                    pressureHpa = 1020.0 - 22.0 * trough + if (rel > 24) (rel - 24) * 0.2 else 0.0,
                    isForecast = rel > 0
                )
            }
            val cloud = (0 until 72).map { i ->
                CloudDot(tempC = 5.5 + sin(i * 0.7) * 4.5 + cos(i * 0.3) * 2.0, pressureHpa = 1013.0 + cos(i * 0.5) * 13.0)
            }
            return HistoryPayload(
                schemaVersion = SUPPORTED_SCHEMA_VERSION,
                window = window,
                points24h = snap.curve24h,
                bars = emptyList(),
                summary = snap.summary24h.copy(phaseRefTempC = 6.0, phaseRefPresHpa = 1013.25),
                frontPoints = frontPts,
                phasePoints = phasePts,
                phaseCloud = cloud,
                synopticBannerText = "APPROACHING TROUGH · MIN 997 HPA +14H · RAIN +4H",
                synopticBannerTone = "alert"
            )
        }
        val fDays = listOf(
            ForecastDay("2026-12-26", "TOD", 61, "RAIN", 6.2, 11.4, 5.2, 85, 38.0),
            ForecastDay("2026-12-27", "SUN", 3, "OVERCAST", 4.1, 8.9, 0.4, 25, 24.0),
            ForecastDay("2026-12-28", "MON", 0, "CLEAR", 1.2, 7.6, 0.0, 5, 16.0),
            ForecastDay("2026-12-29", "TUE", 2, "CLOUDY", 2.0, 9.1, 0.0, 15, 21.0),
            ForecastDay("2026-12-30", "WED", 71, "SNOW", -2.4, 1.8, 3.8, 75, 34.0),
            ForecastDay("2026-12-31", "THU", 63, "RAIN", 1.5, 6.4, 8.4, 90, 52.0),
            ForecastDay("2027-01-01", "FRI", 1, "CLEAR", 0.3, 6.9, 0.0, 10, 18.0)
        )
        if (window == HistoryWindow.D7) {
            val bars = fDays.map {
                DailyBar(it.dayKey, it.label, it.tempMin, ((it.tempMin ?: 0.0) + (it.tempMax ?: 0.0)) * 0.5, it.tempMax, it.precipMm)
            }
            val ribbon = (-48..168 step 3).map { relH ->
                val d = relH / 24.0
                val t1 = kotlin.math.exp(-((relH - 14.0) / 12.0) * ((relH - 14.0) / 12.0))
                val t2 = kotlin.math.exp(-((d - 5.1) / 0.7) * ((d - 5.1) / 0.7))
                val t = 6.2 + sin(d * 1.15) * 3.8 - 4.2 * kotlin.math.exp(-((d - 4.3) / 1.1) * ((d - 4.3) / 1.1)) - cos(((9 + relH) - 3) / 24.0 * PI * 2.0) * 1.7
                val pr = (if (t1 > 0.45) t1 * 2.2 else 0.0) + (if (t2 > 0.5) t2 * 2.8 else 0.0)
                RibbonPoint(
                    relH = relH,
                    tempC = t,
                    dewPointC = t - if (pr > 0.2) 1.0 else 3.2,
                    pressureHpa = 1018.0 - 21.0 * t1 + 11.0 * kotlin.math.exp(-((d - 2.6) / 1.1) * ((d - 2.6) / 1.1)) - 17.0 * t2,
                    precipMm = pr,
                    gustKmh = 14.0 + 26.0 * t1 + 32.0 * t2,
                    isForecast = relH > 0
                )
            }
            return HistoryPayload(
                schemaVersion = SUPPORTED_SCHEMA_VERSION,
                window = window,
                points24h = emptyList(),
                bars = bars,
                forecastDays = fDays,
                ribbon3h = ribbon,
                summary = HistorySummary(
                    hiC = 11.4, loC = -2.4, meanC = 4.6, precipSumMm = 17.8, gustMaxKmh = 52.0,
                    hdd18 = 94, cdd24 = 0, frostDays = 1,
                    hiLabel = "TOD", loLabel = "WED", wettestLabel = "THU", wettestMm = 8.4,
                    windiestLabel = "THU", wetDays = 3,
                    ref30dP10C = 1.0, ref30dP90C = 9.0
                )
            )
        }

        val count = if (window == HistoryWindow.D30) 30 else 365
        var cumP = 0.0
        val matrix = if (window == HistoryWindow.D30) {
            (0 until 30).map { d ->
                val base = when {
                    d < 7 -> 8.4
                    d < 14 -> 5.2
                    d < 20 -> 7.1
                    d < 26 -> -1.6
                    else -> 5.2
                }
                val dtr = if (d in 7..13) 6.2 else if (d in 20..25) 3.8 else 1.8
                (0 until 24).map { hr -> base - cos((hr - 3) / 24.0 * PI * 2.0) * (dtr * 0.55) }
            }
        } else emptyList()

        val bars = (0 until count).map { i ->
            val norm = if (window == HistoryWindow.Y1) 10.6 - 9.2 * cos(((i - 15) / 365.25) * PI * 2.0) else 5.8 - i * 0.06
            val syn = sin(i * 0.52) * 3.0 + cos(i * 0.19) * 1.6
            val dtr = if (window == HistoryWindow.D30 && i in 7..13) 6.2 else 4.2
            val mean = norm + syn
            val lo = mean - dtr * 0.5
            val hi = mean + dtr * 0.5
            val prcp = if ((i * 5) % 4 == 0) 1.8 + ((i * 3) % 5) * 1.1 else 0.0
            cumP += prcp
            DailyBar(
                dayKey = "2026-${((i / 30) % 12 + 1).toString().padStart(2, '0')}-${(i % 28 + 1).toString().padStart(2, '0')}",
                label = if (window == HistoryWindow.D30) (i + 1).toString() else ((i * 12) / count + 1).toString().padStart(2, '0'),
                tempMin = lo,
                tempMean = mean,
                tempMax = hi,
                precipMm = prcp,
                normC = norm,
                anomC = mean - norm,
                cumPrecipMm = cumP
            )
        }
        val diurnal = (0 until 24).map { h ->
            val wave = sin(((h - 8) / 24.0) * PI * 2.0)
            val mean = 8.2 + wave * 3.4
            DiurnalHour(hour = h, p10C = mean - 3.0, meanC = mean, p90C = mean + 3.2, todayC = if (h <= 15) 10.6 + wave * 2.7 else null)
        }
        val months = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
        val mPrcpVals = listOf(48.0, 39.0, 44.0, 52.0, 61.0, 74.0, 68.0, 86.0, 58.0, 64.0, 72.0, 55.0)
        val monthly = months.mapIndexed { i, lbl ->
            MonthlyPrecip("2026-${(i + 1).toString().padStart(2, '0')}", lbl, mPrcpVals[i], 3.0 + sin((i - 3) * 0.52) * 12.0)
        }
        val hi = bars.mapNotNull { it.tempMax }.maxOrNull()
        val lo = bars.mapNotNull { it.tempMin }.minOrNull()
        val mean = bars.mapNotNull { it.tempMean }.average().takeIf { it.isFinite() }
        val prcpSum = if (window == HistoryWindow.Y1) mPrcpVals.sum() else bars.sumOf { it.precipMm }
        return HistoryPayload(
            schemaVersion = SUPPORTED_SCHEMA_VERSION,
            window = window,
            points24h = emptyList(),
            bars = bars,
            diurnal30d = if (window == HistoryWindow.D30) diurnal else emptyList(),
            monthlyPrecip = if (window == HistoryWindow.Y1) monthly else emptyList(),
            matrix30x24 = matrix,
            regimeStats = if (window == HistoryWindow.D30) RegimeStats(4, 0, 68, 27, 5, 3.4) else null,
            summary = HistorySummary(
                hiC = hi,
                loC = lo,
                meanC = mean,
                precipSumMm = prcpSum,
                gustMaxKmh = if (window == HistoryWindow.D30) 58.0 else 79.0,
                hdd18 = if (window == HistoryWindow.Y1) 2480 else 246,
                cdd24 = if (window == HistoryWindow.Y1) 94 else 0,
                frostDays = if (window == HistoryWindow.Y1) 42 else 2,
                hiDate = if (window == HistoryWindow.Y1) "07-19" else "12-12",
                loDate = if (window == HistoryWindow.Y1) "01-14" else "12-21",
                wettestLabel = if (window == HistoryWindow.Y1) "AUG" else null,
                wettestMm = if (window == HistoryWindow.Y1) 86.0 else 0.0,
                wetDays = if (window == HistoryWindow.Y1) 128 else 11,
                pressureMin = 989.0,
                pressureMax = 1031.0,
                normSigmaC = 3.2
            )
        )
    }
}
