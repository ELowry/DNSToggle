package com.ericlowry.dnstoggle

import android.provider.Settings
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.ericlowry.dnstoggle.data.Constants
import com.ericlowry.dnstoggle.data.CurrentNetwork
import com.ericlowry.dnstoggle.data.DnsPolicyEvaluator
import com.ericlowry.dnstoggle.data.VpnProfile
import com.ericlowry.dnstoggle.data.repository.HostnameRepository
import com.ericlowry.dnstoggle.data.repository.NetworkProfileRepository
import com.ericlowry.dnstoggle.data.repository.SecurityRepository
import com.ericlowry.dnstoggle.data.repository.VpnProfileRepository
import com.ericlowry.dnstoggle.data.repository.VpnRepository
import com.ericlowry.dnstoggle.service.ConnectivityWatchdogManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = DnsToggleApplication::class, sdk = [34])
class VpnProfilePolicyTest {

	private lateinit var app: DnsToggleApplication
	private lateinit var watchdogManager: ConnectivityWatchdogManager
	private val testDispatcher = StandardTestDispatcher()
	private val testScope by lazy { CoroutineScope(testDispatcher + SupervisorJob()) }

	@Before
	fun setup() {
		Dispatchers.setMain(testDispatcher)
		VpnProfileRepository.ioDispatcher = testDispatcher
		NetworkProfileRepository.ioDispatcher = testDispatcher
		HostnameRepository.ioDispatcher = testDispatcher
		VpnRepository.ioDispatcher = testDispatcher

		app = ApplicationProvider.getApplicationContext()
		app.unregisterAllInternalObservers()
		app.getPrefs().edit(commit = true) { clear() }
		app.getEncryptedPrefs().edit(commit = true) { clear() }

		SecurityRepository.initialize()
		VpnRepository.initialize(app)
		VpnProfileRepository.initialize(app)
		NetworkProfileRepository.initialize(app)
		HostnameRepository.initialize(app)

		watchdogManager = ConnectivityWatchdogManager(app, testScope)
		DnsPolicyEvaluator.resetStateForTesting()
	}

	@After
	fun tearDown() {
		testDispatcher.scheduler.advanceUntilIdle()
		testScope.cancel()
		DnsPolicyEvaluator.resetStateForTesting()
		Dispatchers.resetMain()
		VpnProfileRepository.ioDispatcher = Dispatchers.IO
		NetworkProfileRepository.ioDispatcher = Dispatchers.IO
		HostnameRepository.ioDispatcher = Dispatchers.IO
		VpnRepository.ioDispatcher = Dispatchers.IO
	}

	@Test
	fun vpnBypassProfile_allowsGlobalDnsEvaluation() = runTest(testDispatcher) {
		app.getPrefs().edit(commit = true) {
			putBoolean(Constants.PREF_VPN_OVERRIDE_ENABLED, true)
			putBoolean(Constants.PREF_VPN_PROFILES_ENABLED, true)
		}
		VpnRepository.updateVpnDns(Constants.DNS_MODE_HOSTNAME, "vpn.global.dns")

		val bypassProfile = VpnProfile(
			packageName = "com.bypass.vpn",
			isEnabled = false,
			targetMode = Constants.DNS_MODE_BYPASS
		)
		VpnProfileRepository.updateVpnProfilesFromBackup(listOf(bypassProfile))

		DnsPolicyEvaluator.vpnPackageResolver = { "com.bypass.vpn" }
		DnsPolicyEvaluator.elevatedAccessChecker = { true }

		val currentNetwork = CurrentNetwork(
			ssid = null,
			isVpnActive = true,
			isValidated = true,
			hasInternet = true,
			vpnNetworkHandle = 1001L
		)

		DnsPolicyEvaluator.evaluate(
			app,
			testScope,
			currentNetwork,
			emptyMap(),
			watchdogManager,
			null
		)

		testDispatcher.scheduler.advanceUntilIdle()
		org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

		val isInVpn = app.getPrefs().getBoolean(Constants.PREF_IS_IN_VPN_OVERRIDE, false)
		assertFalse(isInVpn)
	}

