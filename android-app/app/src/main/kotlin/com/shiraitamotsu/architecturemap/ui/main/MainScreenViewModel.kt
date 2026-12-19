package com.shiraitamotsu.architecturemap.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shiraitamotsu.architecturemap.data.ArchitectureRepository
import com.shiraitamotsu.architecturemap.data.Building
import com.shiraitamotsu.architecturemap.data.DEFAULT_MAX_VISIBLE_PINS
import com.shiraitamotsu.architecturemap.data.MAX_VISIBLE_PINS_ALLOWED
import com.shiraitamotsu.architecturemap.data.MIN_VISIBLE_PINS
import com.shiraitamotsu.architecturemap.data.SyncMetadata
import com.shiraitamotsu.architecturemap.data.SyncResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ViewMode {
  MAP,
  LIST,
}

sealed interface CameraCommand {
  data class FocusBuilding(val building: Building, val zoom: Double = 16.0) : CameraCommand
  data class FitBuildings(val buildings: List<Building>) : CameraCommand
  data object MoveToMyLocation : CameraCommand
}

data class MainUiState(
  val isLoading: Boolean = true,
  val isSyncing: Boolean = false,
  val buildings: List<Building> = emptyList(),
  val totalCount: Int = 0,
  val searchQuery: String = "",
  val viewMode: ViewMode = ViewMode.MAP,
  val preferCluster: Boolean = false,
  val maxVisiblePins: Int = DEFAULT_MAX_VISIBLE_PINS,
  val mapStats: MapViewportStats = MapViewportStats(),
  val selectedBuilding: Building? = null,
  val syncMetadata: SyncMetadata? = null,
  val showInfoDialog: Boolean = false,
  val showPinLimitDialog: Boolean = false,
)

