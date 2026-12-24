package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadSelectionTest {
    @Test
    fun `toggling adds ids that are not selected yet`() {
        assertEquals(setOf("a", "b"), toggleDownloadSelection(setOf("a"), setOf("b")))
    }

    @Test
    fun `toggling a fully selected group removes it`() {
        assertEquals(setOf("a"), toggleDownloadSelection(setOf("a", "b", "c"), setOf("b", "c")))
    }

    @Test
    fun `toggling a partly selected group selects the whole group`() {
        assertEquals(setOf("a", "b", "c"), toggleDownloadSelection(setOf("a", "b"), setOf("b", "c")))
    }

    @Test
    fun `toggling an empty group keeps the selection`() {
        assertEquals(setOf("a"), toggleDownloadSelection(setOf("a"), emptySet()))
    }
}
