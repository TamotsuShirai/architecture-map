package com.shiraitamotsu.architecturemap.ui.main

import com.shiraitamotsu.architecturemap.data.ArchitectureRepository
import com.shiraitamotsu.architecturemap.data.Building
import com.shiraitamotsu.architecturemap.data.SyncMetadata
import com.shiraitamotsu.architecturemap.data.SyncResult
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainScreenViewModelTest {
  private val testDispatcher = UnconfinedTestDispatcher()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun searchQuery_filtersByPrefectureMunicipalityAndArchitect() = runTest {
    val repo = FakeArchitectureRepository()
    val viewModel = MainScreenViewModel(repo)
    val job = backgroundScope.launch(testDispatcher) { viewModel.uiState.collect() }

    assertEquals(2, viewModel.uiState.value.buildings.size)

    viewModel.onSearchQueryChange("宮城県")
    assertEquals(1, viewModel.uiState.value.buildings.size)
    assertEquals("せんだいメディアテーク", viewModel.uiState.value.buildings.first().name)

    viewModel.onSearchQueryChange("中央区")
    assertEquals(1, viewModel.uiState.value.buildings.size)
    assertEquals("国立文楽劇場", viewModel.uiState.value.buildings.first().name)

    viewModel.searchByTerm("ブルータリズム")
    assertEquals("ブルータリズム", viewModel.uiState.value.searchQuery)
    assertNull(viewModel.uiState.value.selectedBuilding)
    assertEquals(1, viewModel.uiState.value.buildings.size)

    job.cancel()
  }

  @Test
  fun syncFromGitHub_updatesBuildingCount() = runTest {
    val repo = FakeArchitectureRepository()
    val viewModel = MainScreenViewModel(repo)
    val job = backgroundScope.launch(testDispatcher) { viewModel.uiState.collect() }

    viewModel.syncFromGitHub()
    assertEquals(3, viewModel.uiState.value.buildings.size)
    assertEquals("20261211-000002", viewModel.uiState.value.syncMetadata?.dataVersion)

    job.cancel()
  }

  @Test
  fun maxVisiblePins_updatesAndInvokesCallback() = runTest {
    var savedLimit: Int? = null
    val repo = FakeArchitectureRepository()
    val viewModel =
      MainScreenViewModel(
        repository = repo,
        initialMaxVisiblePins = 1000,
        onSaveMaxVisiblePins = { savedLimit = it },
      )
    val job = backgroundScope.launch(testDispatcher) { viewModel.uiState.collect() }

    assertEquals(1000, viewModel.uiState.value.maxVisiblePins)
    assertFalse(viewModel.uiState.value.preferCluster)

    viewModel.updateMaxVisiblePins(500)
    assertEquals(500, viewModel.uiState.value.maxVisiblePins)
    assertEquals(500, savedLimit)

    viewModel.toggleClusterMode()
    assertTrue(viewModel.uiState.value.preferCluster)

    job.cancel()
  }

  @Test
  fun computeMapPins_filtersByViewportAndAutoClustersOverLimit() {
    val tokyo1 =
      Building("Q1", "T1", latitude = 35.68, longitude = 139.76, prefecture = "東京都")
    val tokyo2 =
      Building("Q2", "T2", latitude = 35.69, longitude = 139.77, prefecture = "東京都")
    val osaka1 =
      Building("Q3", "O1", latitude = 34.67, longitude = 135.50, prefecture = "大阪府")
    val all = listOf(tokyo1, tokyo2, osaka1)
    val clusters = buildPrefectureClusters(all)

    val tokyoViewport = MapViewport(north = 35.75, south = 35.60, east = 139.85, west = 139.65)
    val individual =
      computeMapPins(all, clusters, tokyoViewport, preferCluster = false, maxIndividualPins = 10)
    assertTrue(individual is ComputedMapPins.Individual)
    assertEquals(2, (individual as ComputedMapPins.Individual).buildings.size)
    assertFalse(individual.isAutoClustered)

    val autoClustered =
      computeMapPins(all, clusters, tokyoViewport, preferCluster = false, maxIndividualPins = 1)
    assertTrue(autoClustered is ComputedMapPins.Clustered)
    val clusteredResult = autoClustered as ComputedMapPins.Clustered
    assertTrue(clusteredResult.isAutoClustered)
    assertEquals(1, clusteredResult.clusters.size)
    assertEquals("東京都", clusteredResult.clusters.first().label)
    assertEquals(2, clusteredResult.clusters.first().count)

    val japanViewport = MapViewport(north = 46.0, south = 30.0, east = 146.0, west = 128.0)
    val manualCluster =
      computeMapPins(all, clusters, japanViewport, preferCluster = true, maxIndividualPins = 1000)
    assertTrue(manualCluster is ComputedMapPins.Clustered)
    assertFalse(manualCluster.isAutoClustered)
    assertEquals(2, (manualCluster as ComputedMapPins.Clustered).clusters.size)
  }
}

private class FakeArchitectureRepository : ArchitectureRepository {
  private val sampleInitial =
    listOf(
      Building(
        id = "Q988508",
        name = "せんだいメディアテーク",
        architects = listOf("伊東豊雄"),
        inceptionYear = 2001,
        latitude = 38.265556,
        longitude = 140.865556,
        prefecture = "宮城県",
        municipality = "仙台市青葉区",
        location = "宮城県仙台市青葉区",
      ),
      Building(
        id = "Q1138857",
        name = "国立文楽劇場",
        architects = listOf("黒川紀章"),
        inceptionYear = 1984,
        latitude = 34.6675,
        longitude = 135.508611,
        prefecture = "大阪府",
        municipality = "大阪市中央区",
        location = "大阪府大阪市中央区",
        styles = listOf("ブルータリズム"),
      ),
    )

  private val _buildings = MutableStateFlow<List<Building>>(emptyList())
  override val buildings: Flow<List<Building>> = _buildings

  private val _syncMetadata = MutableStateFlow<SyncMetadata?>(null)
  override val syncMetadata: Flow<SyncMetadata?> = _syncMetadata

  override suspend fun initializeIfNeeded() {
    _buildings.value = sampleInitial
    _syncMetadata.value =
      SyncMetadata("20261211-000001", "2026-12-11T00:00:00Z", "japan", 2, "abc", 1000L)
  }

  override suspend fun syncFromGitHub(force: Boolean): SyncResult {
    val updated =
      sampleInitial +
        Building(
          id = "Q2374140",
          name = "五島美術館",
          architects = listOf("吉田五十八"),
          inceptionYear = 1960,
          latitude = 35.612195,
          longitude = 139.635294,
          prefecture = "東京都",
          municipality = "世田谷区",
          location = "東京都世田谷区",
        )
    _buildings.value = updated
    _syncMetadata.value =
      SyncMetadata("20261211-000002", "2026-12-11T01:00:00Z", "japan", 3, "def", 2000L)
    return SyncResult.Updated(3, "20261211-000002")
  }
}
