package com.ericlowry.dnstoggle

import android.provider.Settings
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.ericlowry.dnstoggle.data.Constants
import com.ericlowry.dnstoggle.data.DnsManager
import com.ericlowry.dnstoggle.data.repository.DnsSettingsRepository
import com.ericlowry.dnstoggle.data.repository.HostnameRepository
import com.ericlowry.dnstoggle.data.repository.NetworkProfileRepository
import com.ericlowry.dnstoggle.data.repository.SecurityRepository
import com.ericlowry.dnstoggle.data.repository.VpnRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = DnsToggleApplication::class, sdk = [34])
class DnsManagerTest {

	private lateinit var app: DnsToggleApplication

	private val testDispatcher = StandardTestDispatcher()

	@Before
	fun setup() {
		NetworkProfileRepository.ioDispatcher = testDispatcher
		HostnameRepository.ioDispatcher = testDispatcher
		VpnRepository.ioDispatcher = testDispatcher

		app = ApplicationProvider.getApplicationContext()
		SecurityRepository.initialize()
		VpnRepository.initialize(app)
		NetworkProfileRepository.initialize(app)
		HostnameRepository.initialize(app)
		DnsSettingsRepository.initialize(app)
		testDispatcher.scheduler.advanceUntilIdle()
		app.detectedSsid = null
	}

	@After
	fun tearDown() {
		testDispatcher.scheduler.advanceUntilIdle()
		NetworkProfileRepository.ioDispatcher = Dispatchers.IO
		HostnameRepository.ioDispatcher = Dispatchers.IO
		VpnRepository.ioDispatcher = Dispatchers.IO
	}

	@Test
	fun manualToggleOn_updatesPreferredDnsMode() {
		app.getPrefs()
			.edit { putString(Constants.PREF_PREFERRED_DNS_MODE, Constants.DNS_MODE_OPPORTUNISTIC) }

		DnsManager.togglePrivateDns(app, enabled = true, targetHostname = "dns.google")

		assertEquals(
			Constants.DNS_MODE_HOSTNAME,
			app.getPrefs().getString(Constants.PREF_PREFERRED_DNS_MODE, null)
		)
	}

	@Test
	fun manualToggleOff_updatesPreferredDnsMode() {
		app.getPrefs()
			.edit { putString(Constants.PREF_PREFERRED_DNS_MODE, Constants.DNS_MODE_HOSTNAME) }

		DnsManager.togglePrivateDns(app, enabled = false)

		assertEquals(
			Constants.DNS_MODE_OPPORTUNISTIC,
			app.getPrefs().getString(Constants.PREF_PREFERRED_DNS_MODE, null)
		)
	}

	@Test
	fun autoSaveStateDrivenToggleOff_doesNotOverwritePreferredDnsMode() {
		val prefs = app.getPrefs()
		prefs.edit {
			putBoolean(Constants.PREF_AUTO_SAVE_STATE, true)
			putString(Constants.PREF_PREFERRED_DNS_MODE, Constants.DNS_MODE_HOSTNAME)
		}
		app.detectedSsid = "TestSSID"

		DnsManager.togglePrivateDns(app, enabled = false, isFromTile = true)

		org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

		assertEquals(
			Constants.DNS_MODE_HOSTNAME,
			prefs.getString(Constants.PREF_PREFERRED_DNS_MODE, null)
		)
		val profile = NetworkProfileRepository.networkProfiles.value?.find { it.ssid == "TestSSID" }
		assertEquals(false, profile?.isEnabled)
	}

	@Test
	fun toggleOff_withStrictOffMode_updatesSystemSettings() {
		val prefs = app.getPrefs()
		prefs.edit {
			putString(Constants.PREF_DEFAULT_OFF_MODE, Constants.DNS_MODE_OFF)
		}

		DnsManager.togglePrivateDns(app, enabled = false)

		assertEquals(
			Constants.DNS_MODE_OFF,
			Settings.Global.getString(app.contentResolver, Constants.SETTINGS_PRIVATE_DNS_MODE)
		)
	}

	@Test
	fun toggle_inVpnOverride_updatesVpnRepository() {
		val prefs = app.getPrefs()
		prefs.edit {
			putBoolean(Constants.PREF_IS_IN_VPN_OVERRIDE, true)
		}

		val hostname = "vpn.dns.com"
		DnsManager.togglePrivateDns(app, enabled = true, targetHostname = hostname)

		assertEquals(Constants.DNS_MODE_HOSTNAME, VpnRepository.vpnDnsMode.value)
		assertEquals(hostname, VpnRepository.vpnDnsHostname.value)

		DnsManager.togglePrivateDns(
			app,
			enabled = false,
			targetMode = Constants.DNS_MODE_OPPORTUNISTIC
		)
		assertEquals(Constants.DNS_MODE_OPPORTUNISTIC, VpnRepository.vpnDnsMode.value)
		assertEquals(null, VpnRepository.vpnDnsHostname.value)
	}

	@Test
	fun toggle_invalidHostname_returnsMissingHostname() {
		val result = DnsManager.togglePrivateDns(
			app,
			enabled = true,
			targetHostname = "invalid hostname with spaces"
		)
		assertEquals(DnsManager.ToggleResult.MissingHostname, result)
	}

	@Test
	fun toggle_autoSaveHostEnabled_updatesProfileHostname() {
		val prefs = app.getPrefs()
		prefs.edit {
			putBoolean(Constants.PREF_AUTO_SAVE_HOST, true)
		}
		app.detectedSsid = "AutoSaveSSID"

		val hostname = "new.dns.com"
		DnsManager.togglePrivateDns(
			app,
			enabled = true,
			targetHostname = hostname,
			isFromTile = true
		)

		val profile =
			NetworkProfileRepository.networkProfiles.value?.find { it.ssid == "AutoSaveSSID" }
		assertEquals(true, profile?.isEnabled)
		assertEquals(hostname, profile?.targetHostname)
	}

	@Test
	fun toggle_withEncryption_restoresLastUsedHostname() {
		val hostname = "encrypted.dns.com"
		val encrypted = com.ericlowry.dnstoggle.util.EncryptionManager.encrypt(hostname)
		app.getEncryptedPrefs().edit {
			putString(Constants.PREF_LAST_USED_HOSTNAME, encrypted)
		}

		// Toggle on without providing hostname
		val result = DnsManager.togglePrivateDns(app, enabled = true)

		assertEquals(DnsManager.ToggleResult.Success, result)
		assertEquals(
			hostname,
			Settings.Global.getString(app.contentResolver, Constants.SETTINGS_PRIVATE_DNS_SPECIFIER)
		)
	}
}
