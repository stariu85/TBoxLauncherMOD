package vad.dashing.tbox.assistant

import android.content.Context
import android.location.Geocoder
import android.util.Log
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.SharedHttpClient
import vad.dashing.tbox.ui.launcher.resolveLastKnownGpsCoordinates

internal data class AssistantCityInfo(
    val city: String,
    val region: String = "",
    val country: String = "",
)

internal data class AssistantWeatherInfo(
    val tempC: Double,
    val feelsLikeC: Double? = null,
    val humidityPct: Int? = null,
    val windKmh: Double? = null,
    val weatherCode: Int = -1,
    val maxTempC: Double? = null,
    val minTempC: Double? = null,
    val precipProbPct: Int? = null,
    val tomorrowWeatherCode: Int = -1,
    val tomorrowMaxTempC: Double? = null,
    val tomorrowMinTempC: Double? = null,
    val tomorrowPrecipProbPct: Int? = null,
    val city: String = "",
)

/**
 * Provides reverse-geocoded city name, live weather via Open-Meteo (no API key required),
 * and current date/time/location/weather context for cloud fallback queries.
 * Uses Android 9 (API 28) compatible Geocoder with Nominatim fallback for head units
 * without Google Play Services.
 */
internal object AssistantLocationWeatherProvider {
    private const val TAG = "AssistantLocWeather"
    private const val USER_AGENT = "TBoxLauncher/1.0 (Android; Jetour Dashing)"
    private const val CONNECT_TIMEOUT_SEC = 4L
    private const val READ_TIMEOUT_SEC = 6L
    private const val CITY_CACHE_TTL_MS = 5 * 60 * 1000L
    private const val WEATHER_CACHE_TTL_MS = 10 * 60 * 1000L
    private const val CITY_COORD_EPS = 0.01 // ~1 km
    private const val WEATHER_COORD_EPS = 0.02 // ~2 km

    private val httpClient by lazy {
        SharedHttpClient.client.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .build()
    }

    private data class CachedCity(
        val lat: Double,
        val lon: Double,
        val lang: String,
        val timestampMs: Long,
        val info: AssistantCityInfo,
    )

    private data class CachedWeather(
        val lat: Double,
        val lon: Double,
        val timestampMs: Long,
        val info: AssistantWeatherInfo,
    )

    @Volatile
    private var cachedCity: CachedCity? = null

    @Volatile
    private var cachedWeather: CachedWeather? = null

    suspend fun answerCity(
        context: Context,
        isRussian: Boolean = isDefaultRussian(),
    ): String {
        val coords = withContext(Dispatchers.IO) { resolveLastKnownGpsCoordinates(context) }
        if (coords == null) {
            return if (isRussian) {
                "Не удалось определить координаты автомобиля."
            } else {
                "Unable to determine vehicle GPS coordinates."
            }
        }
        val lang = if (isRussian) "ru" else "en"
        val info = getCityInfo(context, coords.first, coords.second, lang)
        return formatCityReply(info, isRussian)
    }

    suspend fun answerWeather(
        context: Context,
        tomorrow: Boolean = false,
        isRussian: Boolean = isDefaultRussian(),
    ): String = coroutineScope {
        val coords = withContext(Dispatchers.IO) { resolveLastKnownGpsCoordinates(context) }
        val outsideTemp = CanDataRepository.outsideTemperature.value
        if (coords == null) {
            return@coroutineScope formatWeatherFallbackReply(outsideTemp, isRussian, missingGps = true)
        }
        val lang = if (isRussian) "ru" else "en"
        val cityDeferred = async { getCityInfo(context, coords.first, coords.second, lang) }
        val weatherDeferred = async { getWeatherInfo(coords.first, coords.second) }
        val weather = weatherDeferred.await()
        val city = cityDeferred.await()?.city.orEmpty()
        if (weather == null) {
            return@coroutineScope formatWeatherFallbackReply(outsideTemp, isRussian, missingGps = false)
        }
        if (tomorrow) {
            formatTomorrowWeatherReply(weather.copy(city = city), isRussian)
        } else {
            formatWeatherReply(weather.copy(city = city), isRussian)
        }
    }

