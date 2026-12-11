package com.shiraitamotsu.architecturemap.ui.main

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shiraitamotsu.architecturemap.data.Building
import com.shiraitamotsu.architecturemap.data.DefaultArchitectureRepository
import com.shiraitamotsu.architecturemap.data.GitHubDataConfig
import com.shiraitamotsu.architecturemap.data.SyncMetadata
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val repository = remember(context) { DefaultArchitectureRepository(context) }
  val viewModel: MainScreenViewModel =
    viewModel(factory = MainScreenViewModel.Factory(repository))

  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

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
      // Keep TopAppBar + SearchAndModeBar in a single elevated Surface above the map
      Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth().zIndex(2f),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          TopAppBar(
            title = {
              Column {
                Text("名建築マップ", maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                  text = "${uiState.buildings.size} / ${uiState.totalCount} 件",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            },
            colors =
              TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
              ),
            actions = {
              IconButton(
                onClick = { viewModel.syncFromGitHub() },
                enabled = !uiState.isSyncing,
              ) {
                if (uiState.isSyncing) {
                  CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                  Icon(Icons.Default.Refresh, contentDescription = "GitHubから手動更新")
                }
              }
              IconButton(onClick = { viewModel.setInfoDialogVisible(true) }) {
                Icon(Icons.Default.Info, contentDescription = "データ情報・出典")
              }
            },
          )

          if (uiState.isSyncing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          }

          SearchAndModeBar(
            query = uiState.searchQuery,
            viewMode = uiState.viewMode,
            onQueryChange = viewModel::onSearchQueryChange,
            onViewModeChange = viewModel::onViewModeChange,
          )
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
                hasLocationPermission = hasLocationPermission,
                cameraCommands = viewModel.cameraCommands,
                onBuildingClick = { viewModel.selectBuilding(it, focusMap = false) },
                modifier = Modifier.fillMaxSize().clipToBounds(),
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
private fun SearchAndModeBar(
  query: String,
  viewMode: ViewMode,
  onQueryChange: (String) -> Unit,
  onViewModeChange: (ViewMode) -> Unit,
) {
  Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    OutlinedTextField(
      value = query,
      onValueChange = onQueryChange,
      modifier = Modifier.fillMaxWidth(),
      singleLine = true,
      placeholder = { Text("建物名・建築家・都道府県・市区町村・様式") },
      leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
      trailingIcon = {
        if (query.isNotEmpty()) {
          IconButton(onClick = { onQueryChange("") }) {
            Icon(Icons.Default.Close, contentDescription = "クリア")
          }
        }
      },
    )

    Row(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      FilterChip(
        selected = viewMode == ViewMode.MAP,
        onClick = { onViewModeChange(ViewMode.MAP) },
        label = { Text("マップ") },
        leadingIcon = { Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp)) },
      )
      FilterChip(
        selected = viewMode == ViewMode.LIST,
        onClick = { onViewModeChange(ViewMode.LIST) },
        label = { Text("一覧") },
        leadingIcon = {
          Icon(
            Icons.AutoMirrored.Filled.List,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
        },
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
