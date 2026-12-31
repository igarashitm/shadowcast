package io.github.igarashitm.shadowcast.settings

import android.content.SharedPreferences
import io.github.igarashitm.shadowcast.asr.Engine
import io.github.igarashitm.shadowcast.data.QueueMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    /** SharedPreferences in memory: Android's own is a stub in JVM tests. */
    private class MemoryPreferences : SharedPreferences {
        val values = mutableMapOf<String, Any?>()

        override fun getAll(): Map<String, *> = values.toMap()

        override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: Set<String>?) = values[key] as Set<String>? ?: defValues

        override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue

        override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue

        override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue

        override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue

        override fun contains(key: String) = key in values

        override fun edit(): SharedPreferences.Editor = Editor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clear = false

            override fun putString(key: String, value: String?) = apply { pending[key] = value }

            override fun putStringSet(key: String, values: Set<String>?) = apply { pending[key] = values?.toSet() }

            override fun putInt(key: String, value: Int) = apply { pending[key] = value }

            override fun putLong(key: String, value: Long) = apply { pending[key] = value }

            override fun putFloat(key: String, value: Float) = apply { pending[key] = value }

            override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }

            override fun remove(key: String) = apply { pending[key] = null }

            override fun clear() = apply { clear = true }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clear) values.clear()
                for ((key, value) in pending) if (value == null) values.remove(key) else values[key] = value
            }
        }
    }

    @Test
    fun theDebugMenuIsOnUntilTurnedOffAndStaysOff() {
        val prefs = MemoryPreferences()
        assertTrue(AppSettings(prefs).current.debugMenu)

        AppSettings(prefs).update { it.copy(debugMenu = false) }
        assertFalse("read back after a restart", AppSettings(prefs).current.debugMenu)

        AppSettings(prefs).update { it.copy(debugMenu = true) }
        assertTrue(AppSettings(prefs).current.debugMenu)
    }

    @Test
    fun turningTheDebugMenuOffLeavesTheGeminiNanoEngine() {
        val prefs = MemoryPreferences()
        AppSettings(prefs).update { it.copy(engine = Engine.GEMINI_NANO) }
        assertEquals(Engine.GEMINI_NANO, AppSettings(prefs).current.engine)

        AppSettings(prefs).update { it.copy(debugMenu = false) }
        assertEquals(Engine.AUTOMATIC, AppSettings(prefs).current.engine)
        AppSettings(prefs).update { it.copy(debugMenu = true) }
        assertEquals("it doesn't come back", Engine.AUTOMATIC, AppSettings(prefs).current.engine)

        AppSettings(prefs).update { it.copy(engine = Engine.ML_KIT_BASIC, debugMenu = false) }
        assertEquals("other choices stay", Engine.ML_KIT_BASIC, AppSettings(prefs).current.engine)
    }

    @Test
    fun declinedDictionaryOffersAreRememberedPerPack() {
        val prefs = MemoryPreferences()
        assertEquals(emptySet<String>(), AppSettings(prefs).current.declinedDictionaries)
        AppSettings(prefs).update { it.copy(declinedDictionaries = it.declinedDictionaries + "en-ja") }
        assertEquals(setOf("en-ja"), AppSettings(prefs).current.declinedDictionaries)
    }

    @Test
    fun newPodcastsJoinUpNextAtTheEndUntilChanged() {
        val prefs = MemoryPreferences()
        assertEquals(QueueMode.End, AppSettings(prefs).current.newPodcastQueueMode)

        AppSettings(prefs).update { it.copy(newPodcastQueueMode = QueueMode.Front) }
        assertEquals(QueueMode.Front, AppSettings(prefs).current.newPodcastQueueMode)

        prefs.edit().putString("newPodcastQueueMode", "Sideways").commit()
        assertEquals(QueueMode.End, AppSettings(prefs).current.newPodcastQueueMode)
    }

    @Test
    fun theDebugAnswerPathIsKeptUntilSetBack() {
        val prefs = MemoryPreferences()
        assertEquals("each model's own", "", AppSettings(prefs).current.debugAnswerPath)
        AppSettings(prefs).update { it.copy(debugAnswerPath = "ENGLISH_SELF") }
        assertEquals("ENGLISH_SELF", AppSettings(prefs).current.debugAnswerPath)
    }

    @Test
    fun geminiNanosPathTakesOverTheAnswerDirectlySwitch() {
        assertEquals("", AppSettings(MemoryPreferences()).current.debugGeminiPath)
        val prefs = MemoryPreferences()
        prefs.edit().putBoolean("lookupAnswerDirectly", true).commit()
        assertEquals("DIRECT", AppSettings(prefs).current.debugGeminiPath)

        AppSettings(prefs).update { it.copy(debugGeminiPath = "ENGLISH_ML_KIT") }
        assertEquals("the old switch no longer counts", "ENGLISH_ML_KIT", AppSettings(prefs).current.debugGeminiPath)
        assertFalse(prefs.contains("lookupAnswerDirectly"))
    }

    @Test
    fun geminiNanosOldEnglishPathBecomesTheDefaultOnce() {
        fun stored(path: String) = MemoryPreferences().apply { edit().putString("debugGeminiPath", path).commit() }
        assertEquals("never chosen", "", AppSettings(stored("")).current.debugGeminiPath)
        for (chosen in listOf("DIRECT", "ENGLISH_SELF")) {
            assertEquals(chosen, AppSettings(stored(chosen)).current.debugGeminiPath)
        }

        val prefs = stored("ENGLISH_ML_KIT")
        assertEquals("", AppSettings(prefs).current.debugGeminiPath)
        AppSettings(prefs).update { it.copy(debugGeminiPath = "ENGLISH_ML_KIT") }
        assertEquals("chosen since", "ENGLISH_ML_KIT", AppSettings(prefs).current.debugGeminiPath)
        assertFalse(prefs.contains("debugGeminiPath"))
    }

    @Test
    fun theSensePickStartsOnItsDefaultWhateverTheOldSwitchSaid() {
        for (old in listOf(true, false)) {
            val prefs = MemoryPreferences()
            prefs.edit().putBoolean("debugSensePick", old).commit()
            assertEquals("", AppSettings(prefs).current.debugSensePick)
            AppSettings(prefs).update { it.copy(debugSensePick = "OFF") }
            assertEquals("OFF", AppSettings(prefs).current.debugSensePick)
            assertFalse(prefs.contains("debugSensePick"))
        }
    }

    @Test
    fun theAskGeminiTestSettingsAreKept() {
        val prefs = MemoryPreferences()
        assertEquals("", AppSettings(prefs).current.debugGeminiStyle)
        assertFalse("not paused by default", AppSettings(prefs).current.debugPauseForGemini)
        assertEquals("", AppSettings(prefs).current.debugGeminiQuestion)
        AppSettings(prefs).update {
            it.copy(debugGeminiStyle = "SIDE_BY_SIDE", debugGeminiQuestion = "LEARNER", debugPauseForGemini = true)
        }
        assertEquals("LEARNER", AppSettings(prefs).current.debugGeminiQuestion)
        assertEquals("SIDE_BY_SIDE", AppSettings(prefs).current.debugGeminiStyle)
        assertTrue(AppSettings(prefs).current.debugPauseForGemini)
    }
}
