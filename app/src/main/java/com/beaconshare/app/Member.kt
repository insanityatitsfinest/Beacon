package com.beaconshare.app

import android.content.Context
import org.json.JSONObject

/** One person's latest known position. Also the wire format (encrypted before sending). */
data class Member(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val acc: Float = 0f,
    val speed: Float = 0f,
    val battery: Int = -1,
    val charging: Boolean = false,
    /** When this position was taken (epoch ms). */
    val time: Long,
    /** How often this person sends, so we can tell when they've gone quiet. */
    val intervalSec: Int = 120,
    /** False once they've tapped "stop sharing". */
    val active: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("v", 1)
        .put("t", "loc")
        .put("id", id)
        .put("n", name)
        .put("lat", lat)
        .put("lon", lon)
        .put("acc", acc.toDouble())
        .put("spd", speed.toDouble())
        .put("bat", battery)
        .put("chg", charging)
        .put("ts", time)
        .put("iv", intervalSec)
        .put("on", active)

    companion object {
        fun fromJson(o: JSONObject): Member? = try {
            val id = o.getString("id")
            val lat = o.getDouble("lat")
            val lon = o.getDouble("lon")
            if (id.isBlank() || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                null
            } else {
                Member(
                    id = id.take(64),
                    name = o.optString("n", "").trim().take(40).ifBlank { "Someone" },
                    lat = lat,
                    lon = lon,
                    acc = o.optDouble("acc", 0.0).toFloat(),
                    speed = o.optDouble("spd", 0.0).toFloat(),
                    battery = o.optInt("bat", -1),
                    charging = o.optBoolean("chg", false),
                    time = o.getLong("ts"),
                    intervalSec = o.optInt("iv", 120),
                    active = o.optBoolean("on", true),
                )
            }
        } catch (e: Exception) {
            null
        }
    }
}

/** Messages that travel through the relay. */
object Wire {
    fun stop(id: String, name: String, ts: Long): String = JSONObject()
        .put("v", 1)
        .put("t", "stop")
        .put("id", id)
        .put("n", name)
        .put("ts", ts)
        .toString()

    fun apply(ctx: Context, json: String) {
        try {
            val o = JSONObject(json)
            when (o.optString("t")) {
                "loc" -> Member.fromJson(o)?.let { BeaconState.upsert(ctx, it) }
                "stop" -> {
                    val id = o.optString("id")
                    if (id.isNotEmpty()) BeaconState.markStopped(ctx, id, o.optLong("ts"))
                }
            }
        } catch (e: Exception) {
            // Ignore malformed messages
        }
    }
}
