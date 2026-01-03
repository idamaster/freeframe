package com.example.freeframe

import ManifestResponse
import com.google.gson.Gson
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class Client(
    private val baseUrl: String,              // e.g. "http://raspberrypi.local:8000"
    private val bearerToken: String? = null   // set if your GET endpoints require auth
) {
    private val gson = Gson()
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    fun fetchManifest(): ManifestResponse {
        val url = "${baseUrl.trimEnd('/')}/manifest"
        val reqBuilder = Request.Builder().url(url)
        if (!bearerToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $bearerToken")
        }
        val req = reqBuilder.build()

        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw RuntimeException("HTTP ${resp.code}: ${resp.body?.string()}")
            }
            val body = resp.body?.string() ?: "{}"
            return gson.fromJson(body, ManifestResponse::class.java)
        }
    }

    fun resolveUrl(maybeRelative: String?): String? {
        if (maybeRelative.isNullOrBlank()) return null
        return if (maybeRelative.startsWith("http://") || maybeRelative.startsWith("https://")) {
            maybeRelative
        } else {
            "${baseUrl.trimEnd('/')}/${maybeRelative.trimStart('/')}"
        }
    }
}
