package com.phlox.tvwebbrowser.utils

import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.utils.VoiceSearchHelper.VoiceInputPlateView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VoiceInputPlateViewTest {
    private val activity: AppCompatActivity = Robolectric.buildActivity(AppCompatActivity::class.java)
        .also { it.get().setTheme(R.style.AppTheme) }
        .setup().get()

    private val VoiceInputPlateView.text get() = findViewById<TextView>(R.id.tvResults).text.toString()
    private val VoiceInputPlateView.micActive get() = findViewById<View>(R.id.ivMic).isActivated
    private val VoiceInputPlateView.spinning get() = findViewById<View>(R.id.ivProgress).visibility == View.VISIBLE

    /** Offline recognizers load their model first: what is said meanwhile is lost, so the plate does not ask for it */
    @Test
    fun asksToSpeakOnlyWhenTheRecognizerIsReady() {
        val plate = VoiceInputPlateView(activity)
        assertEquals(activity.getString(R.string.voice_preparing), plate.text)
        assertFalse(plate.micActive)
        assertTrue(plate.spinning)

        plate.onReady()
        assertEquals(activity.getString(R.string.speak_now), plate.text)
        assertTrue(plate.micActive)
        assertFalse(plate.spinning)
    }

    /** A recognizer that never tells it is ready still gets past preparing once it hears speech */
    @Test
    fun speechEndsPreparingWithoutReady() {
        val plate = VoiceInputPlateView(activity)
        plate.onSpeechStarted()
        assertEquals(activity.getString(R.string.speak_now), plate.text)
        assertTrue(plate.micActive)
        assertFalse(plate.spinning)

        val partial = VoiceInputPlateView(activity)
        partial.resultText = "weather"
        assertEquals("weather", partial.text)
        assertTrue(partial.micActive)
    }

    @Test
    fun aLateReadyDoesNotGoBack() {
        val plate = VoiceInputPlateView(activity)
        plate.onReady()
        plate.resultText = "weather"
        plate.onSpeechEnded()
        plate.onReady()
        assertFalse(plate.micActive)
        assertTrue(plate.spinning)
        assertEquals("weather", plate.text)
    }
}
