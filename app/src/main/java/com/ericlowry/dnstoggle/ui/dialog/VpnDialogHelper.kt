package com.ericlowry.dnstoggle.ui.dialog

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import com.ericlowry.dnstoggle.R
import com.ericlowry.dnstoggle.data.DnsHostname
import com.ericlowry.dnstoggle.data.VpnProfile
import com.ericlowry.dnstoggle.util.VpnDumpParser
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Static helper for building per-app VPN profile Material dialogs.
 */
object VpnDialogHelper {

	/**
	 * Data class holding resolved metadata for an installed VPN application.
	 */
	data class InstalledVpnApp(
		val packageName: String,
		val label: String,
		val icon: Drawable?
	)

	/**
	 * Queries installed applications registered as VpnService providers.
	 *
	 * @param context Context
	 * @return Alphabetically sorted list of InstalledVpnApp entries
	 */
	fun getInstalledVpnApps(context: Context): List<InstalledVpnApp> {
		val pm = context.packageManager
		val intent = Intent(android.net.VpnService.SERVICE_INTERFACE)
		val resolveInfos = pm.queryIntentServices(intent, 0)

		val apps = resolveInfos.mapNotNull { resolveInfo ->
			val serviceInfo = resolveInfo.serviceInfo ?: return@mapNotNull null
			val packageName = serviceInfo.packageName
			if (packageName == context.packageName) {
				return@mapNotNull null
			}
			val appInfo = serviceInfo.applicationInfo ?: try {
				pm.getApplicationInfo(packageName, 0)
			} catch (_: Exception) {
				null
			} ?: return@mapNotNull null

			val label = pm.getApplicationLabel(appInfo).toString()
			val icon = pm.getApplicationIcon(appInfo)
			InstalledVpnApp(packageName, label, icon)
		}.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }

