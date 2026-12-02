package com.ericlowry.dnstoggle.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.ericlowry.dnstoggle.DnsToggleApplication
import com.ericlowry.dnstoggle.data.Constants
import com.ericlowry.dnstoggle.util.EncryptionManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Repository for managing global VPN override settings, DNS modes, and elevated privilege flags.
 */
object VpnRepository {
	private lateinit var sharedPreferences: SharedPreferences
	private lateinit var encryptedPrefs: SharedPreferences
	var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

	private val _vpnOverrideEnabled = MutableStateFlow(false)
	val vpnOverrideEnabled: StateFlow<Boolean> = _vpnOverrideEnabled.asStateFlow()

	private val _vpnDnsHostname = MutableStateFlow<String?>(null)
	val vpnDnsHostname: StateFlow<String?> = _vpnDnsHostname.asStateFlow()

	private val _vpnDnsMode = MutableStateFlow(Constants.DNS_MODE_OPPORTUNISTIC)
	val vpnDnsMode: StateFlow<String> = _vpnDnsMode.asStateFlow()

	private val _vpnProfilesEnabled = MutableStateFlow(false)
	val vpnProfilesEnabled: StateFlow<Boolean> = _vpnProfilesEnabled.asStateFlow()

	private val _elevatedMethodDetected = MutableStateFlow(false)
	val elevatedMethodDetected: StateFlow<Boolean> = _elevatedMethodDetected.asStateFlow()

	private val preferenceChangeListener =
		SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
			when (key) {
				Constants.PREF_VPN_PROFILES_ENABLED -> {
					_vpnProfilesEnabled.value = prefs.getBoolean(key, false)
				}

				Constants.PREF_ELEVATED_METHOD_DETECTED -> {
					_elevatedMethodDetected.value = prefs.getBoolean(key, false)
				}
			}
		}

	/**
	 * Initializes the repository and loads saved VPN override state and hostname from encrypted storage.
	 *
	 * @param context Application context
	 */
	fun initialize(context: Context) {
		val app = context.applicationContext as DnsToggleApplication
		sharedPreferences = app.getPrefs()
		encryptedPrefs = app.getEncryptedPrefs()

		_vpnOverrideEnabled.value =
			sharedPreferences.getBoolean(Constants.PREF_VPN_OVERRIDE_ENABLED, false)

		_vpnDnsMode.value = sharedPreferences.getString(
			Constants.PREF_VPN_DNS_MODE,
			Constants.DNS_MODE_OPPORTUNISTIC
		) ?: Constants.DNS_MODE_OPPORTUNISTIC

		_vpnProfilesEnabled.value =
			sharedPreferences.getBoolean(Constants.PREF_VPN_PROFILES_ENABLED, false)

		_elevatedMethodDetected.value =
			sharedPreferences.getBoolean(Constants.PREF_ELEVATED_METHOD_DETECTED, false)

		sharedPreferences.registerOnSharedPreferenceChangeListener(preferenceChangeListener)

		CoroutineScope(ioDispatcher + SupervisorJob()).launch {
			SecurityRepository.isInitialized.first { it }
			val encryptedVpnHostname =
				encryptedPrefs.getString(Constants.PREF_VPN_DNS_HOSTNAME, null)
			_vpnDnsHostname.value = if (encryptedVpnHostname == null) {
				null
			} else {
				when (val result = EncryptionManager.decrypt(encryptedVpnHostname)) {
					is EncryptionManager.DecryptResult.Success -> {
						result.data
					}

					is EncryptionManager.DecryptResult.KeyInvalidated -> {
						SecurityRepository.setKeyInvalidated(true)
						encryptedPrefs.edit { remove(Constants.PREF_VPN_DNS_HOSTNAME) }
						if (_vpnDnsMode.value == Constants.DNS_MODE_HOSTNAME) {
							val offMode = sharedPreferences.getString(
								Constants.PREF_DEFAULT_OFF_MODE,
								Constants.DNS_MODE_OPPORTUNISTIC
							) ?: Constants.DNS_MODE_OPPORTUNISTIC
							_vpnDnsMode.value = offMode
							sharedPreferences.edit {
								putString(
									Constants.PREF_VPN_DNS_MODE,
									offMode
								)
							}
						}
						null
					}

					else -> {
						null
					}
				}
			}
		}
	}

	/**
	 * Updates whether global VPN override is enabled.
	 *
	 * @param enabled True if VPN override is active
	 */
	fun updateVpnOverrideEnabled(enabled: Boolean) {
		_vpnOverrideEnabled.value = enabled
		sharedPreferences.edit { putBoolean(Constants.PREF_VPN_OVERRIDE_ENABLED, enabled) }
	}

	/**
	 * Updates target DNS mode and hostname for global VPN override.
	 *
	 * @param mode Target DNS mode
	 * @param hostname Optional custom hostname
	 */
	fun updateVpnDns(mode: String, hostname: String?) {
		_vpnDnsMode.value = mode
		_vpnDnsHostname.value = hostname

		sharedPreferences.edit { putString(Constants.PREF_VPN_DNS_MODE, mode) }

		if (hostname == null) {
			encryptedPrefs.edit { remove(Constants.PREF_VPN_DNS_HOSTNAME) }
		} else {
			val encrypted = EncryptionManager.encrypt(hostname)
			encryptedPrefs.edit { putString(Constants.PREF_VPN_DNS_HOSTNAME, encrypted) }
		}
	}

	/**
	 * Updates whether per-app VPN profiles feature is enabled.
	 *
	 * @param enabled True to enable per-app VPN profiles
	 */
	fun setVpnProfilesEnabled(enabled: Boolean) {
		_vpnProfilesEnabled.value = enabled
		sharedPreferences.edit { putBoolean(Constants.PREF_VPN_PROFILES_ENABLED, enabled) }
	}

	/**
	 * Sets whether an elevated method (Shizuku or root) was detected.
	 *
	 * @param detected True if elevated access was detected
	 */
	fun setElevatedMethodDetected(detected: Boolean) {
		_elevatedMethodDetected.value = detected
		sharedPreferences.edit { putBoolean(Constants.PREF_ELEVATED_METHOD_DETECTED, detected) }
	}

	/**
	 * Resets elevated detection flag and disables per-app VPN profiles feature.
	 */
	fun resetElevatedDetectionAndHide() {
		_elevatedMethodDetected.value = false
		_vpnProfilesEnabled.value = false
		sharedPreferences.edit {
			putBoolean(Constants.PREF_ELEVATED_METHOD_DETECTED, false)
			putBoolean(Constants.PREF_VPN_PROFILES_ENABLED, false)
		}
	}
}
