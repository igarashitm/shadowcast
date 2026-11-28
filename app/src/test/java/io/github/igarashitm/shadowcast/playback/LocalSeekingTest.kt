package io.github.igarashitm.shadowcast.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSeekingTest {
    @Test
    fun localFilesGetIndexSeekingAndStreamsDont() {
        assertTrue(LocalSeeking.appliesTo("file"))
        assertTrue(LocalSeeking.appliesTo("content"))
        assertTrue(LocalSeeking.appliesTo("FILE"))
        assertFalse(LocalSeeking.appliesTo("https"))
        assertFalse(LocalSeeking.appliesTo("http"))
        assertFalse(LocalSeeking.appliesTo(null))
    }
}
