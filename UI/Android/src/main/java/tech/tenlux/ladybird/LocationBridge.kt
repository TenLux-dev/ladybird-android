package tech.tenlux.ladybird

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper

/**
 * Мост к Android LocationManager для провайдера геолокации движка.
 * Нативные методы объявлены здесь и вызываются из C++ (GeolocationProviderAndroid.cpp).
 */
object LocationBridge {
    private const val ERROR_PERMISSION_DENIED = 0
    private const val ERROR_POSITION_UNAVAILABLE = 1
    private const val ERROR_TIMEOUT = 2

    private var appContext: Context? = null
    private var locationManager: LocationManager? = null
    private val listeners = HashMap<Long, LocationListener>()
    private val cancellations = HashMap<Long, CancellationSignal>()

    fun attach(context: Context) {
        appContext = context.applicationContext
        locationManager = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        // Отдаём нативной стороне свой класс: иначе FindClass с нативного потока не находит его.
        nativeRegister()
    }

    // --- вызовы из C++ ---

    fun isAvailable(): Boolean {
        val manager = locationManager ?: return false
        return try {
            manager.allProviders.isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    /** Сообщить движку, что системное разрешение могло измениться. */
    fun notifyAuthorizationChanged() {
        nativeAuthorizationChanged(authorization())
    }

    /** 0 NotDetermined, 1 Authorized, 2 Denied, 3 Unknown. */
    fun authorization(): Int {
        val context = appContext ?: return 3
        return if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
            1
        else
            2
    }

    fun requestCurrentPosition(id: Long) {
        val context = appContext ?: return fail(id, false, ERROR_POSITION_UNAVAILABLE, "нет контекста")
        val manager = locationManager ?: return fail(id, false, ERROR_POSITION_UNAVAILABLE, "нет LocationManager")
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            fail(id, false, ERROR_PERMISSION_DENIED, "нет разрешения на геолокацию")
            return
        }
        val provider = bestProvider(manager)
        if (provider == null) {
            fail(id, false, ERROR_POSITION_UNAVAILABLE, "нет включённых провайдеров геолокации")
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                cancellations[id] = signal
                val executor = java.util.concurrent.Executor { command ->
                    android.os.Handler(android.os.Looper.getMainLooper()).post(command)
                }
                manager.getCurrentLocation(provider, signal, executor) { location ->
                    if (cancellations.remove(id) != null || location != null) {
                        if (location != null)
                            deliver(id, false, location)
                        else
                            fail(id, false, ERROR_POSITION_UNAVAILABLE, "координаты недоступны")
                    }
                }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        @Suppress("DEPRECATION")
                        manager.removeUpdates(this)
                        deliver(id, false, location)
                    }

                    override fun onProviderDisabled(provider: String) {
                        fail(id, false, ERROR_POSITION_UNAVAILABLE, "провайдер отключён")
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {
                    }
                }
                listeners[id] = listener
                @Suppress("DEPRECATION")
                manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }
            // Страховка: страница не должна висеть вечно, если фикса нет.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                if (cancellations.remove(id) != null || listeners.remove(id) != null)
                    fail(id, false, ERROR_TIMEOUT, "таймаут геолокации")
            }, 20_000L)
        } catch (error: SecurityException) {
            fail(id, false, ERROR_PERMISSION_DENIED, "нет разрешения: ${error.message}")
        } catch (error: Exception) {
            fail(id, false, ERROR_POSITION_UNAVAILABLE, "ошибка запроса: ${error.message}")
        }
    }

    fun cancelCurrentPosition(id: Long) {
        cancellations.remove(id)?.cancel()
    }

    fun startWatching(id: Long) {
        val context = appContext ?: return fail(id, true, ERROR_POSITION_UNAVAILABLE, "нет контекста")
        val manager = locationManager ?: return fail(id, true, ERROR_POSITION_UNAVAILABLE, "нет LocationManager")
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            fail(id, true, ERROR_PERMISSION_DENIED, "нет разрешения на геолокацию")
            return
        }
        val provider = bestProvider(manager)
        if (provider == null) {
            fail(id, true, ERROR_POSITION_UNAVAILABLE, "нет включённых провайдеров геолокации")
            return
        }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = deliver(id, true, location)
            override fun onProviderDisabled(provider: String) {
                fail(id, true, ERROR_POSITION_UNAVAILABLE, "провайдер отключён")
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {
            }
        }
        listeners[id] = listener
        try {
            manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
        } catch (error: Exception) {
            listeners.remove(id)
            fail(id, true, ERROR_POSITION_UNAVAILABLE, "ошибка подписки: ${error.message}")
        }
    }

    fun stopWatching(id: Long) {
        val listener = listeners.remove(id) ?: return
        try {
            locationManager?.removeUpdates(listener)
        } catch (_: Exception) {
        }
    }

    // Сначала сетевой провайдер: он даёт ответ быстро (грубо, но для веба хватает),
    // GPS включаем вторым — на улице он точнее, но в помещении может не дать фикс.
    private fun bestProvider(manager: LocationManager): String? {
        return try {
            when {
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun deliver(id: Long, isWatch: Boolean, location: Location) {
        nativeLocationResult(id, isWatch, location.latitude, location.longitude, location.accuracy.toDouble())
    }

    private fun fail(id: Long, isWatch: Boolean, errorType: Int, message: String) {
        nativeLocationError(id, isWatch, errorType, message)
    }

    // --- методы, реализованные в C++ ---

    private external fun nativeLocationResult(id: Long, isWatch: Boolean, latitude: Double, longitude: Double, accuracy: Double)

    private external fun nativeLocationError(id: Long, isWatch: Boolean, errorType: Int, message: String)

    private external fun nativeAuthorizationChanged(authorization: Int)

    private external fun nativeRegister()
}