    /**
     * Enriches the base vehicle snapshot with current date/time, and with city/weather
     * from cache or live fetch when relevant to the user's question.
     */
    suspend fun buildCloudContext(
        context: Context,
        query: String,
        baseVehicleSnapshot: String,
    ): String {
        val isRussian = AssistantSpeechNormalizer.detectLanguage(query, defaultLang = defaultLang()) == "ru"
        val lang = if (isRussian) "ru" else "en"
        val nowMs = System.currentTimeMillis()
        val dateLocale = if (isRussian) Locale.forLanguageTag("ru-RU") else Locale.US
        val dateText = runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm, EEEE", dateLocale).format(Date(nowMs))
        }.getOrDefault("")

        val needLocation = shouldIncludeLocationContext(query)
        val needWeather = shouldIncludeWeatherContext(query)
        val coords = withContext(Dispatchers.IO) { resolveLastKnownGpsCoordinates(context) }

        val cityInfo: AssistantCityInfo? = if (coords != null) {
            val freshCached = cachedCity?.takeIf {
                it.lang == lang &&
                    nowMs - it.timestampMs < CITY_CACHE_TTL_MS &&
                    isNearCoords(it.lat, it.lon, coords.first, coords.second, CITY_COORD_EPS)
            }?.info
            freshCached ?: if (needLocation || needWeather) {
                getCityInfo(context, coords.first, coords.second, lang)
            } else {
                cachedCity?.takeIf { it.lang == lang }?.info
            }
        } else {
            null
        }

        val weatherInfo: AssistantWeatherInfo? = if (coords != null) {
            val freshCached = cachedWeather?.takeIf {
                nowMs - it.timestampMs < WEATHER_CACHE_TTL_MS &&
                    isNearCoords(it.lat, it.lon, coords.first, coords.second, WEATHER_COORD_EPS)
            }?.info
            freshCached ?: if (needWeather) {
                getWeatherInfo(coords.first, coords.second)
            } else {
                null
            }
        } else {
            null
        }

