package com.shiraitamotsu.architecturemap.ui.main

import com.shiraitamotsu.architecturemap.data.ArchitectureRepository
import com.shiraitamotsu.architecturemap.data.Building
import com.shiraitamotsu.architecturemap.data.SyncMetadata
import com.shiraitamotsu.architecturemap.data.SyncResult
import junit.framework.TestCase.assertEquals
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
  fun searchQuery_filtersByNameAndArchitect() = runTest {
    val repo = FakeArchitectureRepository()
    val viewModel = MainScreenViewModel(repo)
    val job = backgroundScope.launch(testDispatcher) { viewModel.uiState.collect() }

    assertEquals(2, viewModel.uiState.value.buildings.size)

    viewModel.onSearchQueryChange("伊東豊雄")
    assertEquals(1, viewModel.uiState.value.buildings.size)
    assertEquals("せんだいメディアテーク", viewModel.uiState.value.buildings.first().name)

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
      ),
      Building(
        id = "Q1138857",
        name = "国立文楽劇場",
        architects = listOf("黒川紀章"),
        inceptionYear = 1984,
        latitude = 34.6675,
        longitude = 135.508611,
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
        )
    _buildings.value = updated
    _syncMetadata.value =
      SyncMetadata("20261211-000002", "2026-12-11T01:00:00Z", "japan", 3, "def", 2000L)
    return SyncResult.Updated(3, "20261211-000002")
  }
}
