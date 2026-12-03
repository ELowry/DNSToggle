package com.ericlowry.dnstoggle.ui.adapter

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ericlowry.dnstoggle.R
import com.ericlowry.dnstoggle.data.Constants
import com.ericlowry.dnstoggle.data.DnsHostname
import com.ericlowry.dnstoggle.data.VpnProfile
import com.ericlowry.dnstoggle.util.MotionUtils
import com.google.android.material.card.MaterialCardView
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * ListAdapter for rendering and managing per-app VPN profiles in a RecyclerView.
 */
class VpnProfilesAdapter(
	private val onToggleClick: (VpnProfile) -> Unit,
	private val onEditClick: (VpnProfile) -> Unit,
	private val onDeleteClick: (VpnProfile) -> Unit,
	private val colors: SsidColors
) : ListAdapter<VpnProfile, VpnProfilesAdapter.ViewHolder>(VpnProfileDiffCallback()) {

	private data class AppMeta(val label: String, val icon: Drawable?)

	private val appMetaCache = ConcurrentHashMap<String, AppMeta>()
	private var activeVpnProfileKey: String? = null
	private var hostnames: List<DnsHostname> = emptyList()
	private var interactionsEnabled: Boolean = true

	/**
	 * Enables or disables item click and action button interactions when elevated access is offline.
	 *
	 * @param enabled True if profile items should respond to clicks
	 */
	fun setInteractionsEnabled(enabled: Boolean) {
		if (this.interactionsEnabled != enabled) {
			this.interactionsEnabled = enabled
			notifyItemRangeChanged(0, itemCount, "active_state")
		}
	}

	/**
	 * Updates the active VPN profile key and triggers item redraw if needed.
	 *
	 * @param profileKey Currently active VPN profile key or null
	 */
	fun updateActiveVpnProfileKey(profileKey: String?) {
		this.activeVpnProfileKey = profileKey
		notifyItemRangeChanged(0, itemCount, "active_state")
	}

	/**
	 * Updates the cached hostnames list for resolving human-readable labels.
	 *
	 * @param hostnames List of DnsHostname entries
	 */
	fun updateHostnames(hostnames: List<DnsHostname>) {
		this.hostnames = hostnames
		notifyItemRangeChanged(0, itemCount, "hostname_labels")
	}

	/**
	 * Swaps two items in the list for drag-and-drop reordering.
	 *
	 * @param fromPos Starting item index
	 * @param toPos Destination item index
	 */
	fun moveItem(fromPos: Int, toPos: Int) {
		val mutableList = currentList.toMutableList()
		Collections.swap(mutableList, fromPos, toPos)
		submitList(mutableList)
	}

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
		val view =
			LayoutInflater.from(parent.context).inflate(R.layout.item_vpn_profile, parent, false)
		return ViewHolder(view)
	}

	override fun onBindViewHolder(holder: ViewHolder, position: Int) {
		onBindViewHolder(holder, position, emptyList())
	}

	override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: List<Any>) {
		val item = getItem(position)
		val context = holder.itemView.context
		val isActive = (item.toOverrideKey() == activeVpnProfileKey)

		if (payloads.isEmpty() || payloads.contains("active_state") || payloads.contains("hostname_labels")) {
			val meta = getAppMeta(context, item.packageName)

			holder.ivAppIcon.setImageDrawable(meta.icon)

			if (item.addressFilter.isNullOrBlank()) {
				holder.tvProfileName.text = meta.label
			} else {
				holder.tvProfileName.text =
					context.getString(
						R.string.vpn_profile_name_with_filter,
						meta.label,
						item.addressFilter
					)
			}

			val hostnameLabel =
				hostnames.find { it.hostname == item.targetHostname }?.getDisplayName()
			val baseHostString = hostnameLabel ?: item.targetHostname
			?: context.getString(R.string.default_dns_label)

			if (item.isBypassMode()) {
				holder.tvProfileLabel.text = context.getString(R.string.vpn_profile_bypass_label)
			} else if (item.isEnabled) {
				holder.tvProfileLabel.text = baseHostString
			} else if (item.targetMode == Constants.DNS_MODE_OFF) {
				holder.tvProfileLabel.text = context.getString(
					R.string.off_profile_format,
					context.getString(R.string.mode_disabled)
				)
			} else {
				holder.tvProfileLabel.text =
					context.getString(R.string.off_profile_format, baseHostString)
			}

			if (item.isEnabled || item.isBypassMode() || isActive) {
				holder.card.setCardBackgroundColor(colors.colorSurfaceContainer)
				holder.card.cardElevation = if (isActive) {
					2 * context.resources.displayMetrics.density
				} else {
					0f
				}
			} else {
				holder.card.setCardBackgroundColor(colors.colorSurface)
				holder.card.cardElevation = 0f
			}

			updateCardStroke(holder, item, isActive, holder.infoContainer.hasFocus())

			holder.card.isEnabled = interactionsEnabled
			holder.infoContainer.isClickable = false
			holder.infoContainer.isFocusable = interactionsEnabled
			holder.infoContainer.isFocusableInTouchMode = false
			holder.btnEdit.isEnabled = interactionsEnabled
			holder.btnDelete.isEnabled = interactionsEnabled

			val toggleListener = View.OnClickListener {
				if (interactionsEnabled) {
					onToggleClick(item)
				}
			}

			holder.card.setOnClickListener(toggleListener)

			holder.infoContainer.setOnFocusChangeListener { view, hasFocus ->
				updateCardStroke(holder, item, isActive, hasFocus)
				MotionUtils.animateFocusEffect(view, hasFocus)
			}

			holder.infoContainer.setOnKeyListener { _, keyCode, event ->
				if (interactionsEnabled &&
					event.action == android.view.KeyEvent.ACTION_UP &&
					(keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || keyCode == android.view.KeyEvent.KEYCODE_ENTER)
				) {
					toggleListener.onClick(holder.card)
					true
				} else {
					false
				}
			}

			holder.btnEdit.setOnClickListener {
				if (interactionsEnabled) {
					onEditClick(item)
				}
			}
			holder.btnDelete.setOnClickListener {
				if (interactionsEnabled) {
					onDeleteClick(item)
				}
			}
		}
	}

	class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
		val card: MaterialCardView = view as MaterialCardView
		val infoContainer: View = view.findViewById(R.id.vpnProfileInfoContainer)
		val ivAppIcon: ImageView = view.findViewById(R.id.ivVpnAppIcon)
		val tvProfileName: TextView = view.findViewById(R.id.tvVpnProfileName)
		val tvProfileLabel: TextView = view.findViewById(R.id.tvVpnProfileLabel)
		val btnEdit: View = view.findViewById(R.id.btnEditVpnProfile)
		val btnDelete: View = view.findViewById(R.id.btnDeleteVpnProfile)
	}

	private fun getAppMeta(context: Context, packageName: String): AppMeta {
		return appMetaCache.getOrPut(packageName) {
			try {
				val pm = context.packageManager
				val appInfo = pm.getApplicationInfo(packageName, 0)
				val label = pm.getApplicationLabel(appInfo).toString()
				val icon = pm.getApplicationIcon(appInfo)
				AppMeta(label, icon)
			} catch (_: Exception) {
				val defaultIcon = ContextCompat.getDrawable(context, R.drawable.ic_qs_dns)
				AppMeta(packageName, defaultIcon)
			}
		}
	}

	private fun updateCardStroke(
		holder: ViewHolder,
		item: VpnProfile,
		isActive: Boolean,
		hasFocus: Boolean
	) {
		val context = holder.itemView.context
		if (isActive || hasFocus) {
			holder.card.strokeColor = colors.colorPrimary
			holder.card.strokeWidth = (2 * context.resources.displayMetrics.density).toInt()
		} else if (item.isEnabled || item.isBypassMode()) {
			holder.card.strokeColor = colors.colorOutlineVariant
			holder.card.strokeWidth = (1 * context.resources.displayMetrics.density).toInt()
		} else {
			holder.card.strokeWidth = 0
		}
	}
}

class VpnProfileDiffCallback : DiffUtil.ItemCallback<VpnProfile>() {
	override fun areItemsTheSame(oldItem: VpnProfile, newItem: VpnProfile): Boolean {
		return oldItem.packageName == newItem.packageName && oldItem.addressFilter == newItem.addressFilter
	}

	override fun areContentsTheSame(oldItem: VpnProfile, newItem: VpnProfile): Boolean {
		return oldItem == newItem
	}
}
