package com.lektvo.reader.domain.import

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookNameParserTest {

    @Test
    fun bracketedTitleWithAuthor() {
        val parsed = BookNameParser.parse("《三体》刘慈欣.txt")
        assertEquals("三体", parsed.title)
        assertEquals("刘慈欣", parsed.author)
    }

    @Test
    fun bracketedTitleWithoutAuthor() {
        val parsed = BookNameParser.parse("《三体》.txt")
        assertEquals("三体", parsed.title)
        assertNull(parsed.author)
    }

    @Test
    fun dashSeparated() {
        val parsed = BookNameParser.parse("三体-刘慈欣.txt")
        assertEquals("三体", parsed.title)
        assertEquals("刘慈欣", parsed.author)
    }

    @Test
    fun emDashSeparated() {
        val parsed = BookNameParser.parse("三体 — 刘慈欣.txt")
        assertEquals("三体", parsed.title)
        assertEquals("刘慈欣", parsed.author)
    }

    @Test
    fun spaceSeparated() {
        val parsed = BookNameParser.parse("三体 刘慈欣.txt")
        assertEquals("三体", parsed.title)
        assertEquals("刘慈欣", parsed.author)
    }

    @Test
    fun noStructure() {
        val parsed = BookNameParser.parse("novel123.txt")
        assertEquals("novel123", parsed.title)
        assertNull(parsed.author)
    }

    @Test
    fun stripsTrailingDecorations() {
        val parsed = BookNameParser.parse("三体【精校版】.txt")
        assertEquals("三体", parsed.title)
        assertNull(parsed.author)
    }

    @Test
    fun sentenceLikeSuffixIsNotTreatedAsAuthor() {
        val parsed = BookNameParser.parse("这就是江湖，一段往事.txt")
        assertEquals("这就是江湖，一段往事", parsed.title)
        assertNull(parsed.author)
    }

    @Test
    fun handlesExtensionlessName() {
        val parsed = BookNameParser.parse("无名书")
        assertEquals("无名书", parsed.title)
    }
}
