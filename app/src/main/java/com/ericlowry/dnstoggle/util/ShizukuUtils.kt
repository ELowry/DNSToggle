package com.ericlowry.dnstoggle.util

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import com.ericlowry.dnstoggle.BuildConfig
import com.ericlowry.dnstoggle.data.Constants
import com.ericlowry.dnstoggle.data.repository.VpnRepository
import com.ericlowry.dnstoggle.shizuku.IShizukuUserService
import com.ericlowry.dnstoggle.shizuku.ShizukuUserService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

/**
 * Utility for interacting with the Shizuku API to perform elevated operations.
 */
object ShizukuUtils {
	private const val TAG = "ShizukuUtils"
	private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	private val _isBinderAlive = MutableStateFlow(false)
	val isBinderAlive: StateFlow<Boolean> = _isBinderAlive.asStateFlow()

	private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
		val available = isAvailable()
		_isBinderAlive.value = available
		if (available && hasPermission()) {
			VpnRepository.setElevatedMethodDetected(true)
		}
	}

	private val binderDeadListener = Shizuku.OnBinderDeadListener {
		_isBinderAlive.value = false
	}

	private val permissionResultListener =
		Shizuku.OnRequestPermissionResultListener { _, grantResult ->
			if (grantResult == PackageManager.PERMISSION_GRANTED) {
				VpnRepository.setElevatedMethodDetected(true)
			}
		}

	/**
	 * Registers sticky Shizuku binder lifecycle listeners to track server availability across all Shizuku/Sui providers.
	 */
	fun initialize() {
		_isBinderAlive.value = isAvailable()
		try {
			Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
			Shizuku.addBinderDeadListener(binderDeadListener)
			Shizuku.addRequestPermissionResultListener(permissionResultListener)
		} catch (e: Throwable) {
			Log.w(TAG, "Failed to register Shizuku binder listeners: ${e.message}")
		}
	}

	/**
	 * Returns true if any Shizuku-compatible binder service (Shizuku, Sui, Porter, etc.) is alive and v11+.
	 *
	 * @return True if Shizuku binder is available
	 */
	fun isAvailable(): Boolean {
		return try {
			Shizuku.pingBinder() && !Shizuku.isPreV11()
		} catch (_: Throwable) {
			false
		}
	}

	/**
	 * Returns true if the user has granted this app permission to use Shizuku.
	 *
	 * @return True if permission is granted
	 */
	fun hasPermission(): Boolean {
		return try {
			Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
		} catch (_: Throwable) {
			false
		}
	}

	/**
	 * Ensures Shizuku permission is available and requested.
	 *
	 * @return True if permission is granted
	 */
	suspend fun ensurePermission(): Boolean {
		if (!isAvailable()) {
			return false
		}
		val granted = requestPermission()
		if (granted) {
			VpnRepository.setElevatedMethodDetected(true)
			return true
		}
		return false
	}

	/**
	 * Attempts to grant WRITE_SECURE_SETTINGS permission to this app using Shizuku's privileged user service.
	 *
	 * @param context The application or activity context.
	 * @return True if the permission was successfully granted.
	 */
	suspend fun grantSecureSettingsPermission(context: Context): Boolean {
		if (!isAvailable()) {
			return false
		}
		if (!requestPermission()) {
			return false
		}

		val args = userServiceArgs(context)
		return suspendCancellableCoroutine { cont ->
			lateinit var connection: ServiceConnection
			connection = object : ServiceConnection {
				override fun onServiceConnected(name: ComponentName, binder: IBinder) {
					ioScope.launch {
						val granted = try {
							binder.pingBinder() && IShizukuUserService.Stub.asInterface(binder)
								.grantWriteSecureSettings()
						} catch (e: Exception) {
							Log.e(TAG, "Failed to grant secure settings permission via Shizuku", e)
							false
						} finally {
							Shizuku.unbindUserService(args, connection, true)
						}
						if (granted) {
							VpnRepository.setElevatedMethodDetected(true)
						}
						if (cont.isActive) {
							cont.resume(granted)
						}
					}
				}

				override fun onServiceDisconnected(name: ComponentName) {}
			}
			cont.invokeOnCancellation {
				try {
					Shizuku.unbindUserService(args, connection, true)
				} catch (_: Throwable) {
				}
			}
			try {
				Shizuku.bindUserService(args, connection)
			} catch (e: Throwable) {
				Log.e(TAG, "Failed to bind Shizuku user service", e)
				if (cont.isActive) {
					cont.resume(false)
				}
			}
		}
	}

	/**
	 * Resolves the currently active VPN package using Shizuku.
	 *
	 * @param context Application context
	 * @return Package name of the active VPN or null
	 */
	suspend fun getActiveVpnPackage(context: Context): String? {
		if (!isAvailable() || !hasPermission()) {
			return null
		}

		val userId = android.os.Process.myUid() / 100000

		var dumpSucceeded = false
		val fastPathResult = try {
			val vpnDump: String? =
				if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
					executeInProcessDump("vpn_management")
				} else {
					null
				}
			val pkg = VpnDumpParser.parseActiveVpnPackage(vpnDump, null, userId) { uid ->
				context.packageManager.getPackagesForUid(uid)?.firstOrNull()
			}

			if (pkg != null) {
				dumpSucceeded = true
				pkg
			} else {
				var uidResolutionFailed = false
				val connDump: String? = executeInProcessDump("connectivity")
				val connPkg = if (connDump != null) {
					VpnDumpParser.parseActiveVpnPackage(vpnDump, connDump, userId) { uid ->
						val resolved = context.packageManager.getPackagesForUid(uid)?.firstOrNull()
						if (resolved == null) {
							uidResolutionFailed = true
						}
						resolved
					}
				} else {
					null
				}
				dumpSucceeded = (connDump != null) && !uidResolutionFailed
				connPkg
			}
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			Log.w(TAG, "Fast path in-process dump failed: ${e.message}")
			null
		}

		if (fastPathResult != null) {
			return fastPathResult
		}

		if (!dumpSucceeded) {
			return fetchViaShizukuUserService(context, userId)
		}
		return null
	}

	private fun userServiceArgs(context: Context): Shizuku.UserServiceArgs =
		Shizuku.UserServiceArgs(
			ComponentName(
				context.packageName,
				ShizukuUserService::class.java.name
			)
		)
			.daemon(false)
			.processNameSuffix("shizuku")
			.debuggable(BuildConfig.DEBUG)
			.version(BuildConfig.VERSION_CODE)

	private suspend fun requestPermission(): Boolean {
		return hasPermission() || suspendCancellableCoroutine { cont ->
			val listener = object : Shizuku.OnRequestPermissionResultListener {
				override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
					if (requestCode != Constants.REQUEST_CODE_SHIZUKU_PERMISSION) {
						return
					}
					Shizuku.removeRequestPermissionResultListener(this)
					if (cont.isActive) {
						cont.resume(grantResult == PackageManager.PERMISSION_GRANTED)
					}
				}
			}
			Shizuku.addRequestPermissionResultListener(listener)
			cont.invokeOnCancellation { Shizuku.removeRequestPermissionResultListener(listener) }
			try {
				Shizuku.requestPermission(Constants.REQUEST_CODE_SHIZUKU_PERMISSION)
			} catch (_: Throwable) {
				Shizuku.removeRequestPermissionResultListener(listener)
				if (cont.isActive) {
					cont.resume(false)
				}
			}
		}
	}

	private suspend fun executeInProcessDump(serviceName: String): String? {
		return withTimeoutOrNull(Constants.VPN_DUMP_IN_PROCESS_TIMEOUT_MS.milliseconds) {
			withContext(Dispatchers.IO) {
				var readFd: ParcelFileDescriptor? = null
				var writeFd: ParcelFileDescriptor? = null
				try {
					val rawBinder = SystemServiceHelper.getSystemService(serviceName)
						?: return@withContext null
					val wrapper = ShizukuBinderWrapper(rawBinder)
					val pipe = ParcelFileDescriptor.createPipe()
					readFd = pipe[0]
					writeFd = pipe[1]

					val capturedReadFd = readFd
					val readJob = async(Dispatchers.IO) {
						ParcelFileDescriptor.AutoCloseInputStream(capturedReadFd).use { stream ->
							stream.bufferedReader().readText()
						}
					}

					writeFd.use { fOut ->
						wrapper.dump(fOut.fileDescriptor, emptyArray())
					}

					readJob.await()
				} catch (e: CancellationException) {
					try {
						readFd?.close()
					} catch (_: Exception) {
					}
					try {
						writeFd?.close()
					} catch (_: Exception) {
					}
					throw e
				} catch (e: Throwable) {
					Log.w(TAG, "Failed in-process dump for $serviceName: ${e.message}")
					null
				}
			}
		}
	}

	private suspend fun fetchViaShizukuUserService(context: Context, userId: Int): String? {
		return withTimeoutOrNull(Constants.VPN_DUMP_SERVICE_TIMEOUT_MS.milliseconds) {
			suspendCancellableCoroutine { cont ->
				val args = userServiceArgs(context)
				lateinit var connection: ServiceConnection
				connection = object : ServiceConnection {
					override fun onServiceConnected(name: ComponentName, binder: IBinder) {
						ioScope.launch {
							val pkg = try {
								if (binder.pingBinder()) {
									IShizukuUserService.Stub.asInterface(binder)
										.getActiveVpnPackage(userId)
								} else {
									null
								}
							} catch (e: Exception) {
								Log.e(
									TAG,
									"Failed to get active VPN package via ShizukuUserService",
									e
								)
								null
							} finally {
								try {
									Shizuku.unbindUserService(args, connection, true)
								} catch (_: Throwable) {
								}
							}
							if (cont.isActive) {
								cont.resume(pkg)
							}
						}
					}

					override fun onServiceDisconnected(name: ComponentName) {}
				}
				cont.invokeOnCancellation {
					try {
						Shizuku.unbindUserService(args, connection, true)
					} catch (_: Throwable) {
					}
				}
				try {
					Shizuku.bindUserService(args, connection)
				} catch (e: Throwable) {
					Log.e(TAG, "Failed to bind Shizuku user service for VPN package", e)
					if (cont.isActive) {
						cont.resume(null)
					}
				}
			}
		}
	}
}

/**
 * High-level helper that attempts to grant WRITE_SECURE_SETTINGS using all available methods.
 * Fallback chain: Shizuku -> Root.
 *
 * @param context The application or activity context.
 * @return True if the permission was granted by any method.
 */
suspend fun attemptSecureSettingsGrant(context: Context): Boolean {
	val shizukuSuccess =
		ShizukuUtils.isAvailable() && ShizukuUtils.grantSecureSettingsPermission(
			context
		)
	val rootSuccess = !shizukuSuccess && RootUtils.grantSecureSettingsPermission()
	if (shizukuSuccess || rootSuccess) {
		VpnRepository.setElevatedMethodDetected(true)
		return true
	}
	return false
}
