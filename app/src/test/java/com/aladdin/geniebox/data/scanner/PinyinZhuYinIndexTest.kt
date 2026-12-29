package com.aladdin.geniebox.data.scanner

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinZhuYinIndexTest {

    @Test
    fun matchesEnglishCaseInsensitive() {
        val (pinyin, zhuyin) = PinyinZhuYinIndex.generateSearchIndex("Super Mario World (U) [!]")
        assertTrue(PinyinZhuYinIndex.matches("Super Mario World (U) [!]", pinyin, zhuyin, "mario"))
        assertTrue(PinyinZhuYinIndex.matches("Super Mario World (U) [!]", pinyin, zhuyin, "SUPER"))
        assertFalse(PinyinZhuYinIndex.matches("Super Mario World (U) [!]", pinyin, zhuyin, "zelda"))
    }

    @Test
    fun matchesChineseByPinyinAndZhuyin() {
        val title = "超級瑪莉歐賽車"
        val (pinyin, zhuyin) = PinyinZhuYinIndex.generateSearchIndex(title)
        assertTrue(PinyinZhuYinIndex.matches(title, pinyin, zhuyin, "cjmlosc"))
        assertTrue(PinyinZhuYinIndex.matches(title, pinyin, zhuyin, "chaoji"))
        assertTrue(PinyinZhuYinIndex.matches(title, pinyin, zhuyin, "ㄔㄐ"))
        assertTrue(PinyinZhuYinIndex.matches(title, pinyin, zhuyin, "超级"))
        assertFalse(PinyinZhuYinIndex.matches(title, pinyin, zhuyin, "ㄌㄎㄖ"))
    }

    @Test
    fun blankQueryMatchesAnyTitle() {
        val (pinyin, zhuyin) = PinyinZhuYinIndex.generateSearchIndex("Excitebike")
        assertTrue(PinyinZhuYinIndex.matches("Excitebike", pinyin, zhuyin, ""))
        assertTrue(PinyinZhuYinIndex.matches("Excitebike", pinyin, zhuyin, "   "))
    }
}
