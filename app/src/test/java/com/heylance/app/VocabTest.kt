package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VocabTest {
    @Before
    fun loadFixture() {
        Vocab.useForTests(setOf("hey", "alpha", "beta", "sen", "pie", "croak", "open", "app", "lance"))
    }

    @Test
    fun flagsOutOfVocabWords() {
        assertEquals(listOf("senpai", "grok"), Vocab.unknownWords("hey senpai, hey grok"))
    }

    @Test
    fun aliasesAreInVocab() {
        assertTrue(Vocab.unknownWords("hey sen pie, hey croak").isEmpty())
    }
}
