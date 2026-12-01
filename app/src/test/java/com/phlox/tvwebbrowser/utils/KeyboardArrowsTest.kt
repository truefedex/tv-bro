package com.phlox.tvwebbrowser.utils

import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class KeyboardArrowsTest {
    private val field = EditText(RuntimeEnvironment.getApplication())

    private fun key(
        keyCode: Int, flags: Int = 0, source: Int = InputDevice.SOURCE_KEYBOARD, metaState: Int = 0
    ) = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, keyCode, 0, metaState, 1, 0, flags, source)

    private fun assertKept(event: KeyEvent, focused: View? = field) = assertSame(event, KeyboardArrows.asDpad(event, focused))

    @Test
    fun arrowsOfAKeyboardGetTheSourceOfADpadInATextField() {
        for (keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) {
            val event = KeyboardArrows.asDpad(key(keyCode), field)
            assertEquals(keyCode, event.keyCode)
            assertEquals(InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_DPAD, event.source)
        }
    }

    @Test
    fun arrowsOfASoftKeyboardStayAsTheyAre() {
        //those of Gboard on TVs
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        for (keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) {
            assertKept(key(keyCode, flags))
        }
    }

    @Test
    fun otherKeysAndViewsStayAsTheyAre() {
        assertKept(key(KeyEvent.KEYCODE_A))
        assertKept(key(KeyEvent.KEYCODE_DPAD_LEFT, metaState = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON))
        assertKept(key(KeyEvent.KEYCODE_DPAD_LEFT, source = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_DPAD))
        assertKept(key(KeyEvent.KEYCODE_DPAD_LEFT), focused = View(field.context))
        assertKept(key(KeyEvent.KEYCODE_DPAD_LEFT), focused = null)
    }
}
