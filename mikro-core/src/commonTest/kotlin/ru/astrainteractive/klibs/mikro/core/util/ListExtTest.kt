package ru.astrainteractive.klibs.mikro.core.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ListExtTest {

    @Test
    fun GIVEN_empty_list_WHEN_nextAfter_called_THEN_returns_null() {
        val list = emptyList<String>()

        assertNull(list.nextAfter("a"))
        assertNull(list.nextAfter("a", backwards = true))
    }

    @Test
    fun GIVEN_single_element_list_WHEN_nextAfter_called_THEN_returns_same_element() {
        val list = listOf("only")

        assertEquals("only", list.nextAfter("only"))
        assertEquals("only", list.nextAfter("only", backwards = true))
    }

    @Test
    fun GIVEN_list_WHEN_nextAfter_forward_THEN_advances_and_wraps_to_first() {
        val list = listOf("a", "b", "c")

        assertEquals("b", list.nextAfter("a"))
        assertEquals("c", list.nextAfter("b"))
        assertEquals("a", list.nextAfter("c"))
    }

    @Test
    fun GIVEN_list_WHEN_nextAfter_backward_THEN_retreats_and_wraps_to_last() {
        val list = listOf("a", "b", "c")

        assertEquals("c", list.nextAfter("a", backwards = true))
        assertEquals("b", list.nextAfter("c", backwards = true))
        assertEquals("a", list.nextAfter("b", backwards = true))
    }

    @Test
    fun GIVEN_unknown_element_WHEN_nextAfter_called_THEN_returns_first_element() {
        val list = listOf("a", "b", "c")

        assertEquals("a", list.nextAfter("missing"))
        assertEquals("a", list.nextAfter("missing", backwards = true))
    }
}
