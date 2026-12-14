package com.ericlowry.dnstoggle.ui.dialog

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.ericlowry.dnstoggle.R
import com.ericlowry.dnstoggle.data.DnsHostname
import com.ericlowry.dnstoggle.util.NetworkUtils
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.listitem.ListItemCardView
import com.google.android.material.listitem.ListItemLayout
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Static helper for building DNS-related Material dialogs.
 */
object DnsDialogHelper {

	/**
	 * Shows a dialog to add or edit a DNS hostname entry.
	 *
	 * @param activity The host activity.
	 * @param existingHostname The current hostname if editing, null if adding.
	 * @param existingLabel The current label if editing.
	 * @param onSave Callback when the user confirms the entry.
	 */
	fun showAddHostnameDialog(
		activity: Activity,
		existingHostname: String?,
		existingLabel: String?,
		onSave: (hostname: String, label: String?) -> Unit,
	) {
		val dialogView =
			LayoutInflater.from(activity).inflate(
				R.layout.dialog_add_hostname,
				activity.findViewById(android.R.id.content),
				false
			)
		val textInputLayoutHostname =
			dialogView.findViewById<TextInputLayout>(R.id.textInputLayoutHostname)
		val etHostname = dialogView.findViewById<TextInputEditText>(R.id.etHostname)
		val etLabel = dialogView.findViewById<TextInputEditText>(R.id.etLabel)

		if (existingHostname != null) {
			etHostname.setText(existingHostname)
			etHostname.setSelection(existingHostname.length)
			existingLabel?.let {
				etLabel.setText(it)
			}
		}

		etHostname.addTextChangedListener(object : TextWatcher {
			override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
			override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
				textInputLayoutHostname.error = null
			}

			override fun afterTextChanged(s: Editable?) {}
		})

		val dialog = MaterialAlertDialogBuilder(activity)
			.setTitle(
				if (existingHostname == null) {
					activity.getString(R.string.add_hostname)
				} else {
					activity.getString(
						R.string.edit_hostname,
					)
				}
			)
			.setView(dialogView)
			.setPositiveButton(activity.getString(R.string.ok), null)
			.setNegativeButton(activity.getString(R.string.cancel), null)
			.create()

