package com.phlox.tvwebbrowser.activity.main.view

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.room.Room
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.browser.BarLayout
import com.phlox.tvwebbrowser.browser.BrowserAction
import com.phlox.tvwebbrowser.singleton.AppDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The groups of the TV bar are built of the [BarLayout]; panels open under the button of their action, else ⋮ */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-xhdpi")
class ActionBarLayoutTest {
    private lateinit var db: AppDatabase
    private lateinit var activity: AppCompatActivity
    private lateinit var bar: ActionBar

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        AppDatabase.setInstanceForTests(db)
        activity = Robolectric.buildActivity(AppCompatActivity::class.java)
            .also { it.get().setTheme(R.style.AppTheme) }
            .setup().get()
        bar = ActionBar(activity)
        val root = LinearLayout(activity)
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 100))
        activity.setContentView(root)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private val navigation get() = bar.findViewById<ViewGroup>(R.id.llNavigation)
    private val functions get() = bar.findViewById<ViewGroup>(R.id.llFunctions)

    /** The default is the bar as it was: the same buttons in the same order, named as before */
    @Test
    fun theDefaultIsTheBarAsItWas() {
        bar.setLayout(BarLayout.DEFAULT) { true }
        assertEquals(listOf(BrowserAction.NAVIGATE_BACK, BrowserAction.NAVIGATE_FORWARD, BrowserAction.REFRESH_PAGE,
            BrowserAction.PAGE_VIDEOS, BrowserAction.BOOKMARKS, BrowserAction.DOWNLOADS, BrowserAction.INCOGNITO),
            bar.buttonActions)
        assertEquals(listOf(R.string.navigate_back, R.string.navigate_forward, R.string.refresh_page,
            R.string.videos_on_page, R.string.bookmarks, R.string.downloads, R.string.incognito_mode)
            .map { activity.getString(it) }, bar.buttonActions.map { bar.buttonOf(it)!!.contentDescription })
        //buttons and separators: 3 + 2 before the address, 4 + 3 and the one before ⋮, then ⋮ after it
        assertEquals(5, navigation.childCount)
        assertEquals(9, functions.childCount)
        assertSame(bar.moreButton, functions.getChildAt(functions.childCount - 1))
        assertTrue(bar.findViewById<View>(R.id.ibMenu).visibility == View.VISIBLE)
        bar.buttonActions.forEach { assertEquals(R.id.vTabs, bar.buttonOf(it)!!.nextFocusDownId) }
    }

    /** The kids profile has no downloads and no incognito mode: their buttons and separators are not there */
    @Test
    fun unavailableActionsHaveNoButtons() {
        bar.setLayout(BarLayout.DEFAULT) { it != BrowserAction.DOWNLOADS && it != BrowserAction.INCOGNITO }
        assertEquals(listOf(BrowserAction.PAGE_VIDEOS, BrowserAction.BOOKMARKS),
            bar.buttonActions.filter { bar.anchorOf(it).endAlignTo != null })
        assertEquals(5, functions.childCount)
    }

    @Test
    fun panelsOpenUnderTheirButtonsElseUnderMore() {
        bar.setLayout(BarLayout.DEFAULT.copy(start = listOf(BrowserAction.NAVIGATE_BACK, BrowserAction.BOOKMARKS),
            end = listOf(BrowserAction.PAGE_VIDEOS), menu = BarLayout.DEFAULT.menu + BrowserAction.DOWNLOADS)) { true }
        //before the address: its start under the button
        bar.anchorOf(BrowserAction.BOOKMARKS).let {
            assertSame(bar.buttonOf(BrowserAction.BOOKMARKS), it.view)
            assertNull(it.endAlignTo)
        }
        //after it: its end under the end of the group
        bar.anchorOf(BrowserAction.PAGE_VIDEOS).let {
            assertSame(bar.buttonOf(BrowserAction.PAGE_VIDEOS), it.view)
            assertSame(functions, it.endAlignTo)
        }
        //a row of ⋮, or nowhere
        for (action in listOf(BrowserAction.DOWNLOADS, BrowserAction.HISTORY, BrowserAction.INCOGNITO)) {
            assertSame(bar.moreButton, bar.anchorOf(action).view)
            assertSame(functions, bar.anchorOf(action).endAlignTo)
        }
        assertSame(bar.findViewById(R.id.ibSite), bar.anchorOf(BrowserAction.SITE_SETTINGS).view)
    }

    /** A group without buttons is hidden, and the first view of the bar is at its start */
    @Test
    fun emptyGroupsAndTheCloseButtonGo() {
        bar.setLayout(BarLayout(closeButton = false, start = emptyList(), end = emptyList(),
            menu = BarLayout.DEFAULT.menu)) { true }
        assertFalse(navigation.visibility == View.VISIBLE)
        assertFalse(bar.findViewById<View>(R.id.ibMenu).visibility == View.VISIBLE)
        assertEquals(listOf(bar.moreButton), (0 until functions.childCount).map { functions.getChildAt(it) })
        val address = bar.findViewById<View>(R.id.llAddress)
        assertEquals(0, (address.layoutParams as ViewGroup.MarginLayoutParams).marginStart)
    }

    /** The state of the page shows on the buttons built again */
    @Test
    fun stateSurvivesARebuild() {
        bar.setLayout(BarLayout.DEFAULT) { true }
        bar.setNavigationState(canGoBack = false, canGoForward = true, loading = true)
        bar.setLayout(BarLayout.DEFAULT.copy(start = listOf(BrowserAction.REFRESH_PAGE, BrowserAction.NAVIGATE_BACK))) { true }
        assertEquals(activity.getString(R.string.stop_loading),
            bar.buttonOf(BrowserAction.REFRESH_PAGE)!!.contentDescription)
        assertEquals(102, (bar.buttonOf(BrowserAction.NAVIGATE_BACK) as android.widget.ImageButton).imageAlpha)
    }

    /** The bar opens with the focus on Back when chosen, on the address when the layout has no Back */
    @Test
    fun theFocusOfBackFallsBackToTheAddress() {
        val config = AppContext.provideConfig()
        val before = config.barFocus
        try {
            config.barFocus = com.phlox.tvwebbrowser.Config.BarFocus.BACK
            bar.setLayout(BarLayout.DEFAULT) { true }
            bar.focusOnOpen()
            assertTrue(bar.buttonOf(BrowserAction.NAVIGATE_BACK)!!.isFocused)
            bar.setLayout(BarLayout.DEFAULT.copy(start = listOf(BrowserAction.NAVIGATE_FORWARD))) { true }
            bar.focusOnOpen()
            assertTrue(bar.findViewById<View>(R.id.flUrl).isFocused)
        } finally {
            config.barFocus = before
        }
    }
}
