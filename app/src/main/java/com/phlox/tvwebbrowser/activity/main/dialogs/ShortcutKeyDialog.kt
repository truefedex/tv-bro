package com.phlox.tvwebbrowser.activity.main.dialogs

import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.singleton.shortcuts.KeyBinding
import com.phlox.tvwebbrowser.singleton.shortcuts.Shortcut
import com.phlox.tvwebbrowser.singleton.shortcuts.ShortcutMgr
import com.phlox.tvwebbrowser.singleton.shortcuts.toDisplayString
import com.phlox.tvwebbrowser.utils.BackNavigationEventsAdapter
import com.phlox.tvwebbrowser.utils.NavigationReservedShortcutKeyCodes

/**
 * Adds a key to a [shortcut]: the next key pressed (held long, as a long press; a modifier with it) is added
 * to its keys and the dialog closes. A key another action has is added only when it is pressed a second
 * time, after the dialog told which action loses it. Clear removes all keys of the action, Default gives it
 * its default keys again. The keys of the browser navigation (the D-pad, OK, Back) still move the focus to
 * the buttons and close the dialog, so they can not be set, except a long press of the BACK key; nor can the
 * buttons the system knows no key code of ([KeyEvent.KEYCODE_UNKNOWN]), which the dialog tells. A dialog has its own window, so the keys do not
 * reach the shortcuts of the activity while it is open.
 */
class ShortcutKeyDialog(context: Context, private val shortcut: Shortcut) : AlertDialog(context) {
    private val shortcutMgr = ShortcutMgr.getInstance(context)
    /** A long press was seen: it is saved when the key goes up, so the up does not reach the activity */
    private var longPressBinding: KeyBinding? = null
    /** A key of another action pressed once: pressed again, it moves to this one */
    private var keyToMove: KeyBinding? = null
    /** The BACK key was held long: its release closes the dialog only if the key was added */
    private var longBack: LongBack? = null
    private enum class LongBack { ADDED, ASKS }
    private var backDown = false
    /** The modifiers held when the key went down: they may be released before it */
    private var downModifiers = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        setTitle(shortcut.titleResId)
        setMessage(defaultMessage())
        if (shortcutMgr.bindingsOf(shortcut).isNotEmpty()) {
            setButton(DialogInterface.BUTTON_NEUTRAL, context.getString(R.string.clear)) { _, _ ->
                shortcutMgr.save(shortcut, emptyList())
            }
        }
        setButton(DialogInterface.BUTTON_NEGATIVE, context.getString(R.string.cancel)) { _, _ -> }
        if (!shortcutMgr.hasDefaultBindings(shortcut)) {
            setButton(DialogInterface.BUTTON_POSITIVE, context.getString(R.string.settings_keys_default)) { _, _ ->
                shortcutMgr.resetToDefault(shortcut)
            }
        }
        super.onCreate(savedInstanceState)
        //the release of BACK comes here (from the key or from the system, which may tell it before the key)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val press = longBack
                longBack = null
                if (press != LongBack.ASKS) cancel()
            }
        })
    }

    private fun defaultMessage(): String {
        val keys = shortcutMgr.bindingsOf(shortcut)
        var message = context.getString(R.string.settings_press_key) + "\n\n" +
                context.getString(R.string.settings_key_now_s, keys.toDisplayString(context)) + "\n" +
                context.getString(R.string.settings_key_back_long)
        if (keys.size >= Shortcut.MAX_BINDINGS) {
            message += "\n" + context.getString(R.string.settings_keys_max_d, Shortcut.MAX_BINDINGS)
        }
        return message
    }

    private fun isReserved(event: KeyEvent) =
        event.keyCode in NavigationReservedShortcutKeyCodes.reservedForUserShortcuts

    /**
     * A short BACK closes the dialog. The long one is added while the key is held (after the same time as in the
     * browser), and the dialog closes on its release, so the activity does not get it.
     */
    private fun onBackDown(event: KeyEvent) {
        //the BACK the system makes of a B of a game controller is not the key
        if (event.flags and KeyEvent.FLAG_FALLBACK != 0) return
        if (event.repeatCount == 0) {
            backDown = true
            longBack = null
        } else if (backDown && longBack == null &&
                event.eventTime - event.downTime >= BackNavigationEventsAdapter.longPressBackMs) {
            longBack = if (add(KeyBinding.LONG_BACK)) LongBack.ADDED else LongBack.ASKS
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) onBackDown(event)
        if (isReserved(event)) return super.onKeyDown(keyCode, event)
        //a modifier waits for the key it is held with
        if (!KeyBinding.isModifierKey(keyCode) && event.repeatCount == 0) {
            downModifiers = event.modifiers
            event.startTracking()
        }
        return true
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (isReserved(event)) return super.onKeyLongPress(keyCode, event)
        if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
            longPressBinding = KeyBinding(keyCode, event.modifiers, longPress = true)
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (isReserved(event)) return super.onKeyUp(keyCode, event)
        if (KeyBinding.isModifierKey(keyCode)) return true
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) {
            keyToMove = null
            setMessage(context.getString(R.string.settings_key_unsupported))
            return true
        }
        val binding = longPressBinding ?: KeyBinding(keyCode, downModifiers)
        longPressBinding = null
        if (add(binding)) dismiss()
        return true
    }

    /** @return false if another action has the key: it is added when it is pressed again */
    private fun add(binding: KeyBinding): Boolean {
        val owner = shortcutMgr.shortcutOf(binding)
        if (owner != null && owner != shortcut && keyToMove != binding) {
            keyToMove = binding
            setMessage(context.getString(R.string.settings_key_taken_s_s, binding.toDisplayString(context),
                context.getString(owner.titleResId)))
            return false
        }
        shortcutMgr.add(shortcut, binding)
        return true
    }
}
