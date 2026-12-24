package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmartStreamSettingsTest {
    @Test
    fun `original-audio filtering is on by default and migrates the old SHAHID preference`() {
        assertTrue(SmartStreamSettingsRepository.decode(null).hideNonOriginalReleases)
        assertFalse(SmartStreamSettingsRepository.decode("noshahid=0").hideNonOriginalReleases)
        assertFalse(SmartStreamSettingsRepository.decode("original=0").hideNonOriginalReleases)
        assertTrue(SmartStreamSettingsRepository.decode("original=1").hideNonOriginalReleases)
    }
}
