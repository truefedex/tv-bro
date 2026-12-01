package com.phlox.tvwebbrowser.activity.main.dialogs

import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.singleton.shortcuts.KeyBinding
import com.phlox.tvwebbrowser.singleton.shortcuts.Shortcut
import com.phlox.tvwebbrowser.singleton.shortcuts.ShortcutMgr
import com.phlox.tvwebbrowser.utils.BackNavigationEventsAdapter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ShortcutKeyDialogTest {
    private val activity: AppCompatActivity = Robolectric.buildActivity(AppCompatActivity::class.java)
        .also { it.get().setTheme(R.style.AppTheme) }
        .setup().get()
    private val mgr = ShortcutMgr.getInstance(activity)
    private val dialog = ShortcutKeyDialog(activity, Shortcut.REFRESH_PAGE).also {
        it.show()
        //the window of the dialog is attached
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        dialog.dismiss()
        Shortcut.entries.forEach { mgr.resetToDefault(it) }
        activity.getSharedPreferences(ShortcutMgr.PREFS_SHORTCUTS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun send(action: Int, keyCode: Int, scanCode: Int = 0, repeat: Int = 0, flags: Int = 0) {
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, action, keyCode, repeat, 0, 0, scanCode, flags))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun press(keyCode: Int, scanCode: Int = 0) {
        send(KeyEvent.ACTION_DOWN, keyCode, scanCode)
        send(KeyEvent.ACTION_UP, keyCode, scanCode)
    }

    private val message get() = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()

    private fun assertRefused() {
        assertTrue(dialog.isShowing)
        assertEquals(activity.getString(R.string.settings_key_unsupported), message)
        assertTrue(mgr.hasDefaultBindings(Shortcut.REFRESH_PAGE))
        assertEquals(Shortcut.REFRESH_PAGE.defaultBindings.toList(), mgr.bindingsOf(Shortcut.REFRESH_PAGE))
    }

    @Test
    fun keyIsAdded() {
        press(KeyEvent.KEYCODE_PROG_RED, scanCode = 398)
        assertFalse(dialog.isShowing)
        assertTrue(KeyBinding(KeyEvent.KEYCODE_PROG_RED) in mgr.bindingsOf(Shortcut.REFRESH_PAGE))
    }

    @Test
    fun buttonWithoutKeyCodeIsRefusedWhateverItsScanCode() {
        //240 is KEY_UNKNOWN; 4, 23 and 59 would be Back, OK and Shift as key codes
        for (scanCode in intArrayOf(0, 240, 4, 23, 59)) {
            press(KeyEvent.KEYCODE_UNKNOWN, scanCode)
            assertRefused()
        }
    }

    @Test
    fun longPressOfButtonWithoutKeyCodeIsRefused() {
        send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 352)
        send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 352, repeat = 1, flags = KeyEvent.FLAG_LONG_PRESS)
        send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_UNKNOWN, 352)
        assertRefused()
    }

    @Test
    fun anotherKeyIsAddedAfterRefusedOne() {
        press(KeyEvent.KEYCODE_UNKNOWN, 352)
        press(KeyEvent.KEYCODE_PROG_RED)
        assertFalse(dialog.isShowing)
        assertTrue(KeyBinding(KeyEvent.KEYCODE_PROG_RED) in mgr.bindingsOf(Shortcut.REFRESH_PAGE))
    }

    @Test
    fun refusedButtonCancelsMovingKeyOfAnotherAction() {
        press(KeyEvent.KEYCODE_SEARCH)
        press(KeyEvent.KEYCODE_UNKNOWN, 352)
        press(KeyEvent.KEYCODE_SEARCH)
        assertTrue(dialog.isShowing)
        assertEquals(Shortcut.VOICE_SEARCH, mgr.shortcutOf(KeyBinding(KeyEvent.KEYCODE_SEARCH)))
    }

    private fun sendBack(action: Int, held: Long = 0, repeat: Int = 0, flags: Int = 0) {
        dialog.dispatchKeyEvent(KeyEvent(1000L, 1000L + held, action, KeyEvent.KEYCODE_BACK, repeat, 0, 0, 0, flags))
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Holds BACK until its long press; the release is left to the test */
    private fun holdBack(flags: Int = 0) {
        sendBack(KeyEvent.ACTION_DOWN, flags = flags)
        sendBack(KeyEvent.ACTION_DOWN, held = BackNavigationEventsAdapter.longPressBackMs, repeat = 1,
            flags = flags or KeyEvent.FLAG_LONG_PRESS)
    }

    private fun longPressBack() {
        holdBack()
        sendBack(KeyEvent.ACTION_UP, held = BackNavigationEventsAdapter.longPressBackMs + 500)
    }

    @Test
    fun shortBackClosesTheDialog() {
        sendBack(KeyEvent.ACTION_DOWN)
        sendBack(KeyEvent.ACTION_DOWN, held = 450, repeat = 1, flags = KeyEvent.FLAG_LONG_PRESS)
        assertTrue(dialog.isShowing)
        sendBack(KeyEvent.ACTION_UP, held = 460)
        assertFalse(dialog.isShowing)
        assertTrue(mgr.hasDefaultBindings(Shortcut.REFRESH_PAGE))
    }

    @Test
    fun longBackOfNoActionIsAddedAndItsReleaseClosesTheDialog() {
        mgr.save(Shortcut.NAVIGATE_BACK, emptyList())
        holdBack()
        assertTrue(dialog.isShowing)
        assertTrue(KeyBinding.LONG_BACK in mgr.bindingsOf(Shortcut.REFRESH_PAGE))
        sendBack(KeyEvent.ACTION_UP, held = 1000)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun longBackOfAnotherActionIsAddedWhenPressedAgain() {
        longPressBack()
        assertTrue(dialog.isShowing)
        assertEquals(Shortcut.NAVIGATE_BACK, mgr.shortcutOf(KeyBinding.LONG_BACK))
        longPressBack()
        assertFalse(dialog.isShowing)
        assertEquals(Shortcut.REFRESH_PAGE, mgr.shortcutOf(KeyBinding.LONG_BACK))
    }

    @Test
    fun shortBackClosesTheDialogThatAsksToPressLongBackAgain() {
        longPressBack()
        sendBack(KeyEvent.ACTION_DOWN)
        sendBack(KeyEvent.ACTION_UP)
        assertFalse(dialog.isShowing)
        assertEquals(Shortcut.NAVIGATE_BACK, mgr.shortcutOf(KeyBinding.LONG_BACK))
    }

    /** Where the system tells the release of BACK, it comes first and the UP comes canceled */
    @Test
    fun systemBackOfAHeldLongBackLeavesTheDialogThatAsks() {
        holdBack()
        dialog.onBackPressedDispatcher.onBackPressed()
        sendBack(KeyEvent.ACTION_UP, held = 1000, flags = KeyEvent.FLAG_CANCELED)
        assertTrue(dialog.isShowing)
    }

    @Test
    fun backMadeOfAButtonOfAControllerIsNotAdded() {
        mgr.save(Shortcut.NAVIGATE_BACK, emptyList())
        holdBack(flags = KeyEvent.FLAG_FALLBACK)
        sendBack(KeyEvent.ACTION_UP, held = 1000, flags = KeyEvent.FLAG_FALLBACK)
        assertFalse(dialog.isShowing)
        assertEquals(null, mgr.shortcutOf(KeyBinding.LONG_BACK))
    }
}
