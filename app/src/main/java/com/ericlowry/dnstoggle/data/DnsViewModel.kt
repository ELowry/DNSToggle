package com.ericlowry.dnstoggle.data

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.ericlowry.dnstoggle.DnsToggleApplication
import com.ericlowry.dnstoggle.R
import com.ericlowry.dnstoggle.data.repository.AppSettingsRepository
import com.ericlowry.dnstoggle.data.repository.HostnameRepository
import com.ericlowry.dnstoggle.data.repository.NetworkProfileRepository
import com.ericlowry.dnstoggle.data.repository.SecurityRepository
import com.ericlowry.dnstoggle.data.repository.VpnProfileRepository
import com.ericlowry.dnstoggle.data.repository.VpnRepository
import com.ericlowry.dnstoggle.service.DnsToggleService
import com.ericlowry.dnstoggle.service.TileServiceCompat
import com.ericlowry.dnstoggle.util.EncryptionManager
import com.ericlowry.dnstoggle.util.NetworkUtils
import com.ericlowry.dnstoggle.util.ShizukuUtils
import com.ericlowry.dnstoggle.util.VpnIdentityResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel for the DNS Toggle UI.
 * Acts as a bridge between the UI and multiple repository singletons.
 * Cleaned up by delegating settings and reachability testing to specialized repositories.
 */
class DnsViewModel(application: Application) : AndroidViewModel(application) {

	var ioDispatcher = Dispatchers.IO
	var isUnlockedForSession: Boolean = false
	private var elevatedRefreshJob: Job? = null

	private val _privateDnsMode = MutableLiveData<String?>()
	val privateDnsMode: LiveData<String?> = _privateDnsMode

	private val _privateDnsSpecifier = MutableLiveData<String?>()
	val privateDnsSpecifier: LiveData<String?> = _privateDnsSpecifier

	private val _dnsReachability =
		MutableLiveData<Map<String, ReachabilityManager.ReachabilityState>>(emptyMap())
	val dnsReachability: LiveData<Map<String, ReachabilityManager.ReachabilityState>> =
		_dnsReachability

	private val _hasPermissionError = MutableLiveData(false)
	val hasPermissionError: LiveData<Boolean> = _hasPermissionError

	private val _networkProfiles = MutableLiveData<List<NetworkProfile>>()
	val networkProfiles: LiveData<List<NetworkProfile>> = _networkProfiles

	private val _dnsHostnames = MutableLiveData<List<DnsHostname>>()
	val dnsHostnames: LiveData<List<DnsHostname>> = _dnsHostnames

	private val _autoSaveStateEnabled = MutableLiveData<Boolean>()
	val autoSaveStateEnabled: LiveData<Boolean> = _autoSaveStateEnabled

	private val _autoSaveHostEnabled = MutableLiveData<Boolean>()
	val autoSaveHostEnabled: LiveData<Boolean> = _autoSaveHostEnabled

	private val _connectivityWatchdogEnabled = MutableLiveData<Boolean>()
	val connectivityWatchdogEnabled: LiveData<Boolean> = _connectivityWatchdogEnabled

	private val _connectivityWatchdogDebounceSeconds = MutableLiveData<Int>()
	val connectivityWatchdogDebounceSeconds: LiveData<Int> = _connectivityWatchdogDebounceSeconds

	private val _connectivityWatchdogProbeTargets = MutableLiveData<String>()
	val connectivityWatchdogProbeTargets: LiveData<String> = _connectivityWatchdogProbeTargets

	private val _hideLauncherIcon = MutableLiveData<Boolean>()
	val hideLauncherIcon: LiveData<Boolean> = _hideLauncherIcon

	private val _disableDnsTest = MutableLiveData<Boolean>()
	val disableDnsTest: LiveData<Boolean> = _disableDnsTest

	private val _showToastEnabled = MutableLiveData<Boolean>()
	val showToastEnabled: LiveData<Boolean> = _showToastEnabled

	private val _authMode = MutableLiveData<Constants.AuthMode>()
	val authMode: LiveData<Constants.AuthMode> = _authMode

