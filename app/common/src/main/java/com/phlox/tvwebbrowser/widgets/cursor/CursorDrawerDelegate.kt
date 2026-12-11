package com.phlox.tvwebbrowser.widgets.cursor

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Point
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.Config

/**
 * The virtual cursor: movement, the selection keys, visibility timing, press and grab state.
 * Movement comes as a direction vector ([setDirection]), not as keys: a `DPADNavigationEventsAdapter`
 * makes it of the D-pad keys, the hat and the sticks of game controllers.
 * The concrete work goes to collaborators: [CursorRenderer] (drawing), a [PointerEmulator] (the
 * synthetic click/drag stream: a finger or a mouse, see [pointerMode]), [CursorScroller] (scrolling
 * at the edges, including the scroll hack) and [PinchZoomGesture].
 *
 * [surface] is the view the cursor is drawn over and moves in; synthetic events go to [target].
 */
class CursorDrawerDelegate(val context: Context, val surface: View, private val target: PointerTarget) {
    private val touchEmulator = TouchEmulator(target)
    private val mouseEmulator = MouseEmulator(target)
    private val renderer = CursorRenderer(context)
    private val scroller = CursorScroller(surface, touchEmulator)
    private val pinchZoom = PinchZoomGesture(surface, target)

    /** The emulator [pointerMode] selects; every synthetic pointer event of the cursor goes through it */
    private var pointer: PointerEmulator = touchEmulator

    /**
     * How the cursor talks to the page, a finger or a mouse. The engine sets it (a mouse for pages
     * in the desktop view). Switching it ends the gesture in flight first.
     */
    var pointerMode: PointerMode = PointerMode.TOUCH
        set(value) {
            if (field == value) return
            // the stream in flight belongs to the old emulator: it is closed before the swap, and
            // the grab mode ends with it (it means another thing for the other mode)
            cancelActiveGestures()
            field = value
            pointer = if (value == PointerMode.MOUSE) mouseEmulator else touchEmulator
            scroller.pointer = pointer
        }

    private var cursorRadiusAnimationMultiplier: Float = 1f
    /** Pixels/sec cap baseline from display width (see [init]); scaled by [Config.cursorMaxSpeedPercent]. */
    private var maxSpeedBaselinePx: Float = 0f
    private var scrollStartPadding = 100
    /** Where the cursor moves, each component in -1..1; (0, 0) while it stands */
    private val cursorDirection = PointF(0f, 0f)
    val cursorPosition = PointF(0f, 0f)
    /** Pixels per frame along [cursorDirection]: grows with the acceleration up to the cap */
    private var cursorSpeed = 0f
    private var lastCursorUpdate = SystemClock.uptimeMillis() - CURSOR_DISAPPEAR_TIMEOUT
    /** The cursor is pressed: the click key is held, or a finger holds the page in the grab mode */
    private var dpadCenterPressed = false
    /**
     * The cursor is pressed but the press is not sent yet; it waits for the cursor to move (a drag).
     * A mouse cannot cancel a press: its release is a click, and GeckoView keeps the pressed element
     * `:active` after a cancel. So the press of the click key in [PointerMode.MOUSE] waits for the
     * cursor to move or the key to go up (a click), and a long press, which opens the menu of the
     * cursor, leaves nothing in the page. The finger of the grab mode waits too: one that stood still
     * would be a long press of the page.
     */
    private var pressPending = false
    /** Where the press in the page started */
    private val pressPoint = PointF()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    /** The part of a pixel the grab mode of a mouse has not scrolled yet */
    private val scrollRemainder = PointF()
    private val tmpPointF = PointF()
    var callback: Callback? = null
    var customScrollCallback: CustomScrollCallback?
        get() = scroller.customScrollCallback
        set(value) {
            scroller.customScrollCallback = value
        }
    private val cursorHideRunnable = Runnable { surface.invalidate() }
    private val mainHandler = Handler(Looper.getMainLooper())
    /**
     * The grab mode, turned on from the menu of the cursor and left with the click key or Back. As a
     * finger it holds the page and the cursor drags it. As a mouse, where a held button would select
     * text, it scrolls: the cursor stands and the directions turn the wheel over the element under it.
     */
    private var grabMode = false
        set(value) {
            if (field == value) return
            field = value
            callback?.onGrabModeChanged(value)
        }

