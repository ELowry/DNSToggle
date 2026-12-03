package com.ericlowry.dnstoggle.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.ericlowry.dnstoggle.DnsToggleApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.time.Duration.Companion.milliseconds

/**
 * Utility extension to strip double quotes from SSID strings.
 */
fun String.stripSsidQuotes(): String {
	return this.removePrefix("\"").removeSuffix("\"")
}

/**
 * Utility class for network-related operations, including SSID extraction and connectivity testing.
 */
object NetworkUtils {

	/**
	 * Returns true if the given SSID is not null, not empty, and not the placeholder "<unknown ssid>".
	 */
	fun isValidSsid(ssid: String?): Boolean {
		val stripped = ssid?.stripSsidQuotes()
		return !stripped.isNullOrEmpty() && stripped != "<unknown ssid>"
	}

	/**
	 * Extracts the current Wi-Fi SSID, preferring the detected SSID from the application state.
	 *
	 * @param context The application or activity context.
	 * @return The sanitized SSID string, or null if not connected to Wi-Fi.
	 */
	fun getCurrentWifiSsid(context: Context): String? {
		val application = context.applicationContext as? DnsToggleApplication
		application?.detectedSsid?.let {
			return it
		}

		val rawSsid = getCurrentWifiInfo(context)?.ssid
		return if (isValidSsid(rawSsid)) {
			rawSsid?.stripSsidQuotes()
		} else {
			null
		}
	}

	/**
	 * Performs a TCP reachability test on a given host and port.
	 *
	 * @param host The hostname or IP address to test.
	 * @param port The port number.
	 * @param timeoutMs The timeout for the connection attempt.
	 * @return True if the connection was successful within the timeout.
	 */
	suspend fun isHostReachable(host: String, port: Int, timeoutMs: Int = 3000): Boolean =
		withTimeoutOrNull(timeoutMs.toLong().milliseconds) {
			try {
				runInterruptible(Dispatchers.IO) {
					Socket().use {
						it.connect(InetSocketAddress(host, port), timeoutMs)
					}
				}
				true
			} catch (_: Exception) {
				false
			}
		} ?: false

	enum class HostnameValidationResult {
		VALID,
		EMPTY,
		IP_ADDRESS,
		URL_OR_PORT,
		INVALID_FORMAT
	}

	private val hostnameRegex =
		"^(([a-zA-Z0-9]|[a-zA-Z0-9][a-zA-Z0-9\\-]*[a-zA-Z0-9])\\.)*([a-zA-Z0-9]*[a-zA-Z][a-zA-Z0-9\\-]*)$".toRegex()

	/**
	 * Strips optional "tls://" scheme and trailing slashes if the user pasted a DoT URI,
	 * and trims surrounding whitespace.
	 */
	fun normalizeDnsHostnameInput(rawInput: String): String {
		var cleaned = rawInput.trim()
		if (cleaned.startsWith("tls://", ignoreCase = true)) {
			cleaned = cleaned.substring(6).trimEnd('/')
		}
		return cleaned
	}

	/**
	 * Categorizes DNS hostname input so the UI can show targeted error messages
	 * for raw IP addresses, DoH URLs, or port suffixes.
	 */
	fun validateDnsHostname(rawInput: String): HostnameValidationResult {
		val input = normalizeDnsHostnameInput(rawInput)
		if (input.isEmpty()) {
			return HostnameValidationResult.EMPTY
		}

		// Catch http://, https://, sdns://, paths, etc. before checking ports/IPs
		if (input.contains("://") || input.contains('/')) {
			return HostnameValidationResult.URL_OR_PORT
		}

		// Strip bracketed IPv6 or ":port" suffix to check if the underlying host is a pure IP
		val hostWithoutPort = when {
			input.startsWith("[") && input.contains("]") -> {
				input.substringAfter("[").substringBefore("]")
			}

			input.count { it == ':' } == 1 -> {
				input.substringBefore(":")
			}

			else -> input
		}

		// Pure IPv4 or IPv6 (with or without port), or all-numeric dot-separated octets like 999.999.999.999
		val isNumericDotLabel = hostWithoutPort.split(".").all { part ->
			part.isNotEmpty() && part.all { it.isDigit() }
		}
		if (isNumericDotLabel ||
			(!hostWithoutPort.contains(",") && VpnDumpParser.isValidAddressFilter(hostWithoutPort))
		) {
			return HostnameValidationResult.IP_ADDRESS
		}

		// Valid domain with a ":port" attached (e.g. dns.nextdns.io:853)
		if (input.contains(':')) {
			return HostnameValidationResult.URL_OR_PORT
		}

		return if (input.length <= 253 &&
			!input.endsWith("-") &&
			hostnameRegex.matches(input)
		) {
			HostnameValidationResult.VALID
		} else {
			HostnameValidationResult.INVALID_FORMAT
		}
	}

	/**
	 * Validates if a string is a syntactically valid FQDN/hostname for Android Private DNS (DoT).
	 * Rejects raw IP addresses, schemes, and ports; max 253 chars; requires a non-numeric TLD/final label.
	 */
	fun isValidDnsHostname(hostname: String): Boolean {
		return validateDnsHostname(hostname) == HostnameValidationResult.VALID &&
				hostname == normalizeDnsHostnameInput(hostname)
	}

	private fun getCurrentWifiInfo(context: Context): WifiInfo? {
		var wifiInfo: WifiInfo? = null

		val connectivityManager =
			context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
		val activeNetwork = connectivityManager.activeNetwork
		val networkCapabilities = connectivityManager.getNetworkCapabilities(activeNetwork)

		if (networkCapabilities != null && (networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
					networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
		) {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				wifiInfo = networkCapabilities.transportInfo as? WifiInfo
			}
		}

		// Fallback to legacy API for Android 10+, which blocks WifiInfo access via ConnectivityManager
		if (wifiInfo == null) {
			val wifiManager =
				context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
			@Suppress("DEPRECATION")
			wifiInfo = wifiManager.connectionInfo
		}

		return wifiInfo
	}
}
