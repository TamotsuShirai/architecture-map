package com.shiraitamotsu.architecturemap.data

import android.content.Context

const val DEFAULT_MAX_VISIBLE_PINS = 1000
const val MIN_VISIBLE_PINS = 10
const val MAX_VISIBLE_PINS_ALLOWED = 50000

class AppPreferences(context: Context) {
  private val prefs =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun loadMaxVisiblePins(): Int =
    prefs
      .getInt(KEY_MAX_VISIBLE_PINS, DEFAULT_MAX_VISIBLE_PINS)
      .coerceIn(MIN_VISIBLE_PINS, MAX_VISIBLE_PINS_ALLOWED)

  fun saveMaxVisiblePins(value: Int) {
    prefs
      .edit()
      .putInt(KEY_MAX_VISIBLE_PINS, value.coerceIn(MIN_VISIBLE_PINS, MAX_VISIBLE_PINS_ALLOWED))
      .apply()
  }

  private companion object {
    const val PREFS_NAME = "architecture_map_prefs"
    const val KEY_MAX_VISIBLE_PINS = "max_visible_pins"
  }
}
