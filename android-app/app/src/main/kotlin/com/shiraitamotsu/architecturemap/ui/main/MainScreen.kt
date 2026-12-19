package com.shiraitamotsu.architecturemap.ui.main

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shiraitamotsu.architecturemap.data.AppPreferences
import com.shiraitamotsu.architecturemap.data.Building
import com.shiraitamotsu.architecturemap.data.DefaultArchitectureRepository
import com.shiraitamotsu.architecturemap.data.GitHubDataConfig
import com.shiraitamotsu.architecturemap.data.MAX_VISIBLE_PINS_ALLOWED
import com.shiraitamotsu.architecturemap.data.MIN_VISIBLE_PINS
import com.shiraitamotsu.architecturemap.data.SyncMetadata
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CLUSTER_BLUE = Color(0xFF1976D2)
private val PIN_RED = Color(0xFFD32F2F)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val repository = remember(context) { DefaultArchitectureRepository(context) }
  val appPreferences = remember(context) { AppPreferences(context) }
  val viewModel: MainScreenViewModel =
    viewModel(
      factory =
        MainScreenViewModel.Factory(
          repository = repository,
          initialMaxVisiblePins = appPreferences.loadMaxVisiblePins(),
          onSaveMaxVisiblePins = appPreferences::saveMaxVisiblePins,
        )
    )

  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  var menuExpanded by remember { mutableStateOf(false) }

  var hasLocationPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
          PackageManager.PERMISSION_GRANTED
    )
  }

  val locationPermissionLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
      val granted =
        permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
          permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
      hasLocationPermission = granted
      if (granted) {
        viewModel.requestMyLocationFocus()
      }
    }

  LaunchedEffect(viewModel) {
    viewModel.messages.collect { message ->
      snackbarHostState.showSnackbar(message)
    }
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      // Fixed-height header surface above the map; progress indicator overlays without shifting height
      Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth().zIndex(2f),
      ) {
        Box(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.fillMaxWidth()) {
            TopAppBar(
              title = {
                Column {
                  Text("名建築マップ", maxLines = 1, overflow = TextOverflow.Ellipsis)
                  Text(
                    text = "${uiState.buildings.size} / ${uiState.totalCount} 件",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              },
              colors =
                TopAppBarDefaults.topAppBarColors(
                  containerColor = MaterialTheme.colorScheme.surface,
                ),
              actions = {
                Box {
                  IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.Menu, contentDescription = "メニュー")
                  }
                  DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                  ) {
                    DropdownMenuItem(
                      text = { Text("マップ表示") },
                      leadingIcon = { Icon(Icons.Default.Map, contentDescription = null) },
                      trailingIcon = {
                        if (uiState.viewMode == ViewMode.MAP) {
                          Icon(Icons.Default.Check, contentDescription = "選択中")
                        }
                      },
                      onClick = {
                        menuExpanded = false
                        viewModel.onViewModeChange(ViewMode.MAP)
                      },
                    )
                    DropdownMenuItem(
                      text = { Text("一覧表示") },
                      leadingIcon = {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = null)
                      },
                      trailingIcon = {
                        if (uiState.viewMode == ViewMode.LIST) {
                          Icon(Icons.Default.Check, contentDescription = "選択中")
                        }
                      },
                      onClick = {
                        menuExpanded = false
                        viewModel.onViewModeChange(ViewMode.LIST)
                      },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                      text = {
                        Text(
                          if (uiState.preferCluster) "個別ピン表示へ切替" else "都道府県クラスタへ切替"
                        )
                      },
                      leadingIcon = {
                        Icon(
                          if (uiState.preferCluster) Icons.Default.LocationOn
                          else Icons.Default.BubbleChart,
                          contentDescription = null,
                        )
                      },
                      onClick = {
                        menuExpanded = false
                        viewModel.toggleClusterMode()
                      },
                    )
                    DropdownMenuItem(
                      text = { Text("最新データの更新") },
                      leadingIcon = {
                        if (uiState.isSyncing) {
                          CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                          Icon(Icons.Default.Refresh, contentDescription = null)
                        }
                      },
                      enabled = !uiState.isSyncing,
                      onClick = {
                        menuExpanded = false
                        viewModel.syncFromGitHub()
                      },
                    )
                    DropdownMenuItem(
                      text = {
                        Column {
                          Text("描画ピンの上限値設定")
                          Text(
                            text = "現在: ${uiState.maxVisiblePins} 件",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                          )
                        }
                      },
                      leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null) },
                      onClick = {
                        menuExpanded = false
                        viewModel.setPinLimitDialogVisible(true)
                      },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                      text = { Text("情報・ライセンス") },
                      leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                      onClick = {
                        menuExpanded = false
                        viewModel.setInfoDialogVisible(true)
                      },
                    )
                  }
                }
              },
            )

            CompactSearchBar(
              query = uiState.searchQuery,
              onQueryChange = viewModel::onSearchQueryChange,
            )
          }

          if (uiState.isSyncing) {
            LinearProgressIndicator(
              modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
            )
          }
        }
      }
    },
  ) { innerPadding ->
    Box(
      modifier =
        Modifier.fillMaxSize()
          .padding(innerPadding)
          .clipToBounds()
          .zIndex(0f),
    ) {
      if (uiState.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          CircularProgressIndicator()
        }
      } else {
        when (uiState.viewMode) {
          ViewMode.MAP -> {
            Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
              OsmMapView(
                buildings = uiState.buildings,
                selectedBuilding = uiState.selectedBuilding,
                preferCluster = uiState.preferCluster,
                maxVisiblePins = uiState.maxVisiblePins,
                hasLocationPermission = hasLocationPermission,
                cameraCommands = viewModel.cameraCommands,
                onBuildingClick = { viewModel.selectBuilding(it, focusMap = false) },
                onClusterClick = { viewModel.zoomIntoCluster(it) },
                onViewportStatsChanged = viewModel::onViewportStatsChanged,
                modifier = Modifier.fillMaxSize().clipToBounds(),
              )

              // Status badge at top-left inside map area
              MapStatusBadge(
                stats = uiState.mapStats,
                maxVisiblePins = uiState.maxVisiblePins,
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
              )

              // Cluster <-> Individual toggle button at bottom-left
              ClusterToggleButton(
                isClustered = uiState.mapStats.isClustered,
                preferCluster = uiState.preferCluster,
                isAutoClustered = uiState.mapStats.isAutoClustered,
                onClick = { viewModel.toggleClusterMode() },
                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
              )

              Column(
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.End,
              ) {
                SmallFloatingActionButton(
                  onClick = { viewModel.fitAllVisibleBuildings() },
                ) {
                  Icon(Icons.Default.FitScreen, contentDescription = "全体表示")
                }

                FloatingActionButton(
                  onClick = {
                    if (hasLocationPermission) {
                      viewModel.requestMyLocationFocus()
                    } else {
                      locationPermissionLauncher.launch(
                        arrayOf(
                          Manifest.permission.ACCESS_FINE_LOCATION,
                          Manifest.permission.ACCESS_COARSE_LOCATION,
                        )
                      )
                    }
                  },
                ) {
                  Icon(Icons.Default.MyLocation, contentDescription = "現在地へ移動")
                }
              }
            }
          }

          ViewMode.LIST -> {
            BuildingListView(
              buildings = uiState.buildings,
              onBuildingClick = { viewModel.selectBuilding(it, focusMap = true) },
            )
          }
        }
      }
    }
  }

  val selected = uiState.selectedBuilding
  if (selected != null) {
    BuildingDetailSheet(
      building = selected,
      onDismiss = { viewModel.selectBuilding(null) },
      onFocusOnMap = { building ->
        viewModel.selectBuilding(building, focusMap = true)
      },
      onSearchTermClick = { term ->
        viewModel.searchByTerm(term)
      },
    )
  }

  if (uiState.showPinLimitDialog) {
    PinLimitDialog(
      currentLimit = uiState.maxVisiblePins,
      onSave = { viewModel.updateMaxVisiblePins(it) },
      onDismiss = { viewModel.setPinLimitDialogVisible(false) },
    )
  }

  if (uiState.showInfoDialog) {
    DataInfoDialog(
      metadata = uiState.syncMetadata,
      onForceSync = {
        viewModel.setInfoDialogVisible(false)
        viewModel.syncFromGitHub(force = true)
      },
      onDismiss = { viewModel.setInfoDialogVisible(false) },
    )
  }
}

