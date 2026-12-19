package com.shiraitamotsu.architecturemap.ui.main

import com.shiraitamotsu.architecturemap.data.Building

data class MapViewport(
  val north: Double,
  val south: Double,
  val east: Double,
  val west: Double,
) {
  fun contains(lat: Double, lon: Double): Boolean {
    if (lat < south || lat > north) return false
    return if (east >= west) {
      lon in west..east
    } else {
      // Crosses antimeridian
      lon >= west || lon <= east
    }
  }

  /** Expand bounds slightly so pins near edges don't pop in/out abruptly during panning. */
  fun expanded(fraction: Double = 0.12): MapViewport {
    val latMargin = (north - south).coerceAtLeast(0.01) * fraction
    val lonSpan = if (east >= west) east - west else (360.0 - west + east)
    val lonMargin = lonSpan.coerceAtLeast(0.01) * fraction
    val newNorth = (north + latMargin).coerceAtMost(85.0)
    val newSouth = (south - latMargin).coerceAtLeast(-85.0)
    if (east >= west && lonSpan + lonMargin * 2 >= 360.0) {
      return MapViewport(newNorth, newSouth, 180.0, -180.0)
    }
    return MapViewport(
      north = newNorth,
      south = newSouth,
      east = east + lonMargin,
      west = west - lonMargin,
    )
  }
}

data class PrefectureCluster(
  val key: String,
  val label: String,
  val latitude: Double,
  val longitude: Double,
  val buildings: List<Building>,
) {
  val count: Int get() = buildings.size
}

data class MapViewportStats(
  val renderedCount: Int = 0,
  val inViewportCount: Int = 0,
  val isClustered: Boolean = false,
  val isAutoClustered: Boolean = false,
)

sealed interface ComputedMapPins {
  val inViewportCount: Int
  val isAutoClustered: Boolean

  data class Individual(
    val buildings: List<Building>,
    override val inViewportCount: Int,
  ) : ComputedMapPins {
    override val isAutoClustered: Boolean = false
  }

  data class Clustered(
    val clusters: List<PrefectureCluster>,
    override val inViewportCount: Int,
    override val isAutoClustered: Boolean,
  ) : ComputedMapPins
}

fun buildPrefectureClusters(buildings: List<Building>): List<PrefectureCluster> {
  val grouped =
    buildings.groupBy { b ->
      b.prefecture?.takeIf { it.isNotBlank() }
        ?: b.country?.takeIf { it.isNotBlank() }
        ?: "その他"
    }

  return grouped.entries
    .map { (key, list) ->
      val avgLat = list.sumOf { it.latitude } / list.size
      val avgLon = list.sumOf { it.longitude } / list.size
      PrefectureCluster(
        key = key,
        label = key,
        latitude = avgLat,
        longitude = avgLon,
        buildings = list,
      )
    }
    .sortedByDescending { it.count }
}

fun computeMapPins(
  allBuildings: List<Building>,
  prefectureClusters: List<PrefectureCluster>,
  viewport: MapViewport?,
  preferCluster: Boolean,
  maxIndividualPins: Int,
): ComputedMapPins {
  val padded = viewport?.expanded()
  val inViewport =
    if (padded == null) {
      allBuildings
    } else {
      allBuildings.filter { padded.contains(it.latitude, it.longitude) }
    }

  val autoCluster = !preferCluster && inViewport.size > maxIndividualPins
  val shouldCluster = preferCluster || autoCluster
  if (!shouldCluster) {
    return ComputedMapPins.Individual(
      buildings = inViewport,
      inViewportCount = inViewport.size,
    )
  }

  val visibleClusters =
    if (padded == null) {
      prefectureClusters
    } else {
      prefectureClusters.filter { padded.contains(it.latitude, it.longitude) }
    }

  return ComputedMapPins.Clustered(
    clusters = visibleClusters,
    inViewportCount = inViewport.size,
    isAutoClustered = autoCluster,
  )
}
