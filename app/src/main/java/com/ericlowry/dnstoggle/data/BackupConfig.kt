package com.ericlowry.dnstoggle.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class BackupConfig(
	val hostnames: List<DnsHostname> = emptyList(),
	val networkProfiles: List<NetworkProfile> = emptyList(),
	@SerialName("vp") val vpnProfiles: List<VpnProfile> = emptyList(),
	@SerialName("vpe") val vpnProfilesEnabled: Boolean = false,
	val autoSaveState: Boolean = false,
	val autoSaveHost: Boolean = false,
	val vpnOverride: Boolean = false,
	val vpnDns: String? = null,
	val hideLauncherIcon: Boolean = false,
	val disableDnsTest: Boolean = false,
	val showToast: Boolean = true,
	@SerialName("eso") val enableStrictOff: Boolean = false,
	@SerialName("dom") val defaultOffMode: String = Constants.DNS_MODE_OPPORTUNISTIC,
	@SerialName("vdm") val vpnDnsMode: String = Constants.DNS_MODE_OPPORTUNISTIC,
	@SerialName("am") val authMode: Constants.AuthMode = Constants.AuthMode.NONE,
	@SerialName("cwe") val watchdogEnabled: Boolean = false,
	@SerialName("cwd") val watchdogDebounceSeconds: Int = Constants.CONNECTIVITY_WATCHDOG_DEFAULT_DEBOUNCE_SECONDS,
	@SerialName("cwt") val watchdogProbeTargets: String = Constants.CONNECTIVITY_WATCHDOG_DEFAULT_PROBE_TARGETS
)
