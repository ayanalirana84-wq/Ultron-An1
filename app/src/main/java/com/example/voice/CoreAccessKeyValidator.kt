package com.example.voice

import com.example.core.UltronCoreConfig
import com.example.core.UltronLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed class KeyValidationResult {
    data object Valid : KeyValidationResult()
    data class Invalid(val message: String) : KeyValidationResult()
    data class Offline(val message: String) : KeyValidationResult()
}

class CoreAccessKeyValidator {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun validate(rawKey: String): KeyValidationResult = withContext(Dispatchers.IO) {
        val trimmed = rawKey.trim()
        if (trimmed.length < 16) {
            return@withContext KeyValidationResult.Invalid(
                "Please enter a valid core access key."
            )
        }
        val request = Request.Builder()
            .url(UltronCoreConfig.buildKeyVerifyUrl(trimmed))
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> KeyValidationResult.Valid
                    response.code == 400 || response.code == 401 || response.code == 403 -> {
                        KeyValidationResult.Invalid(
                            "That core access key was rejected. Check it and try again."
                        )
                    }
                    response.code == 429 -> {
                        KeyValidationResult.Valid // Key itself is valid even if temporarily throttled
                    }
                    else -> {
                        KeyValidationResult.Invalid(
                            "Could not verify the core access key right now. Please try again."
                        )
                    }
                }
            }
        } catch (e: IOException) {
            UltronLog.w("Access key check offline")
            KeyValidationResult.Offline(
                "You appear to be offline. Connect to the internet to verify your core access key."
            )
        } catch (t: Throwable) {
            UltronLog.e("Access key check error", t)
            KeyValidationResult.Invalid("Unable to verify core access key.")
        }
    }
}
