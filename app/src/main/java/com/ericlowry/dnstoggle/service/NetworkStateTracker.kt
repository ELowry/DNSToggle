package com.ericlowry.dnstoggle.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.ConnectivityManager.NetworkCallback
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.ericlowry.dnstoggle.data.CurrentNetwork
import com.ericlowry.dnstoggle.util.NetworkUtils
import com.ericlowry.dnstoggle.util.stripSsidQuotes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Encapsulates ConnectivityManager.NetworkCallback to track and emit clean network state changes.
 */
class NetworkStateTracker(private val context: Context) {

	companion object {
		private const val TAG = "NetworkStateTracker"
	}

	private val connectivityManager =
		context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
	private val activeNetworks = ConcurrentHashMap<Network, NetworkCapabilities>()
	private val activeLinkProperties = ConcurrentHashMap<Network, LinkProperties>()
	private var networkCallback: NetworkCallback? = null
	private var registeredWithLocationFlag: Boolean = false

	private val _currentNetwork = MutableStateFlow(CurrentNetwork())
	val currentNetwork: StateFlow<CurrentNetwork> = _currentNetwork.asStateFlow()

	/**
	 * Returns a snapshot of currently active networks and their capabilities.
	 *
	 * @return Map of Network to NetworkCapabilities
	 */
	fun getActiveNetworks(): Map<Network, NetworkCapabilities> = activeNetworks.toMap()

	/**
	 * Registers the network callback to start tracking connectivity changes.
	 */
	fun startTracking() {
		val wantsLocationFlag =
			Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasLocationPermissionForSsid()

		if (networkCallback != null) {
			if (registeredWithLocationFlag == wantsLocationFlag) {
				return
			}
			stopTracking()
		}

		val networkRequest = NetworkRequest.Builder()
			.addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
			.addTransportType(NetworkCapabilities.TRANSPORT_VPN)
			.removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
			.removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
			.build()

		val callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			val flags = if (wantsLocationFlag) {
				NetworkCallback.FLAG_INCLUDE_LOCATION_INFO
			} else {
				0
			}
			object : NetworkCallback(flags) {
				override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
					val oldCaps = activeNetworks.put(network, caps)
					if (hasMeaningfulChange(oldCaps, caps)) {
						updateState()
					}
				}

				override fun onLinkPropertiesChanged(
					network: Network,
					linkProperties: LinkProperties
				) {
					val previous = activeLinkProperties.put(network, linkProperties)
					val caps = activeNetworks[network]
					if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true && previous != linkProperties) {
						updateState()
					}
				}

