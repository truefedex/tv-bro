package com.phlox.tvwebbrowser.activity.main.view

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.View.OnTouchListener
import android.view.ViewTreeObserver
import android.view.View.OnFocusChangeListener
import android.view.View.OnKeyListener
import android.view.inputmethod.InputMethodManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.R
import androidx.core.view.isVisible
import com.phlox.tvwebbrowser.profile.ProfilePolicy
import com.phlox.tvwebbrowser.activity.main.AddressSuggestions
import com.phlox.tvwebbrowser.browser.ActionOrigin
import com.phlox.tvwebbrowser.browser.BarLayout
import com.phlox.tvwebbrowser.browser.BrowserAction
import com.phlox.tvwebbrowser.browser.DownloadsModel
import com.phlox.tvwebbrowser.browser.HomePageUrl
import com.phlox.tvwebbrowser.browser.SiteConnection
import com.phlox.tvwebbrowser.databinding.ViewActionbarBinding
import com.phlox.tvwebbrowser.utils.Utils
import com.phlox.tvwebbrowser.utils.activemodel.ActiveModelsRepository
import kotlinx.coroutines.launch

class ActionBar @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val vb = ViewActionbarBinding.inflate( LayoutInflater.from(context),this)
    var callback: Callback? = null
    private var downloadsModel = ActiveModelsRepository.get(DownloadsModel::class, context)
    /**
     * The address is edited: the field is selected and its text has the focus. Otherwise the address
     * is a focus stop (focused, not edited), so Left and Right move between the bar buttons
     * (the site button and the mic at the ends of the field are focus stops of their own).
     */
    private var editing = false
    private var textBeforeEditing = ""

    interface Callback {
        /** A button of the bar runs its action ([ActionOrigin.BAR]) */
        fun onAction(action: BrowserAction)
        /** The menu of the less used functions (the home page, a new tab, History, Settings…) */
        fun showMoreMenu()
        fun search(text: String)
        /** Opens the [url] as it is (a suggestion of the history) */
        fun openUrl(url: String)
        fun onUrlInputDone()
    }

    /** The state the buttons show, kept for buttons built again ([setLayout]) */
    private var canGoBack = false
    private var canGoForward = false
    /** The page loads: Refresh is Stop */
    private var loading = false
    private var pageVideoCount = 0
    private var activeDownloads = 0
    private var incognitoMode = false

    /** A button of a group: the view in the group, the button in it and its count */
    private class BarButton(val root: View, val button: ImageButton, val badge: TextView)

    /** The buttons of the groups by their actions, in the order of the bar */
    private val buttons = LinkedHashMap<BrowserAction, BarButton>()
    /** What the groups were built of: the close button, the actions before and after the address */
    private var builtOf: Triple<Boolean, List<BrowserAction>, List<BrowserAction>>? = null

    private val etUrlFocusChangeListener = OnFocusChangeListener { _, focused ->
        //leaving the text (to the tabs, or the bar is hidden) cancels the editing
        if (!focused && editing) {
            stopEditing(submitted = false)
        }
    }

    /**
     * While the address is edited, Down and Up choose a suggestion under it (the focus stays in the field),
     * OK and Enter open the chosen one; Left and Right go back to the text, Right with the text of the
     * chosen search in the field, to go on with it
     */
    private val etUrlKeyListener = OnKeyListener { view, i, keyEvent ->
        val list = suggestionsView
        val chosen = list?.highlightedRow
        when (keyEvent.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (keyEvent.action == KeyEvent.ACTION_UP) {
                    if (chosen != null) {
                        openSuggestion(chosen)
                    } else {
                        submit()
                    }
                }
                return@OnKeyListener true
            }
            KeyEvent.KEYCODE_DPAD_CENTER -> if (chosen != null) {
                if (keyEvent.action == KeyEvent.ACTION_UP) openSuggestion(chosen)
                return@OnKeyListener true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (editing && list != null && list.rows.isNotEmpty()) {
                if (keyEvent.action == KeyEvent.ACTION_DOWN) list.moveHighlight(down = true)
                return@OnKeyListener true
            }
            KeyEvent.KEYCODE_DPAD_UP -> if (chosen != null) {
                if (keyEvent.action == KeyEvent.ACTION_DOWN) list.moveHighlight(down = false)
                return@OnKeyListener true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (chosen is AddressSuggestions.Row.Search) {
                if (keyEvent.action == KeyEvent.ACTION_DOWN) fillSuggestion(chosen.text)
                return@OnKeyListener true
            } else {
                list?.clearHighlight()
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> list?.clearHighlight()
        }
        false
    }

    /** The field is submitted: the address it completed inline, else its text (an address or a search) */
    private fun submit() {
        val text = vb.etUrl.text.toString()
        val url = inlineCompletion?.urlFor(text)
        stopEditing(submitted = true)
        if (url != null) callback?.openUrl(url) else callback?.search(text)
        callback?.onUrlInputDone()
    }

    /** Opens a suggestion (a row of the list chosen or clicked): a page of the history, or a search */
    fun openSuggestion(row: AddressSuggestions.Row) {
        if (!editing) return
        stopEditing(submitted = true)
        when (row) {
            is AddressSuggestions.Row.Page -> callback?.openUrl(row.url)
            is AddressSuggestions.Row.Search -> callback?.search(row.text)
        }
        callback?.onUrlInputDone()
    }

    /** Puts a suggested search into the field, with a space for the next word; the editing goes on */
    fun fillSuggestion(text: String) {
        if (!editing) return
        suggestionsView?.clearHighlight()
        inlineCompletion?.replaceText("$text ")
    }

    private var suggestions: AddressSuggestions? = null
    private var suggestionsView: AddressSuggestionsView? = null
    private var inlineCompletion: InlineAddressCompletion? = null

    /** The suggestions follow the address typed, in the [view] under it */
    fun setSuggestions(suggestions: AddressSuggestions, view: AddressSuggestionsView) {
        this.suggestions = suggestions
        this.suggestionsView = view
        inlineCompletion = InlineAddressCompletion(vb.etUrl, suggestions::inlineCompletion, suggestions::query)
        view.onOpen = ::openSuggestion
        view.onFill = ::fillSuggestion
    }

    /** The address field, which the suggestions are under */
    val addressField: View get() = vb.llAddress

    /** Typing on a keyboard while the field is focused starts the editing with the typed character */
    private val addressFieldKeyListener = OnKeyListener { _, _, keyEvent ->
        if (!editing && keyEvent.action == KeyEvent.ACTION_DOWN && keyEvent.isPrintingKey) {
            startEditing(selectAllLater = false)
            vb.etUrl.selectAll()
            vb.etUrl.dispatchKeyEvent(keyEvent)
            return@OnKeyListener true
        }
        false
    }

    /** The field was clicked by a mouse (or a touch) while edited: the user placed the cursor or selected text */
    private var pointerInEditing = false

    /**
     * A mouse (or a touch) on the text: the text is an EditText, which takes the touches even while it is not
     * focusable, so they go to the address around it, which starts the editing as OK of a remote does.
     * Remotes and game controllers send keys, never touches, so this changes nothing for them.
     */
    @SuppressLint("ClickableViewAccessibility")
    private val etUrlTouchListener = OnTouchListener { _, event ->
        if (editing) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) pointerInEditing = true
            return@OnTouchListener false
        }
        vb.flUrl.onTouchEvent(event)
        true
    }

    init {
        init()
    }

    fun init() {
        orientation = HORIZONTAL

        if (isInEditMode) return

        incognitoMode = AppContext.provideConfig().incognitoMode

        vb.ibMenu.setOnClickListener { callback?.onAction(BrowserAction.CLOSE_APP) }
        vb.ibSite.setOnClickListener { callback?.onAction(BrowserAction.SITE_SETTINGS) }
        vb.ibMore.setOnClickListener { callback?.showMoreMenu() }
        //until the shell gives the layout and what the profile has
        val policy = ProfilePolicy.current
        setLayout(BarLayout.DEFAULT) { action ->
            when (action) {
                BrowserAction.DOWNLOADS -> policy.downloads
                BrowserAction.INCOGNITO -> policy.incognito
                else -> true
            }
        }

        //the groups and the address field clip their buttons to the rounded border
        vb.llNavigation.clipToOutline = true
        vb.llFunctions.clipToOutline = true
        vb.llAddress.clipToOutline = true

        if (Utils.isFireTV(context)) {
            vb.ibVoiceSearch.visibility = GONE
            vb.vVoiceSearchDivider.visibility = GONE
        } else {
            vb.ibVoiceSearch.setOnClickListener { callback?.onAction(BrowserAction.VOICE_SEARCH) }
        }

        vb.flUrl.setOnClickListener { startEditing(selectAllLater = true) }
        vb.flUrl.setOnKeyListener(addressFieldKeyListener)
        vb.etUrl.onFocusChangeListener = etUrlFocusChangeListener
        vb.etUrl.setOnKeyListener(etUrlKeyListener)
        vb.etUrl.setOnTouchListener(etUrlTouchListener)


        (context as AppCompatActivity).lifecycleScope.launch {
            downloadsModel.activeCount.collect { count ->
                activeDownloads = count
                showState()
            }
        }
    }

    /**
     * Builds the groups of the [layout] again, of the actions [available] has (a profile refuses some); nothing
     * changes while they are the same. A group without buttons is hidden.
     * @param iconOf the icon of a button, [titleOf] its name: those of the shell, as on the rows of ⋮ (the other
     *   profile is named after it)
     */
    fun setLayout(layout: BarLayout, iconOf: (BrowserAction) -> Int = { it.icon },
                  titleOf: (BrowserAction) -> String = { context.getString(it.titleResId) },
                  available: (BrowserAction) -> Boolean) {
        val close = layout.closeButton && available(BrowserAction.CLOSE_APP)
        val start = layout.start.filter(available)
        val end = layout.end.filter(available)
        val wanted = Triple(close, start, end)
        if (wanted == builtOf) return
        builtOf = wanted
        //a view of the bar that is built again is no place for the focus to come back to
        val focusedAction = buttons.entries.find { it.value.button.hasFocus() }?.key
        buttons.clear()
        vb.ibMenu.isVisible = close
        vb.llNavigation.removeAllViews()
        fill(vb.llNavigation, start, iconOf, titleOf)
        vb.llNavigation.isVisible = start.isNotEmpty()
        //⋮ stays the last view of its group
        while (vb.llFunctions.childCount > 1) vb.llFunctions.removeViewAt(0)
        fill(vb.llFunctions, end, iconOf, titleOf)
        if (end.isNotEmpty()) vb.llFunctions.addView(separator(), vb.llFunctions.childCount - 1)
        if (lastFocused != null && lastFocused !in listOf(vb.ibMenu, vb.ibSite, vb.flUrl, vb.ibVoiceSearch, vb.ibMore) &&
                buttons.values.none { it.button === lastFocused }) {
            lastFocused = null
        }
        //the first view of the bar is at its start, the others a gutter apart
        var first = true
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (!child.isVisible) continue
            (child.layoutParams as MarginLayoutParams).marginStart =
                if (first) 0 else resources.getDimensionPixelSize(R.dimen.ds_space_gutter)
            first = false
        }
        showState()
        focusedAction?.let { buttons[it]?.button?.requestFocus() }
    }

    /** Adds the buttons of the [actions] to the [group], separators between them */
    private fun fill(group: LinearLayout, actions: List<BrowserAction>, iconOf: (BrowserAction) -> Int,
                     titleOf: (BrowserAction) -> String) {
        val inflater = LayoutInflater.from(context)
        actions.forEachIndexed { i, action ->
            if (i > 0) group.addView(separator(), group.childCount - (if (group === vb.llFunctions) 1 else 0))
            val root = inflater.inflate(R.layout.view_bar_button, group, false)
            val button = root.findViewById<ImageButton>(R.id.ibAction)
            //each button its own id, so the focus can find it again
            button.id = generateViewId()
            button.nextFocusDownId = R.id.vTabs
            button.setImageResource(iconOf(action))
            button.contentDescription = titleOf(action)
            button.setOnClickListener {
                callback?.onAction(if (action == BrowserAction.REFRESH_PAGE) refreshAction(loading) else action)
            }
            group.addView(root, group.childCount - (if (group === vb.llFunctions) 1 else 0))
            buttons[action] = BarButton(root, button, root.findViewById(R.id.tvBadge))
        }
    }

    private fun separator(): View = LayoutInflater.from(context).inflate(R.layout.view_bar_separator, this, false)

    /** The state of the page and the browser on the buttons there are */
    private fun showState() {
        buttons[BrowserAction.NAVIGATE_BACK]?.button?.imageAlpha = if (canGoBack) OPAQUE else DIMMED
        buttons[BrowserAction.NAVIGATE_FORWARD]?.button?.imageAlpha = if (canGoForward) OPAQUE else DIMMED
        buttons[BrowserAction.REFRESH_PAGE]?.button?.let {
            val action = refreshAction(loading)
            it.setImageResource(action.icon)
            it.contentDescription = context.getString(action.titleResId)
        }
        buttons[BrowserAction.PAGE_VIDEOS]?.let {
            showCount(it, pageVideoCount)
            it.button.imageAlpha = if (pageVideoCount > 0) OPAQUE else DIMMED
            it.button.contentDescription = if (pageVideoCount > 0) {
                resources.getQuantityString(R.plurals.videos_on_page_count, pageVideoCount, pageVideoCount)
            } else {
                context.getString(R.string.videos_on_page)
            }
        }
        buttons[BrowserAction.DOWNLOADS]?.let {
            showCount(it, activeDownloads)
            it.button.contentDescription = if (activeDownloads > 0) {
                resources.getQuantityString(R.plurals.downloads_in_progress, activeDownloads, activeDownloads)
            } else {
                context.getString(R.string.downloads)
            }
        }
        buttons[BrowserAction.INCOGNITO]?.button?.isActivated = incognitoMode
    }

    private fun showCount(button: BarButton, count: Int) {
        button.badge.visibility = if (count > 0) VISIBLE else GONE
        button.badge.text = count.toString()
    }

    /**
     * Back and Forward stay focusable when they can not be used and are only dimmed, so the number
     * of presses to each button never changes. Refresh becomes Stop while the page loads.
     */
    fun setNavigationState(canGoBack: Boolean, canGoForward: Boolean, loading: Boolean) {
        this.canGoBack = canGoBack
        this.canGoForward = canGoForward
        this.loading = loading
        showState()
    }

    /** The view of the bar that had the focus last (the address for its text), for [Config.BarFocus.LAST] */
    private var lastFocused: View? = null

    /**
     * The bar is open: the view of the bar that gets the focus is kept. Not while it closes, when the focus
     * leaving the hidden bar may land on another of its views for a moment.
     */
    var tracksFocus = false

    /**
     * The field shows the state of the address, whether the address or its text has the focus.
     * The view of the bar that gets the focus is kept for [Config.BarFocus.LAST].
     */
    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { _, newFocus ->
        vb.llAddress.addressFocused = vb.flUrl.hasFocus()
        if (tracksFocus && newFocus != null && isDescendant(newFocus)) {
            lastFocused = if (newFocus == vb.etUrl) vb.flUrl else newFocus
        }
    }

    private fun isDescendant(view: View): Boolean {
        var parent = view.parent
        while (parent != null) {
            if (parent === this) return true
            parent = parent.parent
        }
        return false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
        super.onDetachedFromWindow()
    }

    /**
     * The number of videos of the page other apps can play: on the badge; without videos the button stays
     * focusable (the number of presses to each button never changes) but is dimmed
     */
    fun setPageVideoCount(count: Int) {
        pageVideoCount = count
        showState()
    }

    /**
     * Where a panel or a screen of an action opens and gives the focus back to
     * @param view the button of the action
     * @param endAlignTo the panel's end is under the end of this view (the group of a button after the address),
     *   null to start it under the button (before the address)
     */
    class Anchor(val view: View, val endAlignTo: View?)

    /** The button of the [action], else ⋮, where its row is (or nothing is: a key ran it) */
    fun anchorOf(action: BrowserAction): Anchor {
        if (action == BrowserAction.SITE_SETTINGS) return Anchor(vb.ibSite, null)
        val button = buttons[action] ?: return Anchor(vb.ibMore, vb.llFunctions)
        return Anchor(button.button, if (button.root.parent === vb.llFunctions) vb.llFunctions else null)
    }

    /** The actions of the buttons of the groups, in the order of the bar */
    val buttonActions: List<BrowserAction> get() = buttons.keys.toList()

    /** The view of the button of the [action], null if the bar has none */
    fun buttonOf(action: BrowserAction): View? = buttons[action]?.button

    /** Its menu opens under it, its end under the end of its group, and gives the focus back to it */
    val moreButton: View get() = vb.ibMore
    val functionsGroup: View get() = vb.llFunctions

    /**
     * @param host "" if the page has no site: the button stays focusable but is dimmed
     * @param connection a page without a secure connection shows the warning sign instead of the sliders
     */
    fun setSiteState(host: String, connection: SiteConnection) {
        vb.ibSite.showSiteConnection(host, connection)
        vb.ibSite.imageAlpha = if (host.isNotEmpty()) OPAQUE else DIMMED
    }

    fun setAddressBoxText(text: String) {
        val newText = if (text == Config.HOME_PAGE_URL || text == HomePageUrl.BLANK_PAGE_URL) "" else text
        if (vb.etUrl.text.toString() != newText) {
            vb.etUrl.setText(newText)
        }
    }

    /** The user is editing the address */
    fun isEditingAddress(): Boolean = editing

    /**
     * @param selectAllLater select the address after the keyboard is shown (some Android TV keyboards
     * drop a selection made before)
     */
    private fun startEditing(selectAllLater: Boolean) {
        if (editing) return
        editing = true
        pointerInEditing = false
        textBeforeEditing = vb.etUrl.text.toString()
        vb.llAddress.isActivated = true
        vb.etUrl.isFocusable = true
        vb.etUrl.isFocusableInTouchMode = true
        vb.etUrl.requestFocus()
        suggestions?.start(textBeforeEditing)
        inlineCompletion?.start()
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(vb.etUrl, InputMethodManager.SHOW_IMPLICIT)
        if (selectAllLater) {
            //not once the user typed: that would select what was completed inline too;
            //nor once a mouse placed the cursor or selected text
            postDelayed({
                if (editing && !pointerInEditing && vb.etUrl.text.toString() == textBeforeEditing) vb.etUrl.selectAll()
            }, 500)
        }
    }

    /**
     * Ends the editing; the field keeps the focus if the text had it.
     * @param submitted false to bring back the address that was there before
     */
    private fun stopEditing(submitted: Boolean) {
        if (!editing) return
        editing = false
        inlineCompletion?.stop()
        suggestions?.stop()
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(vb.etUrl.windowToken, 0)
        if (!submitted) {
            vb.etUrl.setText(textBeforeEditing)
        }
        vb.llAddress.isActivated = false
        if (vb.etUrl.hasFocus()) {
            vb.flUrl.requestFocus()
        }
        vb.etUrl.isFocusable = false
        vb.etUrl.isFocusableInTouchMode = false
    }

    /** Stops editing the address without using it */
    fun cancelEditing() = stopEditing(submitted = false)

    /** The focus goes to the address */
    fun catchFocus() {
        vb.flUrl.requestFocus()
    }

    /**
     * The bar opened: the focus goes where [Config.barFocus] says, to the address when that view can not take it
     * (the layout or the profile has no such button)
     */
    fun focusOnOpen() {
        val view = when (AppContext.provideConfig().barFocus) {
            Config.BarFocus.ADDRESS -> null
            Config.BarFocus.BACK -> buttons[BrowserAction.NAVIGATE_BACK]?.button
            Config.BarFocus.LAST -> lastFocused
        }
        if (view == null || !view.isShown || !view.requestFocus()) catchFocus()
    }

    companion object {
        /** What Refresh runs: Stop while the page loads */
        fun refreshAction(loading: Boolean) = if (loading) BrowserAction.STOP_LOADING else BrowserAction.REFRESH_PAGE

        private const val OPAQUE = 255
        /** Disabled icons are drawn at 40% */
        private const val DIMMED = 102
    }
}