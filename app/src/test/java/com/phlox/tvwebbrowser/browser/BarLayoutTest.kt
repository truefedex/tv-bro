package com.phlox.tvwebbrowser.browser

import com.phlox.tvwebbrowser.browser.BrowserAction.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarLayoutTest {
    @Test
    fun theDefaultIsTheBarAsItWas() {
        assertTrue(BarLayout.DEFAULT.closeButton)
        assertEquals(listOf(NAVIGATE_BACK, NAVIGATE_FORWARD, REFRESH_PAGE), BarLayout.DEFAULT.start)
        assertEquals(listOf(PAGE_VIDEOS, BOOKMARKS, DOWNLOADS, INCOGNITO), BarLayout.DEFAULT.end)
        assertEquals(listOf(NAVIGATE_HOME, NEW_TAB, BOOKMARK_PAGE, FIND_IN_PAGE, DIRECT_NAVIGATION, HISTORY,
            CLEAR_BROWSING_DATA, SEND_TO_TV, SETTINGS, SWITCH_PROFILE), BarLayout.DEFAULT.menu)
        assertEquals(BarLayout.DEFAULT, BarLayout.DEFAULT.normalized())
    }

    /** Nothing kept: the default of this version applies (a later version may change it) */
    @Test
    fun noTextIsTheDefault() {
        assertEquals(BarLayout.DEFAULT, BarLayout.decode(null))
        assertEquals(BarLayout.DEFAULT, BarLayout.decode(""))
        assertEquals(BarLayout.DEFAULT, BarLayout.decode("garbage"))
        assertEquals(BarLayout.DEFAULT, BarLayout.decode("v=99\nstart=home"))
    }

    @Test
    fun aLayoutComesBackAsItWasKept() {
        val layout = BarLayout(closeButton = false, start = listOf(NAVIGATE_HOME, CLOSE_APP),
            end = listOf(HISTORY, BOOKMARKS), menu = listOf(PAGE_UP, SETTINGS, DOWNLOADS))
        assertEquals(layout, BarLayout.decode(layout.encode()))
    }

    @Test
    fun anActionIsInOnePlace() {
        val layout = BarLayout(closeButton = true, start = listOf(NAVIGATE_BACK, CLOSE_APP, NAVIGATE_BACK),
            end = listOf(NAVIGATE_BACK, HISTORY), menu = listOf(HISTORY, SETTINGS, CLOSE_APP)).normalized()
        assertEquals(listOf(NAVIGATE_BACK), layout.start)
        assertEquals(listOf(HISTORY), layout.end)
        assertEquals(listOf(SETTINGS), layout.menu)
    }

    /** Buttons need icons; Stop, the site button and the mic are not placed; ids this version does not know go */
    @Test
    fun onlyActionsThatFitArePlaced() {
        val text = "v=1\nclose=1\nstart=page_up,back,stop,site_settings\nend=voice_search,unknown,history\n" +
                "menu=next_tab,stop,settings"
        val layout = BarLayout.decode(text + "\nknown=" + BrowserAction.entries.joinToString(",") { it.id })
        assertEquals(listOf(NAVIGATE_BACK), layout.start)
        assertEquals(listOf(HISTORY), layout.end)
        assertEquals(listOf(NEXT_TAB, SETTINGS), layout.menu)
    }

    /** Settings, where the layout is changed, stay reachable */
    @Test
    fun settingsAreAlwaysSomewhere() {
        assertEquals(listOf(HISTORY, SETTINGS),
            BarLayout(true, emptyList(), emptyList(), listOf(HISTORY)).normalized().menu)
        assertEquals(listOf(HISTORY), BarLayout(true, listOf(SETTINGS), emptyList(), listOf(HISTORY)).normalized().menu)
    }

    /** The address keeps its room */
    @Test
    fun theBarHasAtMostNineButtons() {
        val buttons = BrowserAction.entries.filter { BarLayout.canBeButton(it) && it != CLOSE_APP }
        assertTrue(buttons.size > BarLayout.MAX_BAR_BUTTONS)
        val layout = BarLayout(true, buttons.take(6), buttons.drop(6), emptyList()).normalized()
        assertEquals(6, layout.start.size)
        assertEquals(BarLayout.MAX_BAR_BUTTONS - 6, layout.end.size)
        assertEquals(9, BarLayout.MAX_BAR_BUTTONS)
    }

    /** An action a later version adds goes where its default has it, also for users who changed the layout */
    @Test
    fun actionsAddedSinceGoWhereTheDefaultHasThem() {
        val kept = BarLayout(true, listOf(NAVIGATE_HOME), listOf(BOOKMARKS), listOf(SETTINGS)).encode()
        //as if HISTORY and INCOGNITO came after the layout was kept
        val older = kept.lines().joinToString("\n") { line ->
            if (line.startsWith("known=")) "known=" + line.removePrefix("known=").split(',')
                .filter { it != "history" && it != "incognito" }.joinToString(",") else line
        }
        val layout = BarLayout.decode(older)
        assertEquals(listOf(BOOKMARKS, INCOGNITO), layout.end)
        assertEquals(listOf(SETTINGS, HISTORY), layout.menu)
        //an action the user took away stays away
        assertFalse(INCOGNITO in BarLayout.decode(kept).end)
    }
}
