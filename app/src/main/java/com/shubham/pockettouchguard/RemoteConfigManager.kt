package com.shubham.pockettouchguard

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class RemoteSettings(
    val enabled: Boolean = true,
    val lockDelayMs: Long = 1000L,
    val unlockTapCount: Int = 3,
    val noticeMessage: String = ""
)

object RemoteConfigManager {
    private const val FIREBASE_HOST = "https://pockettouchguard-default-rtdb.asia-southeast1.firebasedatabase.app"
    private const val SETTINGS_PATH = "/settings.json"

    fun fetchSettings(onResult: (RemoteSettings) -> Unit) {
        Thread {
            try {
                val endpointUrl = FIREBASE_HOST + SETTINGS_PATH
                val connection = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val response = BufferedReader(InputStreamReader(connection.inputStream)).use {
                        it.readText()
                    }
                    if (response.isNotBlank() && response != "null") {
                        val json = JSONObject(response)
                        val settings = RemoteSettings(
                            enabled = json.optBoolean("enabled", true),
                            lockDelayMs = json.optLong("lockDelayMs", 1000L),
                            unlockTapCount = json.optInt("unlockTapCount", 3),
                            noticeMessage = json.optString("noticeMessage", "")
                        )
                        onResult(settings)
                        return@Thread
                    }
                }
            } catch (_: Exception) {
            }
            onResult(RemoteSettings())
        }.start()
    }
}
