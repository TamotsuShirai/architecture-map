package com.shiraitamotsu.architecturemap.ui.main

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shiraitamotsu.architecturemap.data.Building
import java.io.File
import kotlinx.coroutines.flow.Flow
import org.osmdroid.config.Configuration
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

private val TOKYO_CENTER = GeoPoint(35.6812, 139.7671)
private val INDIVIDUAL_PIN_COLOR = Color.rgb(211, 47, 47) // 赤色
private val SELECTED_PIN_COLOR = Color.rgb(183, 28, 28) // 選択中: 濃い赤
private val CLUSTER_PIN_COLOR = Color.rgb(25, 118, 210) // 青色

private sealed interface RenderedMarkerState {
  data class Individual(
    val buildingIds: List<String>,
    val selectedId: String?,
  ) : RenderedMarkerState

  data class Clustered(
    val clusters: List<Pair<String, Int>>,
  ) : RenderedMarkerState
}

@Composable
fun OsmMapView(
  buildings: List<Building>,
  selectedBuilding: Building?,
  preferCluster: Boolean,
  maxVisiblePins: Int,
  hasLocationPermission: Boolean,
  cameraCommands: Flow<CameraCommand>,
  onBuildingClick: (Building) -> Unit,
  onClusterClick: (PrefectureCluster) -> Unit,
  onViewportStatsChanged: (MapViewportStats) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  val currentOnBuildingClick by rememberUpdatedState(onBuildingClick)
  val currentOnClusterClick by rememberUpdatedState(onClusterClick)
  val currentOnStatsChanged by rememberUpdatedState(onViewportStatsChanged)

  val mapView = remember(context) { createConfiguredMapView(context) }
  val locationOverlay = remember(mapView) {
    MyLocationNewOverlay(GpsMyLocationProvider(context), mapView).also {
      mapView.overlays.add(it)
    }
  }

  var currentViewport by remember { mutableStateOf<MapViewport?>(null) }
  val clusterIconCache = remember(context) { HashMap<Pair<String, Int>, Drawable>() }

  val prefectureClusters = remember(buildings) { buildPrefectureClusters(buildings) }

  val computedPins =
    remember(buildings, prefectureClusters, currentViewport, preferCluster, maxVisiblePins) {
      computeMapPins(
        allBuildings = buildings,
        prefectureClusters = prefectureClusters,
        viewport = currentViewport,
        preferCluster = preferCluster,
        maxIndividualPins = maxVisiblePins,
      )
    }

  LaunchedEffect(computedPins) {
    val stats =
      when (computedPins) {
        is ComputedMapPins.Individual ->
          MapViewportStats(
            renderedCount = computedPins.buildings.size,
            inViewportCount = computedPins.inViewportCount,
            isClustered = false,
            isAutoClustered = false,
          )
        is ComputedMapPins.Clustered ->
          MapViewportStats(
            renderedCount = computedPins.clusters.size,
            inViewportCount = computedPins.inViewportCount,
            isClustered = true,
            isAutoClustered = computedPins.isAutoClustered,
          )
      }
    currentOnStatsChanged(stats)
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
            mapView.post {
              if (mapView.width > 0 && mapView.height > 0) {
                mapView.zoomToBoundingBox(box, true, 96)
              }
            }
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

  DisposableEffect(mapView) {
    fun updateViewportFromMap() {
      if (mapView.width <= 0 || mapView.height <= 0) return
      val box = mapView.boundingBox ?: return
      val next =
        MapViewport(
          north = box.latNorth,
          south = box.latSouth,
          east = box.lonEast,
          west = box.lonWest,
        )
      if (currentViewport != next) {
        currentViewport = next
      }
    }

    val listener =
      DelayedMapListener(
        object : MapListener {
          override fun onScroll(event: ScrollEvent?): Boolean {
            updateViewportFromMap()
            return false
          }

          override fun onZoom(event: ZoomEvent?): Boolean {
            updateViewportFromMap()
            return false
          }
        },
        100L,
      )
    mapView.addMapListener(listener)

    val layoutChangeListener =
      View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        updateViewportFromMap()
      }
    mapView.addOnLayoutChangeListener(layoutChangeListener)
    mapView.post { updateViewportFromMap() }

    onDispose {
      mapView.removeMapListener(listener)
      mapView.removeOnLayoutChangeListener(layoutChangeListener)
      clusterIconCache.clear()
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

  val individualPin = remember(context) { createIndividualPinDrawable(context, selected = false) }
  val selectedPin = remember(context) { createIndividualPinDrawable(context, selected = true) }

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
      val nextState =
        when (computedPins) {
          is ComputedMapPins.Individual ->
            RenderedMarkerState.Individual(
              buildingIds = computedPins.buildings.map { it.id },
              selectedId = selectedBuilding?.id,
            )
          is ComputedMapPins.Clustered ->
            RenderedMarkerState.Clustered(
              clusters = computedPins.clusters.map { it.key to it.count },
            )
        }
      if (container.tag == nextState) return@AndroidView
      container.tag = nextState

      view.overlays.removeAll { it is Marker }

      when (computedPins) {
        is ComputedMapPins.Individual -> {
          for (b in computedPins.buildings) {
            val isSelected = b.id == selectedBuilding?.id
            val marker = Marker(view).apply {
              position = GeoPoint(b.latitude, b.longitude)
              title = b.name
              snippet = b.architects.joinToString(", ")
              setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
              icon = if (isSelected) selectedPin else individualPin
              setInfoWindow(null)
              setOnMarkerClickListener { _, _ ->
                currentOnBuildingClick(b)
                true
              }
            }
            view.overlays.add(marker)
          }
        }
        is ComputedMapPins.Clustered -> {
          for (cluster in computedPins.clusters) {
            val cacheKey = cluster.label to cluster.count
            val iconDrawable =
              clusterIconCache.getOrPut(cacheKey) {
                createClusterPinDrawable(context, cluster.label, cluster.count)
              }
            val marker = Marker(view).apply {
              position = GeoPoint(cluster.latitude, cluster.longitude)
              title = "${cluster.label} (${cluster.count}件)"
              setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
              icon = iconDrawable
              setInfoWindow(null)
              setOnMarkerClickListener { _, _ ->
                currentOnClusterClick(cluster)
                true
              }
            }
            view.overlays.add(marker)
          }
        }
      }

      // Keep MyLocationNewOverlay above markers if attached
      if (view.overlays.contains(locationOverlay)) {
        view.overlays.remove(locationOverlay)
        view.overlays.add(locationOverlay)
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

private fun createIndividualPinDrawable(context: Context, selected: Boolean): Drawable {
  val density = context.resources.displayMetrics.density
  val widthDp = if (selected) 34f else 26f
  val heightDp = if (selected) 44f else 34f
  val width = (widthDp * density).toInt().coerceAtLeast(1)
  val height = (heightDp * density).toInt().coerceAtLeast(1)

  val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
  val canvas = Canvas(bitmap)
  val paint = Paint(Paint.ANTI_ALIAS_FLAG)

  val cx = width / 2f
  val radius = width * 0.40f
  val circleCy = radius + density * 1.5f
  val tipY = height - density * 1.5f

  // Teardrop pin path
  val path = Path().apply {
    addCircle(cx, circleCy, radius, Path.Direction.CW)
    moveTo(cx - radius * 0.72f, circleCy + radius * 0.55f)
    lineTo(cx, tipY)
    lineTo(cx + radius * 0.72f, circleCy + radius * 0.55f)
    close()
  }

  // White outline
  paint.color = Color.WHITE
  paint.style = Paint.Style.STROKE
  paint.strokeWidth = density * if (selected) 3.0f else 2.2f
  paint.strokeJoin = Paint.Join.ROUND
  canvas.drawPath(path, paint)

  // Red fill
  paint.color = if (selected) SELECTED_PIN_COLOR else INDIVIDUAL_PIN_COLOR
  paint.style = Paint.Style.FILL
  canvas.drawPath(path, paint)

  // Inner dot
  paint.color = if (selected) Color.rgb(255, 235, 59) else Color.WHITE
  canvas.drawCircle(cx, circleCy, radius * 0.36f, paint)

  return BitmapDrawable(context.resources, bitmap)
}

private fun createClusterPinDrawable(
  context: Context,
  label: String,
  count: Int,
): Drawable {
  val density = context.resources.displayMetrics.density
  val displayLabel = if (label.length > 6) label.take(6) else label
  val countText = "${count}件"

  val titlePaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE
      textSize = 11f * density
      typeface = Typeface.DEFAULT_BOLD
      textAlign = Paint.Align.CENTER
    }
  val countPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE
      textSize = 12f * density
      typeface = Typeface.DEFAULT_BOLD
      textAlign = Paint.Align.CENTER
    }

  val textWidth = maxOf(titlePaint.measureText(displayLabel), countPaint.measureText(countText))
  val padH = 10f * density
  val padV = 6f * density
  val lineGap = 2f * density

  val titleMetrics = titlePaint.fontMetrics
  val countMetrics = countPaint.fontMetrics
  val titleHeight = titleMetrics.descent - titleMetrics.ascent
  val countHeight = countMetrics.descent - countMetrics.ascent

  val pillWidth = maxOf(textWidth + padH * 2f, 48f * density)
  val pillHeight = padV * 2f + titleHeight + lineGap + countHeight
  val strokeWidth = 2.2f * density

  val width = (pillWidth + strokeWidth * 2f).toInt().coerceAtLeast(1)
  val height = (pillHeight + strokeWidth * 2f).toInt().coerceAtLeast(1)
  val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
  val canvas = Canvas(bitmap)

  val rect =
    RectF(
      strokeWidth,
      strokeWidth,
      width - strokeWidth,
      height - strokeWidth,
    )
  val corner = 14f * density

  val fillPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = CLUSTER_PIN_COLOR
      style = Paint.Style.FILL
    }
  val strokePaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE
      style = Paint.Style.STROKE
      this.strokeWidth = strokeWidth
    }

  canvas.drawRoundRect(rect, corner, corner, fillPaint)
  canvas.drawRoundRect(rect, corner, corner, strokePaint)

  val centerX = width / 2f
  val firstBaseline = strokeWidth + padV - titleMetrics.ascent
  val secondBaseline = firstBaseline + titleMetrics.descent + lineGap - countMetrics.ascent
  canvas.drawText(displayLabel, centerX, firstBaseline, titlePaint)
  canvas.drawText(countText, centerX, secondBaseline, countPaint)

  return BitmapDrawable(context.resources, bitmap)
}
