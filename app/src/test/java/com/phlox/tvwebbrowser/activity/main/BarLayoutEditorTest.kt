package com.phlox.tvwebbrowser.activity.main

import com.phlox.tvwebbrowser.activity.main.BarLayoutEditor.Row
import com.phlox.tvwebbrowser.activity.main.BarLayoutEditor.Section
import com.phlox.tvwebbrowser.browser.BarLayout
import com.phlox.tvwebbrowser.browser.BrowserAction
import com.phlox.tvwebbrowser.browser.BrowserAction.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BarLayoutEditorTest {
    /** Keeps the text as Config.barLayout does */
    private class FakeStore : BarLayoutEditor.Store {
        var text: String? = null
        var writes = 0
        override var layout: BarLayout
            get() = BarLayout.decode(text)
            set(value) {
                text = BarLayout.textOf(value)
                writes++
            }
    }

    private val store = FakeStore()
    private var rows: List<Row> = emptyList()
    private val editor = BarLayoutEditor(store, object : BarLayoutEditor.Host {
        override fun render(rows: List<Row>) {
            this@BarLayoutEditorTest.rows = rows
        }
    }).also { it.start() }

    private fun items(section: Section) = rows.filterIsInstance<Row.Item>().filter { it.section == section }.map { it.action }

    @Test
    fun theRowsShowTheSectionsInOrder() {
        assertEquals(Row.CloseButton(true), rows.first())
        assertEquals(listOf(Section.START, Section.END, Section.MENU, Section.HIDDEN),
            rows.filterIsInstance<Row.Header>().map { it.section })
        assertEquals(Row.Header(Section.START, 7), rows[1])
        assertEquals(BarLayout.DEFAULT.start, items(Section.START))
        assertEquals(BarLayout.DEFAULT.end, items(Section.END))
        assertEquals(BarLayout.DEFAULT.menu, items(Section.MENU))
        //not shown: what can be placed and is nowhere, in the order of the actions
        val hidden = items(Section.HIDDEN)
        assertTrue(PAGE_UP in hidden && CLOSE_TAB in hidden && PLAY_PAUSE in hidden)
        assertFalse(STOP_LOADING in hidden || SITE_SETTINGS in hidden || VOICE_SEARCH in hidden || CLOSE_APP in hidden ||
            CLICK in hidden)
        assertEquals(hidden.sortedBy { it.ordinal }, hidden)
        assertEquals(rows.size, rows.map { it.id }.toSet().size)
    }

    @Test
    fun aPickedRowMovesWithinItsSectionThenIntoTheNext() {
        editor.pick(REFRESH_PAGE)
        assertTrue(items(Section.START).let { REFRESH_PAGE in it } && rows.any { it is Row.Item && it.picked })
        assertTrue(editor.move(down = true))
        //the first of the buttons after the address
        assertEquals(listOf(NAVIGATE_BACK, NAVIGATE_FORWARD), editor.layout.start)
        assertEquals(REFRESH_PAGE, editor.layout.end.first())
        assertTrue(editor.move(down = false))
        //back at the end of the section above
        assertEquals(listOf(NAVIGATE_BACK, NAVIGATE_FORWARD, REFRESH_PAGE), editor.layout.start)
        assertTrue(editor.move(down = false))
        assertEquals(listOf(NAVIGATE_BACK, REFRESH_PAGE, NAVIGATE_FORWARD), editor.layout.start)
        editor.drop()
        assertNull(editor.picked)
        assertFalse(editor.move(down = true))
    }

    /** Actions without an icon pass the sections of the bar by */
    @Test
    fun theBarTakesOnlyButtons() {
        editor.moveTo(PAGE_UP, Section.MENU)
        editor.pick(PAGE_UP)
        val menu = editor.layout.menu
        repeat(menu.size - 1) { assertTrue(editor.move(down = false)) }
        assertEquals(PAGE_UP, editor.layout.menu.first())
        //past the top of the menu: no section above takes it
        assertFalse(editor.move(down = false))
        assertFalse(editor.accepts(Section.START, PAGE_UP))
    }

    /** The bar is full: actions from elsewhere pass it by, its own buttons still move between its groups */
    @Test
    fun aFullBarTakesNoMoreButtons() {
        editor.moveTo(HISTORY, Section.END)
        editor.moveTo(NAVIGATE_HOME, Section.START)
        assertEquals(BarLayout.MAX_BAR_BUTTONS, editor.layout.start.size + editor.layout.end.size)
        assertFalse(editor.accepts(Section.END, SETTINGS))
        assertTrue(editor.accepts(Section.START, HISTORY))
        editor.pick(SETTINGS)
        repeat(20) { editor.move(down = false) }
        assertEquals(SETTINGS, editor.layout.menu.first())
        assertEquals(Row.Header(Section.START, 9), rows[1])
    }

    @Test
    fun settingsAreNeverHidden() {
        assertFalse(editor.accepts(Section.HIDDEN, SETTINGS))
        editor.moveTo(SETTINGS, Section.HIDDEN)
        assertTrue(SETTINGS in editor.layout.menu)
        editor.moveTo(SEND_TO_TV, Section.HIDDEN)
        editor.pick(SETTINGS)
        repeat(30) { editor.move(down = true) }
        assertEquals(SETTINGS, editor.layout.menu.last())
    }

    /** Without the close button Close app is a row of ⋮, so it does not vanish */
    @Test
    fun theCloseButtonGoesToTheMenu() {
        editor.toggleCloseButton()
        assertEquals(Row.CloseButton(false), rows.first())
        assertEquals(CLOSE_APP, editor.layout.menu.last())
        editor.moveTo(CLOSE_APP, Section.START)
        assertEquals(CLOSE_APP, editor.layout.start.last())
        editor.toggleCloseButton()
        assertTrue(editor.layout.closeButton)
        assertFalse(CLOSE_APP in editor.layout.start + editor.layout.end + editor.layout.menu)
        assertFalse(CLOSE_APP in items(Section.HIDDEN))
    }

    /** The default is kept as nothing: back to it by moves or by Reset */
    @Test
    fun theDefaultIsKeptAsNothing() {
        editor.moveTo(HISTORY, Section.END)
        assertTrue(store.text != null)
        editor.moveTo(HISTORY, Section.MENU)
        editor.pick(HISTORY)
        //back to its place: after Find in page
        while (editor.layout.menu.indexOf(HISTORY) > BarLayout.DEFAULT.menu.indexOf(HISTORY)) editor.move(down = false)
        assertEquals(BarLayout.DEFAULT, editor.layout)
        assertNull(store.text)
        editor.moveTo(INCOGNITO, Section.HIDDEN)
        editor.reset()
        assertNull(store.text)
        assertEquals(BarLayout.DEFAULT, editor.layout)
    }

    /** Whatever the user does, the layout is one the bar shows as it is: nothing jumps or vanishes when kept */
    @Test
    fun everyLayoutIsKeptAsItIs() {
        val random = Random(42)
        repeat(3000) {
            val action = BrowserAction.entries.filter { BarLayout.canBePlaced(it) }.random(random)
            when (random.nextInt(6)) {
                0 -> editor.toggleCloseButton()
                1 -> editor.moveTo(action, Section.entries.random(random))
                2 -> if (rows.any { it is Row.Item && it.action == action }) editor.pick(action)
                else -> editor.move(down = random.nextBoolean())
            }
            assertEquals(editor.layout.normalized(), editor.layout)
            assertEquals(editor.layout, store.layout)
            assertEquals(rows.size, rows.map { it.id }.toSet().size)
        }
    }
}
