package com.shiraitamotsu.architecturemap.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shiraitamotsu.architecturemap.data.ArchitectureRepository
import com.shiraitamotsu.architecturemap.data.Building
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
  val selectedBuilding: Building? = null,
  val syncMetadata: SyncMetadata? = null,
  val showInfoDialog: Boolean = false,
)

class MainScreenViewModel(
  private val repository: ArchitectureRepository,
) : ViewModel() {

  private val searchQuery = MutableStateFlow("")
  private val viewMode = MutableStateFlow(ViewMode.MAP)
  private val selectedBuilding = MutableStateFlow<Building?>(null)
  private val isLoading = MutableStateFlow(true)
  private val isSyncing = MutableStateFlow(false)
  private val showInfoDialog = MutableStateFlow(false)

  private val _cameraCommands = MutableSharedFlow<CameraCommand>(extraBufferCapacity = 4)
  val cameraCommands = _cameraCommands.asSharedFlow()

  private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
  val messages = _messages.asSharedFlow()

  private data class UiFlags(
    val query: String,
    val mode: ViewMode,
    val selected: Building?,
    val loading: Boolean,
    val syncing: Boolean,
    val infoOpen: Boolean,
  )

  private val uiFlags =
    combine(
      searchQuery,
      viewMode,
      selectedBuilding,
      isLoading,
      isSyncing,
      showInfoDialog,
    ) { values ->
      UiFlags(
        query = values[0] as String,
        mode = values[1] as ViewMode,
        selected = values[2] as Building?,
        loading = values[3] as Boolean,
        syncing = values[4] as Boolean,
        infoOpen = values[5] as Boolean,
      )
    }

  private val allBuildingsState: StateFlow<List<Building>> =
    repository.buildings.stateIn(
      scope = viewModelScope,
      started = SharingStarted.Eagerly,
      initialValue = emptyList(),
    )

  val uiState: StateFlow<MainUiState> =
    combine(allBuildingsState, repository.syncMetadata, uiFlags) { allBuildings, meta, flags ->
        val filtered = filterBuildings(allBuildings, flags.query)
        MainUiState(
          isLoading = flags.loading,
          isSyncing = flags.syncing,
          buildings = filtered,
          totalCount = allBuildings.size,
          searchQuery = flags.query,
          viewMode = flags.mode,
          selectedBuilding = flags.selected,
          syncMetadata = meta,
          showInfoDialog = flags.infoOpen,
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MainUiState(),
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
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return MainScreenViewModel(repository) as T
    }
  }
}
