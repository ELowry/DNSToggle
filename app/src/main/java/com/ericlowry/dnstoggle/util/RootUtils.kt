package com.ericlowry.dnstoggle.util

import android.content.Context
import android.util.Log
import com.ericlowry.dnstoggle.data.Constants
import com.ericlowry.dnstoggle.data.repository.VpnRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds

/**
 * Utility for performing root shell commands and verifying root privilege.
 */
object RootUtils {
	private const val TAG = "RootUtils"

	/**
	 * Checks if su binary is available in common paths or PATH environment variable.
	 *
	 * @return True if su binary exists
	 */
	fun isAvailable(): Boolean {
		for (path in Constants.ROOT_SU_BINARY_PATHS) {
			if (File(path).exists()) {
				return true
			}
		}
		val pathEnv = System.getenv("PATH") ?: return false
		for (dir in pathEnv.split(File.pathSeparatorChar)) {
			if (dir.isNotBlank() && File(dir.trim(), "su").exists()) {
				return true
			}
		}
		return false
	}

	/**
	 * Attempts to grant WRITE_SECURE_SETTINGS permission using root access.
	 * Returns true if the command was executed successfully.
	 *
	 * @return True if permission grant command returned success
	 */
	suspend fun grantSecureSettingsPermission(): Boolean =
		withContext(Dispatchers.IO) {
			var process: Process? = null
			var os: DataOutputStream? = null
			var completionHandle: DisposableHandle? = null
			try {
				process = Runtime.getRuntime().exec("su")
				completionHandle = coroutineContext.job.invokeOnCompletion { cause ->
					if (cause != null) {
						process?.destroy()
					}
				}
				os = DataOutputStream(process.outputStream)

				os.writeBytes("pm grant ${com.ericlowry.dnstoggle.BuildConfig.APPLICATION_ID} ${Constants.PERMISSION_WRITE_SECURE_SETTINGS}\n")
				os.writeBytes("exit\n")
				os.flush()

				drainInputStream(process.inputStream)
				drainInputStream(process.errorStream)

				val granted = process.waitFor() == 0
				if (granted) {
					VpnRepository.setElevatedMethodDetected(true)
				}
				granted
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Log.e(TAG, "Failed to grant secure settings permission via root", e)
				false
			} finally {
				completionHandle?.dispose()
				try {
					os?.close()
				} catch (e: IOException) {
					Log.w(TAG, "Failed to close output stream", e)
				}
				process?.destroy()
			}
		}

	/**
	 * Verifies root access by executing id command via su shell.
	 *
	 * @return True if root shell returns uid=0
	 */
	suspend fun verifyRootAccess(): Boolean =
		withTimeoutOrNull(Constants.ROOT_VERIFY_TIMEOUT_MS.milliseconds) {
			withContext(Dispatchers.IO) {
				var process: Process? = null
				var os: DataOutputStream? = null
				var completionHandle: DisposableHandle? = null
				try {
					process = Runtime.getRuntime().exec("su")
					completionHandle = coroutineContext.job.invokeOnCompletion { cause ->
						if (cause != null) {
							process?.destroy()
						}
					}
					os = DataOutputStream(process.outputStream)

					os.writeBytes("id\n")
					os.writeBytes("exit\n")
					os.flush()

					val stdout = process.inputStream.bufferedReader().use { it.readText() }
					drainInputStream(process.errorStream)

					val exitCode = process.waitFor()
					if (exitCode == 0 && stdout.contains("uid=0")) {
						VpnRepository.setElevatedMethodDetected(true)
						true
					} else {
						false
					}
				} catch (e: CancellationException) {
					throw e
				} catch (e: Exception) {
					Log.e(TAG, "Failed to verify root access", e)
					false
				} finally {
					completionHandle?.dispose()
					try {
						os?.close()
					} catch (e: IOException) {
						Log.w(TAG, "Failed to close output stream", e)
					}
					process?.destroy()
				}
			}
		} ?: false

	/**
	 * Resolves active VPN package name using root shell dumpsys execution.
	 *
	 * @param context Application context
	 * @return Package name of active VPN or null
	 */
	suspend fun getActiveVpnPackage(context: Context): String? =
		withTimeoutOrNull(Constants.VPN_DUMP_ROOT_TIMEOUT_MS.milliseconds) {
			withContext(Dispatchers.IO) {
				val userId = android.os.Process.myUid() / 100000
				val currentJob = coroutineContext.job

				fun resolveUid(uid: Int): String? {
					val pmPkg = context.packageManager.getPackagesForUid(uid)?.firstOrNull()
					if (VpnDumpParser.isValidPackageName(pmPkg)) {
						return pmPkg
					}
					return runPmListPackages(uid, currentJob)
				}

				var vpnMgmtDump: String? = null
				if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
					vpnMgmtDump = execRootCommand("dumpsys vpn_management 2>/dev/null")
					val pkgFromMgmt = VpnDumpParser.parseActiveVpnPackage(
						vpnMgmtDump,
						null,
						userId
					) { uid ->
						resolveUid(uid)
					}
					if (pkgFromMgmt != null) {
						return@withContext pkgFromMgmt
					}
				}

				val connDump = execRootCommand("dumpsys connectivity 2>/dev/null")
				VpnDumpParser.parseActiveVpnPackage(vpnMgmtDump, connDump, userId) { uid ->
					resolveUid(uid)
				}
			}
		}

	private suspend fun execRootCommand(command: String): String? =
		withContext(Dispatchers.IO) {
			var process: Process? = null
			var os: DataOutputStream? = null
			var completionHandle: DisposableHandle? = null
			try {
				process = Runtime.getRuntime().exec("su")
				completionHandle = coroutineContext.job.invokeOnCompletion { cause ->
					if (cause != null) {
						process?.destroy()
					}
				}
				os = DataOutputStream(process.outputStream)

				os.writeBytes("$command\n")
				os.writeBytes("exit\n")
				os.flush()

				val stdout = process.inputStream.bufferedReader().use { it.readText() }
				process.waitFor()
				stdout
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Log.e(TAG, "Failed to execute root command: $command", e)
				null
			} finally {
				completionHandle?.dispose()
				try {
					os?.close()
				} catch (_: Exception) {
				}
				process?.destroy()
			}
		}

	private fun runPmListPackages(uid: Int, parentJob: Job): String? {
		var process: Process? = null
		var os: DataOutputStream? = null
		var completionHandle: DisposableHandle? = null
		return try {
			process = Runtime.getRuntime().exec("su")
			completionHandle = parentJob.invokeOnCompletion { cause ->
				if (cause != null) {
					process?.destroy()
				}
			}
			os = DataOutputStream(process.outputStream)
			os.writeBytes("pm list packages --uid $uid\n")
			os.writeBytes("exit\n")
			os.flush()
			val output = process.inputStream.bufferedReader().use { it.readText() }
			process.waitFor()
			VpnDumpParser.parsePackageFromPmOutput(output)
		} catch (_: Exception) {
			null
		} finally {
			completionHandle?.dispose()
			try {
				os?.close()
			} catch (_: Exception) {
			}
			process?.destroy()
		}
	}

	private fun drainInputStream(inputStream: java.io.InputStream) {
		val discardBuffer = ByteArray(DEFAULT_BUFFER_SIZE)
		inputStream.use { stream ->
			while (stream.read(discardBuffer) != -1) {
				// Drain stream buffer to prevent child process deadlock
			}
		}
	}
}
