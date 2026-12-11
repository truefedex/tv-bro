package com.phlox.tvwebbrowser.profile

import com.phlox.tvwebbrowser.profile.ProfileLock.LockDelay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileLockTest {
    private class MapStore : ProfilePin.Store {
        val values = HashMap<String, String>()
        override fun get(key: String): String? = values[key]
        override fun put(values: Map<String, String?>) {
            for ((key, value) in values) if (value == null) this.values.remove(key) else this.values[key] = value
        }
    }

    private var clock = 1_000_000_000L
    private val store = MapStore()
    private val lock = ProfileLock(store) { clock }
    private val pin get() = lock.pin

    // the PIN

    @Test
    fun nothingIsLockedUntilAPinIsSet() {
        assertFalse(lock.enabled)
        assertFalse(lock.kidsActive)
        lock.enterKids()
        assertFalse(lock.kidsActive)
        lock.onLeftScreen()
        lock.onColdStart()
        assertFalse(lock.kidsActive)
    }

    @Test
    fun theRightPinPassesAndAWrongOneDoesNot() {
        pin.set("2580")
        assertEquals(ProfilePin.Result.Right, pin.check("2580"))
        assertTrue(pin.check("2581") is ProfilePin.Result.Wrong)
        assertTrue(pin.check("258") is ProfilePin.Result.Wrong)
        assertTrue(pin.check("25800") is ProfilePin.Result.Wrong)
    }

    @Test
    fun onlyASaltedHashIsKept() {
        pin.set("2580")
        assertFalse(store.values.values.any { "2580" in it })
        val first = store.values["pin_hash"]
        pin.set("2580")
        //a new salt each time
        assertNotEquals(first, store.values["pin_hash"])
        assertEquals(ProfilePin.Result.Right, pin.check("2580"))
    }

    @Test
    fun onlyFourDigitsAreAPin() {
        assertTrue(ProfilePin.isValid("0000"))
        assertFalse(ProfilePin.isValid("123"))
        assertFalse(ProfilePin.isValid("12a4"))
        assertFalse(ProfilePin.isValid("12345"))
    }

    @Test
    fun wrongTriesLeadToAPauseThatGrows() {
        pin.set("2580")
        repeat(ProfilePin.FREE_TRIES - 1) {
            val wrong = pin.check("0000") as ProfilePin.Result.Wrong
            assertEquals(0, wrong.waitMs)
            assertEquals(ProfilePin.FREE_TRIES - 1 - it, wrong.triesLeft)
        }
        assertEquals(30_000L, (pin.check("0000") as ProfilePin.Result.Wrong).waitMs)
        //the right PIN waits too
        assertTrue(pin.check("2580") is ProfilePin.Result.Wait)
        clock += 30_000
        assertEquals(60_000L, (pin.check("0000") as ProfilePin.Result.Wrong).waitMs)
        clock += 60_000
        assertEquals(ProfilePin.Result.Right, pin.check("2580"))
        //and starts the count again
        assertEquals(0, (pin.check("0000") as ProfilePin.Result.Wrong).waitMs)
    }

    @Test
    fun thePauseIsThirtyMinutesAtMost() {
        assertEquals(0L, ProfilePin.pauseAfter(ProfilePin.FREE_TRIES - 1))
        assertEquals(30 * 60_000L, ProfilePin.pauseAfter(ProfilePin.FREE_TRIES + 20))
        assertEquals(30 * 60_000L, ProfilePin.pauseAfter(1000))
    }

    @Test
    fun thePauseSurvivesARestartAndAClockTurnedBack() {
        pin.set("2580")
        repeat(ProfilePin.FREE_TRIES) { pin.check("0000") }
        val again = ProfilePin(store) { clock }
        assertEquals(30_000L, again.waitLeft())
        clock -= 3_600_000
        assertEquals(30_000L, again.waitLeft())
        clock += 29_000
        assertEquals(1_000L, again.waitLeft())
    }

    // the lock

    @Test
    fun turningTheProfileOnLeavesTheMainOneOpen() {
        lock.enable("2580")
        assertTrue(lock.enabled)
        assertFalse(lock.kidsActive)
    }

    @Test
    fun changingThePinKeepsTheProfileShown() {
        lock.enable("2580")
        lock.enterKids()
        lock.enable("1111")
        assertTrue(lock.kidsActive)
        assertEquals(ProfilePin.Result.Right, pin.check("1111"))
    }

    @Test
    fun leavingTheScreenLocksTheMainProfile() {
        lock.enable("2580")
        lock.onLeftScreen()
        assertTrue(lock.kidsActive)
        lock.enterMain()
        assertFalse(lock.kidsActive)
    }

    @Test
    fun aDelayKeepsTheMainProfileForAWhile() {
        lock.enable("2580")
        lock.lockDelay = LockDelay.MINUTES_5
        lock.onLeftScreen()
        assertFalse(lock.kidsActive)
        clock += 4 * 60_000
        lock.onBackOnScreen()
        assertFalse(lock.kidsActive)

        lock.onLeftScreen()
        clock += 5 * 60_000
        lock.onBackOnScreen()
        assertTrue(lock.kidsActive)
    }

    @Test
    fun aClockTurnedBackLocks() {
        lock.enable("2580")
        lock.lockDelay = LockDelay.MINUTES_30
        lock.onLeftScreen()
        clock -= 60_000
        lock.onBackOnScreen()
        assertTrue(lock.kidsActive)
    }

    @Test
    fun onlyTheUserLocksWhenAskedSo() {
        lock.enable("2580")
        lock.lockDelay = LockDelay.MANUAL
        lock.onLeftScreen()
        clock += 24 * 3_600_000L
        lock.onBackOnScreen()
        lock.onColdStart()
        assertFalse(lock.kidsActive)
        lock.enterKids()
        assertTrue(lock.kidsActive)
    }

    /** The device was switched off while the main profile was shown: nothing told that it left the screen */
    @Test
    fun aNewProcessLocksTheMainProfile() {
        lock.enable("2580")
        lock.onColdStart()
        assertTrue(lock.kidsActive)
    }

    /** The system killed the process in the background: the delay still counts from when it left the screen */
    @Test
    fun aNewProcessKeepsTheDelay() {
        lock.enable("2580")
        lock.lockDelay = LockDelay.MINUTES_30
        lock.onLeftScreen()
        clock += 10 * 60_000
        ProfileLock(store) { clock }.onColdStart()
        assertFalse(lock.kidsActive)

        lock.onLeftScreen()
        clock += 31 * 60_000
        ProfileLock(store) { clock }.onColdStart()
        assertTrue(lock.kidsActive)
    }

    // who is watching

    @Test
    fun aLockAsksWhoIsWatchingOnce() {
        lock.enable("2580")
        assertFalse(lock.takeWhoIsWatching())
        lock.onLeftScreen()
        assertTrue(lock.takeWhoIsWatching())
        assertFalse(lock.takeWhoIsWatching())
    }

    /** Every return of the browser after the delay, not only a start of the process */
    @Test
    fun whoIsWatchingIsAskedAfterTheDelayOnly() {
        lock.enable("2580")
        lock.lockDelay = LockDelay.MINUTES_5
        lock.onLeftScreen()
        clock += 4 * 60_000
        lock.onBackOnScreen()
        assertFalse(lock.takeWhoIsWatching())

        lock.onLeftScreen()
        clock += 5 * 60_000
        lock.onBackOnScreen()
        assertTrue(lock.takeWhoIsWatching())
    }

    /** Whoever comes back after the delay may be someone else than the child who left */
    @Test
    fun theDelayCountsInTheKidsProfileToo() {
        lock.enable("2580")
        lock.lockDelay = LockDelay.MINUTES_30
        lock.enterKids()
        lock.onLeftScreen()
        clock += 10 * 60_000
        lock.onBackOnScreen()
        assertFalse(lock.takeWhoIsWatching())

        lock.onLeftScreen()
        clock += 30 * 60_000
        lock.onBackOnScreen()
        assertTrue(lock.kidsActive)
        assertTrue(lock.takeWhoIsWatching())
    }

    @Test
    fun aNewProcessAsksWhoIsWatching() {
        lock.enable("2580")
        lock.onColdStart()
        assertTrue(lock.takeWhoIsWatching())
        lock.enterKids()
        ProfileLock(store) { clock }.onColdStart()
        assertTrue(lock.takeWhoIsWatching())
    }

    /** Only from the menu: the main profile may be open behind the question, so nothing is asked */
    @Test
    fun nothingIsAskedWhileOnlyTheUserLocks() {
        lock.enable("2580")
        lock.lockDelay = LockDelay.MANUAL
        lock.onLeftScreen()
        clock += 24 * 3_600_000L
        lock.onBackOnScreen()
        lock.onColdStart()
        assertFalse(lock.takeWhoIsWatching())
        lock.enterKids()
        lock.onColdStart()
        assertFalse(lock.takeWhoIsWatching())
    }

    @Test
    fun choosingAProfileOrTurningTheQuestionOffAsksNothing() {
        lock.enable("2580")
        lock.onLeftScreen()
        lock.enterMain()
        assertFalse(lock.takeWhoIsWatching())

        lock.onLeftScreen()
        lock.enterKids()
        assertFalse(lock.takeWhoIsWatching())

        lock.askWhoIsWatching = false
        lock.onLeftScreen()
        assertFalse(lock.takeWhoIsWatching())
        //and the flag went with it
        lock.askWhoIsWatching = true
        assertFalse(lock.takeWhoIsWatching())

        lock.onLeftScreen()
        lock.disable()
        assertFalse(lock.takeWhoIsWatching())
    }

    @Test
    fun turningTheProfileOffUnlocksEverything() {
        lock.enable("2580")
        lock.enterKids()
        lock.disable()
        assertFalse(lock.enabled)
        assertFalse(lock.kidsActive)
        //turned on again, it starts open
        lock.enable("1111")
        assertFalse(lock.kidsActive)
    }

    @Test
    fun theKidsProfileRefusesWhatReachesOutOfIt() {
        val kids = ProfilePolicy(kids = true)
        assertFalse(kids.settings || kids.incognito || kids.downloads || kids.sendToTv || kids.externalApps ||
            kids.deleteHistory || kids.pictureInPicture || kids.appUpdates || kids.homeChannels || kids.autofill)
        val main = ProfilePolicy(kids = false)
        assertTrue(main.settings && main.incognito && main.downloads && main.sendToTv && main.externalApps &&
            main.deleteHistory && main.pictureInPicture && main.appUpdates && main.homeChannels && main.autofill)
    }

    @Test
    fun kidsDownloadsAreAllowedUntilTurnedOff() {
        assertTrue(lock.kidsDownloads)
        lock.kidsDownloads = false
        assertFalse(lock.kidsDownloads)
        assertFalse(ProfileLock(store) { clock }.kidsDownloads)
        lock.kidsDownloads = true
        assertTrue(lock.kidsDownloads)
    }

    /** Downloads of the kids profile are its own: the folder of all files and sharing them stay of the main profile */
    @Test
    fun theKidsProfileDownloadsOnlyWhileAllowed() {
        assertTrue(ProfilePolicy(kids = true, kidsDownloads = true).downloads)
        assertFalse(ProfilePolicy(kids = true, kidsDownloads = true).deviceFiles)
        assertTrue(ProfilePolicy(kids = false).deviceFiles)
    }

    /** The name a child sees: blank is the default, which follows the language; it is trimmed and kept short */
    @Test
    fun theNameOfTheKidsProfile() {
        assertEquals(null, lock.kidsName)
        lock.kidsName = "  Max  "
        assertEquals("Max", lock.kidsName)
        lock.kidsName = "x".repeat(100)
        assertEquals(ProfileLock.MAX_NAME_LENGTH, lock.kidsName!!.length)
        lock.kidsName = "   "
        assertEquals(null, lock.kidsName)
        assertFalse(store.values.containsKey("kids_name"))
    }

    @Test
    fun whoIsWatchingIsAskedUntilTurnedOff() {
        assertTrue(lock.askWhoIsWatching)
        lock.askWhoIsWatching = false
        assertFalse(lock.askWhoIsWatching)
        lock.askWhoIsWatching = true
        assertTrue(lock.askWhoIsWatching)
        assertFalse(store.values.containsKey("ask_who_is_watching"))
    }
}
