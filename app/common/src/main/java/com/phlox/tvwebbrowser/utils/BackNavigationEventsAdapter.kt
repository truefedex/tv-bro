package com.phlox.tvwebbrowser.utils

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration

/**
 * Turns every Back of the user into one call of [onEmulatedBackEvent]. A Back comes through three
 * channels:
 * - [dispatchKeyEvent]: the BACK, ESCAPE and B (game controllers) keys, back on release;
 * - [dispatchSystemBackNavigationEvent]: the system back callback (gestures, and also key presses
 *   the activity did not take: since Android 13 the release of the key then comes canceled);
 * - [dispatchGenericMotionEvent]: the back button of a mouse, and its right button while [mouseRightButtonBack]
 *   says so (as on Android; else the right button goes to the page: WebView opens the menu of a text selection
 *   only on a right click), back on release. [dispatchTouchEvent] then keeps the press of the right button
 *   from the page.
 *
 * One press often comes through more than one channel (a key the views did not handle reaches the
 * system callback too, the back button of a mouse also comes as a BACK key), so an event of another
 * channel within [SAME_PRESS_WINDOW_MS] of the last one taken is part of the same press and ignored.
 *
 * With [gameControllersLongPressBForBackNavigation] (the direct navigation mode, where a short B
 * goes to the page), keys of game controllers go back on a long press only; remotes and keyboards
 * still go back on a short one.
 *
 * A BACK key held for [longPressBackMs] may run an action instead ([onLongPressBack]); in every other
 * case its release is a Back, however long it was held.
 *
 * @param onLongPressBack takes a long press of the BACK key while the key is still held and returns what to do
 * on its release (maybe nothing); null if it has no action now, the release is a Back then
 * @param mouseRightButtonBack whether the right button of a mouse goes back now
 */
