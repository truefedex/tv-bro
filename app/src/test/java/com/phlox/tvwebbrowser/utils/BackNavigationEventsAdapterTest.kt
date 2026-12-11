package com.phlox.tvwebbrowser.utils

import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * Back navigation from key events, the system back callback and mouse buttons.
 */
@RunWith(RobolectricTestRunner::class)
class BackNavigationEventsAdapterTest {
    private var backs = 0
    private var longBacks = 0
    private var longBackReleases = 0
    /** Whether a long press of BACK has an action now */
    private var longBackTaken = false
    private var rightButtonBack = true
    private val adapter = BackNavigationEventsAdapter(
        mouseRightButtonBack = { rightButtonBack },
        onLongPressBack = {
            if (longBackTaken) {
                longBacks++
                fun() { longBackReleases++ }
            } else {
                null
            }
        },
        onEmulatedBackEvent = { backs++ }
    )

    private fun key(action: Int, keyCode: Int = KeyEvent.KEYCODE_BACK, time: Long = 1000L, repeat: Int = 0,
                    flags: Int = 0, source: Int = InputDevice.SOURCE_KEYBOARD) =
        KeyEvent(time, time, action, keyCode, repeat, 0, 0, 0, flags, source)

    private fun mouse(buttonState: Int, action: Int = MotionEvent.ACTION_HOVER_MOVE, time: Long = 1000L): MotionEvent {
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val coords = MotionEvent.PointerCoords()
        return MotionEvent.obtain(time, time, action, 1, arrayOf(properties), arrayOf(coords),
            0, buttonState, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
    }

    private fun finger(action: Int): MotionEvent {
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
        return MotionEvent.obtain(1000L, 1000L, action, 1, arrayOf(properties), arrayOf(MotionEvent.PointerCoords()),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
    }

    private fun waitLongPress() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 10L))
    }

    @Test
    fun backIsDetectedOnRelease() {
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN))
        assertEquals(0, backs)
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP))
        assertEquals(1, backs)
    }

    @Test
    fun canceledReleaseIsStillBack() {
        //when the system back callback handles Back (seen on Android 16) every release comes canceled
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, flags = KeyEvent.FLAG_CANCELED))
        assertEquals(1, backs)
    }

    @Test
    fun consumedPressIsNotBack() {
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN))
        adapter.consumeCurrentPress()
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP))
        assertEquals(0, backs)

        //the next press works
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, time = 5000L))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, time = 5000L))
        assertEquals(1, backs)
    }

    @Test
    fun consumedPressStaysConsumedWhileTheKeyRepeats() {
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN))
        adapter.consumeCurrentPress()
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, repeat = 1))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP))
        assertEquals(0, backs)
    }

    @Test
    fun systemBackRightAfterTheKeyIsTheSameBack() {
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, time = SystemClock.uptimeMillis()))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, time = SystemClock.uptimeMillis()))
        adapter.dispatchSystemBackNavigationEvent()
        assertEquals(1, backs)
    }

    @Test
    fun systemBackLaterIsAnotherBack() {
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, time = SystemClock.uptimeMillis()))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, time = SystemClock.uptimeMillis()))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        adapter.dispatchSystemBackNavigationEvent()
        assertEquals(2, backs)
    }

    @Test
    fun controllerNeedsLongPressInDirectNavigation() {
        adapter.gameControllersLongPressBForBackNavigation = true
        val pad = InputDevice.SOURCE_GAMEPAD
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, source = pad))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B, source = pad))
        waitLongPress()
        assertEquals(0, backs)

        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, time = 5000L, source = pad))
        waitLongPress()
        assertEquals(1, backs)
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B, time = 5000L, source = pad))
        assertEquals(1, backs)
    }

    @Test
    fun remoteGoesBackOnShortPressInDirectNavigation() {
        adapter.gameControllersLongPressBForBackNavigation = true
        //remotes send their keys from a keyboard source, which shares a class bit with gamepads
        val remote = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_DPAD
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, source = remote))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, source = remote))
        assertEquals(1, backs)
    }

    @Test
    fun fallbackBackOfAShortBIsNotBackInDirectNavigation() {
        //an unhandled B brings a fallback BACK key in the middle of its press
        adapter.gameControllersLongPressBForBackNavigation = true
        val pad = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_KEYBOARD
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, source = pad))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, source = pad))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B, source = pad))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, source = pad))
        waitLongPress()
        assertEquals(0, backs)
    }

    @Test
    fun fallbackBackOfBIsOneBack() {
        val pad = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_KEYBOARD
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, source = pad))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, source = pad))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B, source = pad))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, source = pad))
        assertEquals(1, backs)
    }

    @Test
    fun mouseBackButtonIsBackOnRelease() {
        adapter.dispatchGenericMotionEvent(mouse(MotionEvent.BUTTON_BACK))
        assertEquals(0, backs)
        adapter.dispatchGenericMotionEvent(mouse(0))
        assertEquals(1, backs)
    }

    /** As on Android, by default */
    @Test
    fun mouseRightButtonIsBackOnRelease() {
        assertTrue(adapter.dispatchGenericMotionEvent(mouse(MotionEvent.BUTTON_SECONDARY)))
        assertEquals(0, backs)
        assertTrue(adapter.dispatchGenericMotionEvent(mouse(0)))
        assertEquals(1, backs)
    }

    /** The page does not get the right click it goes back with (GeckoView would open its context menu) */
    @Test
    fun touchEventsOfTheRightButtonAreTaken() {
        assertTrue(adapter.dispatchTouchEvent(mouse(MotionEvent.BUTTON_SECONDARY, MotionEvent.ACTION_DOWN)))
        assertTrue(adapter.dispatchTouchEvent(mouse(MotionEvent.BUTTON_SECONDARY, MotionEvent.ACTION_MOVE)))
        assertTrue(adapter.dispatchTouchEvent(mouse(0, MotionEvent.ACTION_UP)))
        //the left button and fingers go to the views
        assertFalse(adapter.dispatchTouchEvent(mouse(MotionEvent.BUTTON_PRIMARY, MotionEvent.ACTION_DOWN)))
        assertFalse(adapter.dispatchTouchEvent(mouse(0, MotionEvent.ACTION_UP)))
        assertFalse(adapter.dispatchTouchEvent(finger(MotionEvent.ACTION_DOWN)))
        assertFalse(adapter.dispatchTouchEvent(finger(MotionEvent.ACTION_UP)))
    }

    /** Turned off, the right button goes to the page (WebView opens the menu of a text selection on it) */
    @Test
    fun mouseRightButtonGoesToThePageWhenTurnedOff() {
        rightButtonBack = false
        assertFalse(adapter.dispatchGenericMotionEvent(mouse(MotionEvent.BUTTON_SECONDARY)))
        assertFalse(adapter.dispatchGenericMotionEvent(mouse(0)))
        assertFalse(adapter.dispatchTouchEvent(mouse(MotionEvent.BUTTON_SECONDARY, MotionEvent.ACTION_DOWN)))
        assertFalse(adapter.dispatchTouchEvent(mouse(0, MotionEvent.ACTION_UP)))
        assertEquals(0, backs)
        //the back button still goes back
        adapter.dispatchGenericMotionEvent(mouse(MotionEvent.BUTTON_BACK))
        adapter.dispatchGenericMotionEvent(mouse(0))
        assertEquals(1, backs)
    }

    @Test
    fun mouseBackButtonAndItsKeyAreOneBack() {
        //the platform also turns the back button of a mouse into a BACK key
        adapter.dispatchGenericMotionEvent(mouse(MotionEvent.BUTTON_BACK))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, source = InputDevice.SOURCE_MOUSE))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, source = InputDevice.SOURCE_MOUSE))
        adapter.dispatchGenericMotionEvent(mouse(0))
        assertEquals(1, backs)
    }

    @Test
    fun keyOfTheMouseBackButtonFirstIsOneBack() {
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, source = InputDevice.SOURCE_MOUSE))
        adapter.dispatchGenericMotionEvent(mouse(MotionEvent.BUTTON_BACK))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, source = InputDevice.SOURCE_MOUSE))
        adapter.dispatchGenericMotionEvent(mouse(0))
        assertEquals(1, backs)
    }

    @Test
    fun bFromAKeyboardSourceIsStillAControllerKey() {
        adapter.gameControllersLongPressBForBackNavigation = true
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B))
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(0, backs)
    }

    private fun hold(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun down(keyCode: Int = KeyEvent.KEYCODE_BACK, source: Int = InputDevice.SOURCE_KEYBOARD) =
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, keyCode, SystemClock.uptimeMillis(), source = source))

    private fun up(keyCode: Int = KeyEvent.KEYCODE_BACK, source: Int = InputDevice.SOURCE_KEYBOARD) =
        adapter.dispatchKeyEvent(key(KeyEvent.ACTION_UP, keyCode, SystemClock.uptimeMillis(), source = source))

    @Test
    fun longBackRunsItsActionOnceWhileHeld() {
        longBackTaken = true
        down()
        hold(BackNavigationEventsAdapter.longPressBackMs - 10)
        assertEquals(0, longBacks)
        hold(20)
        assertEquals(1, longBacks)
        hold(5000)
        assertEquals(0, longBackReleases)
        up()
        assertEquals(1, longBacks)
        assertEquals(1, longBackReleases)
        assertEquals(0, backs)
    }

    @Test
    fun shortBackIsBackWhenTheLongOneHasAnAction() {
        longBackTaken = true
        down()
        hold(100)
        up()
        hold(5000)
        assertEquals(1, backs)
        assertEquals(0, longBacks)
    }

    @Test
    fun longBackWithoutActionIsBackOnRelease() {
        down()
        hold(5000)
        assertEquals(0, backs)
        up()
        assertEquals(1, backs)
    }

    /** The system tells the release before the UP, and long after the last key event if the key does not repeat */
    @Test
    fun systemBackOfAHeldLongBackIsNotBack() {
        longBackTaken = true
        down()
        hold(5000)
        assertFalse(adapter.dispatchSystemBackNavigationEvent())
        up()
        assertEquals(0, backs)
        assertEquals(1, longBacks)
        assertEquals(1, longBackReleases)
    }

    /** Before Android 13 the activity goes back after the UP */
    @Test
    fun systemBackAfterALongBackIsNotBack() {
        longBackTaken = true
        down()
        hold(5000)
        up()
        adapter.dispatchSystemBackNavigationEvent()
        assertEquals(0, backs)
    }

    @Test
    fun backsAfterALongBackWork() {
        longBackTaken = true
        down()
        hold(1000)
        up()
        hold(100)
        down()
        up()
        assertEquals(1, backs)
        hold(2000)
        adapter.dispatchSystemBackNavigationEvent()
        assertEquals(2, backs)
    }

    @Test
    fun consumedBackHasNoLongPress() {
        longBackTaken = true
        down()
        adapter.consumeCurrentPress()
        hold(5000)
        up()
        assertEquals(0, longBacks)
        assertEquals(0, backs)
    }

    @Test
    fun onlyTheBackKeyHasALongPressAction() {
        longBackTaken = true
        for (keyCode in intArrayOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B)) {
            down(keyCode)
            hold(5000)
            up(keyCode)
        }
        assertEquals(0, longBacks)
        assertEquals(2, backs)
    }

    /** In the direct navigation mode the long press of a game controller leaves the mode */
    @Test
    fun longBackOfAControllerIsBackInDirectNavigation() {
        longBackTaken = true
        adapter.gameControllersLongPressBForBackNavigation = true
        down(source = InputDevice.SOURCE_GAMEPAD)
        hold(5000)
        up(source = InputDevice.SOURCE_GAMEPAD)
        assertEquals(0, longBacks)
        assertEquals(1, backs)
    }
}
