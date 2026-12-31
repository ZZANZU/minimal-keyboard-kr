package io.github.zzanzu.minimalmemo

import android.content.Context
import android.content.SharedPreferences

object Settings {
	/** 지도 배경 받기: map tiles from OpenStreetMap. On unless turned off. */
	const val PREF_TILES = "pref_map_tiles"

	fun prefs(context: Context): SharedPreferences =
		context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

	fun tilesOn(context: Context) = prefs(context).getBoolean(PREF_TILES, true)
}