		dialog.setOnShowListener {
			etHostname.requestFocus()
			dialog.window?.let { window ->
				WindowCompat.getInsetsController(window, etHostname)
					.show(WindowInsetsCompat.Type.ime())
			}

			dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
				val rawInput = etHostname.text.toString()
				val normalizedHostname = NetworkUtils.normalizeDnsHostnameInput(rawInput)
				val validationResult = NetworkUtils.validateDnsHostname(rawInput)

				when (validationResult) {
					NetworkUtils.HostnameValidationResult.VALID -> {
						textInputLayoutHostname.error = null
						val newLabel = etLabel.text.toString().trim().takeIf { it.isNotEmpty() }
						onSave(normalizedHostname, newLabel)
						dialog.dismiss()
					}

					NetworkUtils.HostnameValidationResult.EMPTY -> {
						textInputLayoutHostname.error =
							activity.getString(R.string.error_empty_dns_host)
					}

					NetworkUtils.HostnameValidationResult.IP_ADDRESS -> {
						textInputLayoutHostname.error =
							activity.getString(R.string.error_ip_not_supported_dns_host)
					}

					NetworkUtils.HostnameValidationResult.URL_SCHEME -> {
						textInputLayoutHostname.error =
							activity.getString(R.string.error_scheme_not_supported_dns_host)
					}

					NetworkUtils.HostnameValidationResult.URL_PATH -> {
						textInputLayoutHostname.error =
							activity.getString(R.string.error_path_not_supported_dns_host)
					}

					NetworkUtils.HostnameValidationResult.PORT_NOT_ALLOWED -> {
						textInputLayoutHostname.error =
							activity.getString(R.string.error_port_not_supported_dns_host)
					}

					NetworkUtils.HostnameValidationResult.INVALID_FORMAT -> {
						textInputLayoutHostname.error =
							activity.getString(R.string.error_invalid_dns_host)
					}
				}
			}
		}

		dialog.show()
	}

	/**
	 * Shows a selection dialog for choosing the DNS configuration to apply when VPN is active.
	 */
	fun showVpnDnsSelectionDialog(
		activity: Activity,
		hostnames: List<DnsHostname>,
		currentVpnMode: String,
		currentVpnHostname: String?,
		enableStrictOff: Boolean,
		onDnsSelected: (String, String?) -> Unit
	) {
		val dialogView =
			LayoutInflater.from(activity).inflate(
				R.layout.dialog_dns_selection,
				activity.findViewById(android.R.id.content),
				false
			)

		val dialog = Dialog(activity)
		dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
		dialog.setContentView(dialogView)

		val tvPopupTitle = dialogView.findViewById<TextView>(R.id.tvPopupTitle)
		tvPopupTitle.text = activity.getString(R.string.vpn_dns_label)

		val listContainer = dialogView.findViewById<LinearLayout>(R.id.dnsListContainer)
		val btnCancel = dialogView.findViewById<MaterialButton>(R.id.btnSettings)
		btnCancel.text = activity.getString(R.string.cancel)
		btnCancel.setOnClickListener {
			dialog.dismiss()
		}

		val strictOffCount = if (enableStrictOff) {
			1
		} else {
			0
		}
		val totalItems = hostnames.size + 1 + strictOffCount

		hostnames.forEachIndexed { index, dnsEntry ->
			val hostname = dnsEntry.hostname
			val isActive =
				(hostname == currentVpnHostname && currentVpnMode == com.ericlowry.dnstoggle.data.Constants.DNS_MODE_HOSTNAME)
			val itemView = createDnsListItem(
				activity,
				listContainer,
				dnsEntry.getDisplayName(),
				dnsEntry.label?.let {
					hostname
				},
				isActive,
				index,
				totalItems
			) {
				onDnsSelected(com.ericlowry.dnstoggle.data.Constants.DNS_MODE_HOSTNAME, hostname)
				dialog.dismiss()
			}
			listContainer.addView(itemView)
		}

		var currentPos = hostnames.size

		val isAutoActive =
			(currentVpnMode == com.ericlowry.dnstoggle.data.Constants.DNS_MODE_OPPORTUNISTIC)
		val autoItemView = createDnsListItem(
			activity,
			listContainer,
			activity.getString(R.string.off_automatic_label),
			null,
			isAutoActive,
			currentPos++,
			totalItems
		) {
			onDnsSelected(com.ericlowry.dnstoggle.data.Constants.DNS_MODE_OPPORTUNISTIC, null)
			dialog.dismiss()
		}
		listContainer.addView(autoItemView)

		if (enableStrictOff) {
			val isStrictActive =
				(currentVpnMode == com.ericlowry.dnstoggle.data.Constants.DNS_MODE_OFF)
			val strictItemView = createDnsListItem(
				activity,
				listContainer,
				activity.getString(R.string.off_strict_label),
				null,
				isStrictActive,
				currentPos,
				totalItems
			) {
				onDnsSelected(com.ericlowry.dnstoggle.data.Constants.DNS_MODE_OFF, null)
				dialog.dismiss()
			}
			listContainer.addView(strictItemView)
		}

		dialog.show()
	}

	private fun createDnsListItem(
		context: Context,
		parent: ViewGroup,
		text: String,
		secondaryText: String?,
		isActive: Boolean,
		position: Int,
		totalItems: Int,
		onClick: () -> Unit
	): View {
		val itemView =
			LayoutInflater.from(context).inflate(R.layout.item_dns_selection, parent, false)
		val listItemLayout = itemView as ListItemLayout
		val cardView = itemView.findViewById<ListItemCardView>(R.id.listItemCard)
		val textView = itemView.findViewById<TextView>(R.id.tvHostname)
		val secondaryTextView = itemView.findViewById<TextView>(R.id.tvSecondaryHostname)
		val radioButton = itemView.findViewById<MaterialRadioButton>(R.id.radioDns)

		textView.text = text
		if (secondaryText != null) {
			secondaryTextView.text = secondaryText
			secondaryTextView.visibility = View.VISIBLE
		} else {
			secondaryTextView.visibility = View.GONE
		}
		cardView.isChecked = isActive
		radioButton.isChecked = isActive

		listItemLayout.updateAppearance(position, totalItems)
		cardView.setOnClickListener {
			onClick()
		}

		return itemView
	}
}
