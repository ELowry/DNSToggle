package com.ericlowry.dnstoggle.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Data class representing a per-app VPN DNS rule configuration.
 */
@Serializable
data class VpnProfile(
	@SerialName("p") val packageName: String,
	@SerialName("e") val isEnabled: Boolean,
	@SerialName("h") val targetHostname: String? = null,
	@SerialName("tm") val targetMode: String? = null,
	@SerialName("af") val addressFilter: String? = null
) {
	init {
		require(packageName.isNotBlank()) {
			"Package name cannot be blank"
		}
	}

	/**
	 * Returns true if this profile bypasses VPN override rules to retain the underlying network DNS setting.
	 *
	 * @return True if profile is configured for bypass mode
	 */
	fun isBypassMode(): Boolean {
		return !isEnabled && targetMode == Constants.DNS_MODE_BYPASS
	}

	/**
	 * Computes a unique key for identifying and deduplicating this VPN profile.
	 *
	 * @return Override key combining package name and address filter
	 */
	fun toOverrideKey(): String {
		return if (addressFilter.isNullOrBlank()) {
			packageName
		} else {
			"$packageName|$addressFilter"
		}
	}
}
