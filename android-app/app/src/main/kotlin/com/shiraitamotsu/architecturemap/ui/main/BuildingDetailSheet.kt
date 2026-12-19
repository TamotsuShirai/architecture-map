package com.shiraitamotsu.architecturemap.ui.main

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiraitamotsu.architecturemap.data.Building

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BuildingDetailSheet(
  building: Building,
  onDismiss: () -> Unit,
  onFocusOnMap: (Building) -> Unit,
  onSearchTermClick: (String) -> Unit,
) {
  val context = LocalContext.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp)
          .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = building.name,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
      )
      if (!building.nameEn.isNullOrBlank() && building.nameEn != building.name) {
        Text(
          text = building.nameEn,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (building.architects.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "設計（タップで検索）",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            building.architects.forEach { architect ->
              AssistChip(
                onClick = { onSearchTermClick(architect) },
                label = { Text(architect) },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                },
              )
            }
          }
        }
      }

      val hasLocationOrYear =
        building.inceptionYear != null ||
          !building.prefecture.isNullOrBlank() ||
          !building.municipality.isNullOrBlank() ||
          !building.location.isNullOrBlank()

      if (hasLocationOrYear) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "年代・地域（タップで検索）",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            building.inceptionYear?.let { year ->
              AssistChip(
                onClick = { onSearchTermClick(year.toString()) },
                label = { Text("${year}年") },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Default.CalendarToday,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                },
              )
            }
            building.prefecture?.takeIf { it.isNotBlank() }?.let { pref ->
              AssistChip(
                onClick = { onSearchTermClick(pref) },
                label = { Text(pref) },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                },
              )
            }
            building.municipality?.takeIf { it.isNotBlank() }?.let { muni ->
              AssistChip(
                onClick = { onSearchTermClick(muni) },
                label = { Text(muni) },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                },
              )
            }
            if (building.prefecture.isNullOrBlank() &&
              building.municipality.isNullOrBlank() &&
              !building.location.isNullOrBlank()
            ) {
              AssistChip(
                onClick = { onSearchTermClick(building.location) },
                label = { Text(building.location) },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                },
              )
            }
          }
        }
      }

      if (building.styles.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "ジャンル・様式（タップで検索）",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            building.styles.forEach { style ->
              AssistChip(
                onClick = { onSearchTermClick(style) },
                label = { Text(style) },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Default.Category,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                },
              )
            }
          }
        }
      }

      if (!building.summary.isNullOrBlank()) {
        HorizontalDivider()
        Text(
          text = building.summary,
          style = MaterialTheme.typography.bodyMedium,
        )
      }

      HorizontalDivider()

      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(
          onClick = { onFocusOnMap(building) },
        ) {
          Icon(Icons.Default.CenterFocusStrong, contentDescription = null)
          Spacer(Modifier.width(6.dp))
          Text("地図で中心表示")
        }

        OutlinedButton(
          onClick = {
            val query =
              listOfNotNull(building.name, building.architects.firstOrNull())
                .joinToString(" ")
            val url = "https://www.google.com/search?q=${Uri.encode(query)}"
            runCatching {
              context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
          },
        ) {
          Icon(Icons.Default.Search, contentDescription = null)
          Spacer(Modifier.width(6.dp))
          Text("Google検索")
        }

        if (!building.wikipediaUrl.isNullOrBlank()) {
          OutlinedButton(
            onClick = {
              runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(building.wikipediaUrl)))
              }
            },
          ) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Wikipedia")
          }
        }

        if (!building.wikidataUrl.isNullOrBlank()) {
          OutlinedButton(
            onClick = {
              runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(building.wikidataUrl)))
              }
            },
          ) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Wikidata")
          }
        }
      }
    }
  }
}
