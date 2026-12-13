package com.finance.splitup.data

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The in-memory store stands in for the encrypted one for one session, so it
 * must behave like a normal SharedPreferences.
 */
class InMemorySharedPreferencesTest {

    @Test
    fun aValueSurvivesWithinTheSession() {
        val prefs = InMemorySharedPreferences()

        prefs.edit().putString("name", "Sreejith").putLong("last", 42L).apply()

        assertEquals("Sreejith", prefs.getString("name", null))
        assertEquals(42L, prefs.getLong("last", 0L))
        assertEquals("fallback", prefs.getString("missing", "fallback"))
    }

    @Test
    fun aRemovedValueIsGone() {
        val prefs = InMemorySharedPreferences(mapOf("name" to "Sreejith"))

        prefs.edit().remove("name").apply()

        assertFalse(prefs.contains("name"))
    }

    @Test
    fun aClearRemovesEverything() {
        val prefs = InMemorySharedPreferences(mapOf("a" to 1, "b" to 2))

        prefs.edit().clear().apply()

        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun aStringSetIsCopied() {
        val prefs = InMemorySharedPreferences()

        prefs.edit().putStringSet("ids", mutableSetOf("a", "b")).apply()

        val read = prefs.getStringSet("ids", null)!!
        assertEquals(setOf("a", "b"), read)
        read.add("c")
        // A change to the returned set must not change the stored value.
        assertEquals(setOf("a", "b"), prefs.getStringSet("ids", null))
    }

    @Test
    fun aListenerIsToldAboutAChange() {
        val prefs = InMemorySharedPreferences()
        val seen = mutableListOf<String>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> seen.add(key.orEmpty()) }
        prefs.registerOnSharedPreferenceChangeListener(listener)

        prefs.edit().putBoolean("lock", true).apply()
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        prefs.edit().putBoolean("other", true).apply()

        assertEquals(listOf("lock"), seen)
    }

    @Test
    fun commitReportsSuccess() {
        val prefs = InMemorySharedPreferences()

        assertTrue(prefs.edit().putInt("count", 3).commit())
        assertEquals(3, prefs.getInt("count", 0))
    }
}
