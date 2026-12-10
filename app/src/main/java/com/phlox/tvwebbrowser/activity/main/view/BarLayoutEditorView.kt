package com.phlox.tvwebbrowser.activity.main.view

import android.content.Context
import android.util.AttributeSet
import android.view.FocusFinder
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.activity.main.BarLayoutEditor
import com.phlox.tvwebbrowser.activity.main.BarLayoutEditor.Row
import com.phlox.tvwebbrowser.activity.main.BarLayoutEditor.Section
import com.phlox.tvwebbrowser.browser.BarLayout
import com.phlox.tvwebbrowser.browser.BrowserAction
import com.phlox.tvwebbrowser.databinding.ViewBarLayoutEditorBinding
import com.phlox.tvwebbrowser.utils.themeColor

/**
 * The editor of the TV bar and its ⋮ menu ([BarLayoutEditor]), over the settings: the bar as it will show, then the
 * close button and the actions in their sections. OK on an action opens its menu (move it with the D-pad, or to
 * another section); a picked action moves with Up and Down, OK or Back puts it down. Each change is kept at once.
 * Back closes the editor; the bar of the browser takes the layout when it opens or the settings close.
 */
class BarLayoutEditorView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    /** What the editor needs from the shell: the actions as the bar shows them */
    interface Callback {
        fun titleOf(action: BrowserAction): String
        fun iconOf(action: BrowserAction): Int
        fun isAvailable(action: BrowserAction): Boolean
        /** The address the bar shows now, for the bar shown in the editor */
        val address: String
        fun confirm(title: String?, message: String, positive: String, onResult: (Boolean) -> Unit)
    }

    private val vb: ViewBarLayoutEditorBinding
    private lateinit var editor: BarLayoutEditor
    private lateinit var popupMenu: PopupMenuView
    private lateinit var callback: Callback
    private var onClosed: (() -> Unit)? = null
    private val adapter = RowsAdapter()

    val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (editor.picked != null) editor.drop() else hide()
        }
    }

    val isOpen: Boolean get() = isVisible

    init {
        orientation = VERTICAL
        visibility = GONE
        //clicks and the cursor do not reach the settings under it
        isClickable = true
        setBackgroundColor(context.themeColor(R.attr.tbColorDsBgChrome))
        vb = ViewBarLayoutEditorBinding.inflate(LayoutInflater.from(context), this)
        vb.ibBack.setOnClickListener { hide() }
        vb.btnReset.setOnClickListener {
            callback.confirm(null, context.getString(R.string.bar_layout_reset_message),
                context.getString(R.string.bar_layout_reset)) { yes ->
                if (yes) editor.reset()
            }
        }
        //the bar shown here has the ids of the bar of the browser: it keeps no state of its own
        vb.vPreview.isSaveFromParentEnabled = false
        vb.rvRows.layoutManager = LinearLayoutManager(context)
        //rows are moved and changed in place, so the focused one keeps its view (and the focus)
        vb.rvRows.itemAnimator = null
        vb.rvRows.adapter = adapter
    }

    fun attach(popupMenu: PopupMenuView, store: BarLayoutEditor.Store, callback: Callback) {
        this.popupMenu = popupMenu
        this.callback = callback
        editor = BarLayoutEditor(store, object : BarLayoutEditor.Host {
            override fun render(rows: List<Row>) = this@BarLayoutEditorView.render(rows)
        })
    }

    /** Opens the editor; [onClosed] gives the focus back when the user closes it */
    fun show(onClosed: () -> Unit) {
        if (isOpen) return
        this.onClosed = onClosed
        visibility = VISIBLE
        backCallback.isEnabled = true
        vb.vPreview.setAddressBoxText(callback.address)
        editor.start()
        vb.rvRows.scrollToPosition(0)
        vb.rvRows.post { vb.rvRows.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus() }
    }

    /** @param giveFocusBack false when the settings close with it */
    fun hide(giveFocusBack: Boolean = true) {
        if (!isOpen) return
        popupMenu.hide()
        editor.drop()
        visibility = GONE
        backCallback.isEnabled = false
        val onClosed = onClosed
        this.onClosed = null
        if (giveFocusBack) onClosed?.invoke()
    }

    /** The focus stays in the editor (the settings and the bar of the browser are under it) */
    override fun focusSearch(focused: View?, direction: Int): View? {
        if (!isOpen) return super.focusSearch(focused, direction)
        return FocusFinder.getInstance().findNextFocus(this, focused, direction) ?: focused
    }

    private fun render(rows: List<Row>) {
        //the changes go to the list at once (not in the background), so keys held down move the row it shows
        val old = adapter.rows
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = rows.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int) =
                old[oldItemPosition].id == rows[newItemPosition].id
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int) =
                old[oldItemPosition] == rows[newItemPosition]
        })
        adapter.rows = rows
        diff.dispatchUpdatesTo(adapter)
        vb.vPreview.setLayout(editor.layout, callback::iconOf, callback::titleOf, callback::isAvailable)
        val picked = rows.indexOfFirst { it is Row.Item && it.picked }
        if (picked >= 0) {
            //the row and the title of its section stay in view
            vb.rvRows.scrollToPosition(picked)
            if (picked > 0 && rows[picked - 1] is Row.Header) vb.rvRows.scrollToPosition(picked - 1)
        }
    }

    private fun titleOf(section: Section): String = context.getString(when (section) {
        Section.START -> R.string.bar_layout_start
        Section.END -> R.string.bar_layout_end
        Section.MENU -> R.string.bar_layout_menu
        Section.HIDDEN -> R.string.bar_layout_hidden
    })

    /** The menu of an action: move it with the D-pad, or to the end of another section */
    private fun showMenu(anchor: View, action: BrowserAction) {
        val current = editor.sectionOf(action)
        val items = arrayListOf(PopupMenuView.Item(R.drawable.ic_move_vertical, context.getString(R.string.bar_layout_move)) {
            editor.pick(action)
        })
        for (section in Section.entries) {
            items += PopupMenuView.Item(R.drawable.ic_check, titleOf(section),
                enabled = section == current || editor.accepts(section, action), checked = section == current) {
                editor.moveTo(action, section)
            }
        }
        popupMenu.show(anchor, items, alignEnd = true, width = R.dimen.ds_settings_menu_width, activateAnchor = true)
    }

    private inner class RowsAdapter : RecyclerView.Adapter<Holder>() {
        var rows: List<Row> = emptyList()
        /** Ids of the rows that do not change while they move */
        private val ids = HashMap<String, Long>()

        init {
            setHasStableIds(true)
        }

        override fun getItemCount() = rows.size

        override fun getItemId(position: Int): Long = ids.getOrPut(rows[position].id) { ids.size.toLong() }

        override fun getItemViewType(position: Int): Int = when (rows[position]) {
            is Row.CloseButton -> 0
            is Row.Header -> 1
            is Row.Empty -> 2
            is Row.Item -> 3
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                0 -> CloseHolder(inflater.inflate(R.layout.view_settings_row_toggle, parent, false))
                1 -> HeaderHolder(inflater.inflate(R.layout.view_bar_layout_header, parent, false))
                2 -> Holder(inflater.inflate(R.layout.view_bar_layout_empty, parent, false))
                else -> ItemHolder(inflater.inflate(R.layout.view_bar_layout_item, parent, false))
            }
        }

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(rows[position])
    }

    private open inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
        open fun bind(row: Row) {}
    }

    private inner class CloseHolder(view: View) : Holder(view) {
        private val swValue: SwitchCompat = view.findViewById(R.id.swValue)

        init {
            view.findViewById<TextView>(R.id.tvTitle).setText(R.string.bar_layout_close_button)
            view.findViewById<TextView>(R.id.tvSummary).apply {
                setText(R.string.bar_layout_close_button_summary)
                isVisible = true
            }
            view.setOnClickListener { editor.toggleCloseButton() }
        }

        override fun bind(row: Row) {
            swValue.isChecked = (row as Row.CloseButton).on
        }
    }

    private inner class HeaderHolder(view: View) : Holder(view) {
        private val tvTitle: TextView = view.findViewById(R.id.tvTitle)
        private val tvCount: TextView = view.findViewById(R.id.tvCount)

        override fun bind(row: Row) {
            row as Row.Header
            tvTitle.text = titleOf(row.section)
            tvCount.isVisible = row.buttons != null
            if (row.buttons != null) {
                tvCount.text = context.getString(R.string.bar_layout_buttons, row.buttons, BarLayout.MAX_BAR_BUTTONS)
            }
        }
    }

    private inner class ItemHolder(view: View) : Holder(view) {
        private val ivIcon: ImageView = view.findViewById(R.id.ivIcon)
        private val tvTitle: TextView = view.findViewById(R.id.tvTitle)
        private val tvSummary: TextView = view.findViewById(R.id.tvSummary)
        private val ivMove: ImageView = view.findViewById(R.id.ivMove)
        private val background = view.background
        private var action: BrowserAction? = null

        init {
            view.setOnClickListener {
                val action = action ?: return@setOnClickListener
                if (editor.picked == action) {
                    editor.drop()
                } else {
                    //a click of a mouse on another row: the picked one is put down
                    editor.drop()
                    showMenu(view, action)
                }
            }
            //a picked row moves with Up and Down and stays in its column
            view.setOnKeyListener { _, keyCode, event ->
                if (action == null || editor.picked != action) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (event.action == KeyEvent.ACTION_DOWN) editor.move(down = keyCode == KeyEvent.KEYCODE_DPAD_DOWN)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                    else -> false
                }
            }
        }

        override fun bind(row: Row) {
            row as Row.Item
            action = row.action
            val icon = callback.iconOf(row.action)
            ivIcon.setImageResource(icon)
            ivIcon.visibility = if (icon != 0) View.VISIBLE else View.INVISIBLE
            tvTitle.text = callback.titleOf(row.action)
            val summary = when {
                row.picked -> context.getString(R.string.bar_layout_moving)
                !callback.isAvailable(row.action) -> context.getString(R.string.bar_layout_unavailable)
                else -> null
            }
            tvSummary.text = summary
            tvSummary.isVisible = summary != null
            ivMove.isVisible = row.picked
            itemView.background = if (row.picked) context.getDrawable(R.drawable.ds_bar_layout_picked_bg) else background
        }
    }
}
