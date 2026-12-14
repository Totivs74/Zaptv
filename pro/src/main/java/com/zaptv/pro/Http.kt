package com.zaptv.pro

import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Minimal HTTP. The media player has its own user agent; this is only for the
 * relay side-channel (playlist, notify, config, telemetry). The UA carries
 * "Android" so the relay serves this client its Android window.
 */
object Http {
    const val UA = "ZapTVPro/1.0 (Android TV)"

    fun get(url: String, timeoutMs: Int = 10000): String? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", UA)
            }
            if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() }
            else null
        } catch (e: Exception) {
            null
        } finally {
            try { c?.disconnect() } catch (_: Exception) {}
        }
    }

    /** Fire-and-forget GET; returns true on 2xx. Used for /notify. */
    fun ping(url: String, timeoutMs: Int = 5000): Boolean {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", UA)
            }
            c.responseCode in 200..299
        } catch (e: Exception) {
            false
        } finally {
            try { c?.disconnect() } catch (_: Exception) {}
        }
    }

    /** Download a URL to a file (used for channel logos). Returns true on success. */
    fun download(url: String, out: File, timeoutMs: Int = 10000): Boolean {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", UA)
            }
            if (c.responseCode !in 200..299) return false
            c.inputStream.use { input -> out.outputStream().use { input.copyTo(it) } }
            out.length() > 0
        } catch (e: Exception) {
            try { if (out.exists()) out.delete() } catch (_: Exception) {}
            false
        } finally {
            try { c?.disconnect() } catch (_: Exception) {}
        }
    }

    fun postJson(url: String, body: String, timeoutMs: Int = 8000): Boolean {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                doOutput = true
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Content-Type", "application/json")
            }
            val bytes = body.toByteArray(Charsets.UTF_8)
            val os: OutputStream = c.outputStream
            os.write(bytes)
            os.flush()
            os.close()
            c.responseCode in 200..299
        } catch (e: Exception) {
            false
        } finally {
            try { c?.disconnect() } catch (_: Exception) {}
        }
    }
}