				override fun onLost(network: Network) {
					activeLinkProperties.remove(network)
					if (activeNetworks.containsKey(network)) {
						activeNetworks.remove(network)
						updateState()
					}
				}
			}
		} else {
			object : NetworkCallback() {
				override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
					val oldCaps = activeNetworks.put(network, caps)
					if (hasMeaningfulChange(oldCaps, caps)) {
						updateState()
					}
				}

				override fun onLinkPropertiesChanged(
					network: Network,
					linkProperties: LinkProperties
				) {
					val previous = activeLinkProperties.put(network, linkProperties)
					val caps = activeNetworks[network]
					if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true && previous != linkProperties) {
						updateState()
					}
				}

				override fun onLost(network: Network) {
					activeLinkProperties.remove(network)
					if (activeNetworks.containsKey(network)) {
						activeNetworks.remove(network)
						updateState()
					}
				}
			}
		}

		networkCallback = callback
		registeredWithLocationFlag = wantsLocationFlag

		try {
			connectivityManager.registerNetworkCallback(networkRequest, callback)
		} catch (e: Exception) {
			Log.e(TAG, "Failed to register network callback", e)
		}
	}

	/**
	 * Unregisters the network callback and resets active network states.
	 */
	fun stopTracking() {
		networkCallback?.let {
			try {
				connectivityManager.unregisterNetworkCallback(it)
			} catch (e: Exception) {
				Log.e(TAG, "Failed to unregister network callback", e)
			}
		}
		networkCallback = null
		registeredWithLocationFlag = false
		activeNetworks.clear()
		activeLinkProperties.clear()
	}

	private fun hasMeaningfulChange(
		oldCaps: NetworkCapabilities?,
		newCaps: NetworkCapabilities
	): Boolean {
		if (oldCaps == null) {
			return true
		}

		if (oldCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != newCaps.hasCapability(
				NetworkCapabilities.NET_CAPABILITY_VALIDATED
			)
		) {
			return true
		}

		if (oldCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != newCaps.hasCapability(
				NetworkCapabilities.NET_CAPABILITY_INTERNET
			)
		) {
			return true
		}

		if (oldCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) != newCaps.hasCapability(
				NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL
			)
		) {
			return true
		}

		if (oldCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) != newCaps.hasTransport(
				NetworkCapabilities.TRANSPORT_VPN
			)
		) {
			return true
		}
		if (oldCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != newCaps.hasTransport(
				NetworkCapabilities.TRANSPORT_WIFI
			)
		) {
			return true
		}

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			val oldInfo = oldCaps.transportInfo as? WifiInfo
			val newInfo = newCaps.transportInfo as? WifiInfo
			if (oldInfo?.ssid != newInfo?.ssid) {
				return true
			}
			if (oldInfo?.bssid != newInfo?.bssid) {
				return true
			}
		}

		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
			if (newCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
				!newCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
				hasLocationPermissionForSsid()
			) {
				val wm =
					context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

				@Suppress("DEPRECATION")
				val info = wm.connectionInfo
				val currentSsid = info?.ssid?.stripSsidQuotes()
				val currentBssid = info?.bssid
				val validSsid = if (NetworkUtils.isValidSsid(info?.ssid)) {
					currentSsid
				} else {
					null
				}
				if (validSsid != _currentNetwork.value.ssid || currentBssid != _currentNetwork.value.bssid) {
					return true
				}
			}
		}

		return false
	}

	private fun updateState() {
		val vpnEntry = activeNetworks.entries.find {
			it.value.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
		}
		val isVpnActive = vpnEntry != null

		val vpnLinkProps = vpnEntry?.key?.let { vpnNet ->
			activeLinkProperties[vpnNet] ?: try {
				connectivityManager.getLinkProperties(vpnNet)
			} catch (_: Exception) {
				null
			}
		}
		val vpnNetworkHandle = vpnEntry?.key?.networkHandle
		val vpnTunnelAddresses = vpnLinkProps?.linkAddresses?.map { it.toString() } ?: emptyList()
		val vpnDnsServers = vpnLinkProps?.dnsServers?.mapNotNull { it.hostAddress } ?: emptyList()

		val wifiEntry = activeNetworks.entries.find {
			it.value.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
					!it.value.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
		}
		val wifiCaps = wifiEntry?.value

		val hasLocationPermission = hasLocationPermissionForSsid()

		val wifiInfo = if (hasLocationPermission) {
			wifiCaps?.let { caps ->
				val transportWifiInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
					caps.transportInfo as? WifiInfo
				} else {
					null
				}
				if (transportWifiInfo != null && NetworkUtils.isValidSsid(transportWifiInfo.ssid)) {
					transportWifiInfo
				} else {
					val wm =
						context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
					@Suppress("DEPRECATION")
					wm.connectionInfo
				}
			}
		} else {
			null
		}

		val currentSsid = wifiInfo?.ssid?.stripSsidQuotes()
		val currentBssid = wifiInfo?.bssid
		val isValidated =
			wifiCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
		val hasInternet =
			wifiCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
		val isCaptivePortal =
			wifiCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true

		val ssid = if (NetworkUtils.isValidSsid(wifiInfo?.ssid)) {
			currentSsid
		} else {
			null
		}

		_currentNetwork.value = CurrentNetwork(
			ssid = ssid,
			bssid = currentBssid,
			isVpnActive = isVpnActive,
			isValidated = isValidated,
			hasInternet = hasInternet,
			isCaptivePortal = isCaptivePortal,
			wifiCapabilities = wifiCaps,
			vpnNetworkHandle = vpnNetworkHandle,
			vpnTunnelAddresses = vpnTunnelAddresses,
			vpnDnsServers = vpnDnsServers
		)
	}

	private fun hasLocationPermissionForSsid(): Boolean {
		val hasFineLocation =
			context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
		return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			hasFineLocation &&
					context.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
		} else {
			hasFineLocation
		}
	}
}
