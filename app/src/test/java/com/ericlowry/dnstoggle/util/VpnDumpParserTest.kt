package com.ericlowry.dnstoggle.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnDumpParserTest {

	@Test
	fun parseActiveVpnPackage_vpnManagement_returnsPackageForUser0() {
		val vpnDump = """
			VPN for user 0:
			  Active package name: com.adguard.android
		""".trimIndent()

		val pkg = VpnDumpParser.parseActiveVpnPackage(vpnDump, null, 0) { null }
		assertEquals("com.adguard.android", pkg)
	}

	@Test
	fun parseActiveVpnPackage_vpnManagement_ignoresNullAndOtherUser() {
		val vpnDump = """
			VPN for user 10:
			  Active package name: com.otheruser.vpn
			VPN for user 0:
			  Active package name: null
		""".trimIndent()

		val pkg = VpnDumpParser.parseActiveVpnPackage(vpnDump, null, 0) { null }
		assertNull(pkg)
	}

	@Test
	fun parseActiveVpnPackage_vpnManagement_crossUserIsolation() {
		val vpnDump = """
			VPNs:
			  10: com.work.vpn
			  mPackage=com.work.vpn
		""".trimIndent()

		val pkg = VpnDumpParser.parseActiveVpnPackage(vpnDump, null, 0) { null }
		assertNull(pkg)
	}

	@Test
	fun parseActiveVpnPackage_connectivity_ignoresDisconnectedNetworkAgent() {
		val connDump = """
			NetworkAgentInfo[10105 type: VPN[VPN] DISCONNECTED]
			  extra: VPN:com.tailscale.ipn
			  ownerUid: 10245
		""".trimIndent()

		val pkg = VpnDumpParser.parseActiveVpnPackage(null, connDump, 0) { null }
		assertNull(pkg)
	}

	@Test
	fun parseActiveVpnPackage_connectivity_fallbackExtraAndUid() {
		val connDumpExtra = """
			NetworkAgentInfo[10103 type: VPN[VPN] CONNECTED]
			  extra: VPN:com.tailscale.ipn
			  ownerUid: 10245
		""".trimIndent()

		val pkgExtra = VpnDumpParser.parseActiveVpnPackage(null, connDumpExtra, 0) { null }
		assertEquals("com.tailscale.ipn", pkgExtra)

		val connDumpUid = """
			NetworkAgentInfo[10104 type: VPN[VPN] CONNECTED]
			  ownerUid: 10245
		""".trimIndent()

		val pkgUid = VpnDumpParser.parseActiveVpnPackage(null, connDumpUid, 0) { uid ->
			if (uid == 10245) {
				"com.wireguard.android"
			} else {
				null
			}
		}
		assertEquals("com.wireguard.android", pkgUid)
	}

	@Test
	fun parseActiveVpnPackage_vpnManagement_parsesUserColonFormat() {
		val vpnDump = """
			VPNs:
			  0: ch.protonvpn.android
		""".trimIndent()

		val pkg = VpnDumpParser.parseActiveVpnPackage(vpnDump, null, 0) { null }
		assertEquals("ch.protonvpn.android", pkg)
	}

	@Test
	fun parseActiveVpnPackage_vpnManagement_ignoresAlwaysOnPackageSubstring() {
		val vpnDump = """
			AlwaysOnPackage=com.other.vpn
			VPNs:
			  0: ch.protonvpn.android
		""".trimIndent()

		val pkg = VpnDumpParser.parseActiveVpnPackage(vpnDump, null, 0) { null }
		assertEquals("ch.protonvpn.android", pkg)
	}

	@Test
	fun parseActiveVpnPackage_connectivity_singleLineNetworkAgentInfo_ownerUid() {
		val connDump = """
			NetworkAgentInfo{network{354} handle{1234} ni{VPN CONNECTED extra: VPN} nc{[ Transports: VPN Capabilities: INTERNET&NOT_RESTRICTED OwnerUid: 10420 AdminUids: [10420] ]}}
		""".trimIndent()

		val pkg = VpnDumpParser.parseActiveVpnPackage(null, connDump, 0) { uid ->
			if (uid == 10420) {
				"ch.protonvpn.android"
			} else {
				null
			}
		}
		assertEquals("ch.protonvpn.android", pkg)
	}

	@Test
	fun parseActiveVpnPackage_connectivity_singleLineNetworkAgentInfo_adminUidsFallback() {
		val connDump = """
			NetworkAgentInfo{network{355} handle{5678} ni{VPN CONNECTED extra: VPN} nc{[ Transports: VPN Capabilities: INTERNET&NOT_RESTRICTED AdminUids: [10420] ]}}
		""".trimIndent()

		val pkg = VpnDumpParser.parseActiveVpnPackage(null, connDump, 0) { uid ->
			if (uid == 10420) {
				"ch.protonvpn.android"
			} else {
				null
			}
		}
		assertEquals("ch.protonvpn.android", pkg)
	}

	@Test
	fun parsePackageFromPmOutput_parsesValidPackage() {
		val pmOutput = "package:com.example.vpn uid:10234"
		assertEquals("com.example.vpn", VpnDumpParser.parsePackageFromPmOutput(pmOutput))

		assertNull(VpnDumpParser.parsePackageFromPmOutput("No packages found"))
		assertNull(VpnDumpParser.parsePackageFromPmOutput(""))
	}

	@Test
	fun matchesAddressFilter_validatesFiltersAndIpMatching() {
		assertTrue(VpnDumpParser.matchesAddressFilter(listOf("10.8.0.2"), emptyList(), null))
		assertTrue(VpnDumpParser.matchesAddressFilter(listOf("10.8.0.2"), emptyList(), ""))

		assertTrue(VpnDumpParser.matchesAddressFilter(listOf("10.8.0.2"), emptyList(), "10.8.0.2"))
		assertFalse(
			VpnDumpParser.matchesAddressFilter(
				listOf("10.0.0.10"),
				emptyList(),
				"10.0.0.1"
			)
		)

		assertTrue(
			VpnDumpParser.matchesAddressFilter(
				listOf("10.0.0.50"),
				emptyList(),
				"10.0.0.0/24"
			)
		)

		assertTrue(
			VpnDumpParser.matchesAddressFilter(
				listOf("fd7a:115c:a1e0::1"),
				emptyList(),
				"fd7a:115c:a1e0::/48"
			)
		)

		assertTrue(
			VpnDumpParser.matchesAddressFilter(
				listOf("fe80::1%tun0"),
				emptyList(),
				"fe80::1"
			)
		)

		assertFalse(
			VpnDumpParser.matchesAddressFilter(
				listOf("10.8.0.5"),
				emptyList(),
				"10.8.0.0/-1"
			)
		)

		assertFalse(
			VpnDumpParser.matchesAddressFilter(
				listOf("192.168.1.1"),
				emptyList(),
				"10.8.0.0/24"
			)
		)
	}

	@Test
	fun isValidAddressFilter_validatesFilterFormat() {
		assertTrue(VpnDumpParser.isValidAddressFilter(null))
		assertTrue(VpnDumpParser.isValidAddressFilter(""))
		assertTrue(VpnDumpParser.isValidAddressFilter("10.8.0.1"))
		assertTrue(VpnDumpParser.isValidAddressFilter("10.8.0.0/24"))
		assertTrue(VpnDumpParser.isValidAddressFilter("fd7a:115c:a1e0::/48"))
		assertTrue(VpnDumpParser.isValidAddressFilter("fe80::1"))

		assertFalse(VpnDumpParser.isValidAddressFilter("10.8.0.0/99"))
		assertFalse(VpnDumpParser.isValidAddressFilter("10.8.0.0/-1"))
		assertFalse(VpnDumpParser.isValidAddressFilter("dead:beef"))
		assertFalse(VpnDumpParser.isValidAddressFilter("not_an_ip"))
		assertFalse(VpnDumpParser.isValidAddressFilter("10.8.0."))
	}
}
