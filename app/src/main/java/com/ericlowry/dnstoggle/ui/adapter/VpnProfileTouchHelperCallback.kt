package com.ericlowry.dnstoggle.ui.adapter

import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.ericlowry.dnstoggle.data.DnsViewModel

/**
 * Handles drag-and-drop reordering interactions for the per-app VPN profiles list.
 */
class VpnProfileTouchHelperCallback(
	private val adapter: VpnProfilesAdapter,
	private val viewModel: DnsViewModel
) : BaseReorderTouchHelperCallback() {

	var isDragEnabled: Boolean = true

	override fun isLongPressDragEnabled(): Boolean {
		return isDragEnabled && adapter.itemCount > 1
	}

	override fun onMove(
		recyclerView: RecyclerView,
		viewHolder: RecyclerView.ViewHolder,
		target: RecyclerView.ViewHolder
	): Boolean {
		val fromPos = viewHolder.bindingAdapterPosition
		val toPos = target.bindingAdapterPosition
		adapter.moveItem(fromPos, toPos)
		return true
	}

	override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
		super.onSelectedChanged(viewHolder, actionState)
		if (actionState == ItemTouchHelper.ACTION_STATE_IDLE) {
			val currentList = adapter.currentList
			viewModel.vpnProfiles.value?.let { original ->
				if (currentList != original.toList()) {
					viewModel.updateVpnProfileOrder(currentList)
				}
			}
		}
	}
}
