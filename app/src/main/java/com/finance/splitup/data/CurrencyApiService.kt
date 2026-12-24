package com.finance.splitup.data

import android.content.Context
import android.util.Log
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

@JsonClass(generateAdapter = true)
data class ExchangeRatesResponse(
    val amount: Double = 1.0,
    val base: String = "EUR",
    val date: String = "",
    val rates: Map<String, Double> = emptyMap()
)

interface CurrencyApi {
    @GET("v1/latest")
    suspend fun getLatestRates(@Query("base") from: String = "EUR"): ExchangeRatesResponse
}

object CurrencyApiService {
    private const val TAG = "CurrencyApiService"

    // Persisted-rate storage: keeps the freshest known FX rates across process
    // restarts so balance/settlement math doesn't fall back to static defaults.
    // Stored through SyncPrefs, the one owner of that file.
    private val FX_CODES = listOf("USD", "GBP", "INR", "CAD", "AUD", "JPY", "CHF", "SGD", "AED", "CNY")

    // L7: 0 = no rate has been fetched or restored yet. Starting at "now" made
    // the UI claim "updated just now" on a fresh install before any fetch.
    private val _lastUpdatedTime = MutableStateFlow<Long>(0L)
    val lastUpdatedTime: StateFlow<Long> = _lastUpdatedTime.asStateFlow()

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    // L7: explicit timeouts so a stalled FX host cannot hang a refresh.
    private val httpClient = okhttp3.OkHttpClient.Builder()
        .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private val retrofit = Retrofit.Builder()
        .baseUrl("https://api.frankfurter.dev/")
        .client(httpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    val api: CurrencyApi = retrofit.create(CurrencyApi::class.java)

    suspend fun updateLiveRates() {
        try {
            val response = api.getLatestRates("EUR")
            if (response.rates.isNotEmpty()) {
                applyRates(response.rates)
                AppLog.d(TAG, "Successfully updated live rates from Frankfurter API (Date: ${response.date})")
                return
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Frankfurter API failed, trying fallback live exchange rate API", e)
        }

        // Secondary fallback to open.er-api.com if primary API failed
        try {
            fetchFallbackRates()
        } catch (e: Exception) {
            AppLog.e(TAG, "Fallback exchange rate API also failed", e)
        }
    }

    /** Loads the last persisted rate snapshot into [Currencies]. */
    fun restorePersistedRates() {
        val ctx = com.finance.splitup.SplitUpApplication.appContext ?: return
        try {
            val prefs = SyncPrefs.get(ctx)
            var restored = 0
            synchronized(rateLock) {
                for (code in FX_CODES) {
                    val value = SyncPrefs.rate(prefs, code)
                    if (value != null && value > 0.0) {
                        setRate(code, value)
                        restored++
                    }
                }
            }
            if (restored > 0) {
                _lastUpdatedTime.value = SyncPrefs.ratesUpdatedAt(prefs).takeIf { it > 0L }
                    ?: System.currentTimeMillis()
                AppLog.d(TAG, "Restored $restored persisted FX rates from previous session")
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Failed to restore persisted FX rates", e)
        }
    }

    private fun setRate(code: String, value: Double) {
        when (code) {
            "USD" -> Currencies.liveUsdRate = value
            "GBP" -> Currencies.liveGbpRate = value
            "INR" -> Currencies.liveInrRate = value
            "CAD" -> Currencies.liveCadRate = value
            "AUD" -> Currencies.liveAudRate = value
            "JPY" -> Currencies.liveJpyRate = value
            "CHF" -> Currencies.liveChfRate = value
            "SGD" -> Currencies.liveSgdRate = value
            "AED" -> Currencies.liveAedRate = value
            "CNY" -> Currencies.liveCnyRate = value
        }
    }

    private fun persistRates() {
        val ctx = com.finance.splitup.SplitUpApplication.appContext ?: return
        try {
            val prefs = SyncPrefs.get(ctx).edit()
            prefs.putLong(SyncPrefs.KEY_FX_UPDATED, System.currentTimeMillis())
            for (code in FX_CODES) {
                val value = setRateGetter(code) ?: continue
                if (value > 0.0) prefs.putString(SyncPrefs.KEY_FX_PREFIX + code, value.toString())
            }
            prefs.apply()
        } catch (e: Exception) {
            AppLog.w(TAG, "Failed to persist FX rates", e)
        }
    }

    private fun setRateGetter(code: String): Double? {
        return when (code) {
            "USD" -> Currencies.liveUsdRate
            "GBP" -> Currencies.liveGbpRate
            "INR" -> Currencies.liveInrRate
            "CAD" -> Currencies.liveCadRate
            "AUD" -> Currencies.liveAudRate
            "JPY" -> Currencies.liveJpyRate
            "CHF" -> Currencies.liveChfRate
            "SGD" -> Currencies.liveSgdRate
            "AED" -> Currencies.liveAedRate
            "CNY" -> Currencies.liveCnyRate
            else -> null
        }
    }

    // L7: the whole snapshot is applied under one lock so the UI never reads a
    // half-updated set of rates (e.g. new USD with stale AED).
    private val rateLock = Any()

    private fun applyRates(rates: Map<String, Double>) {
        synchronized(rateLock) {
            rates["USD"]?.let { if (it > 0) Currencies.liveUsdRate = it }
            rates["GBP"]?.let { if (it > 0) Currencies.liveGbpRate = it }
            rates["INR"]?.let { if (it > 0) Currencies.liveInrRate = it }
            rates["CAD"]?.let { if (it > 0) Currencies.liveCadRate = it }
            rates["AUD"]?.let { if (it > 0) Currencies.liveAudRate = it }
            rates["JPY"]?.let { if (it > 0) Currencies.liveJpyRate = it }
            rates["CHF"]?.let { if (it > 0) Currencies.liveChfRate = it }
            rates["SGD"]?.let { if (it > 0) Currencies.liveSgdRate = it }
            rates["CNY"]?.let { if (it > 0) Currencies.liveCnyRate = it }
            if (Currencies.liveUsdRate > 0) {
                Currencies.liveAedRate = Currencies.liveUsdRate * 3.6725
            }
            persistRates()
            _lastUpdatedTime.value = System.currentTimeMillis()
        }
    }

    private suspend fun fetchFallbackRates() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val url = java.net.URL("https://open.er-api.com/v6/latest/EUR")
        val conn = url.openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        if (conn.responseCode == 200) {
            val jsonText = conn.inputStream.bufferedReader().use { it.readText() }
            val json = org.json.JSONObject(jsonText)
            if (json.has("rates")) {
                val ratesObj = json.getJSONObject("rates")
                val ratesMap = mutableMapOf<String, Double>()
                val keys = ratesObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    ratesMap[key] = ratesObj.optDouble(key, 0.0)
                }
                applyRates(ratesMap)
                AppLog.d(TAG, "Successfully updated live rates from fallback open.er-api")
            }
        }
    }
}