		return apps
	}

	/**
	 * Shows a dialog to add or edit a per-app VPN DNS profile.
	 *
	 * @param activity Host Activity
	 * @param existingProfile Profile being edited, or null if creating new
	 * @param suggestedPackage Suggested initial package name
	 * @param globalDefaultHostname Fallback global hostname string
	 * @param hostnames List of saved custom DnsHostname entries
	 * @param enableStrictOff True if strict off mode options are enabled
	 * @param defaultOffMode Default off mode string
	 * @param existingProfiles Current saved VPN profiles
	 * @param onSave Callback invoked with validated profile configuration
	 */
	fun showAddVpnProfileDialog(
		activity: Activity,
		existingProfile: VpnProfile?,
		suggestedPackage: String?,
		globalDefaultHostname: String?,
		hostnames: List<DnsHostname>,
		enableStrictOff: Boolean,
		defaultOffMode: String,
		existingProfiles: List<VpnProfile>,
		onSave: (
			packageName: String,
			isEnabled: Boolean,
			targetHostname: String?,
			targetMode: String?,
			addressFilter: String?
		) -> Unit
	) {
		val density = activity.resources.displayMetrics.density
		val installedApps = getInstalledVpnApps(activity)

		var selectedPackage: String? = existingProfile?.packageName
			?: suggestedPackage
			?: installedApps.firstOrNull { app -> existingProfiles.none { it.packageName == app.packageName } }?.packageName
			?: installedApps.firstOrNull()?.packageName

		val scrollView = NestedScrollView(activity).apply {
			layoutParams = ViewGroup.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			)
		}

		val mainContainer = LinearLayout(activity).apply {
			layoutParams = ViewGroup.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			)
			orientation = LinearLayout.VERTICAL
			setPadding(
				(24 * density).toInt(),
				(16 * density).toInt(),
				(24 * density).toInt(),
				(8 * density).toInt()
			)
		}
		scrollView.addView(mainContainer)

		val appSelectorRow = LinearLayout(activity).apply {
			layoutParams = LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			)
			orientation = LinearLayout.HORIZONTAL
			gravity = Gravity.CENTER_VERTICAL
			setBackgroundResource(R.drawable.bg_dialog_row_selectable)
			isClickable = true
			isFocusable = true
			isFocusableInTouchMode = false
			setPadding(
				(12 * density).toInt(),
				(8 * density).toInt(),
				(12 * density).toInt(),
				(8 * density).toInt()
			)
		}

		val ivAppIcon = ImageView(activity).apply {
			layoutParams =
				LinearLayout.LayoutParams((32 * density).toInt(), (32 * density).toInt()).apply {
					marginEnd = (12 * density).toInt()
				}
			contentDescription = null
		}

		val appTextLayout = LinearLayout(activity).apply {
			layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
			orientation = LinearLayout.VERTICAL
		}

		val tvAppLabel = TextView(activity).apply {
			layoutParams = LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.WRAP_CONTENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			)
			setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
			setTypeface(null, android.graphics.Typeface.BOLD)
		}

		val tvPackageName = TextView(activity).apply {
			layoutParams = LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.WRAP_CONTENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			)
			setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
			setTextColor(
				MaterialColors.getColor(
					activity,
					com.google.android.material.R.attr.colorOnSurfaceVariant,
					0
				)
			)
		}

		appTextLayout.addView(tvAppLabel)
		appTextLayout.addView(tvPackageName)

		val ivChevron = ImageView(activity).apply {
			layoutParams = LinearLayout.LayoutParams((24 * density).toInt(), (24 * density).toInt())
			setImageResource(R.drawable.ic_chevron_right)
			setColorFilter(
				MaterialColors.getColor(
					activity,
					com.google.android.material.R.attr.colorOnSurfaceVariant,
					0
				)
			)
		}

		appSelectorRow.addView(ivAppIcon)
		appSelectorRow.addView(appTextLayout)
		appSelectorRow.addView(ivChevron)

		fun updateAppSelectorVisuals(pkg: String?) {
			if (pkg.isNullOrBlank()) {
				tvAppLabel.text = activity.getString(R.string.select_vpn_app_prompt)
				tvPackageName.text = ""
				ivAppIcon.setImageDrawable(
					ContextCompat.getDrawable(
						activity,
						R.drawable.ic_qs_dns
					)
				)
			} else {
				val match = installedApps.find { it.packageName == pkg }
				if (match != null) {
					tvAppLabel.text = match.label
					tvPackageName.text = match.packageName
					ivAppIcon.setImageDrawable(match.icon)
				} else {
					tvAppLabel.text = pkg
					tvPackageName.text = pkg
					val defaultIcon = ContextCompat.getDrawable(activity, R.drawable.ic_qs_dns)
					ivAppIcon.setImageDrawable(defaultIcon)
				}
			}
		}

		updateAppSelectorVisuals(selectedPackage)

		appSelectorRow.setOnClickListener {
			val pickerItems =
				installedApps.map { "${it.label} (${it.packageName})" }.toMutableList()
			pickerItems.add(activity.getString(R.string.vpn_custom_package_option))

			MaterialAlertDialogBuilder(activity)
				.setTitle(R.string.select_vpn_app)
				.setItems(pickerItems.toTypedArray()) { dialog, which ->
					if (which < installedApps.size) {
						selectedPackage = installedApps[which].packageName
						updateAppSelectorVisuals(selectedPackage)
						dialog.dismiss()
					} else {
						dialog.dismiss()
						CommonDialogHelper.showTextInputDialog(
							activity = activity,
							titleResId = R.string.select_vpn_app,
							hintResId = R.string.vpn_custom_package_hint,
							initialValue = selectedPackage ?: "",
							placeholderResId = R.string.vpn_custom_package_placeholder,
							onSave = { customPkg ->
								if (VpnDumpParser.isValidPackageName(customPkg)) {
									selectedPackage = customPkg
									updateAppSelectorVisuals(selectedPackage)
								} else {
									Toast.makeText(
										activity,
										R.string.error_invalid_package_name,
										Toast.LENGTH_SHORT
									).show()
								}
							}
						)
					}
				}
				.setNegativeButton(R.string.cancel, null)
				.show()
		}

		mainContainer.addView(appSelectorRow)

		val filterInputLayout = TextInputLayout(
			activity,
			null,
			com.google.android.material.R.attr.textInputOutlinedStyle
		).apply {
			layoutParams = LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			).apply {
				setMargins(0, (12 * density).toInt(), 0, 0)
			}
			hint = activity.getString(R.string.vpn_address_filter_hint)
			placeholderText = activity.getString(R.string.vpn_address_filter_placeholder)
		}

		val etAddressFilter = TextInputEditText(filterInputLayout.context).apply {
			layoutParams = LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			)
			setText(existingProfile?.addressFilter ?: "")
			setSingleLine(true)
		}
		filterInputLayout.addView(etAddressFilter)
		mainContainer.addView(filterInputLayout)

		val initialEnabled = existingProfile?.isEnabled ?: false
		val initialMode = existingProfile?.targetMode ?: if (existingProfile == null) {
			defaultOffMode
		} else {
			null
		}

		val selection = ProfileDnsSelectorHelper.attachDnsSelector(
			activity = activity,
			parentContainer = mainContainer,
			initialEnabled = initialEnabled,
			initialHostname = existingProfile?.targetHostname,
			initialMode = initialMode,
			globalDefaultHostname = globalDefaultHostname,
			hostnames = hostnames,
			enableStrictOff = enableStrictOff,
			defaultOffMode = defaultOffMode,
			includeBypassOption = true
		)

		val dialog = MaterialAlertDialogBuilder(activity)
			.setTitle(
				if (existingProfile == null) {
					activity.getString(R.string.add_vpn_profile)
				} else {
					activity.getString(R.string.edit_vpn_profile)
				}
			)
			.setView(scrollView)
			.setPositiveButton(R.string.ok, null)
			.setNegativeButton(R.string.cancel, null)
			.create()

		dialog.setOnShowListener {
			dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener {
					val pkg = selectedPackage?.trim() ?: ""
					val filterText = etAddressFilter.text.toString().trim()
					if (!VpnDumpParser.isValidPackageName(pkg)) {
						Toast.makeText(
							activity,
							R.string.error_invalid_package_name,
							Toast.LENGTH_SHORT
						).show()
					} else if (!VpnDumpParser.isValidAddressFilter(filterText)) {
						filterInputLayout.error =
							activity.getString(R.string.error_invalid_address_filter)
					} else {
						filterInputLayout.error = null
						onSave(
							pkg,
							selection.isEnabled,
							selection.targetHostname,
							selection.targetMode,
							filterText.ifBlank { null }
						)
						dialog.dismiss()
					}
				}
		}

		dialog.show()
	}
}
