package com.shiraitamotsu.architecturemap.ui.main

import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shiraitamotsu.architecturemap.data.Building
import java.io.File
import kotlinx.coroutines.flow.Flow
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

private val TOKYO_CENTER = GeoPoint(35.6812, 139.7671)

private data class RenderedMarkerState(
  val buildingIds: List<String>,
  val selectedId: String?,
)

@Composable
fun OsmMapView(
  buildings: List<Building>,
  selectedBuilding: Building?,
  hasLocationPermission: Boolean,
  cameraCommands: Flow<CameraCommand>,
  onBuildingClick: (Building) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  val mapView = remember(context) { createConfiguredMapView(context) }
  val locationOverlay = remember(mapView) {
    MyLocationNewOverlay(GpsMyLocationProvider(context), mapView).also {
      mapView.overlays.add(it)
    }
  }

  LaunchedEffect(hasLocationPermission) {
    if (hasLocationPermission) {
      locationOverlay.enableMyLocation()
    } else {
      locationOverlay.disableMyLocation()
    }
  }

  LaunchedEffect(cameraCommands) {
    cameraCommands.collect { cmd ->
      when (cmd) {
        is CameraCommand.FocusBuilding -> {
          val point = GeoPoint(cmd.building.latitude, cmd.building.longitude)
          mapView.controller.animateTo(point, cmd.zoom, 600L)
        }
        is CameraCommand.FitBuildings -> {
          if (cmd.buildings.size == 1) {
            val b = cmd.buildings.first()
            mapView.controller.animateTo(GeoPoint(b.latitude, b.longitude), 15.0, 600L)
          } else if (cmd.buildings.size > 1) {
            val points = cmd.buildings.map { GeoPoint(it.latitude, it.longitude) }
            val box = BoundingBox.fromGeoPointsSafe(points)
            mapView.zoomToBoundingBox(box, true, 96)
          }
        }
        CameraCommand.MoveToMyLocation -> {
          locationOverlay.myLocation?.let { myLoc ->
            mapView.controller.animateTo(myLoc, 15.0, 600L)
          }
        }
      }
    }
  }

  DisposableEffect(lifecycleOwner, mapView) {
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
      locationOverlay.disableMyLocation()
      mapView.onDetach()
    }
  }

  val defaultPin = remember(context) {
    tintedPinDrawable(context, Color.rgb(25, 118, 210))
  }
  val selectedPin = remember(context) {
    tintedPinDrawable(context, Color.rgb(211, 47, 47))
  }

  AndroidView(
    factory = { ctx ->
      // Wrap MapView inside a strictly clipped FrameLayout so osmdroid tiles never draw outside bounds
      FrameLayout(ctx).apply {
        layoutParams =
          ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
          )
        clipChildren = true
        clipToPadding = true
        clipToOutline = true
        (mapView.parent as? ViewGroup)?.removeView(mapView)
        addView(
          mapView,
          FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
          ),
        )
      }
    },
    modifier = modifier.clipToBounds(),
    update = { container ->
      val view = mapView
      val nextState = RenderedMarkerState(buildings.map { it.id }, selectedBuilding?.id)
      if (container.tag == nextState) return@AndroidView
      container.tag = nextState

      view.overlays.removeAll { it is Marker }
      for (b in buildings) {
        val marker = Marker(view).apply {
          position = GeoPoint(b.latitude, b.longitude)
          title = b.name
          snippet = b.architects.joinToString(", ")
          setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
          icon = if (b.id == selectedBuilding?.id) selectedPin else defaultPin
          setOnMarkerClickListener { _, _ ->
            onBuildingClick(b)
            true
          }
        }
        view.overlays.add(marker)
      }
      view.invalidate()
    },
  )
}

private fun createConfiguredMapView(context: Context): MapView {
  val appCtx = context.applicationContext
  val config = Configuration.getInstance()
  config.userAgentValue = appCtx.packageName
  config.osmdroidBasePath = File(appCtx.filesDir, "osmdroid").apply { mkdirs() }
  config.osmdroidTileCache = File(appCtx.cacheDir, "osmdroid/tiles").apply { mkdirs() }

  return MapView(context).apply {
    clipToOutline = true
    setTileSource(TileSourceFactory.MAPNIK)
    setMultiTouchControls(true)
    zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
    minZoomLevel = 3.0
    maxZoomLevel = 19.0
    controller.setZoom(11.0)
    controller.setCenter(TOKYO_CENTER)
  }
}

private fun tintedPinDrawable(context: Context, color: Int): Drawable? {
  val base = ContextCompat.getDrawable(context, org.osmdroid.library.R.drawable.marker_default)?.mutate()
  base?.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
  return base
}
