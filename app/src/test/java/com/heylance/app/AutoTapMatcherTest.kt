package com.heylance.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoTapMatcherTest {
    @Test
    fun exactName() {
        assertTrue(AutoTapMatcher.matches("Alpha", "Alpha", ""))
    }

    @Test
    fun chatWithName() {
        assertTrue(AutoTapMatcher.matches("Chat with Alpha", "Alpha", ""))
    }

    @Test
    fun roleSuffixLabel() {
        assertTrue(AutoTapMatcher.matches("Alpha · Helper", "Alpha", "Alpha · Helper"))
        assertTrue(AutoTapMatcher.matches("Chat with Alpha · Helper", "Alpha", "Alpha · Helper"))
    }

    @Test
    fun doesNotMatchDifferentBot() {
        assertFalse(AutoTapMatcher.matches("Chat with Beta", "Alpha", "Alpha"))
        assertFalse(AutoTapMatcher.matches("Alphabet soup", "Beta", "Beta"))
    }

    @Test
    fun fullSidebarLabelWithRole() {
        assertTrue(
            AutoTapMatcher.matches(
                "Julio · Financial Planner",
                "Julio",
                "Julio · Financial Planner",
            )
        )
        assertTrue(
            AutoTapMatcher.matches(
                "Sherry · Admin Assistant",
                "Sherry",
                "Sherry · Admin Assistant",
            )
        )
        assertTrue(
            AutoTapMatcher.matches(
                "Lance · Gaming expert",
                "Lance",
                "Lance · Gaming expert",
            )
        )
    }

    @Test
    fun sidebarLabelInsideLargerNodeText() {
        assertTrue(
            AutoTapMatcher.matches(
                "Chat with Julio · Financial Planner",
                "Julio",
                "Julio · Financial Planner",
            )
        )
        assertTrue(
            AutoTapMatcher.matches(
                "Julio · Financial Planner\nLast message today",
                "Julio",
                "Julio · Financial Planner",
            )
        )
    }

    @Test
    fun roleLabelDoesNotMatchADifferentBot() {
        assertFalse(
            AutoTapMatcher.matches(
                "Julio · Financial Planner",
                "Sherry",
                "Sherry · Admin Assistant",
            )
        )
    }
}
