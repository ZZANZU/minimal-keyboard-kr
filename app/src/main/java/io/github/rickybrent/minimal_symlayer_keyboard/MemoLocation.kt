package io.github.rickybrent.minimal_symlayer_keyboard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * 메모에 위치 저장: where the phone was when a memo was saved. Off until the user turns it on.
 * The coordinates stay on the phone with the memo. The place name comes from the phone's own
 * address lookup (Android's Geocoder), which asks its provider — Google on this phone — about
 * those coordinates; this app itself has no internet permission.
 */
object MemoLocation {
	const val PREF_ENABLED = "pref_memo_location"

	/** A last-known position older than this says little about where the memo was written. */
	private const val MAX_AGE_MS = 30 * 60 * 1000L

	fun hasPermission(context: Context): Boolean =
		ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
			ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

	fun isEnabled(context: Context): Boolean =
		hasPermission(context) && context.createDeviceProtectedStorageContext()
			.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)
			.getBoolean(PREF_ENABLED, false)

	/**
	 * Where the phone is now, or was within the last half hour; [onResult] is called on the main
	 * thread, at most once, and not at all when the position is unknown.
	 */
	fun locate(context: Context, onResult: (Location) -> Unit) {
		if (!isEnabled(context)) return
		val manager = ContextCompat.getSystemService(context, LocationManager::class.java) ?: return
		try {
			val enabled = manager.getProviders(true)
			val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
				.firstOrNull { it in enabled }
			val fallback = {
				enabled.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
					.filter { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < MAX_AGE_MS * 1_000_000 }
					.maxByOrNull { it.elapsedRealtimeNanos }
					?.let(onResult)
			}
			if (provider != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
				manager.getCurrentLocation(provider, null, context.mainExecutor) { location ->
					if (location != null) onResult(location) else fallback()
				}
			} else {
				fallback()
			}
		} catch (e: SecurityException) {
			// Permission taken away between the check and the call: the memo just has no place.
		}
	}

	/** A short name for the place ("사상구 삼락동"); [onResult] is called on the main thread if one is found. */
	fun placeName(context: Context, lat: Double, lng: Double, onResult: (String) -> Unit) {
		if (!Geocoder.isPresent()) return
		val main = Handler(Looper.getMainLooper())
		Thread {
			val name = try {
				@Suppress("DEPRECATION")
				Geocoder(context, Locale.KOREAN).getFromLocation(lat, lng, 1)?.firstOrNull()?.let { a ->
					// Korean address lines read "대한민국 서울특별시 송파구 잠실동 40-1": city, district
					// and neighbourhood are the three words after the country.
					val line = a.getAddressLine(0)?.removePrefix(a.countryName.orEmpty())?.trim()
						?.split(' ')?.filter { it.isNotBlank() }?.take(3)?.joinToString(" ")
					line?.ifBlank { null } ?: listOfNotNull(a.locality ?: a.adminArea, a.subLocality, a.thoroughfare)
						.distinct().joinToString(" ").ifBlank { null }
				}
			} catch (e: Exception) {
				null
			}
			if (name != null) main.post { onResult(name) }
		}.start()
	}
}
