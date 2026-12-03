package com.ericlowry.dnstoggle.ui.controller

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.ericlowry.dnstoggle.R
import com.ericlowry.dnstoggle.data.Constants
import com.ericlowry.dnstoggle.data.DnsViewModel
import com.ericlowry.dnstoggle.data.VpnProfile
import com.ericlowry.dnstoggle.ui.MainPermissionHandler
import com.ericlowry.dnstoggle.ui.adapter.SsidColors
import com.ericlowry.dnstoggle.ui.adapter.VpnProfileTouchHelperCallback
import com.ericlowry.dnstoggle.ui.adapter.VpnProfilesAdapter
import com.ericlowry.dnstoggle.ui.dialog.CommonDialogHelper
import com.ericlowry.dnstoggle.ui.dialog.DnsDialogHelper
import com.ericlowry.dnstoggle.ui.dialog.VpnDialogHelper
import com.ericlowry.dnstoggle.util.PermissionHelper
import com.ericlowry.dnstoggle.util.RootUtils
import com.ericlowry.dnstoggle.util.ShizukuUtils
import com.ericlowry.dnstoggle.util.setConditionalVisibility
import com.ericlowry.dnstoggle.util.setDimmedEnabled
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.R as MaterialR

/**
 * Controller for managing the VPN Override card UI, state machine, and per-app VPN profiles.
 */
