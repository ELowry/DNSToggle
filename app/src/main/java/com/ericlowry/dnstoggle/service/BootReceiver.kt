package com.ericlowry.dnstoggle.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ericlowry.dnstoggle.DnsToggleApplication
import com.ericlowry.dnstoggle.data.TimedToggleManager

class BootReceiver : BroadcastReceiver() {

	override fun onReceive(context: Context, intent: Intent) {
		if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
			intent.action == "android.intent.action.QUICKBOOT_POWERON" ||
			intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
		) {
			// Alarms are lost on reboot and app update: re-arm or finish a running timer.
			TimedToggleManager.reschedule(context)

			val application = context.applicationContext as DnsToggleApplication
			application.updateWifiMonitoringRegistration()
		}
	}
}
