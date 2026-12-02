package com.ericlowry.dnstoggle.ui.adapter

import android.graphics.Canvas
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.ericlowry.dnstoggle.util.MotionUtils

/**
 * Base ItemTouchHelper.SimpleCallback that centralizes springy drag constraint animations and no-op swiping.
 */
abstract class BaseReorderTouchHelperCallback :
	ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {

	override fun onChildDraw(
		c: Canvas,
		recyclerView: RecyclerView,
		viewHolder: RecyclerView.ViewHolder,
		dX: Float,
		dY: Float,
		actionState: Int,
		isCurrentlyActive: Boolean
	) {
		val springyDy = MotionUtils.applySpringyDragConstraints(dY, recyclerView, viewHolder)

		super.onChildDraw(
			c,
			recyclerView,
			viewHolder,
			dX,
			springyDy,
			actionState,
			isCurrentlyActive
		)
	}

	override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}
}
