package com.beaconshare.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.beaconshare.app.Format
import com.beaconshare.app.Member
import kotlinx.coroutines.delay
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.TilesOverlay
import org.osmdroid.views.overlay.infowindow.InfoWindow
import java.io.File

/** Where to move the map. [nonce] makes tapping the same person twice still re-center. */
data class FocusTarget(val lat: Double, val lon: Double, val nonce: Long = System.nanoTime())

@Composable
fun MemberMap(
    members: List<Member>,
    selfId: String,
    focus: FocusTarget?,
    fitTick: Int,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val dark = isSystemInDarkTheme()
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember { createMap(ctx) }

    LaunchedEffect(dark) {
        mapView.overlayManager.tilesOverlay.setColorFilter(if (dark) TilesOverlay.INVERT_COLORS else null)
        mapView.invalidate()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    var fitted by remember { mutableStateOf(false) }
    // Zoom to everyone the first time people appear (again after switching groups).
    LaunchedEffect(members.isNotEmpty()) {
        if (members.isEmpty()) {
            fitted = false
        } else if (!fitted) {
            awaitLayout(mapView)
            fit(mapView, members)
            fitted = true
        }
    }
    LaunchedEffect(fitTick) {
        if (fitTick > 0) {
            awaitLayout(mapView)
            fit(mapView, members)
        }
    }
    LaunchedEffect(focus) {
        val f = focus ?: return@LaunchedEffect
        awaitLayout(mapView)
        mapView.controller.animateTo(GeoPoint(f.lat, f.lon), 17.0, 700L)
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { mv ->
            // Only rebuild markers when the data actually changed (keeps open bubbles open).
            if (mv.tag != members) {
                mv.tag = members
                render(mv, members, selfId)
            }
        },
    )
}

private fun createMap(ctx: Context): MapView {
    val conf = Configuration.getInstance()
    conf.userAgentValue = ctx.packageName
    val base = File(ctx.cacheDir, "osmdroid")
    conf.osmdroidBasePath = base
    conf.osmdroidTileCache = File(base, "tiles")
    return MapView(ctx).apply {
        setTileSource(TileSourceFactory.MAPNIK)
        setMultiTouchControls(true)
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        isTilesScaledToDpi = true
        setMinZoomLevel(3.0)
        setMaxZoomLevel(19.0)
        controller.setZoom(4.0)
        controller.setCenter(GeoPoint(39.5, -98.35))
    }
}

private suspend fun awaitLayout(mv: MapView) {
    while (mv.width == 0 || mv.height == 0) delay(50)
}

private fun fit(mv: MapView, members: List<Member>) {
    if (members.isEmpty()) return
    val points = members.map { GeoPoint(it.lat, it.lon) }
    val center = GeoPoint(members.map { it.lat }.average(), members.map { it.lon }.average())
    if (points.size == 1) {
        mv.controller.setZoom(16.0)
        mv.controller.setCenter(points[0])
        return
    }
    val box = BoundingBox.fromGeoPoints(points)
    if (box.latitudeSpan < 0.002 && box.longitudeSpan < 0.002) {
        mv.controller.setZoom(16.5)
        mv.controller.setCenter(center)
        return
    }
    val pad = (56 * mv.resources.displayMetrics.density).toInt()
    mv.zoomToBoundingBox(box, false, pad)
}

private fun render(mv: MapView, members: List<Member>, selfId: String) {
    InfoWindow.closeAllInfoWindowsOn(mv)
    mv.overlays.clear()
    val now = System.currentTimeMillis()
    // Draw yourself last so you're on top.
    for (m in members.sortedBy { it.id == selfId }) {
        val isSelf = m.id == selfId
        val faded = !m.active || Format.isStale(m, now)
        val color = if (faded) Color.GRAY else Format.color(m.id, isSelf)
        val point = GeoPoint(m.lat, m.lon)

        if (m.acc in 1f..3000f) {
            val circle = Polygon()
            circle.setPoints(Polygon.pointsAsCircle(point, m.acc.toDouble()))
            circle.fillPaint.color = Color.argb(40, Color.red(color), Color.green(color), Color.blue(color))
            circle.outlinePaint.color = Color.argb(120, Color.red(color), Color.green(color), Color.blue(color))
            circle.outlinePaint.strokeWidth = 2f
            mv.overlays.add(circle)
        }

        val marker = Marker(mv)
        marker.position = point
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        marker.icon = avatar(mv.context, m.name, color)
        marker.title = if (isSelf) "${m.name} (you)" else m.name
        marker.snippet = if (m.active) "Updated ${Format.ago(m.time, now)}"
        else "Stopped sharing ${Format.ago(m.time, now)}"
        mv.overlays.add(marker)
    }
    mv.invalidate()
}

private fun avatar(ctx: Context, name: String, color: Int): BitmapDrawable {
    val d = ctx.resources.displayMetrics.density
    val size = (40 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val r = size / 2f
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = Color.argb(70, 0, 0, 0)
    canvas.drawCircle(r, r + d, r - d, p)
    p.color = Color.WHITE
    canvas.drawCircle(r, r, r - 1.5f * d, p)
    p.color = color
    canvas.drawCircle(r, r, r - 4f * d, p)
    p.color = Color.WHITE
    p.textAlign = Paint.Align.CENTER
    p.typeface = Typeface.DEFAULT_BOLD
    p.textSize = 15f * d
    canvas.drawText(Format.initials(name), r, r - (p.descent() + p.ascent()) / 2f, p)
    return BitmapDrawable(ctx.resources, bmp)
}
