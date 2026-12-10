package com.phlox.tvwebbrowser.activity.main

import com.phlox.tvwebbrowser.browser.BarLayout
import com.phlox.tvwebbrowser.browser.BrowserAction

/**
 * What the editor of the TV bar and its ⋮ menu shows and does (no views): the [BarLayout] in sections (the buttons
 * before the address, those after it, the rows of ⋮, the actions not shown), a row picked up to be moved with the
 * D-pad across them. Each change is kept at once. Moves keep the layout as [BarLayout.normalized] would make it:
 * the bar gets no more than [BarLayout.MAX_BAR_BUTTONS] buttons, nor actions without an icon, and Settings are
 * never hidden.
 */
class BarLayoutEditor(private val store: Store, private val host: Host) {
    interface Store {
        /** The layout the bar shows; one equal to [BarLayout.DEFAULT] is kept as none (the default of each version) */
        var layout: BarLayout
    }

    interface Host {
        fun render(rows: List<Row>)
    }

    enum class Section { START, END, MENU, HIDDEN }

    sealed class Row {
        /** Stable: the view of a row stays with it (and the focus with the view) while rows move */
        abstract val id: String

        /** The close button at the start of the bar, on or off */
        data class CloseButton(val on: Boolean) : Row() {
            override val id get() = "close"
        }

        /** @param buttons the buttons of both groups of the bar, told once: on the first section of the bar */
        data class Header(val section: Section, val buttons: Int?) : Row() {
            override val id get() = "header_$section"
        }

        /** The place of a section that has nothing */
        data class Empty(val section: Section) : Row() {
            override val id get() = "empty_$section"
        }

        data class Item(val action: BrowserAction, val section: Section, val picked: Boolean) : Row() {
            override val id get() = action.id
        }
    }

    var layout: BarLayout = store.layout
        private set

    /** The action moved with the D-pad, null while none is */
    var picked: BrowserAction? = null
        private set

    /** Starts the editing of the layout kept now */
    fun start() {
        layout = store.layout
        picked = null
        render()
    }

    fun rows(): List<Row> {
        val buttons = layout.start.size + layout.end.size
        val rows = arrayListOf<Row>(Row.CloseButton(layout.closeButton))
        for (section in Section.entries) {
            rows += Row.Header(section, if (section == Section.START) buttons else null)
            val actions = actionsOf(section)
            if (actions.isEmpty()) rows += Row.Empty(section)
            actions.mapTo(rows) { Row.Item(it, section, it == picked) }
        }
        return rows
    }

    /** The actions of the [section] in their order; those not shown in the order of [BrowserAction] */
    fun actionsOf(section: Section): List<BrowserAction> = when (section) {
        Section.START -> layout.start
        Section.END -> layout.end
        Section.MENU -> layout.menu
        Section.HIDDEN -> BrowserAction.entries.filter {
            BarLayout.canBePlaced(it) && layout.placeOf(it) == null
        }
    }

    fun sectionOf(action: BrowserAction): Section = when (layout.placeOf(action)) {
        BarLayout.Place.START -> Section.START
        BarLayout.Place.END -> Section.END
        BarLayout.Place.MENU -> Section.MENU
        BarLayout.Place.CLOSE_BUTTON, null -> Section.HIDDEN
    }

    /** Whether the [action] can go to the [section] from where it is */
    fun accepts(section: Section, action: BrowserAction): Boolean {
        //the close button is a place of its own
        if (!BarLayout.canBePlaced(action) || (action == BrowserAction.CLOSE_APP && layout.closeButton)) return false
        val from = sectionOf(action)
        if (section == from) return false
        return when (section) {
            Section.START, Section.END -> BarLayout.canBeButton(action) && (isBar(from) ||
                    layout.start.size + layout.end.size < BarLayout.MAX_BAR_BUTTONS)
            Section.MENU -> true
            Section.HIDDEN -> action != BrowserAction.SETTINGS
        }
    }

    /**
     * The close button stands apart at the start of the bar, or not: Close app is then a row of ⋮ (it can be moved
     * like any other action)
     */
    fun toggleCloseButton() {
        layout = if (layout.closeButton) {
            layout.copy(closeButton = false, menu = layout.menu + BrowserAction.CLOSE_APP)
        } else {
            if (picked == BrowserAction.CLOSE_APP) picked = null
            layout.copy(closeButton = true, start = layout.start - BrowserAction.CLOSE_APP,
                end = layout.end - BrowserAction.CLOSE_APP, menu = layout.menu - BrowserAction.CLOSE_APP)
        }
        save()
    }

    /** The [action] is picked up: [move] moves it */
    fun pick(action: BrowserAction) {
        picked = action
        render()
    }

    /** The picked action is put down where it is */
    fun drop() {
        if (picked == null) return
        picked = null
        render()
    }

    /**
     * Moves the picked action a row down or up, into the next section that takes it at its edge (its start going
     * down, its end going up). The order of the actions not shown is theirs: going up from there goes to the end of
     * the section above that takes it.
     * @return false when it can go no further
     */
    fun move(down: Boolean): Boolean {
        val action = picked ?: return false
        val from = sectionOf(action)
        if (from != Section.HIDDEN) {
            val list = actionsOf(from)
            val i = list.indexOf(action)
            val j = if (down) i + 1 else i - 1
            if (j in list.indices) {
                val moved = list.toMutableList().apply { this[i] = this[j]; this[j] = action }
                layout = with(from, moved)
                save()
                return true
            }
        }
        val order = Section.entries
        val next = if (down) order.drop(order.indexOf(from) + 1) else order.take(order.indexOf(from)).reversed()
        val to = next.firstOrNull { accepts(it, action) } ?: return false
        place(action, to, atStart = down)
        save()
        return true
    }

    /** Moves the [action] to the end of the [section] (from the row menu) */
    fun moveTo(action: BrowserAction, section: Section) {
        if (!accepts(section, action)) return
        place(action, section, atStart = false)
        save()
    }

    /** The bar and the menu as they were before they could be changed */
    fun reset() {
        picked = null
        layout = BarLayout.DEFAULT
        save()
    }

    private fun place(action: BrowserAction, section: Section, atStart: Boolean) {
        var layout = layout.copy(start = layout.start - action, end = layout.end - action, menu = layout.menu - action)
        if (section != Section.HIDDEN) {
            val list = actionsOfLayout(layout, section)
            layout = with(section, if (atStart) listOf(action) + list else list + action, layout)
        }
        this.layout = layout
    }

    private fun actionsOfLayout(layout: BarLayout, section: Section) = when (section) {
        Section.START -> layout.start
        Section.END -> layout.end
        Section.MENU -> layout.menu
        Section.HIDDEN -> emptyList()
    }

    private fun with(section: Section, actions: List<BrowserAction>, layout: BarLayout = this.layout) =
        when (section) {
            Section.START -> layout.copy(start = actions)
            Section.END -> layout.copy(end = actions)
            Section.MENU -> layout.copy(menu = actions)
            Section.HIDDEN -> layout
        }

    private fun isBar(section: Section) = section == Section.START || section == Section.END

    private fun save() {
        store.layout = layout
        render()
    }

    private fun render() = host.render(rows())
}