	@Test
	fun vpnBypassProfile_cancelsPendingVpnSettleJob() = runTest(testDispatcher) {
		app.getPrefs().edit(commit = true) {
			putBoolean(Constants.PREF_VPN_OVERRIDE_ENABLED, false)
			putBoolean(Constants.PREF_VPN_PROFILES_ENABLED, true)
		}

		val normalProfile = VpnProfile(
			packageName = "com.normal.vpn",
			isEnabled = true,
			targetHostname = "normal.vpn.dns"
		)
		val bypassProfile = VpnProfile(
			packageName = "com.bypass.vpn",
			isEnabled = false,
			targetMode = Constants.DNS_MODE_BYPASS
		)
		VpnProfileRepository.updateVpnProfilesFromBackup(listOf(normalProfile, bypassProfile))

		DnsPolicyEvaluator.vpnPackageResolver = { "com.normal.vpn" }
		DnsPolicyEvaluator.elevatedAccessChecker = { true }

		val net1 = CurrentNetwork(
			ssid = null,
			isVpnActive = true,
			isValidated = true,
			hasInternet = true,
			vpnNetworkHandle = 1001L
		)

		DnsPolicyEvaluator.evaluate(
			app,
			testScope,
			net1,
			emptyMap(),
			watchdogManager,
			null
		)

		// Switch to bypass before 500ms settle delay completes
		testDispatcher.scheduler.advanceTimeBy(200)

		DnsPolicyEvaluator.vpnPackageResolver = { "com.bypass.vpn" }
		val net2 = CurrentNetwork(
			ssid = null,
			isVpnActive = true,
			isValidated = true,
			hasInternet = true,
			vpnNetworkHandle = 1002L
		)

		DnsPolicyEvaluator.evaluate(
			app,
			testScope,
			net2,
			emptyMap(),
			watchdogManager,
			null
		)

		testDispatcher.scheduler.advanceUntilIdle()
		org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

		val currentSpecifier = Settings.Global.getString(
			app.contentResolver,
			Constants.SETTINGS_PRIVATE_DNS_SPECIFIER
		)
		assertNotEquals("normal.vpn.dns", currentSpecifier)
	}

	@Test
	fun vpnEnabledProfile_appliesTargetDns_evenWhenGlobalVpnOverrideDisabled() =
		runTest(testDispatcher) {
			app.getPrefs().edit(commit = true) {
				putBoolean(Constants.PREF_VPN_OVERRIDE_ENABLED, false)
				putBoolean(Constants.PREF_VPN_PROFILES_ENABLED, true)
			}

			val customProfile = VpnProfile(
				packageName = "com.custom.vpn",
				isEnabled = true,
				targetHostname = "custom.vpn.dns"
			)
			VpnProfileRepository.updateVpnProfilesFromBackup(listOf(customProfile))

			DnsPolicyEvaluator.vpnPackageResolver = { "com.custom.vpn" }
			DnsPolicyEvaluator.elevatedAccessChecker = { true }

			val currentNetwork = CurrentNetwork(
				ssid = null,
				isVpnActive = true,
				isValidated = true,
				hasInternet = true,
				vpnNetworkHandle = 2002L
			)

			DnsPolicyEvaluator.evaluate(
				app,
				testScope,
				currentNetwork,
				emptyMap(),
				watchdogManager,
				null
			)

			testDispatcher.scheduler.advanceUntilIdle()
			org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

			val isInVpn = app.getPrefs().getBoolean(Constants.PREF_IS_IN_VPN_OVERRIDE, false)
			val activePkg =
				app.getPrefs().getString(Constants.PREF_ACTIVE_VPN_PROFILE_OVERRIDE, null)

			assertTrue(isInVpn)
			assertEquals("com.custom.vpn", activePkg)

			val currentSpecifier = Settings.Global.getString(
				app.contentResolver,
				Constants.SETTINGS_PRIVATE_DNS_SPECIFIER
			)
			assertEquals("custom.vpn.dns", currentSpecifier)
		}

	@Test
	fun emptyVpnProfiles_neverInvokesVpnPackageResolver() = runTest(testDispatcher) {
		app.getPrefs().edit(commit = true) {
			putBoolean(Constants.PREF_VPN_OVERRIDE_ENABLED, true)
			putBoolean(Constants.PREF_VPN_PROFILES_ENABLED, true)
		}
		VpnProfileRepository.updateVpnProfilesFromBackup(emptyList())

		var resolverCalledCount = 0
		DnsPolicyEvaluator.vpnPackageResolver = {
			resolverCalledCount++
			"com.some.vpn"
		}

		val currentNetwork = CurrentNetwork(
			ssid = null,
			isVpnActive = true,
			isValidated = true,
			hasInternet = true,
			vpnNetworkHandle = 3003L
		)

		DnsPolicyEvaluator.evaluate(
			app,
			testScope,
			currentNetwork,
			emptyMap(),
			watchdogManager,
			null
		)

		testDispatcher.scheduler.advanceUntilIdle()
		org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

		assertEquals(0, resolverCalledCount)
	}

