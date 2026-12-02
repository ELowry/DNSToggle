package com.ericlowry.dnstoggle.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import com.ericlowry.dnstoggle.DnsToggleApplication
import com.ericlowry.dnstoggle.data.Constants
import com.ericlowry.dnstoggle.data.VpnProfile
import com.ericlowry.dnstoggle.util.EncryptionManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/**
 * Repository for managing per-app VPN DNS profiles.
 * Profiles allow custom DNS rules or bypass mode when a specific VPN package is connected.
 */
object VpnProfileRepository {
	private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
	private lateinit var encryptedPrefs: SharedPreferences
	var ioDispatcher: CoroutineDispatcher = Dispatchers.IO
	private val saveMutex = Mutex()

	private val _vpnProfiles = MutableStateFlow<List<VpnProfile>?>(null)
	val vpnProfiles: StateFlow<List<VpnProfile>?> = _vpnProfiles.asStateFlow()

	/**
	 * Initializes the repository and loads saved VPN profiles.
	 *
	 * @param context Application context
	 */
	fun initialize(context: Context) {
		val app = context.applicationContext as DnsToggleApplication
		encryptedPrefs = app.getEncryptedPrefs()
		loadVpnProfiles()
	}

	/**
	 * Loads VPN profiles from encrypted preferences asynchronously.
	 */
	fun loadVpnProfiles() {
		CoroutineScope(ioDispatcher + SupervisorJob()).launch {
			SecurityRepository.isInitialized.first { it }

			val encryptedData = encryptedPrefs.getString(Constants.PREF_VPN_PROFILES, null)
			var resultList = listOf<VpnProfile>()
			var keyInvalidated = false

			if (encryptedData != null) {
				when (val result = EncryptionManager.decrypt(encryptedData)) {
					is EncryptionManager.DecryptResult.Success -> {
						resultList = try {
							json.decodeFromString<List<VpnProfile>>(result.data)
						} catch (e: Exception) {
							Log.e("VpnProfileRepo", "Failed to parse VPN profiles JSON", e)
							emptyList()
						}
					}

					is EncryptionManager.DecryptResult.KeyInvalidated -> {
						keyInvalidated = true
					}

					else -> {}
				}
			}

			if (keyInvalidated) {
				SecurityRepository.setKeyInvalidated(true)
				encryptedPrefs.edit { remove(Constants.PREF_VPN_PROFILES) }
			}
			_vpnProfiles.value = resultList
		}
	}

	/**
	 * Adds or updates a per-app VPN profile.
	 *
	 * @param packageName Target VPN app package name
	 * @param isEnabled True if Private DNS rule is active for this profile
	 * @param targetHostname Custom hostname or null for default
	 * @param targetMode Custom DNS mode string or null
	 * @param addressFilter Optional IP/CIDR filter or null
	 * @param existingProfileToReplace Specific profile instance being replaced, if editing
	 */
	fun upsertVpnProfile(
		packageName: String,
		isEnabled: Boolean,
		targetHostname: String? = null,
		targetMode: String? = null,
		addressFilter: String? = null,
		existingProfileToReplace: VpnProfile? = null
	) {
		_vpnProfiles.update { current ->
			val safeCurrent = current ?: emptyList()
			val index = if (existingProfileToReplace != null) {
				safeCurrent.indexOf(existingProfileToReplace)
			} else {
				safeCurrent.indexOfFirst {
					it.packageName == packageName && it.addressFilter == addressFilter
				}
			}
			val next = safeCurrent.toMutableList()
			val newProfile = VpnProfile(
				packageName = packageName,
				isEnabled = isEnabled,
				targetHostname = targetHostname,
				targetMode = targetMode,
				addressFilter = addressFilter
			)

			val targetIndex = if (index != -1) {
				next[index] = newProfile
				index
			} else {
				next.add(newProfile)
				next.lastIndex
			}

			val newKey = newProfile.toOverrideKey()
			val deduplicated = next.filterIndexed { i, item ->
				i == targetIndex || item.toOverrideKey() != newKey
			}
			saveVpnProfilesAsync(deduplicated)
			deduplicated
		}
	}

	/**
	 * Removes a VPN profile.
	 *
	 * @param profile The profile instance to remove
	 */
	fun removeVpnProfile(profile: VpnProfile) {
		_vpnProfiles.update { current ->
			val safeCurrent = current ?: emptyList()
			if (safeCurrent.none { it == profile }) {
				return@update safeCurrent
			}
			val next = safeCurrent.filter { it != profile }
			saveVpnProfilesAsync(next)
			next
		}
	}

	/**
	 * Replaces current profiles with a list imported from backup.
	 *
	 * @param list List of VpnProfile instances
	 */
	fun updateVpnProfilesFromBackup(list: List<VpnProfile>) {
		_vpnProfiles.value = list
		saveVpnProfilesAsync(list)
	}

	/**
	 * Reorders the VPN profiles list.
	 *
	 * @param newList Reordered list of VpnProfile instances
	 */
	fun updateVpnProfilesOrder(newList: List<VpnProfile>) {
		_vpnProfiles.value = newList
		saveVpnProfilesAsync(newList)
	}

	/**
	 * Asynchronously serializes and saves profiles to encrypted preferences.
	 *
	 * @param list Profiles list to save
	 */
	fun saveVpnProfilesAsync(list: List<VpnProfile>) {
		CoroutineScope(ioDispatcher + SupervisorJob()).launch {
			saveMutex.withLock {
				val jsonString = json.encodeToString(list)
				val encrypted = EncryptionManager.encrypt(jsonString)
				encryptedPrefs.edit { putString(Constants.PREF_VPN_PROFILES, encrypted) }
			}
		}
	}

	/**
	 * Sanitizes strict off profiles by converting DNS_MODE_OFF to DNS_MODE_OPPORTUNISTIC.
	 */
	fun sanitizeStrictOffProfiles() {
		_vpnProfiles.update { current ->
			val safeCurrent = current ?: emptyList()
			var changed = false
			val next = safeCurrent.map { profile ->
				if (profile.targetMode == Constants.DNS_MODE_OFF) {
					changed = true
					profile.copy(targetMode = Constants.DNS_MODE_OPPORTUNISTIC)
				} else {
					profile
				}
			}
			if (changed) {
				saveVpnProfilesAsync(next)
			}
			next
		}
	}

	internal fun updateProfilesOnHostnameRemoval(hostname: String) {
		_vpnProfiles.update { current ->
			val safeCurrent = current ?: emptyList()
			var changed = false
			val next = safeCurrent.map { profile ->
				if (profile.targetHostname == hostname) {
					changed = true
					profile.copy(targetHostname = null)
				} else {
					profile
				}
			}
			if (changed) {
				saveVpnProfilesAsync(next)
			}
			next
		}
	}

	internal fun updateProfilesOnHostnameRename(oldHostname: String, newHostname: String) {
		_vpnProfiles.update { current ->
			val safeCurrent = current ?: emptyList()
			var changed = false
			val next = safeCurrent.map { profile ->
				if (profile.targetHostname == oldHostname) {
					changed = true
					profile.copy(targetHostname = newHostname)
				} else {
					profile
				}
			}
			if (changed) {
				saveVpnProfilesAsync(next)
			}
			next
		}
	}
}
