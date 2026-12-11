package com.phlox.tvwebbrowser.activity.main.view

import android.content.Context
import android.content.DialogInterface
import android.util.TypedValue
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.utils.themeColor

/**
 * The question before a download a page started (see `DownloadConfirmation`): the [message] (the file, its size and
 * site, the warning for apps) and Don't ask again, which counts only with Download, so Cancel never turns the
 * question off. [onDownload] gets whether it was checked; [onDismiss] comes after either button and after Back.
 */
object DownloadConfirmDialog {
    fun show(context: Context, message: String, onDownload: (dontAskAgain: Boolean) -> Unit,
             onDismiss: DialogInterface.OnDismissListener): AlertDialog {
        val builder = AlertDialog.Builder(context)
        val ctx = builder.context
        val metrics = ctx.resources.displayMetrics
        fun dp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, metrics).toInt()
        val padding = TypedValue().let {
            ctx.theme.resolveAttribute(androidx.appcompat.R.attr.dialogPreferredPadding, it, true)
            TypedValue.complexToDimensionPixelSize(it.data, metrics)
        }
        //the platform style of the box (a text style in its place would drop the box)
        val dontAsk = CheckBox(ctx).apply {
            setText(R.string.download_confirm_dont_ask)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, ctx.resources.getDimension(R.dimen.text_size_body))
            setTextColor(ctx.themeColor(R.attr.tbColorDsInk))
            background = ContextCompat.getDrawable(ctx, R.drawable.ds_menu_row_bg)
            setPaddingRelative(dp(4f), dp(8f), dp(12f), dp(8f))
        }
        //where it comes back: the box turns off a setting
        val hint = TextView(ctx, null, 0, R.style.Widget_TVBro_Text_Caption).apply {
            setText(R.string.download_confirm_dont_ask_hint)
            setTextColor(ctx.themeColor(R.attr.tbColorDsInkFaint))
            setPaddingRelative(dp(4f), 0, 0, 0)
        }
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(padding - dp(4f), dp(4f), padding, 0)
            addView(dontAsk, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(hint)
        }
        return builder
            .setTitle(R.string.download_confirm_title)
            .setMessage(message)
            .setView(content)
            .setPositiveButton(R.string.download) { _, _ -> onDownload(dontAsk.isChecked) }
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener(onDismiss)
            .show()
    }
}