        return buildString {
            if (dateText.isNotEmpty()) {
                append(if (isRussian) "Дата и время: " else "Date/time: ")
                append(dateText)
                append(". ")
            }
            if (cityInfo != null && cityInfo.city.isNotBlank()) {
                append(if (isRussian) "Город: " else "City: ")
                append(cityInfo.city)
                if (cityInfo.region.isNotBlank() && !cityInfo.region.equals(cityInfo.city, ignoreCase = true)) {
                    append(", ")
                    append(cityInfo.region)
                }
                append(". ")
            }
            if (weatherInfo != null) {
                val desc = describeWmoCode(weatherInfo.weatherCode, isRussian)
                val temp = weatherInfo.tempC.roundToInt()
                append(if (isRussian) "Погода: " else "Weather: ")
                append("$temp°C")
                if (desc.isNotBlank()) {
                    append(", ")
                    append(desc)
                }
                append(". ")
            }
            val base = baseVehicleSnapshot.trim()
            if (base.isNotEmpty()) {
                append(if (isRussian) "Авто: " else "Vehicle: ")
                append(base)
            }
        }.trim()
    }

    private suspend fun getCityInfo(
        context: Context,
        lat: Double,
        lon: Double,
        lang: String,
    ): AssistantCityInfo? {
        val now = System.currentTimeMillis()
        cachedCity?.let { cached ->
            if (cached.lang == lang &&
                now - cached.timestampMs < CITY_CACHE_TTL_MS &&
                isNearCoords(cached.lat, cached.lon, lat, lon, CITY_COORD_EPS)
            ) {
                return cached.info
            }
        }

        val resolved = withContext(Dispatchers.IO) {
            fetchCityFromAndroidGeocoder(context, lat, lon, lang)
                ?: fetchCityFromNominatim(lat, lon, lang)
        }
        if (resolved != null && resolved.city.isNotBlank()) {
            cachedCity = CachedCity(lat = lat, lon = lon, lang = lang, timestampMs = now, info = resolved)
            DclLogRecorder.log("Assistant", "City resolved: ${resolved.city} (${resolved.region})")
        }
        return resolved
    }

    @Suppress("DEPRECATION")
    private fun fetchCityFromAndroidGeocoder(
        context: Context,
        lat: Double,
        lon: Double,
        lang: String,
    ): AssistantCityInfo? {
        if (!Geocoder.isPresent()) return null
        return runCatching {
            val locale = if (lang == "ru") Locale.forLanguageTag("ru-RU") else Locale.US
            val addresses = Geocoder(context.applicationContext, locale).getFromLocation(lat, lon, 1)
            val addr = addresses?.firstOrNull() ?: return@runCatching null
            val city = listOfNotNull(addr.locality, addr.subAdminArea, addr.adminArea)
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                ?: return@runCatching null
            val region = addr.adminArea?.trim().orEmpty().takeUnless { it.equals(city, ignoreCase = true) }.orEmpty()
            val country = addr.countryName?.trim().orEmpty()
            AssistantCityInfo(city = city, region = region, country = country)
        }.onFailure { e ->
            Log.d(TAG, "Android Geocoder failed: ${e.message}")
        }.getOrNull()
    }

    private fun fetchCityFromNominatim(
        lat: Double,
        lon: Double,
        lang: String,
    ): AssistantCityInfo? {
        val latStr = String.format(Locale.US, "%.5f", lat)
        val lonStr = String.format(Locale.US, "%.5f", lon)
        val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$latStr&lon=$lonStr&zoom=10&accept-language=$lang"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Nominatim HTTP ${response.code}")
                    return null
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return null
                val json = JSONObject(body)
                val address = json.optJSONObject("address") ?: return null
                val city = listOf("city", "town", "village", "municipality", "county", "state")
                    .map { address.optString(it).trim() }
                    .firstOrNull { it.isNotEmpty() }
                    ?: return null
                val region = address.optString("state").trim()
                    .takeUnless { it.equals(city, ignoreCase = true) }
                    .orEmpty()
                val country = address.optString("country").trim()
                AssistantCityInfo(city = city, region = region, country = country)
            }
        } catch (e: IOException) {
            Log.w(TAG, "Nominatim IO error: ${e.message}")
            null
        } catch (e: Exception) {
            Log.w(TAG, "Nominatim parse error: ${e.message}")
            null
        }
    }

    private suspend fun getWeatherInfo(
        lat: Double,
        lon: Double,
    ): AssistantWeatherInfo? {
        val now = System.currentTimeMillis()
        cachedWeather?.let { cached ->
            if (now - cached.timestampMs < WEATHER_CACHE_TTL_MS &&
                isNearCoords(cached.lat, cached.lon, lat, lon, WEATHER_COORD_EPS)
            ) {
                return cached.info
            }
        }
        val fetched = withContext(Dispatchers.IO) { fetchWeatherFromOpenMeteo(lat, lon) }
        if (fetched != null) {
            cachedWeather = CachedWeather(lat = lat, lon = lon, timestampMs = now, info = fetched)
            DclLogRecorder.log(
                "Assistant",
                "Weather fetched: temp=${fetched.tempC}C code=${fetched.weatherCode} wind=${fetched.windKmh}km/h",
            )
        }
        return fetched
    }

    private fun fetchWeatherFromOpenMeteo(lat: Double, lon: Double): AssistantWeatherInfo? {
        val latStr = String.format(Locale.US, "%.4f", lat)
        val lonStr = String.format(Locale.US, "%.4f", lon)
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$latStr&longitude=$lonStr" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=auto&forecast_days=2"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Open-Meteo HTTP ${response.code}")
                    return null
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return null
                val json = JSONObject(body)
                val current = json.optJSONObject("current") ?: return null
                if (!current.has("temperature_2m") || current.isNull("temperature_2m")) return null
                val daily = json.optJSONObject("daily")
                AssistantWeatherInfo(
                    tempC = current.getDouble("temperature_2m"),
                    feelsLikeC = current.optDoubleOrNull("apparent_temperature"),
                    humidityPct = current.optIntOrNull("relative_humidity_2m"),
                    windKmh = current.optDoubleOrNull("wind_speed_10m"),
                    weatherCode = current.optInt("weather_code", -1),
                    maxTempC = daily?.optJSONArray("temperature_2m_max")?.optDoubleOrNull(0),
                    minTempC = daily?.optJSONArray("temperature_2m_min")?.optDoubleOrNull(0),
                    precipProbPct = daily?.optJSONArray("precipitation_probability_max")?.optIntOrNull(0),
                    tomorrowWeatherCode = daily?.optJSONArray("weather_code")?.optIntOrNull(1) ?: -1,
                    tomorrowMaxTempC = daily?.optJSONArray("temperature_2m_max")?.optDoubleOrNull(1),
                    tomorrowMinTempC = daily?.optJSONArray("temperature_2m_min")?.optDoubleOrNull(1),
                    tomorrowPrecipProbPct = daily?.optJSONArray("precipitation_probability_max")?.optIntOrNull(1),
                )
            }
        } catch (e: IOException) {
            Log.w(TAG, "Open-Meteo IO error: ${e.message}")
            null
        } catch (e: Exception) {
            Log.w(TAG, "Open-Meteo parse error: ${e.message}")
            null
        }
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? =
        if (has(key) && !isNull(key)) optDouble(key).takeIf { it.isFinite() } else null

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null

    private fun org.json.JSONArray.optDoubleOrNull(index: Int): Double? =
        if (index in 0 until length() && !isNull(index)) optDouble(index).takeIf { it.isFinite() } else null

    private fun org.json.JSONArray.optIntOrNull(index: Int): Int? =
        if (index in 0 until length() && !isNull(index)) optInt(index) else null

    private fun defaultLang(): String =
        if (Locale.getDefault().language.startsWith("ru", ignoreCase = true)) "ru" else "en"

    private fun isDefaultRussian(): Boolean = defaultLang() == "ru"

    internal fun isNearCoords(lat1: Double, lon1: Double, lat2: Double, lon2: Double, eps: Double): Boolean =
        abs(lat1 - lat2) <= eps && abs(lon1 - lon2) <= eps

    internal fun shouldIncludeLocationContext(query: String): Boolean {
        val q = query.lowercase().replace('ё', 'е')
        return LOCATION_CONTEXT_HINTS.any { q.contains(it) }
    }

    internal fun shouldIncludeWeatherContext(query: String): Boolean {
        val q = query.lowercase().replace('ё', 'е')
        return WEATHER_CONTEXT_HINTS.any { q.contains(it) }
    }

    internal fun formatCityReply(info: AssistantCityInfo?, isRussian: Boolean): String {
        if (info == null || info.city.isBlank()) {
            return if (isRussian) {
                "Не удалось определить название города. Проверьте подключение к интернету."
            } else {
                "Unable to determine the city name. Please check your internet connection."
            }
        }
        val extra = info.region.takeIf { it.isNotBlank() && !it.equals(info.city, ignoreCase = true) }
        return if (isRussian) {
            if (extra != null) "Мы сейчас в ${info.city}, $extra." else "Мы сейчас в ${info.city}."
        } else {
            if (extra != null) "We are currently in ${info.city}, $extra." else "We are currently in ${info.city}."
        }
    }

    internal fun formatWeatherReply(weather: AssistantWeatherInfo, isRussian: Boolean): String {
        val temp = weather.tempC.roundToInt()
        val tempStr = formatSignedTemp(temp)
        val desc = describeWmoCode(weather.weatherCode, isRussian)
        return buildString {
            if (isRussian) {
                if (weather.city.isNotBlank()) {
                    append("Погода (${weather.city}): сейчас $tempStr")
                } else {
                    append("Сейчас $tempStr")
                }
                weather.feelsLikeC?.roundToInt()?.let { feels ->
                    if (abs(feels - temp) >= 2) {
                        append(", ощущается как ${formatSignedTemp(feels)}")
                    }
                }
                if (desc.isNotBlank()) {
                    append(", $desc")
                }
                append(".")
                val details = mutableListOf<String>()
                weather.windKmh?.roundToInt()?.let { wind ->
                    details += "ветер $wind км/ч"
                }
                weather.humidityPct?.let { humidity ->
                    details += "влажность $humidity%"
                }
                if (details.isNotEmpty()) {
                    append(" ")
                    append(details.joinToString(", ").replaceFirstChar { it.uppercaseChar() })
                    append(".")
                }
                val minT = weather.minTempC?.roundToInt()
                val maxT = weather.maxTempC?.roundToInt()
                val forecastParts = mutableListOf<String>()
                if (minT != null && maxT != null) {
                    forecastParts += "сегодня от ${formatSignedTemp(minT)} до ${formatSignedTemp(maxT)}"
                }
                weather.precipProbPct?.let { prob ->
                    if (prob >= 20) {
                        forecastParts += "вероятность осадков $prob%"
                    }
                }
                if (forecastParts.isNotEmpty()) {
                    append(" ")
                    append(forecastParts.joinToString(", ").replaceFirstChar { it.uppercaseChar() })
                    append(".")
                }
            } else {
                if (weather.city.isNotBlank()) {
                    append("Weather in ${weather.city}: currently $tempStr")
                } else {
                    append("Currently $tempStr")
                }
                weather.feelsLikeC?.roundToInt()?.let { feels ->
                    if (abs(feels - temp) >= 2) {
                        append(", feels like ${formatSignedTemp(feels)}")
                    }
                }
                if (desc.isNotBlank()) {
                    append(", $desc")
                }
                append(".")
                val details = mutableListOf<String>()
                weather.windKmh?.roundToInt()?.let { wind ->
                    details += "wind $wind km/h"
                }
                weather.humidityPct?.let { humidity ->
                    details += "humidity $humidity%"
                }
                if (details.isNotEmpty()) {
                    append(" ")
                    append(details.joinToString(", ").replaceFirstChar { it.uppercaseChar() })
                    append(".")
                }
                val minT = weather.minTempC?.roundToInt()
                val maxT = weather.maxTempC?.roundToInt()
                val forecastParts = mutableListOf<String>()
                if (minT != null && maxT != null) {
                    forecastParts += "today from ${formatSignedTemp(minT)} to ${formatSignedTemp(maxT)}"
                }
                weather.precipProbPct?.let { prob ->
                    if (prob >= 20) {
                        forecastParts += "precipitation chance $prob%"
                    }
                }
                if (forecastParts.isNotEmpty()) {
                    append(" ")
                    append(forecastParts.joinToString(", ").replaceFirstChar { it.uppercaseChar() })
                    append(".")
                }
            }
        }
    }

    internal fun formatTomorrowWeatherReply(weather: AssistantWeatherInfo, isRussian: Boolean): String {
        val minT = weather.tomorrowMinTempC?.roundToInt()
        val maxT = weather.tomorrowMaxTempC?.roundToInt()
        val desc = describeWmoCode(weather.tomorrowWeatherCode, isRussian)
        if (minT == null && maxT == null && desc.isBlank()) {
            return if (isRussian) {
                "Нет прогноза погоды на завтра."
            } else {
                "Tomorrow's weather forecast is unavailable."
            }
        }
        return buildString {
            if (isRussian) {
                if (weather.city.isNotBlank()) {
                    append("Завтра (${weather.city}): ")
                } else {
                    append("Завтра: ")
                }
                val parts = mutableListOf<String>()
                if (minT != null && maxT != null) {
                    parts += "от ${formatSignedTemp(minT)} до ${formatSignedTemp(maxT)}"
                } else if (maxT != null) {
                    parts += "до ${formatSignedTemp(maxT)}"
                } else if (minT != null) {
                    parts += "около ${formatSignedTemp(minT)}"
                }
                if (desc.isNotBlank()) parts += desc
                weather.tomorrowPrecipProbPct?.takeIf { it >= 20 }?.let { prob ->
                    parts += "вероятность осадков $prob%"
                }
                append(parts.joinToString(", "))
                append(".")
            } else {
                if (weather.city.isNotBlank()) {
                    append("Tomorrow in ${weather.city}: ")
                } else {
                    append("Tomorrow: ")
                }
                val parts = mutableListOf<String>()
                if (minT != null && maxT != null) {
                    parts += "from ${formatSignedTemp(minT)} to ${formatSignedTemp(maxT)}"
                } else if (maxT != null) {
                    parts += "up to ${formatSignedTemp(maxT)}"
                } else if (minT != null) {
                    parts += "around ${formatSignedTemp(minT)}"
                }
                if (desc.isNotBlank()) parts += desc
                weather.tomorrowPrecipProbPct?.takeIf { it >= 20 }?.let { prob ->
                    parts += "precipitation chance $prob%"
                }
                append(parts.joinToString(", "))
                append(".")
            }
        }
    }

    internal fun formatWeatherFallbackReply(
        outsideTempC: Float?,
        isRussian: Boolean,
        missingGps: Boolean = false,
    ): String {
        val tempText = outsideTempC?.takeIf { it.isFinite() }?.roundToInt()?.let(::formatSignedTemp)
        return if (isRussian) {
            when {
                missingGps && tempText != null ->
                    "Не удалось определить координаты для прогноза. По датчику за бортом $tempText."
                missingGps ->
                    "Не удалось определить координаты автомобиля для прогноза погоды."
                tempText != null ->
                    "Не удалось получить прогноз погоды по сети. По датчику за бортом $tempText."
                else ->
                    "Не удалось получить данные о погоде. Проверьте подключение к интернету."
            }
        } else {
            when {
                missingGps && tempText != null ->
                    "Unable to determine GPS coordinates for the forecast. Outside sensor reads $tempText."
                missingGps ->
                    "Unable to determine vehicle GPS coordinates for the weather forecast."
                tempText != null ->
                    "Unable to fetch weather forecast online. Outside sensor reads $tempText."
                else ->
                    "Unable to fetch weather data. Please check your internet connection."
            }
        }
    }

    private fun formatSignedTemp(tempC: Int): String =
        if (tempC > 0) "+$tempC°C" else "$tempC°C"

    internal fun describeWmoCode(code: Int, isRussian: Boolean): String = when (code) {
        0 -> if (isRussian) "ясно" else "clear sky"
        1 -> if (isRussian) "преимущественно ясно" else "mainly clear"
        2 -> if (isRussian) "переменная облачность" else "partly cloudy"
        3 -> if (isRussian) "пасмурно" else "overcast"
        45, 48 -> if (isRussian) "туман" else "fog"
        51, 53, 55 -> if (isRussian) "морось" else "drizzle"
        56, 57 -> if (isRussian) "ледяная морось" else "freezing drizzle"
        61 -> if (isRussian) "небольшой дождь" else "light rain"
        63 -> if (isRussian) "дождь" else "moderate rain"
        65 -> if (isRussian) "сильный дождь" else "heavy rain"
        66, 67 -> if (isRussian) "ледяной дождь" else "freezing rain"
        71 -> if (isRussian) "небольшой снег" else "light snow"
        73 -> if (isRussian) "снег" else "moderate snow"
        75 -> if (isRussian) "сильный снег" else "heavy snow"
        77 -> if (isRussian) "снежные зерна" else "snow grains"
        80, 81, 82 -> if (isRussian) "ливень" else "rain showers"
        85, 86 -> if (isRussian) "снегопад" else "snow showers"
        95 -> if (isRussian) "гроза" else "thunderstorm"
        96, 99 -> if (isRussian) "гроза с градом" else "thunderstorm with hail"
        else -> ""
    }

    private val LOCATION_CONTEXT_HINTS = listOf(
        "город", "где мы", "где я", "местополож", "рядом", "здесь", "тут",
        "район", "област", "регион", "стран", "адрес", "улиц", "достопримеч",
        "city", "where am i", "where are we", "location", "nearby", "here", "region",
    )

    private val WEATHER_CONTEXT_HINTS = listOf(
        "погод", "прогноз", "дожд", "снег", "зонт", "ветер", "облач", "солнц",
        "осадк", "мороз", "жар", "холодн", "тепл", "одеть", "одеж", "гололед",
        "weather", "forecast", "rain", "snow", "umbrella", "wind", "cloudy", "temperature",
    )
}
