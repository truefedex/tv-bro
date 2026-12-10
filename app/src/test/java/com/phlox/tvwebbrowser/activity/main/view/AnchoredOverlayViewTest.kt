package com.phlox.tvwebbrowser.activity.main.view

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.phlox.tvwebbrowser.R
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A panel opens under the start of its anchor, moved in from the right edge of the screen when it would not fit */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-mdpi")
class AnchoredOverlayViewTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var root: FrameLayout
    private lateinit var popup: PopupMenuView

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java)
            .also { it.get().setTheme(R.style.AppTheme) }
            .setup().get()
        root = FrameLayout(activity)
        popup = PopupMenuView(activity)
        root.addView(popup, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        activity.setContentView(root)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun anchorAt(left: Int): View = View(activity).also {
        root.addView(it, 0, FrameLayout.LayoutParams(56, 56).apply { leftMargin = left; topMargin = 16 })
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun showUnder(anchor: View): Int {
        popup.show(anchor, listOf(PopupMenuView.Item(R.drawable.ic_history, "History") {}), alignEnd = false)
        shadowOf(Looper.getMainLooper()).idle()
        return (popup.getChildAt(0).layoutParams as FrameLayout.LayoutParams).leftMargin
    }

    @Test
    fun aPanelWithRoomStaysUnderItsAnchor() {
        assertEquals(200, showUnder(anchorAt(200)))
    }

    @Test
    fun aPanelEndsAtTheMarginOfTheScreen() {
        val width = activity.resources.getDimensionPixelSize(R.dimen.ds_bookmark_menu_width)
        val margin = activity.resources.getDimensionPixelSize(R.dimen.ds_space_screen_x)
        val left = showUnder(anchorAt(900))
        assertEquals(root.width - margin - width, left)
    }
}