	@Test
	fun unchangedVpnNetworkHandle_cachesResolvedPackage() = runTest(testDispatcher) {
		app.getPrefs().edit(commit = true) {
			putBoolean(Constants.PREF_VPN_OVERRIDE_ENABLED, false)
			putBoolean(Constants.PREF_VPN_PROFILES_ENABLED, true)
		}

		val profile = VpnProfile(
			packageName = "com.cached.vpn",
			isEnabled = true,
			targetHostname = "cached.dns.net"
		)
		VpnProfileRepository.updateVpnProfilesFromBackup(listOf(profile))

		var resolverCallCount = 0
		DnsPolicyEvaluator.vpnPackageResolver = {
			resolverCallCount++
			"com.cached.vpn"
		}

		val currentNetwork = CurrentNetwork(
			ssid = null,
			isVpnActive = true,
			isValidated = true,
			hasInternet = true,
			vpnNetworkHandle = 4004L
		)

		DnsPolicyEvaluator.evaluate(
			app,
			testScope,
			currentNetwork,
			emptyMap(),
			watchdogManager,
			null
		)
		testDispatcher.scheduler.advanceUntilIdle()
		org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

		DnsPolicyEvaluator.evaluate(
			app,
			testScope,
			currentNetwork,
			emptyMap(),
			watchdogManager,
			null
		)
		testDispatcher.scheduler.advanceUntilIdle()
		org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

		assertEquals(1, resolverCallCount)
	}

	@Test
	fun toOverrideKey_returnsExpectedFormat() {
		val profileNullFilter = VpnProfile(packageName = "com.test.vpn", isEnabled = true)
		val profileBlankFilter =
			VpnProfile(packageName = "com.test.vpn", isEnabled = true, addressFilter = "  ")
		val profileWithFilter = VpnProfile(
			packageName = "com.test.vpn",
			isEnabled = true,
			addressFilter = "10.8.0.0/24"
		)

		assertEquals("com.test.vpn", profileNullFilter.toOverrideKey())
		assertEquals("com.test.vpn", profileBlankFilter.toOverrideKey())
		assertEquals("com.test.vpn|10.8.0.0/24", profileWithFilter.toOverrideKey())
	}

	@Test
	fun dnsPolicyEvaluator_distinguishesVpnProfilesSharingPackageNameWithDifferentAddressFilters() =
		runTest(testDispatcher) {
			app.getPrefs().edit(commit = true) {
				putBoolean(Constants.PREF_VPN_OVERRIDE_ENABLED, false)
				putBoolean(Constants.PREF_VPN_PROFILES_ENABLED, true)
			}

			val profile1 = VpnProfile(
				packageName = "com.multi.vpn",
				isEnabled = true,
				targetHostname = "dns1.vpn.net",
				addressFilter = "10.0.0.0/24"
			)
			val profile2 = VpnProfile(
				packageName = "com.multi.vpn",
				isEnabled = true,
				targetHostname = "dns2.vpn.net",
				addressFilter = "192.168.1.0/24"
			)
			VpnProfileRepository.updateVpnProfilesFromBackup(listOf(profile1, profile2))

			DnsPolicyEvaluator.vpnPackageResolver = { "com.multi.vpn" }
			DnsPolicyEvaluator.elevatedAccessChecker = { true }

			val currentNetwork = CurrentNetwork(
				ssid = null,
				isVpnActive = true,
				isValidated = true,
				hasInternet = true,
				vpnNetworkHandle = 5005L,
				vpnTunnelAddresses = listOf("192.168.1.50")
			)

			DnsPolicyEvaluator.evaluate(
				app,
				testScope,
				currentNetwork,
				emptyMap(),
				watchdogManager,
				null
			)
			testDispatcher.scheduler.advanceUntilIdle()
			org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

			val activeKey =
				app.getPrefs().getString(Constants.PREF_ACTIVE_VPN_PROFILE_OVERRIDE, null)
			assertEquals("com.multi.vpn|192.168.1.0/24", activeKey)

			val currentSpecifier = Settings.Global.getString(
				app.contentResolver,
				Constants.SETTINGS_PRIVATE_DNS_SPECIFIER
			)
			assertEquals("dns2.vpn.net", currentSpecifier)
		}
}