	private val _vpnOverrideEnabled = MutableLiveData<Boolean>()
	val vpnOverrideEnabled: LiveData<Boolean> = _vpnOverrideEnabled

	private val _vpnDnsHostname = MutableLiveData<String?>()
	val vpnDnsHostname: LiveData<String?> = _vpnDnsHostname

	private val _vpnDnsMode = MutableLiveData<String>()
	val vpnDnsMode: LiveData<String> = _vpnDnsMode

	private val _enableStrictOffOption = MutableLiveData<Boolean>()
	val enableStrictOffOption: LiveData<Boolean> = _enableStrictOffOption

	private val _defaultOffMode = MutableLiveData<String>()
	val defaultOffMode: LiveData<String> = _defaultOffMode

	private val _vpnHostnameRemovedWarning = MutableLiveData<Boolean>()
	val vpnHostnameRemovedWarning: LiveData<Boolean> = _vpnHostnameRemovedWarning

	private val _isInVpnOverride = MutableLiveData<Boolean>()
	val isInVpnOverride: LiveData<Boolean> = _isInVpnOverride

	private val _activeSsidOverride = MutableLiveData<String?>()
	val activeSsidOverride: LiveData<String?> = _activeSsidOverride

	private val _vpnProfiles = MutableLiveData<List<VpnProfile>>(emptyList())
	val vpnProfiles: LiveData<List<VpnProfile>> = _vpnProfiles

	private val _vpnProfilesEnabled = MutableLiveData<Boolean>()
	val vpnProfilesEnabled: LiveData<Boolean> = _vpnProfilesEnabled

	private val _elevatedMethodDetected = MutableLiveData<Boolean>()
	val elevatedMethodDetected: LiveData<Boolean> = _elevatedMethodDetected

	private val _activeVpnProfileOverride = MutableLiveData<String?>()
	val activeVpnProfileOverride: LiveData<String?> = _activeVpnProfileOverride

	private val _isElevatedEnvironmentVisible = MutableLiveData<Boolean>()
	val isElevatedEnvironmentVisible: LiveData<Boolean> = _isElevatedEnvironmentVisible

	private val _isElevatedAccessActive = MutableLiveData<Boolean>()
	val isElevatedAccessActive: LiveData<Boolean> = _isElevatedAccessActive

	private val _currentSsid = MutableLiveData<String?>(null)
	val currentSsid: LiveData<String?> = _currentSsid

	private val _isKeyInvalidated = MutableLiveData(false)
	val isKeyInvalidated: LiveData<Boolean> = _isKeyInvalidated

