package com.phlox.tvwebbrowser.browser

import com.phlox.tvwebbrowser.browser.BrowserAction.*

/**
 * What the TV bar and its ⋮ menu show: a fixed skeleton (the close button, a group of buttons, the address with
 * the site button and the mic, a group of buttons ending with ⋮) whose groups and menu hold [BrowserAction]s in
 * the user's order. An action is in one place at most; an action in none is not shown (keys may still run it).
 *
 * @param closeButton the close button stands apart at the start of the bar; without it Close app can be placed
 *   like any other action
 * @param start the buttons of the group before the address
 * @param end the buttons of the group after the address, before ⋮ (always there: it is the way to everything else)
 * @param menu the rows of the ⋮ menu
 */
data class BarLayout(
    val closeButton: Boolean,
    val start: List<BrowserAction>,
    val end: List<BrowserAction>,
    val menu: List<BrowserAction>
) {
    /** Where an action is */
    enum class Place { CLOSE_BUTTON, START, END, MENU }

    fun placeOf(action: BrowserAction): Place? = when {
        closeButton && action == CLOSE_APP -> Place.CLOSE_BUTTON
        action in start -> Place.START
        action in end -> Place.END
        action in menu -> Place.MENU
        else -> null
    }

    /**
     * The layout as it can be shown: known actions in one place each (the first one), buttons only of actions
     * that can be buttons and at most [MAX_BAR_BUTTONS], Settings somewhere (⋮ at the end), as the way back to
     * the layout
     */
    fun normalized(): BarLayout {
        val seen = HashSet<BrowserAction>()
        if (closeButton) seen += CLOSE_APP
        fun clean(actions: List<BrowserAction>, buttons: Boolean) = actions.filter {
            (!buttons || canBeButton(it)) && canBePlaced(it) && seen.add(it)
        }
        val start = clean(start, buttons = true).take(MAX_BAR_BUTTONS)
        val end = clean(end, buttons = true).take(MAX_BAR_BUTTONS - start.size)
        var menu = clean(menu, buttons = false)
        if (SETTINGS !in seen) menu = menu + SETTINGS
        return BarLayout(closeButton, start, end, menu)
    }

    /**
     * The text kept in the settings; [KNOWN] lists the actions this version knew, so a later one puts the actions
     * added since where its default has them
     */
    fun encode(): String = listOf(
        "$VERSION_KEY=$VERSION",
        "$CLOSE_KEY=${if (closeButton) 1 else 0}",
        "$START_KEY=${start.joinToString(",") { it.id }}",
        "$END_KEY=${end.joinToString(",") { it.id }}",
        "$MENU_KEY=${menu.joinToString(",") { it.id }}",
        "$KNOWN=${BrowserAction.entries.joinToString(",") { it.id }}"
    ).joinToString("\n")

    companion object {
        /** The bar as it was before it could be changed */
        val DEFAULT = BarLayout(
            closeButton = true,
            start = listOf(NAVIGATE_BACK, NAVIGATE_FORWARD, REFRESH_PAGE),
            end = listOf(PAGE_VIDEOS, BOOKMARKS, DOWNLOADS, INCOGNITO),
            //the rows of older versions; the other actions are offered by the editor (not shown by default)
            menu = listOf(FIND_IN_PAGE, HISTORY, SEND_TO_TV, SETTINGS, SWITCH_PROFILE)
        )

        /**
         * The buttons of both groups together (without close and ⋮): the address keeps about 260dp of the 960dp
         * of a TV screen (a button is 56dp), the start of an address readable between the site button and the mic
         */
        const val MAX_BAR_BUTTONS = 9

        private const val VERSION = 1
        private const val VERSION_KEY = "v"
        private const val CLOSE_KEY = "close"
        private const val START_KEY = "start"
        private const val END_KEY = "end"
        private const val MENU_KEY = "menu"
        private const val KNOWN = "known"

        /**
         * Whether the [action] can be placed at all: Stop is Refresh while a page loads; the site button and the
         * mic are parts of the address; Click acts on the page the bar covers (a key only)
         */
        fun canBePlaced(action: BrowserAction): Boolean =
            action != STOP_LOADING && action != SITE_SETTINGS && action != VOICE_SEARCH && action != CLICK

        /** A button needs an icon; actions without one are rows of ⋮ (or keys) only */
        fun canBeButton(action: BrowserAction): Boolean = action.icon != 0 && canBePlaced(action)

        /**
         * The text to keep for the [layout]: none for the default, so a user who comes back to it gets the defaults of
         * later versions
         */
        fun textOf(layout: BarLayout): String? = layout.normalized().let { if (it == DEFAULT) null else it.encode() }

        /**
         * The layout of the [text] kept in the settings, normalized; [DEFAULT] for none (the user never changed
         * it: the default of each version applies) or one that can not be read
         */
        fun decode(text: String?): BarLayout {
            if (text.isNullOrBlank()) return DEFAULT
            val values = text.lines().mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
            }.toMap()
            if (values[VERSION_KEY]?.toIntOrNull() != VERSION) return DEFAULT
            fun actions(key: String) = values[key].orEmpty().split(',').mapNotNull { BrowserAction.ofId(it.trim()) }
            val known = values[KNOWN].orEmpty().split(',').map { it.trim() }.toSet()
            var layout = BarLayout(values[CLOSE_KEY] != "0", actions(START_KEY), actions(END_KEY), actions(MENU_KEY))
            //actions added since it was kept go where the default has them, at the end
            for (action in BrowserAction.entries) {
                if (action.id in known) continue
                layout = when (DEFAULT.placeOf(action)) {
                    Place.START -> layout.copy(start = layout.start + action)
                    Place.END -> layout.copy(end = layout.end + action)
                    Place.MENU -> layout.copy(menu = layout.menu + action)
                    Place.CLOSE_BUTTON, null -> layout
                }
            }
            return layout.normalized()
        }
    }
}
