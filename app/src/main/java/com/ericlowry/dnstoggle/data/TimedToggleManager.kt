package com.ericlowry.dnstoggle.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import com.ericlowry.dnstoggle.service.DnsToggleService
import com.ericlowry.dnstoggle.service.TileServiceCompat
import com.ericlowry.dnstoggle.service.TimedToggleReceiver
import com.ericlowry.dnstoggle.util.EncryptionManager
import com.ericlowry.dnstoggle.util.NetworkUtils

/**
 * Temporarily flips Private DNS and puts it back afterwards ("off for 1 hour").
 *
 * A timer behaves like a manual toggle: Wi-Fi profiles and VPN overrides keep working as usual.
 * Only one timer exists at a time. Any other manual toggle cancels it. When the timer ends, the
 * previous state is restored, unless something else (e.g. a Wi-Fi profile) has already changed
 * Private DNS away from the timed state in the meantime.
 *
 * State lives in its own preferences file (excluded from backups) so a restored backup can never
 * fire a stale timer on another device.
 */
object TimedToggleManager {
	private const val TAG = "TimedToggleManager"
	private const val PREFS_NAME = "timer_prefs"
	private const val KEY_EXPIRES_AT = "expires_at"
	private const val KEY_TIMED_ENABLED = "timed_enabled"
	private const val KEY_REVERT_MODE = "revert_mode"
	private const val KEY_REVERT_HOSTNAME = "revert_hostname_enc"
	private const val KEY_START_SSID = "start_ssid"
	private const val REQUEST_CODE_ALARM = 12278

	val DURATION_MINUTES = intArrayOf(15, 30, 60, 120, 240, 480)

	data class ActiveTimer(
		val expiresAtMillis: Long,
		/** True if the timer is holding Private DNS on, false if it is holding it off. */
		val timedEnabled: Boolean
	)

	private fun prefs(context: Context): SharedPreferences =
		context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

	fun getActiveTimer(context: Context): ActiveTimer? {
		val p = prefs(context)
		val expiresAt = p.getLong(KEY_EXPIRES_AT, 0L)
		if (expiresAt <= 0L) {
			return null
		}
		return ActiveTimer(expiresAt, p.getBoolean(KEY_TIMED_ENABLED, false))
	}

	/**
	 * Applies [enable] now and arranges for the previous state to come back after [minutes].
	 * Starting a new timer while one is running replaces it but keeps the original state to
	 * restore.
	 */
	fun start(context: Context, minutes: Int, enable: Boolean): DnsManager.ToggleResult {
		val appContext = context.applicationContext
		val p = prefs(appContext)
		val existing = getActiveTimer(appContext)

		val resolver = appContext.contentResolver
		val revertMode = if (existing != null) {
			p.getString(KEY_REVERT_MODE, null)
		} else {
			Settings.Global.getString(resolver, Constants.SETTINGS_PRIVATE_DNS_MODE)
		}
		val revertHostnameEnc = if (existing != null) {
			p.getString(KEY_REVERT_HOSTNAME, null)
		} else {
			Settings.Global.getString(resolver, Constants.SETTINGS_PRIVATE_DNS_SPECIFIER)
				?.takeIf { it.isNotEmpty() }
				?.let { EncryptionManager.encrypt(it) }
		}

		val result = DnsManager.togglePrivateDns(
			context = appContext,
			enabled = enable,
			isFromTile = true,
			forceFeedback = true,
			fromTimer = true
		)
		if (result != DnsManager.ToggleResult.Success) {
			return result
		}

		val expiresAt = System.currentTimeMillis() + minutes * 60_000L
		p.edit {
			putLong(KEY_EXPIRES_AT, expiresAt)
			putBoolean(KEY_TIMED_ENABLED, enable)
			putString(KEY_REVERT_MODE, revertMode)
			putString(KEY_REVERT_HOSTNAME, revertHostnameEnc)
			if (existing == null) {
				putString(KEY_START_SSID, NetworkUtils.getCurrentWifiSsid(appContext))
			}
		}
		scheduleAlarm(appContext, expiresAt)
		refreshTile(appContext)
		return DnsManager.ToggleResult.Success
	}