	private val dnsSettingsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
		override fun onChange(selfChange: Boolean) {
			refreshSystemSettings()
			TileServiceCompat.requestListeningState(
				getApplication(),
				ComponentName(getApplication(), DnsToggleService::class.java),
			)
		}
	}

	init {
		refreshSystemSettings()

		_elevatedMethodDetected.value = VpnRepository.elevatedMethodDetected.value

		// Repositories observation
		viewModelScope.launch {
			NetworkProfileRepository.networkProfiles.collect { _networkProfiles.postValue(it) }
		}
		viewModelScope.launch {
			VpnProfileRepository.vpnProfiles.collect { _vpnProfiles.postValue(it ?: emptyList()) }
		}
		viewModelScope.launch {
			HostnameRepository.dnsHostnames.collect { refreshDisplayList() }
		}
		viewModelScope.launch {
			SecurityRepository.isKeyInvalidated.collect { _isKeyInvalidated.postValue(it) }
		}
		viewModelScope.launch {
			VpnRepository.vpnOverrideEnabled.collect { _vpnOverrideEnabled.postValue(it) }
		}
		viewModelScope.launch {
			VpnRepository.vpnDnsHostname.collect { _vpnDnsHostname.postValue(it) }
		}
		viewModelScope.launch {
			VpnRepository.vpnDnsMode.collect { _vpnDnsMode.postValue(it) }
		}
		viewModelScope.launch {
			VpnRepository.vpnProfilesEnabled.collect { _vpnProfilesEnabled.postValue(it) }
		}
		viewModelScope.launch {
			VpnRepository.elevatedMethodDetected.drop(1).collect {
				_elevatedMethodDetected.postValue(it)
				refreshElevatedCapabilities()
			}
		}

		// Settings observation from AppSettingsRepository
		viewModelScope.launch {
			AppSettingsRepository.autoSaveStateEnabled.collect { _autoSaveStateEnabled.postValue(it) }
		}
		viewModelScope.launch {
			AppSettingsRepository.autoSaveHostEnabled.collect { _autoSaveHostEnabled.postValue(it) }
		}
		viewModelScope.launch {
			AppSettingsRepository.hideLauncherIcon.collect { _hideLauncherIcon.postValue(it) }
		}
		viewModelScope.launch {
			AppSettingsRepository.disableDnsTest.collect {
				_disableDnsTest.postValue(it)
				refreshDisplayList()
			}
		}
		viewModelScope.launch {
			AppSettingsRepository.showToastEnabled.collect { _showToastEnabled.postValue(it) }
		}
		viewModelScope.launch {
			AppSettingsRepository.authMode.collect { _authMode.postValue(it) }
		}
		viewModelScope.launch {
			AppSettingsRepository.isInVpnOverride.collect { _isInVpnOverride.postValue(it) }
		}
		viewModelScope.launch {
			AppSettingsRepository.activeSsidOverride.collect {
				_activeSsidOverride.postValue(it)
				refreshCurrentSsid()
			}
		}
		viewModelScope.launch {
			AppSettingsRepository.activeVpnProfileOverride.collect {
				_activeVpnProfileOverride.postValue(
					it
				)
			}
		}
		viewModelScope.launch {
			AppSettingsRepository.connectivityWatchdogEnabled.collect {
				_connectivityWatchdogEnabled.postValue(it)
			}
		}
		viewModelScope.launch {
			AppSettingsRepository.connectivityWatchdogDebounceSeconds.collect {
				_connectivityWatchdogDebounceSeconds.postValue(it)
			}
		}
		viewModelScope.launch {
			AppSettingsRepository.connectivityWatchdogProbeTargets.collect {
				_connectivityWatchdogProbeTargets.postValue(it)
			}
		}
		viewModelScope.launch {
			AppSettingsRepository.enableStrictOffOption.collect {
				_enableStrictOffOption.postValue(it)
			}
		}
		viewModelScope.launch {
			AppSettingsRepository.defaultOffMode.collect { _defaultOffMode.postValue(it) }
		}
		viewModelScope.launch {
			AppSettingsRepository.vpnHostnameRemovedWarning.collect {
				_vpnHostnameRemovedWarning.postValue(it)
			}
		}

		// Reachability observation
		viewModelScope.launch {
			ReachabilityManager.reachabilityStates.collect { _dnsReachability.postValue(it) }
		}

		viewModelScope.launch {
			ShizukuUtils.isBinderAlive.drop(1).collect {
				refreshElevatedCapabilities()
			}
		}

		refreshElevatedCapabilities()

		getApplication<Application>().contentResolver.apply {
			registerContentObserver(
				Settings.Global.getUriFor(Constants.SETTINGS_PRIVATE_DNS_MODE),
				false,
				dnsSettingsObserver,
			)
			registerContentObserver(
				Settings.Global.getUriFor(Constants.SETTINGS_PRIVATE_DNS_SPECIFIER),
				false,
				dnsSettingsObserver,
			)
		}
	}

	override fun onCleared() {
		getApplication<Application>().contentResolver.unregisterContentObserver(dnsSettingsObserver)
	}

	/**
	 * Reloads the current system-wide Private DNS settings.
	 */
	fun refreshSystemSettings() {
		viewModelScope.launch(ioDispatcher) {
			val resolver = getApplication<Application>().contentResolver
			val mode = Settings.Global.getString(resolver, Constants.SETTINGS_PRIVATE_DNS_MODE)
			val specifier =
				Settings.Global.getString(resolver, Constants.SETTINGS_PRIVATE_DNS_SPECIFIER)

			withContext(Dispatchers.Main) {
				_privateDnsMode.value = mode
				_privateDnsSpecifier.value = specifier
				refreshCurrentSsid()
				refreshDisplayList()
			}
		}
	}

	/**
	 * Refreshes elevated capability visibility and active status asynchronously.
	 */
	fun refreshElevatedCapabilities() {
		elevatedRefreshJob?.cancel()
		elevatedRefreshJob = viewModelScope.launch(ioDispatcher) {
			val visible = VpnIdentityResolver.isElevatedEnvironmentVisible()
			val active = visible && VpnIdentityResolver.isElevatedAccessActive()
			_isElevatedEnvironmentVisible.postValue(visible)
			_isElevatedAccessActive.postValue(active)
		}
	}

	/**
	 * Requests elevated access (Shizuku or Root) to enable per-app VPN profiles.
	 *
	 * @param onResult Callback dispatched on main thread with grant outcome
	 */
	fun requestVpnProfilesAccess(onResult: (Boolean) -> Unit) {
		viewModelScope.launch(ioDispatcher) {
			val granted = VpnIdentityResolver.requestElevatedAccess()
			if (granted) {
				VpnRepository.setVpnProfilesEnabled(true)
			}
			refreshElevatedCapabilities()
			withContext(Dispatchers.Main) {
				onResult(granted)
			}
		}
	}

	/**
	 * Sets whether per-app VPN profiles are enabled.
	 *
	 * @param enabled True to enable per-app VPN profiles
	 */
	fun setVpnProfilesEnabled(enabled: Boolean) {
		VpnRepository.setVpnProfilesEnabled(enabled)
	}

	/**
	 * Resets elevated detection preference and hides per-app VPN profiles UI until elevated access is available.
	 */
	fun hideVpnProfilesUntilAvailable() {
		VpnRepository.resetElevatedDetectionAndHide()
		refreshElevatedCapabilities()
	}

	/**
	 * Saves or updates a per-app VPN profile.
	 *
	 * @param existingProfile Existing profile being updated or null
	 * @param packageName Target VPN app package name
	 * @param isEnabled True if Private DNS rule is active
	 * @param targetHostname Custom hostname or null
	 * @param targetMode Custom mode string or null
	 * @param addressFilter Optional IP/CIDR filter string
	 */
	fun saveVpnProfile(
		existingProfile: VpnProfile?,
		packageName: String,
		isEnabled: Boolean,
		targetHostname: String?,
		targetMode: String?,
		addressFilter: String?
	) {
		VpnProfileRepository.upsertVpnProfile(
			packageName = packageName,
			isEnabled = isEnabled,
			targetHostname = targetHostname,
			targetMode = targetMode,
			addressFilter = addressFilter,
			existingProfileToReplace = existingProfile
		)
	}

	/**
	 * Toggles the enabled state of a per-app VPN profile.
	 *
	 * @param profile Profile instance to toggle
	 */
	fun toggleVpnProfile(profile: VpnProfile) {
		val nextEnabled = !profile.isEnabled
		val nextMode = if (nextEnabled) {
			null
		} else {
			profile.targetMode?.takeIf { it != Constants.DNS_MODE_BYPASS }
				?: AppSettingsRepository.defaultOffMode.value
		}
		VpnProfileRepository.upsertVpnProfile(
			packageName = profile.packageName,
			isEnabled = nextEnabled,
			targetHostname = profile.targetHostname,
			targetMode = nextMode,
			addressFilter = profile.addressFilter,
			existingProfileToReplace = profile
		)
	}

	/**
	 * Removes a per-app VPN profile.
	 *
	 * @param profile Profile instance to remove
	 */
	fun removeVpnProfile(profile: VpnProfile) {
		VpnProfileRepository.removeVpnProfile(profile)
	}

	/**
	 * Updates the reordered VPN profiles list.
	 *
	 * @param newList Reordered list of VpnProfile instances
	 */
	fun updateVpnProfileOrder(newList: List<VpnProfile>) {
		VpnProfileRepository.updateVpnProfilesOrder(newList)
	}

	/**
	 * Resolves active VPN app package name if connected.
	 *
	 * @param onResolved Callback dispatched on main thread with package name or null
	 */
	fun resolveSuggestedVpnPackage(onResolved: (String?) -> Unit) {
		viewModelScope.launch(ioDispatcher) {
			val cm =
				getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
			val activeNet = cm.activeNetwork
			val caps = activeNet?.let { cm.getNetworkCapabilities(it) }
			val isVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

			val pkg =
				if (isVpn && VpnIdentityResolver.isElevatedEnvironmentVisible()) {
					VpnIdentityResolver.resolveActiveVpnPackage(getApplication())
				} else {
					null
				}

			withContext(Dispatchers.Main) {
				onResolved(pkg)
			}
		}
	}

	fun upsertNetworkProfile(
		ssid: String,
		isEnabled: Boolean,
		targetHostname: String? = null,
		isAutoDetected: Boolean = false,
		isUnsaved: Boolean = false,
		preserveExistingHostname: Boolean = false,
		targetMode: String? = null,
		preserveExistingMode: Boolean = false
	) {
		NetworkProfileRepository.upsertNetworkProfile(
			ssid = ssid,
			isEnabled = isEnabled,
			targetHostname = targetHostname,
			isAutoDetected = isAutoDetected,
			isUnsaved = isUnsaved,
			preserveExistingHostname = preserveExistingHostname,
			targetMode = targetMode,
			preserveExistingMode = preserveExistingMode
		)
	}

	fun saveNetworkProfile(
		oldSsid: String?,
		newSsid: String,
		isEnabled: Boolean,
		targetHostname: String?,
		targetMode: String? = null
	) {
		if (oldSsid != null && oldSsid != newSsid) {
			NetworkProfileRepository.removeNetworkProfile(oldSsid)
		}
		NetworkProfileRepository.upsertNetworkProfile(
			ssid = newSsid,
			isEnabled = isEnabled,
			targetHostname = targetHostname,
			targetMode = targetMode
		)
	}

	fun removeNetworkProfile(ssid: String) {
		NetworkProfileRepository.removeNetworkProfile(ssid)
	}

	fun promoteSsidToPermanent(ssid: String) {
		NetworkProfileRepository.promoteUnsavedProfile(ssid)
	}

	fun addHostname(hostname: String, label: String? = null) {
		HostnameRepository.addHostname(hostname, label)
		if (NetworkUtils.isValidDnsHostname(hostname)) {
			ReachabilityManager.testHost(hostname, AppSettingsRepository.disableDnsTest.value)
		}
	}

	fun removeHostname(hostname: String) {
		HostnameRepository.removeHostname(hostname)
		ReachabilityManager.clearHost(hostname)
	}

	fun updateHostname(oldHostname: String, newHostname: String, newLabel: String? = null) {
		HostnameRepository.updateHostname(oldHostname, newHostname, newLabel)
		ReachabilityManager.clearHost(oldHostname)
		if (NetworkUtils.isValidDnsHostname(newHostname)) {
			ReachabilityManager.testHost(newHostname, AppSettingsRepository.disableDnsTest.value)
		}
	}

	fun togglePrivateDns(
		enabled: Boolean,
		targetHostname: String? = null,
		targetMode: String? = null
	) {
		viewModelScope.launch(ioDispatcher) {
			val result = DnsManager.togglePrivateDns(
				getApplication(),
				enabled,
				targetHostname,
				targetMode,
				isInteractiveMainUi = true
			)
			_hasPermissionError.postValue(result is DnsManager.ToggleResult.PermissionRequired)
			if (result is DnsManager.ToggleResult.Success) {
				refreshSystemSettings()
			}
		}
	}

	fun setEnableStrictOffOption(enabled: Boolean) {
		AppSettingsRepository.setEnableStrictOffOption(enabled)
	}

	fun setDefaultOffMode(mode: String) {
		AppSettingsRepository.setDefaultOffMode(mode)
	}

	fun setShowToast(enabled: Boolean) {
		AppSettingsRepository.setShowToast(enabled)
	}

	fun setAuthMode(mode: Constants.AuthMode) {
		AppSettingsRepository.setAuthMode(mode)
	}

	fun setAutoSaveState(enabled: Boolean) {
		AppSettingsRepository.setAutoSaveState(enabled)
	}

	fun setAutoSaveHost(enabled: Boolean) {
		AppSettingsRepository.setAutoSaveHost(enabled)
	}

	fun setConnectivityWatchdogEnabled(enabled: Boolean) {
		AppSettingsRepository.setConnectivityWatchdogEnabled(enabled)
	}

	fun setConnectivityWatchdogDebounceSeconds(seconds: Int) {
		AppSettingsRepository.setConnectivityWatchdogDebounceSeconds(seconds)
	}

	fun setConnectivityWatchdogProbeTargets(targets: String) {
		AppSettingsRepository.setConnectivityWatchdogProbeTargets(targets)
	}

	fun setHideLauncherIcon(hidden: Boolean) {
		AppSettingsRepository.setHideLauncherIcon(hidden)
	}

	fun setDisableDnsTest(disabled: Boolean) {
		AppSettingsRepository.setDisableDnsTest(disabled)
	}

	fun setVpnOverrideEnabled(enabled: Boolean) {
		VpnRepository.updateVpnOverrideEnabled(enabled)
	}

	fun setVpnDns(mode: String, hostname: String?) {
		VpnRepository.updateVpnDns(mode, hostname)
	}

	fun updateHostnameOrder(newList: List<DnsHostname>) {
		HostnameRepository.updateHostnamesOrder(newList.filter { !it.isUnsaved })
	}

	fun updateNetworkProfileOrder(newList: List<NetworkProfile>) {
		NetworkProfileRepository.updateNetworkProfilesOrder(newList.filter { !it.isAutoDetected })
	}

	fun dismissVpnHostnameWarning() {
		AppSettingsRepository.dismissVpnHostnameWarning()
	}

	fun dismissKeyInvalidatedAlert() {
		_isKeyInvalidated.value = false
		SecurityRepository.resetKeyInvalidated()
	}

	fun refreshCurrentSsid() {
		_currentSsid.postValue(NetworkUtils.getCurrentWifiSsid(getApplication()))
	}

	fun getGlobalPreferredHostname(): String? {
		val app = getApplication<DnsToggleApplication>()
		val encryptedPrefs = app.getEncryptedPrefs()
		val encryptedHostname = encryptedPrefs.getString(Constants.PREF_LAST_USED_HOSTNAME, null)
		val lastUsed = encryptedHostname?.let {
			when (val result = EncryptionManager.decrypt(it)) {
				is EncryptionManager.DecryptResult.Success -> {
					result.data
				}

				else -> {
					null
				}
			}
		}
		if (!lastUsed.isNullOrEmpty()) {
			return lastUsed
		}

		return Settings.Global.getString(
			app.contentResolver,
			Constants.SETTINGS_PRIVATE_DNS_SPECIFIER
		)
	}

	private fun refreshDisplayList() {
		val savedHostnames = HostnameRepository.dnsHostnames.value ?: return
		val currentSpecifier = _privateDnsSpecifier.value
		val currentMode = _privateDnsMode.value

		val displayList = savedHostnames.toMutableList()

		if (!currentSpecifier.isNullOrEmpty()) {
			if (savedHostnames.none { it.hostname == currentSpecifier }) {
				val isTrulyActive = currentMode == Constants.DNS_MODE_HOSTNAME
				val labelRes = if (isTrulyActive) {
					R.string.unsaved_active_label
				} else {
					R.string.unsaved_inactive_label
				}

				displayList.add(
					0,
					DnsHostname(
						hostname = currentSpecifier,
						label = getApplication<Application>().getString(labelRes),
						isUnsaved = true
					)
				)
			}
		}

		_dnsHostnames.postValue(displayList)

		val disableTest = AppSettingsRepository.disableDnsTest.value
		displayList.forEach { dnsEntry ->
			val hostname = dnsEntry.hostname
			if (NetworkUtils.isValidDnsHostname(hostname)) {
				ReachabilityManager.testHost(hostname, disableTest)
			}
		}
	}
}
