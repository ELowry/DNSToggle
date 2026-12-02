package com.ericlowry.dnstoggle.shizuku

import androidx.annotation.Keep
import com.ericlowry.dnstoggle.data.Constants
import com.ericlowry.dnstoggle.util.VpnDumpParser

/**
 * Shizuku privileged user service running as shell UID to perform elevated operations like granting permissions and inspecting active VPN dumpsys.
 */
@Keep
class ShizukuUserService : IShizukuUserService.Stub() {

	override fun destroy() {
		kotlin.system.exitProcess(0)
	}

	/**
	 * Grants WRITE_SECURE_SETTINGS permission to this app via PM CLI.
	 *
	 * @return True if permission grant command succeeded
	 */
	override fun grantWriteSecureSettings(): Boolean {
		return try {
			val process = Runtime.getRuntime()
				.exec(
					arrayOf(
						"pm",
						"grant",
						com.ericlowry.dnstoggle.BuildConfig.APPLICATION_ID,
						Constants.PERMISSION_WRITE_SECURE_SETTINGS
					)
				)
			process.waitFor() == 0
		} catch (_: Exception) {
			false
		}
	}

	/**
	 * Resolves active VPN owner package name using privileged dumpsys execution.
	 *
	 * @param userId Target Android user ID
	 * @return Active VPN package name or null
	 */
	override fun getActiveVpnPackage(userId: Int): String? {
		var vpnDump: String? = null
		if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
			var vpnProc: Process? = null
			try {
				vpnProc = Runtime.getRuntime().exec(arrayOf("dumpsys", "vpn_management"))
				vpnDump = vpnProc.inputStream.bufferedReader().use { it.readText() }
				vpnProc.waitFor()
			} catch (_: Exception) {
			} finally {
				vpnProc?.destroy()
			}
		}

		val pkgFromVpnMgmt = VpnDumpParser.parseActiveVpnPackage(vpnDump, null, userId) { null }
		if (pkgFromVpnMgmt != null) {
			return pkgFromVpnMgmt
		}

		var connDump: String? = null
		var connProc: Process? = null
		try {
			connProc = Runtime.getRuntime().exec(arrayOf("dumpsys", "connectivity"))
			connDump = connProc.inputStream.bufferedReader().use { it.readText() }
			connProc.waitFor()
		} catch (_: Exception) {
		} finally {
			connProc?.destroy()
		}

		return VpnDumpParser.parseActiveVpnPackage(vpnDump, connDump, userId) { uid ->
			resolveUidViaPm(uid)
		}
	}

	private fun resolveUidViaPm(uid: Int): String? {
		var pmProc: Process? = null
		return try {
			pmProc = Runtime.getRuntime()
				.exec(arrayOf("pm", "list", "packages", "--uid", uid.toString()))
			val output = pmProc.inputStream.bufferedReader().use { it.readText() }
			pmProc.waitFor()
			VpnDumpParser.parsePackageFromPmOutput(output)
		} catch (_: Exception) {
			null
		} finally {
			pmProc?.destroy()
		}
	}
}