    //handle long press
    private val longPressRunnable = Runnable {
        // The view left its window while the key was held (another tab shown, the view dropped):
        // its keyDispatcherState is null then, and there is no page to show a menu for
        if (!surface.isAttachedToWindow) {
            cancelActiveGestures()
            return@Runnable
        }
        // End the synthetic pointer stream before clearing state. Otherwise the page still has an
        // active pointer while dpadCenterPressed is false — scroll-hack or the next frame can inject
        // another ACTION_DOWN, which yields ACTION_CANCEL + ACTION_DOWN and a spurious tap.
        if (dpadCenterPressed) {
            endPress(cancel = true)
            if (pointerMode == PointerMode.MOUSE && target.contextClickOnLongPress) {
                pointer.contextClick(cursorPosition.x, cursorPosition.y)
            }
        }
        surface.keyDispatcherState?.reset(this@CursorDrawerDelegate)
        grabMode = false
        callback?.onLongPress(cursorPosition.x.toInt(), cursorPosition.y.toInt())
    }

    /** The click key went down: a finger touches at once, a mouse waits (see [pressPending]) */
    private fun startPress() {
        dpadCenterPressed = true
        if (pointerMode == PointerMode.MOUSE) {
            pressPending = true
            // A mouse hovers where it presses. The cursor may not have moved since the page loaded,
            // and a long press needs the page to know the element under it well before the menu
            // asks (WebView finds the link of the menu from the last hovered element).
            pointer.move(cursorPosition.x, cursorPosition.y, false)
        } else {
            pressPoint.set(cursorPosition)
            pointer.press(cursorPosition.x, cursorPosition.y)
        }
    }

    /** Sends the press that waited, at the point where it began */
    private fun flushPendingPress(x: Float, y: Float) {
        if (pressPending) {
            pressPending = false
            pressPoint.set(x, y)
            pointer.press(x, y)
        }
    }

    /** Releases (a click) or cancels the press; a press that did not start is clicked or dropped */
    private fun endPress(cancel: Boolean) {
        if (!dpadCenterPressed) return
        dpadCenterPressed = false
        if (pressPending) {
            pressPending = false
            if (!cancel) {
                pointer.press(cursorPosition.x, cursorPosition.y)
                pointer.release(cursorPosition.x, cursorPosition.y)
            }
        } else if (cancel) {
            pointer.cancel(cursorPosition.x, cursorPosition.y)
        } else {
            pointer.release(cursorPosition.x, cursorPosition.y)
        }
    }

    private val isCursorDisappear: Boolean
        get() {
            val newTime = SystemClock.uptimeMillis()
            return newTime - lastCursorUpdate > CURSOR_DISAPPEAR_TIMEOUT
        }

    private fun scheduleCursorHide() {
        mainHandler.removeCallbacks(cursorHideRunnable)
        mainHandler.postDelayed(cursorHideRunnable, CURSOR_DISAPPEAR_TIMEOUT.toLong())
    }

    interface Callback {
        fun onLongPress(x: Int, y: Int)
        fun onGrabModeChanged(grabMode: Boolean) {}
    }

    interface CustomScrollCallback {
        fun onScroll(scrollX: Int, scrollY: Int): Boolean
    }

    fun init() {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val displaySize = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getSize(displaySize)
        maxSpeedBaselinePx = (displaySize.x / 25).toFloat()
        scrollStartPadding = displaySize.x / 15
    }

    fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        cursorPosition.set(w / 2.0f, h / 2.0f)
        scroller.onSizeChanged(w, h)
        scheduleCursorHide()
    }

    /** Shows the cursor at the point of the surface (kept inside it) */
    fun moveTo(x: Float, y: Float) {
        cursorPosition.set(bound(x, 0f, (surface.width - 1).toFloat()), bound(y, 0f, (surface.height - 1).toFloat()))
        if (!dpadCenterPressed) {
            // a mouse hovers the new place, a finger in the air reports nothing
            pointer.move(cursorPosition.x, cursorPosition.y, false)
        }
        animateAppearing()
    }

    /**
     * Ends everything the page still believes is in flight (the press, the scroll hack, the hover
     * of a mouse) and stops the movement. Called when the cursor is turned off or its [pointerMode]
     * changes: from then on the key up events can no longer reach the cursor, so without this the
     * page would keep a stuck pointer. The grab mode ends too.
     */
    fun cancelActiveGestures() {
        surface.removeCallbacks(longPressRunnable)
        surface.removeCallbacks(cursorUpdateRunnable)
        endPress(cancel = true)
        grabMode = false
        scroller.cancelScrollHack()
        pointer.detach()
        cursorDirection.set(0f, 0f)
        cursorSpeed = 0f
        // null while the view is not attached to a window
        surface.keyDispatcherState?.reset(this)
        surface.postInvalidate()
    }

    fun canHandleBackNavigation(): Boolean {
        return grabMode
    }

    fun handleBackNavigation() {
        if (grabMode) {
            exitGrabMode()
        }
    }

    /**
     * Sets where the cursor moves: [x] and [y] in -1..1 (left and up are negative). Keys and the hat
     * give whole steps (a diagonal is (1, 1)), a stick its deflection. The speed grows with the
     * acceleration of the settings up to their cap and is scaled by the vector, so a new vector
     * steers the moving cursor without stopping it; (0, 0) stops it at once. A cursor that is hidden
     * shows again when it starts moving.
     */
    fun setDirection(x: Float, y: Float) {
        val newX = bound(x, 1f)
        val newY = bound(y, 1f)
        val wasMoving = cursorDirection.x != 0f || cursorDirection.y != 0f
        cursorDirection.set(newX, newY)
        if (newX == 0f && newY == 0f) {
            if (wasMoving) {
                // the next frame ends the loop and schedules the hiding
                cursorSpeed = 0f
                scroller.cancelScrollHack()
            }
            return
        }
        if (!wasMoving) {
            // Only a start stamps the time: sticks report many times a frame, and the
            // acceleration of a frame comes from the time since the previous one
            lastCursorUpdate = SystemClock.uptimeMillis()
            surface.removeCallbacks(cursorUpdateRunnable)
            surface.post(cursorUpdateRunnable)
        }
    }

    /** The selection keys (a press of the cursor); directions come through [setDirection] */
    fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                // All selection keys are one press of the cursor; keyDispatcherState tracks each key
                // code apart, so a second one held during a press does not start another.
                if (event.action == KeyEvent.ACTION_DOWN &&
                    event.repeatCount == 0 &&
                    !surface.keyDispatcherState.isTracking(event)
                ) {
                    if (grabMode) {
                        // the key only leaves the grab mode, the page does not get it
                        exitGrabMode()
                    } else {
                        surface.keyDispatcherState.startTracking(event, this)
                        if (!isCursorDisappear && !dpadCenterPressed) {
                            startPress()
                            surface.postInvalidate()
                            surface.postDelayed(longPressRunnable, LONG_PRESS_TIMEOUT)
                        }
                    }
                } else if (event.action == KeyEvent.ACTION_UP) {
                    surface.keyDispatcherState.handleUpEvent(event)
                    surface.removeCallbacks(longPressRunnable)
                    if (grabMode) {
                        //nop
                    } else if (isCursorDisappear) {
                        lastCursorUpdate = SystemClock.uptimeMillis()
                        surface.postInvalidate()
                        scheduleCursorHide()
                    } else {
                        endPress(cancel = false)
                        surface.postInvalidate()
                    }
                }

                return true
            }
        }
        return false
    }

    /**
     * Clicks where the cursor stands, as a short press of the click key does, but at once and also while the cursor
     * is not drawn: in the direct navigation mode it keeps its place, so a page whose controls take only a pointer
     * (a player in a frame of another site, which keys of the page do not reach) is clicked without leaving the mode.
     * [showCursor] (the cursor mode) shows the cursor where it clicked; without it a mouse leaves the page after the
     * click, so the controls a hover keeps shown (those of players) hide as they do for a mouse that went away.
     * @return false while the cursor is pressed or in the grab mode (the click key ends that)
     */
    fun click(showCursor: Boolean): Boolean {
        if (dpadCenterPressed || grabMode) return false
        val x = cursorPosition.x
        val y = cursorPosition.y
        // a mouse hovers where it clicks, as a page expects of one
        if (pointerMode == PointerMode.MOUSE) pointer.move(x, y, false)
        pointer.press(x, y)
        pointer.release(x, y)
        if (showCursor) animateAppearing() else pointer.detach()
        return true
    }

    private fun bound(value: Float, max: Float): Float {
        return if (value > max) {
            max
        } else if (value < -max) {
            -max
        } else {
            value
        }
    }

    private fun bound(value: Float, min: Float, max: Float): Float {
        return if (value > max) {
            max
        } else if (value < min) {
            min
        } else {
            value
        }
    }

    /** The UI covers the page (the TV bar is open): the cursor is not drawn */
    var hidden = false
        set(value) {
            if (field == value) return
            field = value
            surface.postInvalidate()
        }

    /** The cursor is drawn on the surface */
    val drawsCursor: Boolean
        get() = !hidden && (grabMode || !isCursorDisappear)

    fun dispatchDraw(canvas: Canvas) {
        if (drawsCursor) {
            val grab = when {
                !grabMode -> CursorRenderer.Grab.NONE
                grabScrolls -> CursorRenderer.Grab.SCROLL
                else -> CursorRenderer.Grab.DRAG
            }
            renderer.draw(canvas, cursorPosition, dpadCenterPressed, grab, cursorRadiusAnimationMultiplier)
        }
    }

    /** The grab mode scrolls under a standing cursor ([PointerMode.MOUSE]) rather than dragging */
    private val grabScrolls: Boolean
        get() = pointerMode == PointerMode.MOUSE

    /** Turns the grab mode on, see [grabMode] */
    fun goToGrabMode() {
        if (grabMode) return
        // a press of the click key in flight belongs to a click, not to the grab
        surface.removeCallbacks(longPressRunnable)
        endPress(cancel = true)
        scrollRemainder.set(0f, 0f)
        grabMode = true
        if (!grabScrolls) {
            // the finger touches the page when the cursor starts to move
            dpadCenterPressed = true
            pressPending = true
        }
        surface.postInvalidate()
    }

    fun exitGrabMode() {
        if (!grabMode) return
        // A drag ends where it is (a release, as a finger lifted). A finger that did not move past
        // the touch slop is cancelled instead: its release would be a tap.
        val moved = PointF.length(cursorPosition.x - pressPoint.x, cursorPosition.y - pressPoint.y)
        endPress(cancel = pressPending || moved < touchSlop)
        grabMode = false
        surface.postInvalidate()
    }

    private val cursorUpdateRunnable = object : Runnable {
        override fun run() {
            mainHandler.removeCallbacks(cursorHideRunnable)

            val newTime = SystemClock.uptimeMillis()
            val dTime = newTime - lastCursorUpdate
            lastCursorUpdate = newTime

            if (cursorDirection.x == 0f && cursorDirection.y == 0f) {
                cursorSpeed = 0f
                scroller.cancelScrollHack()
                scheduleCursorHide()
                return
            }
            val cfg = AppContext.provideConfig()
            val speedCap = maxSpeedBaselinePx * (cfg.cursorMaxSpeedPercent / 100f)
            val acceleration = 0.05f * (cfg.cursorAccelerationPercent / 100f) * dTime
            cursorSpeed = (cursorSpeed + acceleration).coerceAtMost(speedCap)
            // each axis reaches the cap together with the speed, as when the axes were apart
            val speedX = cursorDirection.x * cursorSpeed
            val speedY = cursorDirection.y * cursorSpeed
            surface.removeCallbacks(longPressRunnable)
            if (grabMode && grabScrolls) {
                // the cursor stands and the page under it scrolls at the speed it would move at
                scrollRemainder.offset(speedX, speedY)
                val dx = scrollRemainder.x.toInt()
                val dy = scrollRemainder.y.toInt()
                scrollRemainder.offset(-dx.toFloat(), -dy.toFloat())
                scroller.scrollBy(dx, dy, cursorPosition, allowScrollHack = true)
                surface.invalidate()
                surface.post(this)
                return
            }
            tmpPointF.set(cursorPosition)
            cursorPosition.offset(speedX, speedY)
            if (cursorPosition.x < 0) {
                cursorPosition.x = 0f
            } else if (cursorPosition.x > surface.width - 1) {
                cursorPosition.x = (surface.width - 1).toFloat()
            }
            if (cursorPosition.y < 0) {
                cursorPosition.y = 0f
            } else if (cursorPosition.y > surface.height - 1) {
                cursorPosition.y = (surface.height - 1).toFloat()
            }
            var dx = 0
            var dy = 0
            if (cursorPosition.y > surface.height - scrollStartPadding) {
                if (speedY > 0) {
                    dy = speedY.toInt()
                }
            } else if (cursorPosition.y < scrollStartPadding) {
                if (speedY < 0) {
                    dy = speedY.toInt()
                }
            }
            if (cursorPosition.x > surface.width - scrollStartPadding) {
                if (speedX > 0) {
                    dx = speedX.toInt()
                }
            } else if (cursorPosition.x < scrollStartPadding) {
                if (speedX < 0) {
                    dx = speedX.toInt()
                }
            }
            if (dx != 0 || dy != 0) {
                // The scroll hack stays off while "click" is held (it would open a second synthetic
                // touch stream on top of the drag). A mouse ignores it: its wheel is no gesture.
                scroller.scrollBy(dx, dy, cursorPosition, allowScrollHack = !dpadCenterPressed)
            }
            // A finger reports a move only while "click" is held (the scroll hack runs its own
            // stream), a mouse hovers the rest of the time
            if (tmpPointF.x != cursorPosition.x || tmpPointF.y != cursorPosition.y) {
                // a drag starts where the key went down
                flushPendingPress(tmpPointF.x, tmpPointF.y)
                pointer.move(cursorPosition.x, cursorPosition.y, dpadCenterPressed)
            }

            surface.invalidate()
            surface.post(this)
        }
    }

    /** [onEnd] is called when the fingers are lifted, not if another pinch is in progress */
    fun tryZoomIn(onEnd: (() -> Unit)? = null) {
        pinchZoom.start(zoomIn = true, onEnd)
    }

    /** [onEnd] is called when the fingers are lifted, not if another pinch is in progress */
    fun tryZoomOut(onEnd: (() -> Unit)? = null) {
        pinchZoom.start(zoomIn = false, onEnd)
    }

    fun animateAppearing() {
        lastCursorUpdate = SystemClock.uptimeMillis()
        scheduleCursorHide()
        cursorRadiusAnimationMultiplier = 2f
        val animator = ValueAnimator.ofFloat(2f, 1f)
        animator.duration = 300
        animator.addUpdateListener { valueAnimator ->
            cursorRadiusAnimationMultiplier = valueAnimator.animatedValue as Float
            surface.postInvalidate()
        }
        animator.start()
    }

    fun hideCursor() {
        if (grabMode) {
            exitGrabMode()
        } else {
            // a press already in the page is released as before, a mouse press that waited is dropped
            endPress(cancel = pressPending)
        }
        lastCursorUpdate = SystemClock.uptimeMillis() - CURSOR_DISAPPEAR_TIMEOUT
        surface.postInvalidate()
    }

    companion object {
        private const val CURSOR_DISAPPEAR_TIMEOUT = 5000
        //100ms more to let underlying view handle long press first
        //idea to let geckoview handle long press first (and receive ContentDelegate.onContextMenu callback)
        //and if it doesn't handle it, then we handle it as long press
        private val LONG_PRESS_TIMEOUT = ViewConfiguration.getLongPressTimeout() + 100L
    }
}
