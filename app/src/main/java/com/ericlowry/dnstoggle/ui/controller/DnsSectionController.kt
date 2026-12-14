package com.ericlowry.dnstoggle.ui.controller

import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.ericlowry.dnstoggle.R
import com.ericlowry.dnstoggle.data.Constants
import com.ericlowry.dnstoggle.data.DnsManager
import com.ericlowry.dnstoggle.data.DnsViewModel
import com.ericlowry.dnstoggle.data.TimedToggleManager
import com.ericlowry.dnstoggle.ui.adapter.DnsTouchHelperCallback
import com.ericlowry.dnstoggle.ui.adapter.HostnameColors
import com.ericlowry.dnstoggle.ui.adapter.HostnamesAdapter
import com.ericlowry.dnstoggle.ui.dialog.CommonDialogHelper
import com.ericlowry.dnstoggle.ui.dialog.DnsDialogHelper
import com.ericlowry.dnstoggle.util.AuthManager
import com.ericlowry.dnstoggle.util.NetworkUtils
import com.ericlowry.dnstoggle.util.PermissionHelper
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.R as MaterialR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Controller for the Private DNS section of the main UI.
 */
class DnsSectionController(
	private val activity: AppCompatActivity,
	private val viewModel: DnsViewModel,
	private val onShowInitialPermissionDialog: () -> Unit,
	private val onRequestTileUpdate: () -> Unit
) {
	private lateinit var rowPrivateDns: View
	private lateinit var tvToggleLabel: TextView
	private lateinit var tvToggleSubtitle: TextView
	private lateinit var dnsToggleSwitch: MaterialSwitch
	private lateinit var addHostnameButton: ImageButton
	private lateinit var dnsHostnameListContainer: RecyclerView
	private lateinit var rowDisableDnsTest: View
	private lateinit var switchDisableDnsTest: MaterialSwitch
	private lateinit var hostnamesAdapter: HostnamesAdapter

	/**
	 * Initializes the controller with view references and sets up listeners.
	 */
	fun initialize(
		rowPrivateDns: View,
		tvToggleLabel: TextView,
		tvToggleSubtitle: TextView,
		dnsToggleSwitch: MaterialSwitch,
		addHostnameButton: ImageButton,
		dnsHostnameListContainer: RecyclerView,
		rowDisableDnsTest: View,
		switchDisableDnsTest: MaterialSwitch
	) {
		this.rowPrivateDns = rowPrivateDns
		this.tvToggleLabel = tvToggleLabel
		this.tvToggleSubtitle = tvToggleSubtitle
		this.dnsToggleSwitch = dnsToggleSwitch
		this.addHostnameButton = addHostnameButton
		this.dnsHostnameListContainer = dnsHostnameListContainer
		this.rowDisableDnsTest = rowDisableDnsTest
		this.switchDisableDnsTest = switchDisableDnsTest

		setupDnsToggle()
		setupTimerRow()
		setupAddHostname()
		setupHostnamesRecyclerView()
		setupDisableDnsTest()
	}

	/**
	 * Sets up LiveData observations for this section.
	 */
	fun observeViewModel() {
		viewModel.privateDnsMode.observe(activity) {
			updateHostnamesMetadata()
		}
		viewModel.privateDnsSpecifier.observe(activity) {
			updateHostnamesMetadata()
		}
		viewModel.dnsReachability.observe(activity) {
			updateHostnamesMetadata()
		}

		viewModel.dnsHostnames.observe(activity) { hostnames ->
			hostnamesAdapter.submitList(hostnames)
		}

		viewModel.disableDnsTest.observe(activity) { disabled ->
			switchDisableDnsTest.isChecked = disabled
		}

		viewModel.enableStrictOffOption.observe(activity) {
			updateToggleLabel()
		}
		viewModel.defaultOffMode.observe(activity) {
			updateToggleLabel()
		}
		viewModel.privateDnsMode.observe(activity) {
			updateToggleLabel()
			updateTimerRow()
		}
	}

	/**
	 * Shows the dialog to add a new DNS hostname.
	 */
	fun showAddHostnameDialog(
		existingHostname: String? = null, enableAfterSave: Boolean = false
	) {
		val existingEntry = existingHostname?.let { host ->
			viewModel.dnsHostnames.value?.find {
				it.hostname == host
			}
		}

		DnsDialogHelper.showAddHostnameDialog(
			activity, existingHostname, existingEntry?.label
		) { newHostname, newLabel ->
			if (NetworkUtils.isValidDnsHostname(newHostname)) {
				if (existingHostname != null) {
					viewModel.updateHostname(existingHostname, newHostname, newLabel)
				} else {
					viewModel.addHostname(newHostname, newLabel)
				}

				if (enableAfterSave) {
					viewModel.togglePrivateDns(true, newHostname)
				}
			} else {
				Toast.makeText(activity, R.string.error_invalid_dns_host, Toast.LENGTH_SHORT).show()
			}
		}
	}

	private fun updateToggleLabel() {
		val isStrictOff = viewModel.enableStrictOffOption.value == true
		val offMode = viewModel.defaultOffMode.value ?: Constants.DNS_MODE_OPPORTUNISTIC
		val currentMode = viewModel.privateDnsMode.value
		val isEnabled = (currentMode == Constants.DNS_MODE_HOSTNAME)

		tvToggleLabel.text = activity.getString(R.string.private_dns)

		if (isStrictOff && !isEnabled) {
			val modeString = if (offMode == Constants.DNS_MODE_OFF) {
				activity.getString(R.string.mode_disabled)
			} else {
				activity.getString(R.string.mode_automatic)
			}
			tvToggleSubtitle.text = modeString
			tvToggleSubtitle.visibility = View.VISIBLE
		} else {
			tvToggleSubtitle.visibility = View.GONE
		}
	}

	private fun updateHostnamesMetadata() {
		val mode = viewModel.privateDnsMode.value
		val specifier = viewModel.privateDnsSpecifier.value
		val reachability = viewModel.dnsReachability.value
		val isEnabled = (mode == Constants.DNS_MODE_HOSTNAME)
		val globalDefault = viewModel.getGlobalPreferredHostname()

		dnsToggleSwitch.isChecked = isEnabled
		hostnamesAdapter.updateMetadata(reachability, specifier, isEnabled, globalDefault)
	}

	private fun setupDnsToggle() {
		rowPrivateDns.setOnClickListener {
			val isChecked = !dnsToggleSwitch.isChecked

			val performToggle = {
				dnsToggleSwitch.isChecked = isChecked
				if (PermissionHelper.hasSecureSettingsPermission(activity)) {
					viewModel.togglePrivateDns(isChecked)
					onRequestTileUpdate()
				} else {
					dnsToggleSwitch.isChecked = !isChecked
					onShowInitialPermissionDialog()
				}
			}

			val authMode = viewModel.authMode.value ?: Constants.AuthMode.NONE
			if (authMode == Constants.AuthMode.ACTION_ONLY || authMode == Constants.AuthMode.ALWAYS) {
				AuthManager.promptAuthentication(
					activity = activity,
					title = activity.getString(R.string.auth_prompt_title),
					subtitle = activity.getString(R.string.auth_prompt_action_subtitle),
					onSuccess = { performToggle() },
					onError = { _, errString ->
						Toast.makeText(activity, errString, Toast.LENGTH_SHORT).show()
					}
				)
			} else {
				performToggle()
			}
		}
	}

	private lateinit var rowTimer: View
	private lateinit var tvTimerLabel: TextView

	private fun setupTimerRow() {
		rowTimer = activity.findViewById(R.id.rowTimer)
		tvTimerLabel = activity.findViewById(R.id.tvTimerLabel)

		rowTimer.setOnClickListener {
			if (TimedToggleManager.getActiveTimer(activity) != null) {
				showCancelTimerDialog()
			} else {
				showTimerDurationDialog()
			}
		}

		updateTimerRow()
	}

	private fun showTimerDurationDialog() {
		val enable = viewModel.privateDnsMode.value != Constants.DNS_MODE_HOSTNAME
		MaterialAlertDialogBuilder(activity)
			.setTitle(if (enable) R.string.timer_dialog_title_on else R.string.timer_dialog_title_off)
			.setItems(R.array.timer_duration_labels) { _, which ->
				withAuth { startTimer(TimedToggleManager.DURATION_MINUTES[which], enable) }
			}
			.setNegativeButton(R.string.cancel, null)
			.show()
	}

	private fun showCancelTimerDialog() {
		MaterialAlertDialogBuilder(activity)
			.setTitle(R.string.timer_cancel)
			.setPositiveButton(R.string.timer_cancel) { _, _ ->
				withAuth {
					TimedToggleManager.cancel(activity)
					updateTimerRow()
				}
			}
			.setNegativeButton(R.string.close, null)
			.show()
	}

	private fun withAuth(action: () -> Unit) {
		val authMode = viewModel.authMode.value ?: Constants.AuthMode.NONE
		if (authMode == Constants.AuthMode.ACTION_ONLY || authMode == Constants.AuthMode.ALWAYS) {
			AuthManager.promptAuthentication(
				activity = activity,
				title = activity.getString(R.string.auth_prompt_title),
				subtitle = activity.getString(R.string.auth_prompt_action_subtitle),
				onSuccess = { action() },
				onError = { _, errString ->
					Toast.makeText(activity, errString, Toast.LENGTH_SHORT).show()
				}
			)
		} else {
			action()
		}
	}

	private fun startTimer(minutes: Int, enable: Boolean) {
		if (!PermissionHelper.hasSecureSettingsPermission(activity)) {
			onShowInitialPermissionDialog()
			return
		}
		activity.lifecycleScope.launch {
			val result = withContext(Dispatchers.IO) {
				TimedToggleManager.start(activity, minutes, enable)
			}
			if (result == DnsManager.ToggleResult.MissingHostname) {
				Toast.makeText(activity, R.string.error_empty_dns_host, Toast.LENGTH_LONG).show()
			}
			viewModel.refreshSystemSettings()
			onRequestTileUpdate()
			updateTimerRow()
		}
	}

	private fun updateTimerRow() {
		if (!::rowTimer.isInitialized) {
			return
		}
		val timer = TimedToggleManager.getActiveTimer(activity)
		if (timer != null) {
			val time = android.text.format.DateFormat.getTimeFormat(activity)
				.format(java.util.Date(timer.expiresAtMillis))
			tvTimerLabel.text = activity.getString(
				if (timer.timedEnabled) R.string.timer_status_back_off else R.string.timer_status_back_on,
				time
			)
		} else {
			val isEnabled = viewModel.privateDnsMode.value == Constants.DNS_MODE_HOSTNAME
			tvTimerLabel.setText(if (isEnabled) R.string.timer_row_turn_off else R.string.timer_row_turn_on)
		}
	}

	private fun setupAddHostname() {
		addHostnameButton.setOnClickListener {
			showAddHostnameDialog()
		}
	}

	private fun setupHostnamesRecyclerView() {
		val colors = HostnameColors(
			colorSurface = MaterialColors.getColor(
				activity, MaterialR.attr.colorSurface, 0
			),
			colorSurfaceContainer = MaterialColors.getColor(
				activity, MaterialR.attr.colorSurfaceContainer, 0
			),
			colorSecondaryContainer = MaterialColors.getColor(
				activity, MaterialR.attr.colorSecondaryContainer, 0
			),
			colorPrimary = MaterialColors.getColor(activity, android.R.attr.colorPrimary, 0),
			colorOutlineVariant = MaterialColors.getColor(
				activity, MaterialR.attr.colorOutlineVariant, 0
			),
			textColorSecondary = MaterialColors.getColor(
				activity, android.R.attr.textColorSecondary, 0
			),
			warningColor = MaterialColors.getColor(activity, R.attr.warning_color, 0)
		)

		hostnamesAdapter = HostnamesAdapter(
			onEditClick = { hostname ->
				showAddHostnameDialog(hostname)
			},
			onDeleteClick = { hostname ->
				showDeleteHostnameConfirmDialog(hostname)
			},
			onItemClick = { hostname ->
				val performItemClick = {
					viewModel.togglePrivateDns(true, hostname)
				}

				val authMode = viewModel.authMode.value ?: Constants.AuthMode.NONE
				if (authMode == Constants.AuthMode.ACTION_ONLY || authMode == Constants.AuthMode.ALWAYS) {
					AuthManager.promptAuthentication(
						activity = activity,
						title = activity.getString(R.string.auth_prompt_title),
						subtitle = activity.getString(R.string.auth_prompt_action_subtitle),
						onSuccess = { performItemClick() },
						onError = { _, errString ->
							Toast.makeText(activity, errString, Toast.LENGTH_SHORT).show()
						}
					)
				} else {
					performItemClick()
				}
			},
			onAddInPlaceClick = { hostname ->
				viewModel.addHostname(hostname)
				Toast.makeText(activity, R.string.hostname_saved, Toast.LENGTH_SHORT).show()
			},
			colors = colors
		)
		dnsHostnameListContainer.adapter = hostnamesAdapter

		val itemTouchHelper = ItemTouchHelper(DnsTouchHelperCallback(hostnamesAdapter, viewModel))
		itemTouchHelper.attachToRecyclerView(dnsHostnameListContainer)
	}

	private fun setupDisableDnsTest() {
		rowDisableDnsTest.setOnClickListener {
			switchDisableDnsTest.toggle()
		}
		switchDisableDnsTest.setOnCheckedChangeListener { _, isChecked ->
			viewModel.setDisableDnsTest(isChecked)
		}
	}

	private fun showDeleteHostnameConfirmDialog(hostname: String) {
		CommonDialogHelper.showDeleteConfirmation(activity, R.string.delete_hostname_confirm) {
			viewModel.removeHostname(hostname)
		}
	}
}