	/** Forgets the timer and leaves Private DNS as it is now. */
	fun cancel(context: Context) {
		val appContext = context.applicationContext
		if (getActiveTimer(appContext) == null) {
			return
		}
		clear(appContext)
		refreshTile(appContext)
	}

	/** Restores the previous Private DNS state if the timer is overdue, otherwise re-arms it. */
	fun reschedule(context: Context) {
		val appContext = context.applicationContext
		val timer = getActiveTimer(appContext) ?: return
		if (timer.expiresAtMillis <= System.currentTimeMillis()) {
			onExpired(appContext)
		} else {
			scheduleAlarm(appContext, timer.expiresAtMillis)
		}
	}

	/** Called when the alarm fires (and as a safety net whenever the tile or app wakes up). */
	fun onExpired(context: Context) {
		val appContext = context.applicationContext
		val p = prefs(appContext)
		val timer = getActiveTimer(appContext) ?: return
		val revertMode = p.getString(KEY_REVERT_MODE, null)
		val revertHostname = p.getString(KEY_REVERT_HOSTNAME, null)?.let {
			(EncryptionManager.decrypt(it) as? EncryptionManager.DecryptResult.Success)?.data
		}
		val startSsid = p.getString(KEY_START_SSID, null)
		clear(appContext)

		val currentMode = Settings.Global.getString(
			appContext.contentResolver,
			Constants.SETTINGS_PRIVATE_DNS_MODE
		)
		val currentlyEnabled = currentMode == Constants.DNS_MODE_HOSTNAME
		if (currentlyEnabled != timer.timedEnabled) {
			// Something else (Wi-Fi profile, VPN override, a manual change) already took over.
			refreshTile(appContext)
			return
		}

		val restoreEnabled = revertMode == Constants.DNS_MODE_HOSTNAME
		val result = DnsManager.togglePrivateDns(
			context = appContext,
			enabled = restoreEnabled,
			targetHostname = if (restoreEnabled) {
				revertHostname
			} else {
				null
			},
			targetMode = if (!restoreEnabled && (revertMode == Constants.DNS_MODE_OFF || revertMode == Constants.DNS_MODE_OPPORTUNISTIC)) {
				revertMode
			} else {
				null
			},
			// Only write back to a Wi-Fi profile if we are still on the network the timer started on.
			isFromTile = startSsid == NetworkUtils.getCurrentWifiSsid(appContext),
			forceFeedback = true,
			fromTimer = true
		)
		if (result != DnsManager.ToggleResult.Success) {
			Log.w(TAG, "Could not restore Private DNS after timer: $result")
		}
		refreshTile(appContext)
	}

	private fun clear(context: Context) {
		prefs(context).edit { clear() }
		cancelAlarm(context)
	}

	private fun alarmIntent(context: Context): PendingIntent {
		val intent = Intent(context, TimedToggleReceiver::class.java).apply {
			action = TimedToggleReceiver.ACTION_TIMER_EXPIRED
		}
		return PendingIntent.getBroadcast(
			context,
			REQUEST_CODE_ALARM,
			intent,
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
		)
	}

	private fun scheduleAlarm(context: Context, expiresAt: Long) {
		val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
		val pendingIntent = alarmIntent(context)
		val canBeExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
				alarmManager.canScheduleExactAlarms()
		try {
			if (canBeExact) {
				alarmManager.setExactAndAllowWhileIdle(
					AlarmManager.RTC_WAKEUP,
					expiresAt,
					pendingIntent
				)
				return
			}
		} catch (e: SecurityException) {
			Log.w(TAG, "Exact alarm not permitted, falling back to inexact", e)
		}
		// Inexact fallback: may fire a few minutes late. The tile and app also check on wake-up.
		alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, expiresAt, pendingIntent)
	}

	private fun cancelAlarm(context: Context) {
		context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(context))
	}

	private fun refreshTile(context: Context) {
		TileServiceCompat.requestListeningState(
			context,
			ComponentName(context, DnsToggleService::class.java)
		)
	}
}
