package com.jeoninhighschool.vstyle.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** 기기의 현재 위치와, 그 위치의 지역 이름(예: "서울특별시 마포구")을 구한다. 위치 권한이 없으면 null을 돌려준다. */
class LocationHelper(private val context: Context) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun currentLocation(): Location? = withContext(Dispatchers.Main) {
        if (!hasPermission()) return@withContext null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext null

        // 날씨는 대략적인 위치면 충분해 대략 위치 권한만 쓴다. 이 권한으로는 GPS를 쓸 수 없으므로 네트워크 위치만 쓴다
        val providers = listOf(LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }

        // 최근 위치가 있으면 바로 쓴다 (30분 이내)
        val recent = providers
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (recent != null && System.currentTimeMillis() - recent.time < RECENT_LIMIT_MS) return@withContext recent

        val fresh = providers.firstNotNullOfOrNull { provider ->
            withTimeoutOrNull(FIX_TIMEOUT_MS) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    LocationManagerCompat.getCurrentLocation(
                        manager, provider, signal, ContextCompat.getMainExecutor(context)
                    ) { location -> if (cont.isActive) cont.resume(location) }
                }
            }
        }
        fresh ?: recent
    }

    /** 좌표를 "서울특별시 마포구" 같은 이름으로 바꾼다. 변환할 수 없으면 null. */
    @Suppress("DEPRECATION")
    suspend fun placeName(location: Location): String? = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        try {
            val address = Geocoder(context, Locale.KOREA)
                .getFromLocation(location.latitude, location.longitude, 1)
                ?.firstOrNull() ?: return@withContext null
            listOfNotNull(
                address.adminArea,
                address.locality ?: address.subAdminArea,
                address.subLocality
            ).distinct().joinToString(" ").ifBlank { null }
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val RECENT_LIMIT_MS = 30 * 60 * 1000L
        const val FIX_TIMEOUT_MS = 6000L
    }
}
