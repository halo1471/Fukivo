package com.example.panelceviri.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** `Yalnızca Wi-Fi` kapısının ihtiyaç duyduğu Wi-Fi uygunluğu akışı. */
interface WifiAvailability {
    val isOnWifi: StateFlow<Boolean>
}

/**
 * ConnectivityManager üzerinden Wi-Fi durumunu izler.
 * İlk sorgu ve callback kaydı IO üzerinde yapılır; kurucu ana thread'de
 * senkron binder çağrısı yapmaz ve hatalar akışı çökertmez.
 */
@Singleton
class AndroidWifiAvailability @Inject constructor(
    @ApplicationContext context: Context,
) : WifiAvailability {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val available = MutableStateFlow(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val isOnWifi: StateFlow<Boolean> = available.asStateFlow()

    init {
        scope.launch {
            available.value = isCurrentlyOnWifi()
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            runCatching {
                connectivityManager.registerNetworkCallback(
                    request,
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            if (isWifi(network)) available.value = true
                        }

                        override fun onLost(network: Network) {
                            available.value = isCurrentlyOnWifi()
                        }

                        override fun onCapabilitiesChanged(
                            network: Network,
                            networkCapabilities: NetworkCapabilities,
                        ) {
                            if (isWifi(network)) {
                                available.value = networkCapabilities.hasCapability(
                                    NetworkCapabilities.NET_CAPABILITY_INTERNET,
                                )
                            }
                        }
                    },
                )
            }
        }
    }

    private fun isCurrentlyOnWifi(): Boolean = runCatching {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrDefault(false)

    private fun isWifi(network: Network): Boolean = runCatching {
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrDefault(false)
}
