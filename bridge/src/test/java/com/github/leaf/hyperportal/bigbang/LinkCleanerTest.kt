package com.github.leaf.hyperportal.bigbang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkCleanerTest {

    @Test
    fun cleansQuarkLinkWithChineseInterleavingPrefixAndEmote() {
        val raw = "轻染hxy:ht删掉我tps://删掉我pan.qua删掉我rk删掉我.cn/s/df7692510e8e[受虐滑稽]"
        val res = LinkCleaner.extract(raw)
        assertEquals(1, res.links.size)
        assertEquals("https://pan.quark.cn/s/df7692510e8e", res.primaryUrl)
        assertNull(res.primaryExtractCode)
    }

    @Test
    fun appendsExtractCodeAsDirectPwdParam() {
        val raw = "百度网盘分享 ht去掉我tps://pan.去baidu.掉com/s/1AbCdEfGhIjKlMnOpQrStUv 提取码：8k2p 复制打开"
        val res = LinkCleaner.extract(raw)
        assertEquals(1, res.links.size)
        assertEquals("https://pan.baidu.com/s/1AbCdEfGhIjKlMnOpQrStUv?pwd=8k2p", res.primaryUrl)
        assertEquals("8k2p", res.primaryExtractCode)
    }

    @Test
    fun insertsPwdBeforeFragmentHash() {
        val raw = "夸克 https://pan.quark.cn/s/df7692510e8e#/list/share 提取码: a1b2"
        val res = LinkCleaner.extract(raw)
        assertEquals(1, res.links.size)
        assertEquals("https://pan.quark.cn/s/df7692510e8e?pwd=a1b2#/list/share", res.primaryUrl)
        assertEquals("a1b2", res.primaryExtractCode)
    }

    @Test
    fun handlesFullWidthAndChineseDotSubstitutes() {
        val raw = "链接：ｈｔｔｐｓ：／／pan点quark点cn/s/df7692510e8e"
        val res = LinkCleaner.extract(raw)
        assertEquals(1, res.links.size)
        assertEquals("https://pan.quark.cn/s/df7692510e8e", res.primaryUrl)
    }

    @Test
    fun repairsBrokenOrMissingScheme() {
        val raw1 = "tps://pan.quark.cn/s/df7692510e8e"
        assertEquals("https://pan.quark.cn/s/df7692510e8e", LinkCleaner.extract(raw1).primaryUrl)

        val raw2 = "地址 pan.quark.cn/s/df7692510e8e 拿走不谢"
        assertEquals("https://pan.quark.cn/s/df7692510e8e", LinkCleaner.extract(raw2).primaryUrl)
    }

    @Test
    fun reassemblesOutOfOrderDomainAndSharePath() {
        val raw = "/s/df7692510e8e 夸克网盘 pan.quark.cn 提取码：9x8y"
        val res = LinkCleaner.extract(raw)
        assertEquals(1, res.links.size)
        assertEquals("https://pan.quark.cn/s/df7692510e8e?pwd=9x8y", res.primaryUrl)
        assertEquals("9x8y", res.primaryExtractCode)
    }

    @Test
    fun splitsMultipleLinksCleanly() {
        val raw = "夸克：ht删tps://pan.quark.cn/s/df7692510e8e 备用：https://github.com/liyunkkk/HyperPortal"
        val res = LinkCleaner.extract(raw)
        assertEquals(2, res.links.size)
        assertEquals("https://pan.quark.cn/s/df7692510e8e", res.links[0].url)
        assertEquals("https://github.com/liyunkkk/HyperPortal", res.links[1].url)
    }

    @Test
    fun returnsEmptyWhenNoLinkPresent() {
        val res = LinkCleaner.extract("今天天气真不错，没有什么链接[滑稽]")
        assertTrue(res.isEmpty)
    }

    @Test
    fun buildWordSegmentsReconstructsExactUrls() {
        val links = listOf(
            CleanedLink(
                url = "https://pan.quark.cn/s/df7692510e8e?pwd=8k2p",
                baseUrl = "https://pan.quark.cn/s/df7692510e8e",
                extractCode = "8k2p",
            ),
        )
        val (text, segment) = LinkCleaner.buildWordSegments(links)
        assertEquals("https://pan.quark.cn/s/df7692510e8e?pwd=8k2p", text)
        val sepIdx = segment.indexOf(-1)
        assertTrue(sepIdx > 0 && sepIdx % 2 == 0)
        val rebuilt = StringBuilder()
        var i = 0
        while (i < sepIdx) {
            val piece = text.substring(segment[i], segment[i + 1] + 1)
            assertTrue("chip piece too long: $piece", piece.length <= 18)
            rebuilt.append(piece)
            i += 2
        }
        assertEquals(text, rebuilt.toString())
        assertTrue(LinkCleaner.isDirectlyOpenableUrl(text))
        assertFalse(LinkCleaner.isDirectlyOpenableUrl("普通中文文本"))
    }
}