@Composable
private fun CompactSearchBar(
  query: String,
  onQueryChange: (String) -> Unit,
) {
  Box(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(12.dp),
      color = MaterialTheme.colorScheme.surfaceContainerLow,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier = Modifier.fillMaxWidth().height(46.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.Default.Search,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Box(
          modifier = Modifier.weight(1f),
          contentAlignment = Alignment.CenterStart,
        ) {
          if (query.isEmpty()) {
            Text(
              text = "建物名・建築家など",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          BasicTextField(
            value = query,
            onValueChange = { text -> onQueryChange(text.replace('\n', ' ')) },
            singleLine = true,
            maxLines = 1,
            textStyle =
              MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface,
              ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth(),
          )
        }
        if (query.isNotEmpty()) {
          IconButton(
            onClick = { onQueryChange("") },
            modifier = Modifier.size(32.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Close,
              contentDescription = "クリア",
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun MapStatusBadge(
  stats: MapViewportStats,
  maxVisiblePins: Int,
  modifier: Modifier = Modifier,
) {
  val text =
    when {
      stats.isAutoClustered ->
        "上限(${maxVisiblePins})超過のためクラスタ表示・画面内 ${stats.inViewportCount}件"
      stats.isClustered -> "都道府県クラスタ ${stats.renderedCount}件（画面内 ${stats.inViewportCount}件）"
      else -> "画面内 ${stats.renderedCount}件"
    }
  val bgColor =
    if (stats.isClustered) {
      CLUSTER_BLUE.copy(alpha = 0.90f)
    } else {
      MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
    }
  val contentColor =
    if (stats.isClustered) Color.White else MaterialTheme.colorScheme.onSurface

  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(16.dp),
    color = bgColor,
    shadowElevation = 2.dp,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      color = contentColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
    )
  }
}

@Composable
private fun ClusterToggleButton(
  isClustered: Boolean,
  preferCluster: Boolean,
  isAutoClustered: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val activeColor = if (isClustered) CLUSTER_BLUE else PIN_RED
  val label =
    when {
      isAutoClustered -> "自動クラスタ"
      preferCluster -> "クラスタ表示"
      else -> "個別ピン"
    }

  Surface(
    onClick = onClick,
    modifier = modifier,
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surface,
    shadowElevation = 4.dp,
    border = BorderStroke(1.5.dp, activeColor),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector =
          if (isClustered) Icons.Default.BubbleChart else Icons.Default.LocationOn,
        contentDescription = "クラスタ表示と個別ピン表示を切替",
        tint = activeColor,
        modifier = Modifier.size(18.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = activeColor,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun BuildingListView(
  buildings: List<Building>,
  onBuildingClick: (Building) -> Unit,
) {
  if (buildings.isEmpty()) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      Text(
        text = "該当する建築が見つかりません",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    return
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items(buildings, key = { it.id }) { building ->
      Card(
        modifier = Modifier.fillMaxWidth().clickable { onBuildingClick(building) },
        colors =
          CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
          ),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text = building.name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          val areaText =
            listOfNotNull(building.prefecture, building.municipality)
              .joinToString("")
              .ifBlank { building.location ?: "" }
          val metaParts = buildList {
            if (building.architects.isNotEmpty()) add(building.architects.joinToString(", "))
            building.inceptionYear?.let { add("${it}年") }
            if (areaText.isNotBlank()) add(areaText)
          }
          if (metaParts.isNotEmpty()) {
            Text(
              text = metaParts.joinToString(" ・ "),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (!building.summary.isNullOrBlank()) {
            Text(
              text = building.summary,
              style = MaterialTheme.typography.bodySmall,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PinLimitDialog(
  currentLimit: Int,
  onSave: (Int) -> Unit,
  onDismiss: () -> Unit,
) {
  var text by remember(currentLimit) { mutableStateOf(currentLimit.toString()) }
  val parsed = text.trim().toIntOrNull()
  val isValid = parsed != null && parsed in MIN_VISIBLE_PINS..MAX_VISIBLE_PINS_ALLOWED
  val presets = listOf(100, 300, 500, 1000, 2000, 5000)

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("描画ピンの上限値設定") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "画面内の個別ピン数がこの値を超えると、自動的に都道府県クラスタ（青色）へ切り替わります。",
          style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
          value = text,
          onValueChange = { input -> text = input.filter { it.isDigit() }.take(5) },
          label = { Text("上限値（$MIN_VISIBLE_PINS〜$MAX_VISIBLE_PINS_ALLOWED）") },
          singleLine = true,
          isError = !isValid,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          presets.forEach { preset ->
            AssistChip(
              onClick = { text = preset.toString() },
              label = { Text(preset.toString()) },
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = { parsed?.let(onSave) },
        enabled = isValid,
      ) {
        Text("保存")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("キャンセル")
      }
    },
  )
}

@Composable
private fun DataInfoDialog(
  metadata: SyncMetadata?,
  onForceSync: () -> Unit,
  onDismiss: () -> Unit,
) {
  val dateText =
    metadata?.let {
      SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(it.syncedAtEpochMs))
    } ?: "未同期"

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("データ同期・ライセンス情報") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("データバージョン: ${metadata?.dataVersion ?: "-"}")
        Text("プリセット: ${metadata?.preset ?: "-"}")
        Text("登録件数: ${metadata?.count ?: 0} 件")
        Text("最終反映: $dateText")
        Spacer(Modifier.height(4.dp))
        Text(
          text = "同期元:\n${GitHubDataConfig.MANIFEST_URL}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = "地図: © OpenStreetMap contributors\n建築データ: Wikidata (CC0) / Wikipedia (CC BY-SA)",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text("閉じる")
      }
    },
    dismissButton = {
      TextButton(onClick = onForceSync) {
        Text("強制再取得")
      }
    },
  )
}
