package com.ericlowry.dnstoggle.ui.dialog

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.ericlowry.dnstoggle.R
import com.ericlowry.dnstoggle.data.Constants
import com.ericlowry.dnstoggle.data.DnsHostname
import com.google.android.material.color.MaterialColors
import com.google.android.material.listitem.ListItemCardView
import com.google.android.material.listitem.ListItemLayout
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.radiobutton.MaterialRadioButton

/**
 * Reusable helper that builds the Private DNS enable switch and DNS provider selection radio list
 * for SSID and VPN profile dialogs.
 */
object ProfileDnsSelectorHelper {

	/**
	 * Data class holding the current profile DNS target selection state.
	 */
	data class SelectionState(
		var isEnabled: Boolean,
		var targetHostname: String?,
		var targetMode: String?
	)

	private data class ProfileOption(
		val isEnabled: Boolean,
		val hostname: String?,
		val mode: String? = null
	)

	/**
	 * Attaches the Private DNS switch and radio options list to the provided parent container.
	 *
	 * @param activity Host Activity
	 * @param parentContainer Target layout container
	 * @param initialEnabled Initial profile enabled state
	 * @param initialHostname Initial target hostname
	 * @param initialMode Initial target mode
	 * @param globalDefaultHostname Fallback global hostname string
	 * @param hostnames List of saved custom DnsHostname entries
	 * @param enableStrictOff True if strict off mode options are enabled
	 * @param defaultOffMode Default off mode string (e.g. opportunistic or off)
	 * @param includeBypassOption True if building a VPN profile dialog with bypass option
	 * @return Mutable SelectionState object synced with UI interactions
	 */
	fun attachDnsSelector(
		activity: Activity,
		parentContainer: LinearLayout,
		initialEnabled: Boolean,
		initialHostname: String?,
		initialMode: String?,
		globalDefaultHostname: String?,
		hostnames: List<DnsHostname>,
		enableStrictOff: Boolean,
		defaultOffMode: String,
		includeBypassOption: Boolean = false
	): SelectionState {
		val normalizedInitialMode = if (!initialEnabled && initialMode == null) {
			defaultOffMode
		} else if (initialEnabled) {
			null
		} else {
			initialMode
		}
		val state = SelectionState(initialEnabled, initialHostname, normalizedInitialMode)

		val radioContainer = LinearLayout(activity).apply {
			layoutParams = LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			)
			orientation = LinearLayout.VERTICAL
			setPadding(0, 16, 0, 0)
		}

		var isUpdatingProgrammatically = false

		fun updateSelectionVisuals() {
			for (i in 0 until radioContainer.childCount) {
				val itemView = radioContainer.getChildAt(i)
				val card = itemView.findViewById<ListItemCardView>(R.id.listItemCard)
				val radio = itemView.findViewById<MaterialRadioButton>(R.id.radioDns)

				val option = itemView.tag as? ProfileOption
				val isSelected = if (option?.mode != null) {
					!state.isEnabled && option.mode == state.targetMode
				} else {
					state.isEnabled && state.targetMode == null && option?.hostname == state.targetHostname
				}

				val bgColorAttr = if (isSelected) {
					com.google.android.material.R.attr.colorSecondaryContainer
				} else {
					com.google.android.material.R.attr.colorSurfaceContainer
				}
				card.setCardBackgroundColor(MaterialColors.getColor(activity, bgColorAttr, 0))

				card.isChecked = isSelected
				radio.isChecked = isSelected
			}
		}

		val switchRow = LinearLayout(activity).apply {
			layoutParams = LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			)
			orientation = LinearLayout.HORIZONTAL
			gravity = android.view.Gravity.CENTER_VERTICAL

			setBackgroundResource(R.drawable.bg_dialog_row_selectable)

			isClickable = true
			isFocusable = true
			isFocusableInTouchMode = false
			descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS

			val density = activity.resources.displayMetrics.density
			val paddingH = (4 * density).toInt()
			val paddingV = (8 * density).toInt()
			setPadding(paddingH, paddingV, paddingH, paddingV)

			val textView = TextView(activity).apply {
				layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
				text = activity.getString(R.string.enable_private_dns)
				setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
			}

			val materialSwitch = MaterialSwitch(activity).apply {
				id = View.generateViewId()
				isChecked = state.isEnabled

				isClickable = false
				isFocusable = false
				isDuplicateParentStateEnabled = true
			}

			addView(textView)
			addView(materialSwitch)

