package com.shiraitamotsu.architecturemap.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val DB_NAME = "architecture_map.db"
private const val DB_VERSION = 2

class ArchitectureDbHelper(
  context: Context,
  private val json: Json,
) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

  override fun onCreate(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE buildings (
        id TEXT PRIMARY KEY,
        name TEXT NOT NULL,
        name_en TEXT,
        architects_json TEXT NOT NULL,
        inception_year INTEGER,
        latitude REAL NOT NULL,
        longitude REAL NOT NULL,
        country TEXT,
        prefecture TEXT,
        municipality TEXT,
        location TEXT,
        styles_json TEXT NOT NULL,
        summary TEXT,
        wikipedia_url TEXT,
        wikidata_url TEXT
      )
      """.trimIndent()
    )
    db.execSQL(
      """
      CREATE TABLE sync_metadata (
        id INTEGER PRIMARY KEY CHECK (id = 1),
        data_version TEXT NOT NULL,
        generated_at TEXT NOT NULL,
        preset TEXT NOT NULL,
        count INTEGER NOT NULL,
        sha256 TEXT NOT NULL,
        synced_at_epoch_ms INTEGER NOT NULL
      )
      """.trimIndent()
    )
    db.execSQL("CREATE INDEX idx_buildings_name ON buildings(name)")
    db.execSQL("CREATE INDEX idx_buildings_prefecture ON buildings(prefecture)")
  }

  override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    db.execSQL("DROP TABLE IF EXISTS buildings")
    db.execSQL("DROP TABLE IF EXISTS sync_metadata")
    onCreate(db)
  }

  fun hasData(): Boolean {
    readableDatabase.rawQuery("SELECT COUNT(*) FROM buildings", null).use { cursor ->
      return cursor.moveToFirst() && cursor.getInt(0) > 0
    }
  }

  fun getAllBuildings(): List<Building> {
    val result = mutableListOf<Building>()
    val sql =
      """
      SELECT id, name, name_en, architects_json, inception_year, latitude, longitude,
             country, prefecture, municipality, location, styles_json, summary, wikipedia_url, wikidata_url
      FROM buildings
      ORDER BY name ASC, id ASC
      """.trimIndent()

    readableDatabase.rawQuery(sql, null).use { cursor ->
      while (cursor.moveToNext()) {
        val architectsJson = cursor.getString(3)
        val stylesJson = cursor.getString(11)
        result.add(
          Building(
            id = cursor.getString(0),
            name = cursor.getString(1),
            nameEn = cursor.getStringOrNull(2),
            architects = json.decodeFromString(architectsJson),
            inceptionYear = if (cursor.isNull(4)) null else cursor.getInt(4),
            latitude = cursor.getDouble(5),
            longitude = cursor.getDouble(6),
            country = cursor.getStringOrNull(7),
            prefecture = cursor.getStringOrNull(8),
            municipality = cursor.getStringOrNull(9),
            location = cursor.getStringOrNull(10),
            styles = json.decodeFromString(stylesJson),
            summary = cursor.getStringOrNull(12),
            wikipediaUrl = cursor.getStringOrNull(13),
            wikidataUrl = cursor.getStringOrNull(14),
          )
        )
      }
    }
    return result
  }

  fun getSyncMetadata(): SyncMetadata? {
    val sql =
      """
      SELECT data_version, generated_at, preset, count, sha256, synced_at_epoch_ms
      FROM sync_metadata
      WHERE id = 1
      """.trimIndent()
    readableDatabase.rawQuery(sql, null).use { cursor ->
      if (!cursor.moveToFirst()) return null
      return SyncMetadata(
        dataVersion = cursor.getString(0),
        generatedAt = cursor.getString(1),
        preset = cursor.getString(2),
        count = cursor.getInt(3),
        sha256 = cursor.getString(4),
        syncedAtEpochMs = cursor.getLong(5),
      )
    }
  }

  fun replaceAll(buildings: List<Building>, metadata: SyncMetadata) {
    val db = writableDatabase
    db.beginTransaction()
    try {
      db.delete("buildings", null, null)
      for (b in buildings) {
        val values =
          ContentValues().apply {
            put("id", b.id)
            put("name", b.name)
            put("name_en", b.nameEn)
            put("architects_json", json.encodeToString(b.architects))
            if (b.inceptionYear != null) put("inception_year", b.inceptionYear) else putNull("inception_year")
            put("latitude", b.latitude)
            put("longitude", b.longitude)
            put("country", b.country)
            put("prefecture", b.prefecture)
            put("municipality", b.municipality)
            put("location", b.location)
            put("styles_json", json.encodeToString(b.styles))
            put("summary", b.summary)
            put("wikipedia_url", b.wikipediaUrl)
            put("wikidata_url", b.wikidataUrl)
          }
        db.insertWithOnConflict("buildings", null, values, SQLiteDatabase.CONFLICT_REPLACE)
      }

      val metaValues =
        ContentValues().apply {
          put("id", 1)
          put("data_version", metadata.dataVersion)
          put("generated_at", metadata.generatedAt)
          put("preset", metadata.preset)
          put("count", metadata.count)
          put("sha256", metadata.sha256)
          put("synced_at_epoch_ms", metadata.syncedAtEpochMs)
        }
      db.insertWithOnConflict("sync_metadata", null, metaValues, SQLiteDatabase.CONFLICT_REPLACE)
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }
  }
}

private fun android.database.Cursor.getStringOrNull(columnIndex: Int): String? =
  if (isNull(columnIndex)) null else getString(columnIndex)