class VpnSectionController(
	private val activity: AppCompatActivity,
	private val viewModel: DnsViewModel,
	private val permissionHandler: MainPermissionHandler,
	private val onShowWifiMonitoringInfoDialog: () -> Unit
) {
	private lateinit var btnVpnInfo: ImageButton
	private lateinit var rowVpnOverrideToggle: View
	private lateinit var switchVpnOverride: MaterialSwitch
	private lateinit var rowVpnDns: View
	private lateinit var tvVpnDnsValue: TextView
	private lateinit var vpnPermissionNoticeText: TextView
	private lateinit var btnGrantVpnPermission: Button
	private lateinit var tvVpnDnsLabel: TextView
	private lateinit var dividerVpnProfiles: View
	private lateinit var layoutVpnProfilesToggleSection: View
	private lateinit var rowVpnProfilesToggle: View
	private lateinit var switchVpnProfiles: MaterialSwitch
	private lateinit var btnHideVpnProfilesPrompt: Button
	private lateinit var layoutVpnProfilesOfflineBanner: View
	private lateinit var btnReconnectVpnProfiles: Button
	private lateinit var btnHideVpnProfilesOffline: Button
	private lateinit var layoutVpnProfilesHeader: View
	private lateinit var btnAddVpnProfile: ImageButton
	private lateinit var vpnProfileListContainer: RecyclerView
	private lateinit var vpnProfilesAdapter: VpnProfilesAdapter
	private lateinit var vpnTouchHelperCallback: VpnProfileTouchHelperCallback

	/**
	 * Initializes the controller with view references.
	 */
	fun initialize(
		btnVpnInfo: ImageButton,
		rowVpnOverrideToggle: View,
		switchVpnOverride: MaterialSwitch,
		rowVpnDns: View,
		tvVpnDnsValue: TextView,
		vpnPermissionNoticeText: TextView,
		btnGrantVpnPermission: Button,
		tvVpnDnsLabel: TextView,
		dividerVpnProfiles: View,
		layoutVpnProfilesToggleSection: View,
		rowVpnProfilesToggle: View,
		switchVpnProfiles: MaterialSwitch,
		btnHideVpnProfilesPrompt: Button,
		layoutVpnProfilesOfflineBanner: View,
		btnReconnectVpnProfiles: Button,
		btnHideVpnProfilesOffline: Button,
		layoutVpnProfilesHeader: View,
		btnAddVpnProfile: ImageButton,
		vpnProfileListContainer: RecyclerView
	) {
		this.btnVpnInfo = btnVpnInfo
		this.rowVpnOverrideToggle = rowVpnOverrideToggle
		this.switchVpnOverride = switchVpnOverride
		this.rowVpnDns = rowVpnDns
		this.tvVpnDnsValue = tvVpnDnsValue
		this.vpnPermissionNoticeText = vpnPermissionNoticeText
		this.btnGrantVpnPermission = btnGrantVpnPermission
		this.tvVpnDnsLabel = tvVpnDnsLabel
		this.dividerVpnProfiles = dividerVpnProfiles
		this.layoutVpnProfilesToggleSection = layoutVpnProfilesToggleSection
		this.rowVpnProfilesToggle = rowVpnProfilesToggle
		this.switchVpnProfiles = switchVpnProfiles
		this.btnHideVpnProfilesPrompt = btnHideVpnProfilesPrompt
		this.layoutVpnProfilesOfflineBanner = layoutVpnProfilesOfflineBanner
		this.btnReconnectVpnProfiles = btnReconnectVpnProfiles
		this.btnHideVpnProfilesOffline = btnHideVpnProfilesOffline
		this.layoutVpnProfilesHeader = layoutVpnProfilesHeader
		this.btnAddVpnProfile = btnAddVpnProfile
		this.vpnProfileListContainer = vpnProfileListContainer

		setupVpnProfilesRecyclerView()
		setupVpnSettings()
	}

	/**
	 * Binds ViewModel LiveData observers to update UI views.
	 */
	fun observeViewModel() {
		viewModel.vpnOverrideEnabled.observe(activity) { enabled ->
			switchVpnOverride.isChecked = enabled
			updateUiState(PermissionHelper.hasNotificationPermission(activity))
		}

		viewModel.vpnDnsMode.observe(activity) { _ ->
			updateVpnDnsLabel()
		}

		viewModel.vpnDnsHostname.observe(activity) { _ ->
			updateVpnDnsLabel()
		}

		viewModel.vpnHostnameRemovedWarning.observe(activity) { show ->
			if (show) {
				AlertDialog.Builder(activity)
					.setTitle(R.string.vpn_override_title)
					.setMessage(R.string.vpn_hostname_removed_warning)
					.setPositiveButton(R.string.ok) { _, _ ->
						viewModel.dismissVpnHostnameWarning()
					}
					.show()
			}
		}

		viewModel.vpnProfiles.observe(activity) { profiles ->
			vpnProfilesAdapter.submitList(profiles)
			updateUiState(PermissionHelper.hasNotificationPermission(activity))
		}

		viewModel.dnsHostnames.observe(activity) { hostnames ->
			vpnProfilesAdapter.updateHostnames(hostnames)
			updateVpnDnsLabel()
		}

		viewModel.activeVpnProfileOverride.observe(activity) { activeKey ->
			vpnProfilesAdapter.updateActiveVpnProfileKey(activeKey)
		}

		viewModel.vpnProfilesEnabled.observe(activity) { _ ->
			updateUiState(PermissionHelper.hasNotificationPermission(activity))
		}

		viewModel.isElevatedEnvironmentVisible.observe(activity) { _ ->
			updateUiState(PermissionHelper.hasNotificationPermission(activity))
		}

		viewModel.isElevatedAccessActive.observe(activity) { _ ->
			updateUiState(PermissionHelper.hasNotificationPermission(activity))
		}

		viewModel.elevatedMethodDetected.observe(activity) { _ ->
			updateUiState(PermissionHelper.hasNotificationPermission(activity))
		}
	}

	/**
	 * Updates progressive visibility and enabled states based on notification permissions and elevated access status.
	 *
	 * @param hasPermission True if notification permission is granted
	 */
	fun updateUiState(hasPermission: Boolean) {
		val container = activity.findViewById<ViewGroup>(R.id.contentWrapper)

		vpnPermissionNoticeText.setConditionalVisibility(!hasPermission, container)
		btnGrantVpnPermission.setConditionalVisibility(!hasPermission, container)

		rowVpnOverrideToggle.setConditionalVisibility(hasPermission, container)
		rowVpnDns.setConditionalVisibility(hasPermission, container)

		if (!hasPermission) {
			dividerVpnProfiles.setConditionalVisibility(false, container)
			layoutVpnProfilesToggleSection.setConditionalVisibility(false, container)
			layoutVpnProfilesOfflineBanner.setConditionalVisibility(false, container)
			layoutVpnProfilesHeader.setConditionalVisibility(false, container)
			vpnProfileListContainer.setConditionalVisibility(false, container)
			return
		}

		val vpnEnabled = viewModel.vpnOverrideEnabled.value == true
		rowVpnDns.setDimmedEnabled(vpnEnabled)

		val envVisible = viewModel.isElevatedEnvironmentVisible.value == true
		val profilesEnabled = viewModel.vpnProfilesEnabled.value == true
		val accessActive = viewModel.isElevatedAccessActive.value == true
		val elevatedRemembered = viewModel.elevatedMethodDetected.value == true
		val hasProfiles = !viewModel.vpnProfiles.value.isNullOrEmpty()

		switchVpnProfiles.isChecked = profilesEnabled

		tvVpnDnsLabel.text = if (envVisible && profilesEnabled && hasProfiles) {
			activity.getString(R.string.vpn_default_dns_label)
		} else {
			activity.getString(R.string.vpn_dns_label)
		}

		if (!envVisible) {
			dividerVpnProfiles.setConditionalVisibility(false, container)
			layoutVpnProfilesToggleSection.setConditionalVisibility(false, container)
			layoutVpnProfilesOfflineBanner.setConditionalVisibility(false, container)
			layoutVpnProfilesHeader.setConditionalVisibility(false, container)
			vpnProfileListContainer.setConditionalVisibility(false, container)
		} else if (!profilesEnabled) {
			dividerVpnProfiles.setConditionalVisibility(true, container)
			layoutVpnProfilesToggleSection.setConditionalVisibility(true, container)
			btnHideVpnProfilesPrompt.setConditionalVisibility(
				!ShizukuUtils.isAvailable() && !RootUtils.isAvailable() && elevatedRemembered,
				container
			)
			layoutVpnProfilesOfflineBanner.setConditionalVisibility(false, container)
			layoutVpnProfilesHeader.setConditionalVisibility(false, container)
			vpnProfileListContainer.setConditionalVisibility(false, container)
		} else if (accessActive) {
			dividerVpnProfiles.setConditionalVisibility(true, container)
			layoutVpnProfilesToggleSection.setConditionalVisibility(true, container)
			btnHideVpnProfilesPrompt.setConditionalVisibility(false, container)
			layoutVpnProfilesOfflineBanner.setConditionalVisibility(false, container)
			layoutVpnProfilesHeader.setConditionalVisibility(true, container)
			vpnProfileListContainer.setConditionalVisibility(hasProfiles, container)
			btnAddVpnProfile.setDimmedEnabled(true)
			vpnProfileListContainer.setDimmedEnabled(true)
			vpnProfilesAdapter.setInteractionsEnabled(true)
			vpnTouchHelperCallback.isDragEnabled = true
		} else {
			dividerVpnProfiles.setConditionalVisibility(true, container)
			layoutVpnProfilesToggleSection.setConditionalVisibility(true, container)
			btnHideVpnProfilesPrompt.setConditionalVisibility(false, container)
			layoutVpnProfilesOfflineBanner.setConditionalVisibility(true, container)
			layoutVpnProfilesHeader.setConditionalVisibility(true, container)
			vpnProfileListContainer.setConditionalVisibility(hasProfiles, container)
			btnAddVpnProfile.setDimmedEnabled(false)
			vpnProfileListContainer.setDimmedEnabled(false)
			vpnProfilesAdapter.setInteractionsEnabled(false)
			vpnTouchHelperCallback.isDragEnabled = false
		}
	}

	private fun updateVpnDnsLabel() {
		val mode = viewModel.vpnDnsMode.value ?: Constants.DNS_MODE_OPPORTUNISTIC
		val hostname = viewModel.vpnDnsHostname.value

		tvVpnDnsValue.text = when (mode) {
			Constants.DNS_MODE_OPPORTUNISTIC -> {
				activity.getString(R.string.off_automatic_label)
			}

			Constants.DNS_MODE_OFF -> {
				activity.getString(R.string.off_strict_label)
			}

			else -> {
				viewModel.dnsHostnames.value
					?.find { it.hostname == hostname }
					?.getDisplayName() ?: hostname
				?: activity.getString(R.string.off_automatic_label)
			}
		}
	}

	private fun setupVpnProfilesRecyclerView() {
		val colorSurface = MaterialColors.getColor(activity, MaterialR.attr.colorSurface, 0)
		val colorSurfaceContainer =
			MaterialColors.getColor(activity, MaterialR.attr.colorSurfaceContainer, 0)
		val colorPrimary = MaterialColors.getColor(activity, android.R.attr.colorPrimary, 0)
		val colorOutlineVariant =
			MaterialColors.getColor(activity, MaterialR.attr.colorOutlineVariant, 0)

		val colors =
			SsidColors(colorSurface, colorSurfaceContainer, colorPrimary, colorOutlineVariant)

		vpnProfilesAdapter = VpnProfilesAdapter(
			onToggleClick = { profile ->
				if (profile.isBypassMode()) {
					showAddVpnProfileDialog(profile)
				} else {
					viewModel.toggleVpnProfile(profile)
				}
			},
			onEditClick = { profile ->
				showAddVpnProfileDialog(profile)
			},
			onDeleteClick = { profile ->
				CommonDialogHelper.showDeleteConfirmation(
					activity,
					R.string.delete_vpn_profile_confirm
				) {
					viewModel.removeVpnProfile(profile)
				}
			},
			colors = colors
		)

		vpnProfileListContainer.adapter = vpnProfilesAdapter
		vpnTouchHelperCallback = VpnProfileTouchHelperCallback(vpnProfilesAdapter, viewModel)
		ItemTouchHelper(vpnTouchHelperCallback).attachToRecyclerView(vpnProfileListContainer)
	}

	private fun setupVpnSettings() {
		rowVpnOverrideToggle.setOnClickListener { switchVpnOverride.toggle() }
		switchVpnOverride.setOnCheckedChangeListener { _, isChecked ->
			viewModel.setVpnOverrideEnabled(isChecked)
		}

		rowVpnDns.setOnClickListener {
			val hostnames = viewModel.dnsHostnames.value ?: emptyList()
			val strictOffEnabled = viewModel.enableStrictOffOption.value ?: false
			if (hostnames.isEmpty() && !strictOffEnabled) {
				Toast.makeText(
					activity,
					R.string.vpn_no_hostnames_configured,
					Toast.LENGTH_SHORT
				).show()
				return@setOnClickListener
			}

			if (hostnames.size == 1 && !strictOffEnabled) {
				val hostname = hostnames.first().hostname
				val current = viewModel.vpnDnsHostname.value
				val currentMode = viewModel.vpnDnsMode.value
				if (currentMode == Constants.DNS_MODE_HOSTNAME && current == hostname) {
					viewModel.setVpnDns(Constants.DNS_MODE_OPPORTUNISTIC, null)
				} else {
					viewModel.setVpnDns(Constants.DNS_MODE_HOSTNAME, hostname)
				}
				return@setOnClickListener
			}

			DnsDialogHelper.showVpnDnsSelectionDialog(
				activity,
				hostnames,
				viewModel.vpnDnsMode.value ?: Constants.DNS_MODE_OPPORTUNISTIC,
				viewModel.vpnDnsHostname.value,
				strictOffEnabled
			) { mode, hostname ->
				viewModel.setVpnDns(mode, hostname)
			}
		}

		btnGrantVpnPermission.setOnClickListener {
			permissionHandler.checkNotificationPermission()
		}

		btnVpnInfo.setOnClickListener { onShowWifiMonitoringInfoDialog() }

		rowVpnProfilesToggle.setOnClickListener {
			val currentlyEnabled = viewModel.vpnProfilesEnabled.value == true
			if (currentlyEnabled) {
				viewModel.setVpnProfilesEnabled(false)
			} else {
				rowVpnProfilesToggle.isEnabled = false
				viewModel.requestVpnProfilesAccess { granted ->
					rowVpnProfilesToggle.isEnabled = true
					if (!granted) {
						switchVpnProfiles.isChecked = false
						Toast.makeText(
							activity,
							R.string.vpn_profiles_access_denied,
							Toast.LENGTH_SHORT
						).show()
					}
				}
			}
		}

		btnReconnectVpnProfiles.setOnClickListener {
			btnReconnectVpnProfiles.isEnabled = false
			viewModel.requestVpnProfilesAccess { granted ->
				btnReconnectVpnProfiles.isEnabled = true
				if (!granted) {
					Toast.makeText(
						activity,
						R.string.vpn_profiles_access_denied,
						Toast.LENGTH_SHORT
					).show()
				}
			}
		}

		btnHideVpnProfilesPrompt.setOnClickListener {
			viewModel.hideVpnProfilesUntilAvailable()
		}

		btnHideVpnProfilesOffline.setOnClickListener {
			viewModel.hideVpnProfilesUntilAvailable()
		}

		btnAddVpnProfile.setOnClickListener {
			viewModel.resolveSuggestedVpnPackage { suggestedPkg ->
				showAddVpnProfileDialog(null, suggestedPkg)
			}
		}
	}

	private fun showAddVpnProfileDialog(
		existingProfile: VpnProfile? = null,
		suggestedPackage: String? = null
	) {
		VpnDialogHelper.showAddVpnProfileDialog(
			activity = activity,
			existingProfile = existingProfile,
			suggestedPackage = suggestedPackage,
			globalDefaultHostname = viewModel.getGlobalPreferredHostname(),
			hostnames = viewModel.dnsHostnames.value ?: emptyList(),
			enableStrictOff = viewModel.enableStrictOffOption.value ?: false,
			defaultOffMode = viewModel.defaultOffMode.value ?: Constants.DNS_MODE_OPPORTUNISTIC,
			existingProfiles = viewModel.vpnProfiles.value ?: emptyList(),
			onSave = { pkg, isEnabled, targetHostname, targetMode, addressFilter ->
				viewModel.saveVpnProfile(
					existingProfile = existingProfile,
					packageName = pkg,
					isEnabled = isEnabled,
					targetHostname = targetHostname,
					targetMode = targetMode,
					addressFilter = addressFilter
				)
			}
		)
	}
}
