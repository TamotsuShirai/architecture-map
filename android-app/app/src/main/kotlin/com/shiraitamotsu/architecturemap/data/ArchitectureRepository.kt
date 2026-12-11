package com.shiraitamotsu.architecturemap.data

import android.content.Context
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

object GitHubDataConfig {
  const val BASE_RAW_URL =
    "https://raw.githubusercontent.com/TamotsuShirai/architecture-map/main/data"
  const val MANIFEST_URL = "$BASE_RAW_URL/manifest.json"
}

interface ArchitectureRepository {
  val buildings: Flow<List<Building>>
  val syncMetadata: Flow<SyncMetadata?>

  suspend fun initializeIfNeeded()
  suspend fun syncFromGitHub(force: Boolean = false): SyncResult
}

class DefaultArchitectureRepository(
  context: Context,
) : ArchitectureRepository {
  private val appContext = context.applicationContext
  private val json = Json { ignoreUnknownKeys = true }
  private val dbHelper = ArchitectureDbHelper(appContext, json)
  private val httpClient =
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(30, TimeUnit.SECONDS)
      .build()

  private val _buildings = MutableStateFlow<List<Building>>(emptyList())
  override val buildings: Flow<List<Building>> = _buildings.asStateFlow()

  private val _syncMetadata = MutableStateFlow<SyncMetadata?>(null)
  override val syncMetadata: Flow<SyncMetadata?> = _syncMetadata.asStateFlow()

  override suspend fun initializeIfNeeded() {
    withContext(Dispatchers.IO) {
      if (!dbHelper.hasData()) {
        seedFromBundledAssets()
      }
      _buildings.value = dbHelper.getAllBuildings()
      _syncMetadata.value = dbHelper.getSyncMetadata()
    }
  }

  override suspend fun syncFromGitHub(force: Boolean): SyncResult =
    withContext(Dispatchers.IO) {
      val manifestText = fetchText(GitHubDataConfig.MANIFEST_URL)
      val remoteManifest = json.decodeFromString<ManifestPayload>(manifestText)
      val localMeta = dbHelper.getSyncMetadata()

      if (!force && localMeta != null && localMeta.sha256 == remoteManifest.sha256) {
        return@withContext SyncResult.UpToDate(
          count = localMeta.count,
          dataVersion = localMeta.dataVersion,
        )
      }

      val dataUrl = "${GitHubDataConfig.BASE_RAW_URL}/${remoteManifest.dataFile}"
      val buildingsText = fetchText(dataUrl)
      val actualSha256 = sha256Hex(buildingsText)
      if (remoteManifest.sha256.isNotBlank() && actualSha256 != remoteManifest.sha256) {
        throw IOException("ダウンロードしたデータの整合性チェック(SHA-256)に失敗しました")
      }

      val payload = json.decodeFromString<BuildingsPayload>(buildingsText)
      val newMeta =
        SyncMetadata(
          dataVersion = remoteManifest.dataVersion,
          generatedAt = remoteManifest.generatedAt,
          preset = remoteManifest.preset,
          count = payload.buildings.size,
          sha256 = actualSha256,
          syncedAtEpochMs = System.currentTimeMillis(),
        )

      dbHelper.replaceAll(payload.buildings, newMeta)
      _buildings.value = dbHelper.getAllBuildings()
      _syncMetadata.value = newMeta

      SyncResult.Updated(
        count = payload.buildings.size,
        dataVersion = remoteManifest.dataVersion,
      )
    }

  private fun seedFromBundledAssets() {
    val buildingsText =
      appContext.assets.open("buildings.json").bufferedReader().use { it.readText() }
    val manifestText =
      appContext.assets.open("manifest.json").bufferedReader().use { it.readText() }

    val payload = json.decodeFromString<BuildingsPayload>(buildingsText)
    val manifest = json.decodeFromString<ManifestPayload>(manifestText)
    val meta =
      SyncMetadata(
        dataVersion = manifest.dataVersion,
        generatedAt = manifest.generatedAt,
        preset = manifest.preset,
        count = payload.buildings.size,
        sha256 = manifest.sha256,
        syncedAtEpochMs = System.currentTimeMillis(),
      )
    dbHelper.replaceAll(payload.buildings, meta)
  }

  private fun fetchText(url: String): String {
    val request =
      Request.Builder()
        .url(url)
        .header("Cache-Control", "no-cache")
        .build()
    httpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw IOException("HTTP ${response.code} (${response.message})")
      }
      return response.body?.string() ?: throw IOException("Empty response body from $url")
    }
  }

  private fun sha256Hex(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
  }
}
