package com.ericlowry.dnstoggle.ui.dialog

import android.app.Activity
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.ericlowry.dnstoggle.R
import com.ericlowry.dnstoggle.data.DnsHostname
import com.ericlowry.dnstoggle.data.NetworkProfile
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Static helper for building SSID (Network Profile) related Material dialogs.
 */
object SsidDialogHelper {

	/**
	 * Shows a dialog to add or edit a network-specific DNS profile.
	 */
	fun showAddSsidDialog(
		activity: Activity,
		existingProfile: NetworkProfile?,
		suggestedSsid: String?,
		globalDefaultHostname: String?,
		hostnames: List<DnsHostname>,
		enableStrictOff: Boolean,
		defaultOffMode: String,
		onSave: (ssid: String, isEnabled: Boolean, targetHostname: String?, targetMode: String?) -> Unit,
	) {
		val dialogView =
			LayoutInflater.from(activity).inflate(
				R.layout.dialog_text_input,
				activity.findViewById(android.R.id.content),
				false
			)
		val textInputLayout = dialogView.findViewById<TextInputLayout>(R.id.textInputLayout)
		val inputTextField = dialogView.findViewById<TextInputEditText>(R.id.etInput)
		val mainContainer = textInputLayout.parent as LinearLayout

		textInputLayout.hint = activity.getString(R.string.ssid_hint)
		textInputLayout.placeholderText = activity.getString(R.string.ssid_placeholder)

		val textToSet = existingProfile?.ssid ?: suggestedSsid
		if (textToSet != null) {
			inputTextField.setText(textToSet)
			inputTextField.setSelection(textToSet.length)
		}

		val selection = ProfileDnsSelectorHelper.attachDnsSelector(
			activity = activity,
			parentContainer = mainContainer,
			initialEnabled = existingProfile?.isEnabled ?: true,
			initialHostname = existingProfile?.targetHostname,
			initialMode = existingProfile?.targetMode,
			globalDefaultHostname = globalDefaultHostname,
			hostnames = hostnames,
			enableStrictOff = enableStrictOff,
			defaultOffMode = defaultOffMode,
			includeBypassOption = false
		)

		val dialog = MaterialAlertDialogBuilder(activity)
			.setTitle(
				if (existingProfile == null) {
					activity.getString(R.string.add_ssid)
				} else {
					activity.getString(R.string.edit_ssid)
				}
			)
			.setView(dialogView)
			.setPositiveButton(activity.getString(R.string.ok), null)
			.setNegativeButton(activity.getString(R.string.cancel), null)
			.create()

		dialog.setOnShowListener {
			inputTextField.requestFocus()
			dialog.window?.let { window ->
				WindowCompat.getInsetsController(window, inputTextField)
					.show(WindowInsetsCompat.Type.ime())
			}

			dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener {
					val newSsidName =
						inputTextField.text.toString().trim().removePrefix("\"").removeSuffix("\"")
					if (newSsidName.isNotEmpty()) {
						textInputLayout.error = null
						onSave(
							newSsidName,
							selection.isEnabled,
							selection.targetHostname,
							selection.targetMode
						)
						dialog.dismiss()
					} else {
						textInputLayout.error = activity.getString(R.string.ssid_hint)
					}
				}
		}

		dialog.show()
	}

	/**
	 * Shows an information dialog explaining how Wi-Fi monitoring and VPN overrides work.
	 */
	fun showWifiMonitoringInfo(
		context: Context,
		isIgnoringBattery: Boolean,
		onRequestIgnoreBattery: () -> Unit
	) {
		val message = StringBuilder(context.getString(R.string.wifi_monitoring_info_text))
		message.append(context.getString(R.string.vpn_disclaimer_explanation))

		if (!isIgnoringBattery) {
			message.append("\n\n")
				.append(context.getString(R.string.battery_optimization_explanation))
		}

		val dialogView = LayoutInflater.from(context).inflate(
			R.layout.dialog_wifi_info,
			(context as? Activity)?.findViewById(android.R.id.content),
			false
		)
		val tvWifiInfoText = dialogView.findViewById<TextView>(R.id.tvWifiInfoText)
		val btnIgnoreBattery = dialogView.findViewById<MaterialButton>(R.id.btnIgnoreBattery)

		tvWifiInfoText.text = message.toString()

		var dialog: androidx.appcompat.app.AlertDialog? = null

		if (!isIgnoringBattery) {
			btnIgnoreBattery.visibility = View.VISIBLE
			btnIgnoreBattery.setOnClickListener {
				dialog?.dismiss()
				onRequestIgnoreBattery()
			}
		} else {
			btnIgnoreBattery.visibility = View.GONE
		}

		dialog = MaterialAlertDialogBuilder(context)
			.setTitle(context.getString(R.string.wifi_monitoring_info_title))
			.setView(dialogView)
			.setPositiveButton(context.getString(R.string.ok), null)
			.show()
	}

	/**
	 * Shows a dialog to select a debounce duration for the connectivity watchdog.
	 */
	fun showConnectivityWatchdogDebounceDialog(
		activity: Activity,
		currentValue: Int,
		presets: List<Int>,
		onValueSelected: (Int) -> Unit
	) {
		val options = presets.map {
			"${it}s"
		}.toMutableList()
		options.add(activity.getString(R.string.connectivity_watchdog_debounce_custom))

		val checkedItem = if (presets.contains(currentValue)) {
			presets.indexOf(currentValue)
		} else {
			options.lastIndex
		}

		MaterialAlertDialogBuilder(activity)
			.setTitle(R.string.connectivity_watchdog_debounce_label)
			.setSingleChoiceItems(options.toTypedArray(), checkedItem) { dialog, which ->
				if (which < presets.size) {
					onValueSelected(presets[which])
					dialog.dismiss()
				} else {
					dialog.dismiss()
					CommonDialogHelper.showNumberInputDialog(
						activity,
						R.string.connectivity_watchdog_debounce_label,
						R.string.connectivity_watchdog_debounce_label,
						currentValue,
						5,
						300,
						R.string.connectivity_watchdog_debounce_invalid,
						onValueSelected
					)
				}
			}
			.setNegativeButton(R.string.cancel, null)
			.show()
	}
}
