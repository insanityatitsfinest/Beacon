package com.beaconshare.app

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException

/**
 * Tiny client for an ntfy server (https://ntfy.sh by default, or your own).
 * Beacon only ever sends it encrypted text.
 */
object Relay {
    data class Message(val id: String, val time: Long, val body: String)

    private fun base(server: String) = server.trim().trimEnd('/')

    private fun open(url: String, token: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "Beacon-Android")
        if (token.isNotBlank()) c.setRequestProperty("Authorization", "Bearer ${token.trim()}")
        return c
    }

    fun publish(server: String, token: String, topic: String, body: String) {
        val c = open("${base(server)}/$topic", token)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            // Don't forward to ntfy's own phone app push service; we poll ourselves.
            c.setRequestProperty("X-Firebase", "no")
            val bytes = body.toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            if (code !in 200..299) throw IOException(httpError(c, code))
            c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    /** [since] is a relay timestamp in seconds, or a duration like "12h". */
    fun poll(server: String, token: String, topic: String, since: String): List<Message> {
        val url = "${base(server)}/$topic/json?poll=1&since=${URLEncoder.encode(since, "UTF-8")}"
        val c = open(url, token)
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException(httpError(c, code))
            val out = ArrayList<Message>()
            c.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.isBlank()) continue
                    val o = try { JSONObject(line) } catch (e: Exception) { continue }
                    if (o.optString("event") != "message") continue
                    out.add(Message(o.optString("id"), o.optLong("time"), o.optString("message")))
                }
            }
            return out
        } finally {
            c.disconnect()
        }
    }

    private fun httpError(c: HttpURLConnection, code: Int): String {
        val detail = try {
            c.errorStream?.bufferedReader()?.use { it.readText() }
        } catch (e: Exception) {
            null
        }
        val msg = detail
            ?.let { try { JSONObject(it).optString("error") } catch (e: Exception) { null } }
            ?.takeIf { it.isNotBlank() }
        return when (code) {
            401, 403 -> "Server refused access (check the access token)"
            429 -> "Relay rate limit reached"
            else -> "Relay error $code" + (msg?.let { ": $it" } ?: "")
        }
    }

    fun friendly(e: Throwable): String = when (e) {
        is UnknownHostException -> "No internet connection"
        is SocketTimeoutException -> "Relay timed out"
        else -> e.message ?: e.javaClass.simpleName
    }
}
