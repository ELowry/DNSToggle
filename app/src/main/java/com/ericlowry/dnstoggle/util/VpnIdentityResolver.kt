package com.ericlowry.dnstoggle.util

import android.content.Context
import com.ericlowry.dnstoggle.data.repository.VpnRepository

/**
 * Singleton object providing unified elevated privilege checks and active VPN package resolution.
 * Follows the fallback chain: Shizuku -> Root.
 */
object VpnIdentityResolver {

	/**
	 * Returns true if Shizuku or Root is installed/available or elevated access was previously detected.
	 *
	 * @return True if elevated environment is visible
	 */
	fun isElevatedEnvironmentVisible(): Boolean {
		return ShizukuUtils.isAvailable() ||
				RootUtils.isAvailable() ||
				VpnRepository.elevatedMethodDetected.value
	}

	/**
	 * Returns true if Shizuku is available and permission is granted.
	 *
	 * @return True if Shizuku is ready for elevated tasks
	 */
	fun isShizukuReady(): Boolean {
		return ShizukuUtils.isAvailable() && ShizukuUtils.hasPermission()
	}

	/**
	 * Checks whether elevated access (Shizuku or verified Root) is currently active.
	 *
	 * @return True if elevated access is active
	 */
	suspend fun isElevatedAccessActive(): Boolean {
		if (isShizukuReady()) {
			return true
		}
		if (!VpnRepository.vpnProfilesEnabled.value) {
			return false
		}
		if (RootUtils.isAvailable() || VpnRepository.elevatedMethodDetected.value) {
			return RootUtils.verifyRootAccess()
		}
		return false
	}

	/**
	 * Requests elevated access via Shizuku first, then Root.
	 *
	 * @return True if elevated access was successfully obtained
	 */
	suspend fun requestElevatedAccess(): Boolean {
		if (ShizukuUtils.isAvailable()) {
			return ShizukuUtils.ensurePermission()
		}
		if (RootUtils.isAvailable() || VpnRepository.elevatedMethodDetected.value) {
			return RootUtils.verifyRootAccess()
		}
		return false
	}

	/**
	 * Resolves active VPN owner package name using available elevated methods (Shizuku -> Root).
	 *
	 * @param context Application context
	 * @return Active VPN package name or null if no VPN active or elevated access unavailable
	 */
	suspend fun resolveActiveVpnPackage(context: Context): String? {
		if (isShizukuReady()) {
			val pkg = ShizukuUtils.getActiveVpnPackage(context)
			if (pkg != null) {
				return pkg
			}
		}

		if (RootUtils.isAvailable() || VpnRepository.elevatedMethodDetected.value) {
			return RootUtils.getActiveVpnPackage(context)
		}

		return null
	}
}
