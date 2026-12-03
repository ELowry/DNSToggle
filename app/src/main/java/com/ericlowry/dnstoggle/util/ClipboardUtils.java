package com.ericlowry.dnstoggle.util;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

/**
 * Utility for performing clipboard operations via Android ClipboardManager.
 * Bypasses Kotlin property syntax inspection for setPrimaryClip.
 */
public final class ClipboardUtils {
	private ClipboardUtils() {
	}

	/**
	 * Copies plain text to the system clipboard.
	 *
	 * @param context Application or Activity context
	 * @param label   Human-readable label for the clip
	 * @param text    Plain text content to copy
	 */
	public static void copyToClipboard(Context context, String label, String text) {
		ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
		if (clipboard != null) {
			clipboard.setPrimaryClip(ClipData.newPlainText(label, text));
		}
	}
}
