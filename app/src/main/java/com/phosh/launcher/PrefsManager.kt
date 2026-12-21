package com.phosh.launcher

import android.content.Context

object PrefsManager {
    private const val PREFS_NAME = "phosh_launcher_prefs"
    private const val KEY_FAVORITES = "favorites_set"
    private const val KEY_GRID_COLS = "grid_cols"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getFavorites(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()

    fun isFavorite(context: Context, key: String): Boolean =
        getFavorites(context).contains(key)

    fun toggleFavorite(context: Context, key: String): Boolean {
        val current = getFavorites(context).toMutableSet()
        val added = if (current.contains(key)) {
            current.remove(key)
            false
        } else {
            current.add(key)
            true
        }
        prefs(context).edit().putStringSet(KEY_FAVORITES, current).apply()
        return added
    }

    fun getGridColumns(context: Context): Int =
        prefs(context).getInt(KEY_GRID_COLS, 4).coerceIn(3, 4)

    fun setGridColumns(context: Context, cols: Int) {
        prefs(context).edit().putInt(KEY_GRID_COLS, cols.coerceIn(3, 4)).apply()
    }
}
