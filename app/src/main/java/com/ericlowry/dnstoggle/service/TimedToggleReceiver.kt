package com.ericlowry.dnstoggle.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ericlowry.dnstoggle.data.TimedToggleManager

/** Receives the alarm that ends a timed Private DNS toggle. */
class TimedToggleReceiver : BroadcastReceiver() {

	override fun onReceive(context: Context, intent: Intent) {
		if (intent.action == ACTION_TIMER_EXPIRED) {
			TimedToggleManager.onExpired(context)
		}
	}

	companion object {
		const val ACTION_TIMER_EXPIRED = "com.ericlowry.dnstoggle.ACTION_TIMER_EXPIRED"
	}
}
