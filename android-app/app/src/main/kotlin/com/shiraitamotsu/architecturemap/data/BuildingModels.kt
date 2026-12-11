package com.shiraitamotsu.architecturemap.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Building(
  val id: String,
  val name: String,
  @SerialName("name_en") val nameEn: String? = null,
  val architects: List<String> = emptyList(),
  @SerialName("inception_year") val inceptionYear: Int? = null,
  val latitude: Double,
  val longitude: Double,
  val country: String? = null,
  val prefecture: String? = null,
  val municipality: String? = null,
  val location: String? = null,
  val styles: List<String> = emptyList(),
  val summary: String? = null,
  @SerialName("wikipedia_url") val wikipediaUrl: String? = null,
  @SerialName("wikidata_url") val wikidataUrl: String? = null,
)

@Serializable
data class BuildingsPayload(
  @SerialName("schema_version") val schemaVersion: Int = 1,
  @SerialName("generated_at") val generatedAt: String = "",
  val preset: String = "",
  val count: Int = 0,
  val buildings: List<Building> = emptyList(),
)

@Serializable
data class ManifestPayload(
  @SerialName("schema_version") val schemaVersion: Int = 1,
  @SerialName("data_version") val dataVersion: String,
  @SerialName("generated_at") val generatedAt: String,
  val preset: String,
  val count: Int,
  @SerialName("data_file") val dataFile: String = "buildings.json",
  val sha256: String,
)

data class SyncMetadata(
  val dataVersion: String,
  val generatedAt: String,
  val preset: String,
  val count: Int,
  val sha256: String,
  val syncedAtEpochMs: Long,
)

sealed interface SyncResult {
  data class Updated(val count: Int, val dataVersion: String) : SyncResult
  data class UpToDate(val count: Int, val dataVersion: String) : SyncResult
}
