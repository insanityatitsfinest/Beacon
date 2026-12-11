package com.beaconshare.app

import android.location.Location
import java.text.DateFormat
import java.util.Date
import java.util.Locale

object Format {
    val SELF_COLOR = 0xFF1E88E5.toInt()

    private val palette = intArrayOf(
        0xFFE53935.toInt(), 0xFF8E24AA.toInt(), 0xFF00897B.toInt(), 0xFF43A047.toInt(),
        0xFFF4511E.toInt(), 0xFFD81B60.toInt(), 0xFF5E35B1.toInt(), 0xFF00ACC1.toInt(),
        0xFF6D4C41.toInt(), 0xFFFFB300.toInt(), 0xFF3949AB.toInt(), 0xFF7CB342.toInt(),
    )

    fun color(id: String, isSelf: Boolean): Int =
        if (isSelf) SELF_COLOR else palette[Math.floorMod(id.hashCode(), palette.size)]

    fun initials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(1).uppercase()
            else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
        }
    }

    fun ago(t: Long, now: Long = System.currentTimeMillis()): String {
        val s = (now - t) / 1000
        return when {
            s < 45 -> "just now"
            s < 90 -> "1 min ago"
            s < 3600 -> "${s / 60} min ago"
            s < 86400 -> "${s / 3600} hr ago"
            else -> DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(t))
        }
    }

    fun clock(t: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t))

    private val imperial: Boolean
        get() = Locale.getDefault().country in setOf("US", "LR", "MM")

    fun distance(meters: Float): String = if (imperial) {
        val miles = meters / 1609.344f
        if (miles < 0.1f) "${(meters * 3.28084f).toInt()} ft" else String.format(Locale.US, "%.1f mi", miles)
    } else {
        if (meters < 1000f) "${meters.toInt()} m" else String.format(Locale.US, "%.1f km", meters / 1000f)
    }

    fun speed(mps: Float): String =
        if (imperial) "${(mps * 2.23694f).toInt()} mph" else "${(mps * 3.6f).toInt()} km/h"

    fun interval(sec: Int): String = if (sec < 60) "${sec}s" else "${sec / 60} min"

    fun between(a: Member, b: Member): Float {
        val r = FloatArray(1)
        Location.distanceBetween(a.lat, a.lon, b.lat, b.lon, r)
        return r[0]
    }

    /** No update for 3 of their intervals (at least 15 min): probably offline or phone off. */
    fun isStale(m: Member, now: Long): Boolean =
        now - m.time > maxOf(m.intervalSec * 3L, 15 * 60L) * 1000L
}