class BackNavigationEventsAdapter(
    private val onLongPressBack: () -> (() -> Unit)? = { null },
    private val mouseRightButtonBack: () -> Boolean = { true },
    private val onEmulatedBackEvent: () -> Unit,
) {
    var gameControllersLongPressBForBackNavigation: Boolean = false

    private enum class Channel { SYSTEM, KEY, MOUSE }

    private var lastChannel: Channel? = null
    private var lastChannelTime = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val longPressRunnable = Runnable { fireBack() }
    private val longPressBackRunnable = Runnable {
        if (!keyPressActive || !keyPressBackOnRelease) return@Runnable
        longPressBackRelease = onLongPressBack() ?: return@Runnable
        keyPressBackOnRelease = false
    }

    /** What the release of the BACK key does after its long press; null if the press is not such one. */
    private var longPressBackRelease: (() -> Unit)? = null

    /** Between the DOWN that started a key press and its UP. */
    private var keyPressActive = false

    /** Whether the UP of the key press is a Back: not for a long-press-only press or a consumed one. */
    private var keyPressBackOnRelease = false

    private var mouseButtonDown = false

    /** The touch events of the press in progress are those of the right button of a mouse that goes back */
    private var mouseRightPress = false

    /** Whether the release of the mouse button is a Back (false after [consumeCurrentPress]). */
    private var mouseBackOnRelease = false

    fun dispatchSystemBackNavigationEvent(): Boolean {
        // the release of that press, which may come before its UP and long after its last key event
        if (longPressBackRelease != null) return false
        if (!takeChannel(Channel.SYSTEM, SystemClock.uptimeMillis())) return false
        fireBack()
        return true
    }

    fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode !in NavigationReservedShortcutKeyCodes.backNavigationKeys) return false
        if (!takeChannel(Channel.KEY, event.eventTime)) return false

        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0 && !keyPressActive) {
                // a DOWN within an active press is the fallback BACK of an unhandled B or ESCAPE
                keyPressActive = true
                val longPressOnly = gameControllersLongPressBForBackNavigation && isControllerKey(event)
                keyPressBackOnRelease = !longPressOnly
                longPressBackRelease = null
                cancelLongPress()
                val held = event.eventTime - event.downTime
                if (longPressOnly) {
                    handler.postDelayed(longPressRunnable, (LONG_PRESS_TIMEOUT_MS - held).coerceAtLeast(0L))
                } else if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    handler.postDelayed(longPressBackRunnable, (longPressBackMs - held).coerceAtLeast(0L))
                }
            }
            KeyEvent.ACTION_UP -> {
                // a canceled release is still a Back (see the class comment)
                val longPressRelease = longPressBackRelease
                longPressBackRelease = null
                cancelLongPress()
                if (keyPressActive && keyPressBackOnRelease) fireBack()
                keyPressActive = false
                longPressRelease?.invoke()
            }
        }
        return true
    }

    /**
     * Game controllers do not set the mouse buttons in the button state, so this channel needs no
     * long press. The cursor's own mouse events go to the page views directly, not through here.
     */
    fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val buttons = if (mouseRightButtonBack()) BACK_BUTTONS else MotionEvent.BUTTON_BACK
        val down = (event.buttonState and buttons) != 0
        if (down == mouseButtonDown) return false
        mouseButtonDown = down
        if (!takeChannel(Channel.MOUSE, event.eventTime)) return false

        if (down) {
            mouseBackOnRelease = true
        } else if (mouseBackOnRelease) {
            mouseBackOnRelease = false
            fireBack()
        }
        return true
    }

    /**
     * Takes the touch events (down, moves, up) of a press of a mouse that starts with its right button while
     * that button goes back ([dispatchGenericMotionEvent] makes the Back of it): the page would take it for its
     * own right click (GeckoView opens its context menu, over the page Back leaves to). Returns true for
     * the events taken; others go on to the views.
     */
    fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            mouseRightPress = mouseRightButtonBack() && event.isFromSource(InputDevice.SOURCE_MOUSE) &&
                (event.buttonState and MotionEvent.BUTTON_SECONDARY) != 0 &&
                (event.buttonState and MotionEvent.BUTTON_PRIMARY) == 0
        }
        val taken = mouseRightPress
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            mouseRightPress = false
        }
        return taken
    }

    /**
     * The back press in progress was already handled elsewhere (for example the fullscreen video
     * view of WebView leaves fullscreen on BACK down), so its release must not be one more back.
     * Note that [KeyEvent.FLAG_CANCELED] of the release can not tell this: when the system back
     * callback handles Back (seen on Android 16), the release of every BACK key comes canceled.
     */
    fun consumeCurrentPress() {
        cancelLongPress()
        keyPressBackOnRelease = false
        mouseBackOnRelease = false
    }

    private fun cancelLongPress() {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(longPressBackRunnable)
    }

    /** False when another channel took the same press; else the press belongs to [channel] now. */
    private fun takeChannel(channel: Channel, eventTime: Long): Boolean {
        val last = lastChannel
        if (last != null && last != channel && eventTime - lastChannelTime in 0L..SAME_PRESS_WINDOW_MS) {
            return false
        }
        lastChannel = channel
        lastChannelTime = eventTime
        return true
    }

    private fun fireBack() {
        try {
            onEmulatedBackEvent()
        } catch (t: Throwable) {
            Log.e(TAG, "onEmulatedBackEvent failed", t)
        }
    }

    /**
     * B is a controller key whatever its source (some pads send it from a keyboard source); whole
     * sources are matched, since remotes are keyboards and the keyboard source shares a bit with gamepads.
     */
    private fun isControllerKey(event: KeyEvent): Boolean =
        event.keyCode == KeyEvent.KEYCODE_BUTTON_B ||
            event.isFromSource(InputDevice.SOURCE_JOYSTICK) ||
            event.isFromSource(InputDevice.SOURCE_GAMEPAD)

    companion object {
        private const val TAG = "BackNavigationEventsAdapter"
        private const val SAME_PRESS_WINDOW_MS = 1000L
        private val LONG_PRESS_TIMEOUT_MS = ViewConfiguration.getLongPressTimeout().toLong()
        private const val MIN_LONG_PRESS_BACK_MS = 600L
        private const val BACK_BUTTONS = MotionEvent.BUTTON_BACK or MotionEvent.BUTTON_SECONDARY

        /**
         * How long the BACK key is held for its long press: longer than other keys by default, since leaving
         * the page by a slow press of Back would surprise; a longer delay the user set in the system is kept.
         */
        val longPressBackMs: Long
            get() = ViewConfiguration.getLongPressTimeout().toLong().coerceAtLeast(MIN_LONG_PRESS_BACK_MS)
    }
}