			setOnClickListener {
				materialSwitch.toggle()
			}
			materialSwitch.setOnCheckedChangeListener { _, isChecked ->
				if (isUpdatingProgrammatically) {
					return@setOnCheckedChangeListener
				}
				state.isEnabled = isChecked
				state.targetMode = if (isChecked) {
					null
				} else {
					defaultOffMode
				}
				updateSelectionVisuals()
			}
		}

		val materialSwitch = switchRow.getChildAt(1) as MaterialSwitch

		parentContainer.addView(switchRow)

		val headerView = TextView(activity).apply {
			layoutParams = LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			).apply {
				setMargins(
					0,
					(16 * activity.resources.displayMetrics.density).toInt(),
					0,
					(8 * activity.resources.displayMetrics.density).toInt()
				)
			}
			text = activity.getString(R.string.profile_dns_section_header)
			setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelMedium)
			setTextColor(
				MaterialColors.getColor(
					this,
					com.google.android.material.R.attr.colorOnSurfaceVariant
				)
			)
		}
		parentContainer.addView(headerView)
		parentContainer.addView(radioContainer)

		fun createRadioItem(
			text: String,
			hostname: String?,
			position: Int,
			total: Int,
			mode: String? = null,
			subtitle: String? = null
		) {
			val itemView = LayoutInflater.from(activity)
				.inflate(R.layout.item_dns_selection, radioContainer, false)
			val listItemLayout = itemView as ListItemLayout
			val card = itemView.findViewById<ListItemCardView>(R.id.listItemCard)
			val tvMain = itemView.findViewById<TextView>(R.id.tvHostname)
			val tvSub = itemView.findViewById<TextView>(R.id.tvSecondaryHostname)

			tvMain.text = text
			val displaySub = subtitle ?: hostname
			if (displaySub != null && displaySub != text) {
				tvSub.text = displaySub
				tvSub.visibility = View.VISIBLE
			} else {
				tvSub.visibility = View.GONE
			}

			itemView.tag = ProfileOption(mode == null, hostname, mode)
			listItemLayout.updateAppearance(position, total)

			card.setCardBackgroundColor(
				MaterialColors.getColor(
					activity,
					com.google.android.material.R.attr.colorSurfaceContainer,
					0
				)
			)
			card.strokeColor = MaterialColors.getColor(
				activity,
				com.google.android.material.R.attr.colorOutlineVariant,
				0
			)
			card.isFocusableInTouchMode = false
			card.setOnClickListener {
				state.targetHostname = hostname
				state.targetMode = mode
				state.isEnabled = (mode == null)

				isUpdatingProgrammatically = true
				materialSwitch.isChecked = state.isEnabled
				isUpdatingProgrammatically = false

				updateSelectionVisuals()
			}

			radioContainer.addView(itemView)
		}

		val extraOffCount = if (includeBypassOption) {
			if (enableStrictOff) {
				3
			} else {
				2
			}
		} else {
			if (enableStrictOff) {
				2
			} else {
				0
			}
		}

		val totalItems = hostnames.size + 1 + extraOffCount
		var currentPos = 0

		val defaultLabel = if (globalDefaultHostname != null) {
			activity.getString(R.string.default_dns_with_host_format, globalDefaultHostname)
		} else {
			activity.getString(R.string.default_dns_label)
		}

		createRadioItem(
			defaultLabel,
			null,
			currentPos++,
			totalItems
		)

		hostnames.forEach { dns ->
			createRadioItem(dns.getDisplayName(), dns.hostname, currentPos++, totalItems)
		}

		if (includeBypassOption) {
			if (enableStrictOff) {
				createRadioItem(
					activity.getString(R.string.mode_automatic),
					null,
					currentPos++,
					totalItems,
					Constants.DNS_MODE_OPPORTUNISTIC
				)
				createRadioItem(
					activity.getString(R.string.mode_disabled),
					null,
					currentPos++,
					totalItems,
					Constants.DNS_MODE_OFF
				)
			} else {
				createRadioItem(
					activity.getString(R.string.vpn_profile_off_single_label),
					null,
					currentPos++,
					totalItems,
					defaultOffMode
				)
			}
			createRadioItem(
				activity.getString(R.string.vpn_profile_bypass_label),
				null,
				currentPos,
				totalItems,
				Constants.DNS_MODE_BYPASS,
				subtitle = activity.getString(R.string.vpn_profile_bypass_subtitle)
			)
		} else {
			if (enableStrictOff) {
				createRadioItem(
					activity.getString(R.string.mode_automatic),
					null,
					currentPos++,
					totalItems,
					Constants.DNS_MODE_OPPORTUNISTIC
				)
				createRadioItem(
					activity.getString(R.string.mode_disabled),
					null,
					currentPos,
					totalItems,
					Constants.DNS_MODE_OFF
				)
			}
		}

		updateSelectionVisuals()

		return state
	}
}
