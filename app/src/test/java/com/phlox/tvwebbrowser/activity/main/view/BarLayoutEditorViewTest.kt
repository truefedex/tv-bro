package com.phlox.tvwebbrowser.activity.main.view

import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.room.Room
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.activity.main.BarLayoutEditor
import com.phlox.tvwebbrowser.browser.BarLayout
import com.phlox.tvwebbrowser.browser.BrowserAction
import com.phlox.tvwebbrowser.singleton.AppDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A row picked up in the editor of the bar keeps its view and the focus while it moves across the sections */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-xhdpi")
class BarLayoutEditorViewTest {
    private lateinit var db: AppDatabase
    private lateinit var activity: AppCompatActivity
    private lateinit var root: FrameLayout
    private lateinit var editorView: BarLayoutEditorView
    private lateinit var popup: PopupMenuView
    private var kept: BarLayout = BarLayout.DEFAULT

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        AppDatabase.setInstanceForTests(db)
        activity = Robolectric.buildActivity(AppCompatActivity::class.java)
            .also { it.get().setTheme(R.style.AppTheme) }
            .setup().get()
        root = FrameLayout(activity)
        editorView = BarLayoutEditorView(activity)
        popup = PopupMenuView(activity)
        root.addView(editorView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(popup, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        activity.setContentView(root)
        editorView.attach(popup, object : BarLayoutEditor.Store {
            override var layout: BarLayout
                get() = kept
                set(value) {
                    kept = value
                }
        }, object : BarLayoutEditorView.Callback {
            override fun titleOf(action: BrowserAction) = activity.getString(action.titleResId)
            override fun iconOf(action: BrowserAction) = action.icon
            override fun isAvailable(action: BrowserAction) = true
            override val address = "https://example.com/"
            override fun confirm(title: String?, message: String, positive: String, onResult: (Boolean) -> Unit) =
                onResult(true)
        })
        editorView.show {}
        idle()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun findText(parent: View, text: String): View? {
        if (parent is TextView && parent.text.toString() == text) return parent
        if (parent is ViewGroup) for (i in 0 until parent.childCount) findText(parent.getChildAt(i), text)?.let { return it }
        return null
    }

    /** The row of the list whose title is the [action]'s */
    private fun rowOf(action: BrowserAction): View {
        val list = editorView.findViewById<RecyclerView>(R.id.rvRows)
        val title = findText(list, activity.getString(action.titleResId))
        assertNotNull(title)
        var view: View = title!!
        while (view.parent !== list) view = view.parent as View
        return view
    }

    private fun press(keyCode: Int) {
        root.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        root.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        idle()
    }

    @Test
    fun aPickedRowKeepsTheFocusAcrossSections() {
        val row = rowOf(BrowserAction.REFRESH_PAGE)
        row.requestFocus()
        row.performClick()
        idle()
        //the first row of its menu picks it up
        findText(popup, activity.getString(R.string.bar_layout_move))!!.let { (it.parent as View).performClick() }
        idle()
        row.requestFocus()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(listOf(BrowserAction.NAVIGATE_BACK, BrowserAction.NAVIGATE_FORWARD), kept.start)
        assertEquals(listOf(BrowserAction.PAGE_VIDEOS, BrowserAction.REFRESH_PAGE), kept.end.take(2))
        //the same view, still focused, shown as the row of Refresh
        assertSame(row, root.findFocus())
        assertSame(row, rowOf(BrowserAction.REFRESH_PAGE))
        //Back puts it down: the row leaves Down to the window, which moves the focus
        editorView.backCallback.handleOnBackPressed()
        idle()
        assertFalse(row.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertEquals(listOf(BrowserAction.PAGE_VIDEOS, BrowserAction.REFRESH_PAGE), kept.end.take(2))
    }
}