class MainScreenViewModel(
  private val repository: ArchitectureRepository,
  initialMaxVisiblePins: Int = DEFAULT_MAX_VISIBLE_PINS,
  private val onSaveMaxVisiblePins: (Int) -> Unit = {},
) : ViewModel() {

  private val searchQuery = MutableStateFlow("")
  private val viewMode = MutableStateFlow(ViewMode.MAP)
  private val preferCluster = MutableStateFlow(false)
  private val maxVisiblePins =
    MutableStateFlow(initialMaxVisiblePins.coerceIn(MIN_VISIBLE_PINS, MAX_VISIBLE_PINS_ALLOWED))
  private val mapStats = MutableStateFlow(MapViewportStats())
  private val selectedBuilding = MutableStateFlow<Building?>(null)
  private val isLoading = MutableStateFlow(true)
  private val isSyncing = MutableStateFlow(false)
  private val showInfoDialog = MutableStateFlow(false)
  private val showPinLimitDialog = MutableStateFlow(false)

  private val _cameraCommands = MutableSharedFlow<CameraCommand>(extraBufferCapacity = 4)
  val cameraCommands = _cameraCommands.asSharedFlow()

  private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
  val messages = _messages.asSharedFlow()

  private data class DisplayFlags(
    val query: String,
    val mode: ViewMode,
    val preferCluster: Boolean,
    val maxPins: Int,
    val stats: MapViewportStats,
  )

  private data class StatusFlags(
    val selected: Building?,
    val loading: Boolean,
    val syncing: Boolean,
    val infoOpen: Boolean,
    val pinLimitOpen: Boolean,
  )

  private val displayFlags =
    combine(searchQuery, viewMode, preferCluster, maxVisiblePins, mapStats) {
      query,
      mode,
      cluster,
      maxPins,
      stats ->
      DisplayFlags(query, mode, cluster, maxPins, stats)
    }

  private val statusFlags =
    combine(selectedBuilding, isLoading, isSyncing, showInfoDialog, showPinLimitDialog) {
      selected,
      loading,
      syncing,
      infoOpen,
      pinLimitOpen ->
      StatusFlags(selected, loading, syncing, infoOpen, pinLimitOpen)
    }

  private val allBuildingsState: StateFlow<List<Building>> =
    repository.buildings.stateIn(
      scope = viewModelScope,
      started = SharingStarted.Eagerly,
      initialValue = emptyList(),
    )

  val uiState: StateFlow<MainUiState> =
    combine(allBuildingsState, repository.syncMetadata, displayFlags, statusFlags) {
      allBuildings,
      meta,
      display,
      status ->
      val filtered = filterBuildings(allBuildings, display.query)
      MainUiState(
        isLoading = status.loading,
        isSyncing = status.syncing,
        buildings = filtered,
        totalCount = allBuildings.size,
        searchQuery = display.query,
        viewMode = display.mode,
        preferCluster = display.preferCluster,
        maxVisiblePins = display.maxPins,
        mapStats = display.stats,
        selectedBuilding = status.selected,
        syncMetadata = meta,
        showInfoDialog = status.infoOpen,
        showPinLimitDialog = status.pinLimitOpen,
      )
    }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MainUiState(maxVisiblePins = maxVisiblePins.value),
      )

  init {
    viewModelScope.launch {
      try {
        repository.initializeIfNeeded()
      } catch (e: Exception) {
        _messages.tryEmit("初期データの読み込みに失敗しました: ${e.message ?: "不明なエラー"}")
      } finally {
        isLoading.value = false
      }
    }
  }

  fun onSearchQueryChange(query: String) {
    searchQuery.value = query
  }

  fun searchByTerm(term: String) {
    val trimmed = term.trim()
    if (trimmed.isEmpty()) return
    searchQuery.value = trimmed
    selectedBuilding.value = null
    if (viewMode.value == ViewMode.MAP) {
      val matching = filterBuildings(allBuildingsState.value, trimmed)
      if (matching.isNotEmpty()) {
        _cameraCommands.tryEmit(CameraCommand.FitBuildings(matching))
      }
    }
  }

  fun onViewModeChange(mode: ViewMode) {
    viewMode.value = mode
  }

  fun toggleClusterMode() {
    val stats = mapStats.value
    if (!preferCluster.value && stats.isAutoClustered) {
      _messages.tryEmit(
        "画面内(${stats.inViewportCount}件)が上限(${maxVisiblePins.value}件)を超えているため都道府県クラスタ表示中です。ズームインするかメニューで上限値を変更してください"
      )
      return
    }
    preferCluster.value = !preferCluster.value
  }

  fun setClusterMode(cluster: Boolean) {
    preferCluster.value = cluster
  }

  fun zoomIntoCluster(cluster: PrefectureCluster) {
    if (cluster.buildings.isEmpty()) return
    preferCluster.value = false
    _cameraCommands.tryEmit(CameraCommand.FitBuildings(cluster.buildings))
  }

  fun onViewportStatsChanged(stats: MapViewportStats) {
    if (mapStats.value != stats) {
      mapStats.value = stats
    }
  }

  fun setPinLimitDialogVisible(visible: Boolean) {
    showPinLimitDialog.value = visible
  }

  fun updateMaxVisiblePins(limit: Int) {
    val coerced = limit.coerceIn(MIN_VISIBLE_PINS, MAX_VISIBLE_PINS_ALLOWED)
    maxVisiblePins.value = coerced
    onSaveMaxVisiblePins(coerced)
    showPinLimitDialog.value = false
    _messages.tryEmit("個別ピンの描画上限を ${coerced}件 に設定しました")
  }

  fun selectBuilding(building: Building?, focusMap: Boolean = false) {
    selectedBuilding.value = building
    if (building != null && focusMap) {
      viewMode.value = ViewMode.MAP
      _cameraCommands.tryEmit(CameraCommand.FocusBuilding(building))
    }
  }

  fun fitAllVisibleBuildings() {
    val current = uiState.value.buildings
    if (current.isNotEmpty()) {
      _cameraCommands.tryEmit(CameraCommand.FitBuildings(current))
    }
  }

  fun requestMyLocationFocus() {
    _cameraCommands.tryEmit(CameraCommand.MoveToMyLocation)
  }

  fun setInfoDialogVisible(visible: Boolean) {
    showInfoDialog.value = visible
  }

  fun syncFromGitHub(force: Boolean = false) {
    if (isSyncing.value) return
    viewModelScope.launch {
      isSyncing.value = true
      try {
        when (val result = repository.syncFromGitHub(force = force)) {
          is SyncResult.Updated -> {
            _messages.tryEmit("更新完了: ${result.count}件の建築データを同期しました")
          }
          is SyncResult.UpToDate -> {
            _messages.tryEmit("すでに最新データです（${result.count}件）")
          }
        }
      } catch (e: Exception) {
        _messages.tryEmit("同期に失敗しました（オフラインデータは保持されています）: ${e.message ?: "通信エラー"}")
      } finally {
        isSyncing.value = false
      }
    }
  }

  private fun filterBuildings(buildings: List<Building>, query: String): List<Building> {
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return buildings
    return buildings.filter { b ->
      tokens.all { token -> matchesToken(b, token) }
    }
  }

  private fun matchesToken(b: Building, token: String): Boolean {
    return b.name.lowercase().contains(token) ||
      (b.nameEn?.lowercase()?.contains(token) == true) ||
      b.architects.any { it.lowercase().contains(token) } ||
      (b.prefecture?.lowercase()?.contains(token) == true) ||
      (b.municipality?.lowercase()?.contains(token) == true) ||
      (b.location?.lowercase()?.contains(token) == true) ||
      (b.country?.lowercase()?.contains(token) == true) ||
      b.styles.any { it.lowercase().contains(token) } ||
      (b.inceptionYear?.toString()?.contains(token) == true)
  }

  class Factory(
    private val repository: ArchitectureRepository,
    private val initialMaxVisiblePins: Int = DEFAULT_MAX_VISIBLE_PINS,
    private val onSaveMaxVisiblePins: (Int) -> Unit = {},
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return MainScreenViewModel(
        repository = repository,
        initialMaxVisiblePins = initialMaxVisiblePins,
        onSaveMaxVisiblePins = onSaveMaxVisiblePins,
      ) as T
    }
  }
}
