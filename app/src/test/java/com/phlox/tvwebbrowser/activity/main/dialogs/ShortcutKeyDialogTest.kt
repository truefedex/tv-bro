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
}
