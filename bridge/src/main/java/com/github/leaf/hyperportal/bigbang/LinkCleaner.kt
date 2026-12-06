package com.github.leaf.hyperportal.bigbang

import java.util.Locale

internal data class CleanedLink(
    val url: String,
    val baseUrl: String,
    val extractCode: String? = null,
)

internal data class CleanLinkResult(
    val links: List<CleanedLink>,
) {
    val isEmpty: Boolean get() = links.isEmpty()
    val primaryUrl: String get() = links.firstOrNull()?.url.orEmpty()
    val copyPayload: String get() = links.joinToString("\n") { it.url }
    val primaryExtractCode: String?
        get() = links.firstOrNull { !it.extractCode.isNullOrBlank() }?.extractCode
}

/**
 * 纯本地链接净化与重组引擎：
 * 专门处理评论区/聊天里被中文防吞插词、表情标签、全角符号、空格、
 * 残缺协议头或乱序碎片打断的网盘与普通链接，并自动将提取码拼为 ?pwd= 一键直达链接。
 */
internal object LinkCleaner {

    private data class UrlToken(
        val text: String,
        val gapBefore: String,
    )

    private data class ExtractedCodes(
        val cleanedText: String,
        val codes: List<String>,
    )

    private val ZERO_WIDTH_REGEX = Regex("[\u200B-\u200F\uFEFF\u00AD]")

    // 贴吧 / B站 / 微博常见方括号表情标签，如 [受虐滑稽]、[doge]、[tv_微笑]
    private val EMOJI_TAG_REGEX = Regex("\\[([^\\[\\]:/\\r\\n]{1,14})\\]")
    private val CJK_CHAR_REGEX = Regex("[\\u4E00-\\u9FFF\\u3400-\\u4DBF]")
    private val KNOWN_ASCII_EMOTES = setOf(
        "doge", "ok", "cry", "laugh", "smile", "haha", "good", "cool",
        "awsl", "orz", "love", "heart", "fire", "star", "clap", "wow",
    )

    // 旁路提取码匹配（避免把提取码直接粘到 URL 路径尾部，同时排除英文单词中间误匹配）
    private val EXTRACT_CODE_REGEX = Regex(
        "(?i)(?:(?:提取码|提取密码|访问码|分享码|提取|密码|口令)\\s*[:：=是为]?|(?:密|码)\\s*[:：=是为]|(?<![A-Za-z0-9?&])(?:pwd|pass(?:word)?|code)\\s*[:：=])\\s*([A-Za-z0-9]{4,8})(?![A-Za-z0-9])",
    )
    private val URL_QUERY_PWD_REGEX = Regex("(?i)[?&](?:pwd|pass|code)=([A-Za-z0-9]{4,8})")

    // 域名上下文中的中文点号替身（pan点quark点cn / pan。baidu。com）
    private val DOMAIN_DOT_SUBST_REGEX = Regex(
        "(?i)(?<=[A-Za-z0-9])\\s*(?:[。．·]|点)\\s*(?=(?:com|cn|net|org|tv|io|cc|me|xyz|top|app|dev|uk|jp|gg|hk|tw|quark|baidu|alipan|aliyundrive|lanzou[a-z]?|xunlei|uc|123pan|123684|123865|123912|123panfx|189|weiyun|github|douyin|bilibili)\\b|[A-Za-z0-9-]+(?:[。．·.]|点)(?:com|cn|net|org|tv|io|cc|me|xyz|top|app|dev))",
    )
    private val ASCII_FULLWIDTH_DOT_REGEX = Regex("(?<=[A-Za-z0-9])[。．](?=[A-Za-z0-9])")

    // 防吞干扰关键词（间隙含这些词时，即便超过 4 个汉字也应继续跨隙缝合）
    private val ANTI_CENSOR_HINT_REGEX = Regex(
        "(?:删掉|删去|删除|去掉|去除|去我|删我|删|去|和谐|防吞|空格|汉字|中文|文字|汉字去掉|去中文)",
    )

    // 完整协议强锚点
    private val SCHEME_ANCHOR_REGEX = Regex(
        "(?i)(?:https?://|magnet:\\?xt=urn:btih:|ed2k://|thunder://|ftp://)",
    )

    // 残缺协议锚点（tps://, ps://, //pan...）
    private val BROKEN_SCHEME_ANCHOR_REGEX = Regex(
        "(?i)(?:(?<![A-Za-z])(?:htp|ttp|ttps|tps|ps|htps)://|(?<!:)//(?=[A-Za-z0-9-]+\\.[A-Za-z]{2,}))",
    )

    // 常见网盘与高频短链主机名
    private val KNOWN_HOSTS = listOf(
        "pan.quark.cn",
        "pan.baidu.com",
        "yun.baidu.com",
        "www.alipan.com",
        "alipan.com",
        "www.aliyundrive.com",
        "aliyundrive.com",
        "drive.uc.cn",
        "fast.uc.cn",
        "www.123pan.com",
        "123pan.com",
        "www.123pan.cn",
        "123pan.cn",
        "www.123684.com",
        "123684.com",
        "www.123865.com",
        "123865.com",
        "www.123912.com",
        "123912.com",
        "www.123panfx.com",
        "pan.xunlei.com",
        "cloud.189.cn",
        "share.weiyun.com",
        "github.com",
        "raw.githubusercontent.com",
        "b23.tv",
        "www.bilibili.com",
        "v.douyin.com",
        "t.cn",
        "xhslink.com",
        "m.tb.cn",
        "pan.huang1111.cn",
    )

    private val KNOWN_HOST_REGEX = Regex(
        "(?i)(?:[a-z0-9-]+\\.lanzou[a-z0-9]*\\.com|" +
            KNOWN_HOSTS.joinToString("|") { Regex.escape(it) } +
            ")(?:/[A-Za-z0-9._~!$&'()*+,;=:@/%#?-]*)?",
    )

    // 通用域名（无协议头时兜底）
    private val GENERIC_DOMAIN_REGEX = Regex(
        "(?i)(?<![A-Za-z0-9@._-])((?:[A-Za-z0-9-]+\\.)+(?:com|cn|net|org|io|tv|me|cc|xyz|top|app|dev|uk|jp|gg|hk|tw|edu|gov|info|biz|pro|site|club|store|online|vip|ltd|work))(?::\\d{2,5})?(?:/[A-Za-z0-9._~!$&'()*+,;=:@/%#?-]*)?",
    )

    // 支持 ?pwd= 参数一键直达的网盘域名特征
    private val PWD_PARAM_HOST_REGEX = Regex(
        "(?i)(?:pan\\.quark\\.cn|pan\\.baidu\\.com|yun\\.baidu\\.com|alipan\\.com|aliyundrive\\.com|drive\\.uc\\.cn|fast\\.uc\\.cn|123pan\\.(?:com|cn)|123684\\.com|123865\\.com|123912\\.com|123panfx\\.com|pan\\.xunlei\\.com|cloud\\.189\\.cn|share\\.weiyun\\.com|lanzou[a-z0-9]*\\.com)",
    )

    // 已知网盘分享路径精确边界（用于判断是否已经闭合，避免把后续英文闲聊粘进去）
    private val CLOSED_CLOUD_LINK_REGEX = Regex(
        "(?i)(?:" +
            "pan\\.quark\\.cn/s/[0-9a-f]{12}|" +
            "pan\\.baidu\\.com/s/1[A-Za-z0-9_-]{21,22}|" +
            "(?:www\\.)?(?:alipan|aliyundrive)\\.com/s/[A-Za-z0-9]{11}|" +
            "drive\\.uc\\.cn/s/[0-9a-f]{16}|" +
            "(?:www\\.)?(?:123pan|123684|123865|123912|123panfx)\\.(?:com|cn)/s/[A-Za-z0-9]+-[A-Za-z0-9]+|" +
            "pan\\.xunlei\\.com/s/[A-Za-z0-9_-]{20,30}|" +
            "[a-z0-9-]+\\.lanzou[a-z0-9]*\\.com/[A-Za-z0-9]{6,14}" +
            ")",
    )

    private val SCHEME_START_TOKEN_REGEX = Regex(
        "(?i)^:?(?:https?://|magnet:\\?|ed2k://|thunder://|ftp://)",
    )

    private val CONTINUATION_PREFIX_REGEX = Regex("^[/.?&#=_-]")
    private val SHARE_PATH_REGEX = Regex("(?i)/?s/([A-Za-z0-9_-]{8,32})")
    private val MAGNET_HASH_40_REGEX = Regex("(?i)(?<![A-Za-z0-9])([0-9a-f]{40})(?![A-Za-z0-9])")
    private val MAGNET_HINT_REGEX = Regex("(?i)(?:磁力|magnet|btih|种子|hash)")

    fun extract(rawText: String): CleanLinkResult {
        if (rawText.isBlank()) return CleanLinkResult(emptyList())

        val step1 = stripEmotesAndInvisibles(rawText)
        val step2 = normalizeFullWidthAndDots(step1)
        val extracted = extractCodesSideChannel(step2)
        val workingText = extracted.cleanedText

        val tokens = tokenizeUrlRuns(workingText)
        val candidateStreams = stitchTokensIntoStreams(tokens)

        val rawLinks = LinkedHashSet<String>()
        for (stream in candidateStreams) {
            extractLinksFromStream(stream, rawLinks)
        }

        // 若正常顺序仍未抽到完整链接（或只剩零散乱序片段），启用乱序碎片重组
        if (rawLinks.isEmpty() || rawLinks.all { isIncompleteShareUrl(it) }) {
            val reordered = tryReassembleOutOfOrder(rawText, workingText, tokens)
            if (reordered.isNotEmpty()) {
                rawLinks.removeAll { isIncompleteShareUrl(it) }
                rawLinks.addAll(reordered)
            }
        }

        // 兜底：若原文存在明显磁力关键词 + 40 位 hex 哈希
        if (rawLinks.isEmpty() && MAGNET_HINT_REGEX.containsMatchIn(rawText)) {
            val compactHexSource = workingText.replace(Regex("[^A-Za-z0-9]+"), "")
            val hexMatch = MAGNET_HASH_40_REGEX.find(workingText)
                ?: MAGNET_HASH_40_REGEX.find(compactHexSource)
            if (hexMatch != null) {
                rawLinks.add("magnet:?xt=urn:btih:${hexMatch.groupValues[1].uppercase(Locale.ROOT)}")
            }
        }

        if (rawLinks.isEmpty()) return CleanLinkResult(emptyList())

        val cleanedList = attachExtractCodes(rawLinks.toList(), extracted.codes)
        return CleanLinkResult(cleanedList)
    }

    /**
     * 判断一段文本本身是否是可直接打开的 URL（用于增强悬浮条「搜索」按钮直接打开链接）。
     */
    fun isDirectlyOpenableUrl(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.startsWith(':') || trimmed.any { it.isWhitespace() }) {
            return false
        }
        return SCHEME_START_TOKEN_REGEX.containsMatchIn(trimmed)
    }

    /**
     * 将干净链接按语义切分成若干短词格，避免单格超过 boom_chip_layout 260dp 被省略号截断，
     * 同时保证全选拼接结果与原始干净链接 100% 一致且支持拆字微调。
     */
    fun buildWordSegments(links: List<CleanedLink>): Pair<String, IntArray> {
        val fullText = StringBuilder()
        val spans = ArrayList<Int>()
        for ((index, item) in links.withIndex()) {
            if (index > 0) {
                fullText.append('\n')
            }
            val url = item.url
            val pieces = splitUrlIntoReadableChips(url)
            for (piece in pieces) {
                if (piece.isEmpty()) continue
                val start = fullText.length
                fullText.append(piece)
                val endInclusive = fullText.length - 1
                spans.add(start)
                spans.add(endInclusive)
            }
        }
        spans.add(-1)
        return fullText.toString() to spans.toIntArray()
    }

    private fun splitUrlIntoReadableChips(url: String): List<String> {
        val rawPieces = ArrayList<String>()
        val schemeIdx = url.indexOf("://")
        var cursor = 0
        if (schemeIdx > 0) {
            rawPieces.add(url.substring(0, schemeIdx + 3))
            cursor = schemeIdx + 3
            val rest = url.substring(cursor)
            val hostEndOffset = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
            if (hostEndOffset > 0) {
                rawPieces.add(rest.substring(0, hostEndOffset))
                cursor += hostEndOffset
            } else if (hostEndOffset == -1 && rest.isNotEmpty()) {
                rawPieces.add(rest)
                cursor = url.length
            }
        } else if (url.startsWith("magnet:?", ignoreCase = true)) {
            rawPieces.add("magnet:?")
            cursor = 8
        }

        if (cursor < url.length) {
            val tail = url.substring(cursor)
            // 按 / ? & # 保持语义边界分段，把前缀符号粘在短前缀或 query 前
            val segmentRegex = Regex("/s/|/[A-Za-z0-9._~%-]+|\\?[^&#]+|&[^&#]+|#[^\\s]+|[^/?&#]+")
            var pos = 0
            for (m in segmentRegex.findAll(tail)) {
                if (m.range.first > pos) {
                    rawPieces.add(tail.substring(pos, m.range.first))
                }
                rawPieces.add(m.value)
                pos = m.range.last + 1
            }
            if (pos < tail.length) {
                rawPieces.add(tail.substring(pos))
            }
        }

        // 把超过 18 个字符的单片再细分，杜绝超过 260dp 出现省略号
        val result = ArrayList<String>()
        for (piece in rawPieces) {
            if (piece.length <= 18) {
                result.add(piece)
            } else {
                var i = 0
                while (i < piece.length) {
                    val end = minOf(i + 16, piece.length)
                    result.add(piece.substring(i, end))
                    i = end
                }
            }
        }
        return result
    }

    private fun stripEmotesAndInvisibles(text: String): String {
        val noZero = ZERO_WIDTH_REGEX.replace(text, "")
        return EMOJI_TAG_REGEX.replace(noZero) { match ->
            val inner = match.groupValues[1].trim()
            val lower = inner.lowercase(Locale.ROOT)
            if (CJK_CHAR_REGEX.containsMatchIn(inner) ||
                lower in KNOWN_ASCII_EMOTES ||
                lower.startsWith("tv_")
            ) {
                " "
            } else {
                match.value
            }
        }
    }

    private fun normalizeFullWidthAndDots(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when {
                ch in '\uFF01'..'\uFF5E' -> sb.append((ch.code - 0xFEE0).toChar())
                ch == '\u3000' -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        var out = sb.toString()
        out = ASCII_FULLWIDTH_DOT_REGEX.replace(out, ".")
        out = DOMAIN_DOT_SUBST_REGEX.replace(out, ".")
        return out
    }

    private fun extractCodesSideChannel(text: String): ExtractedCodes {
        val codes = ArrayList<String>()
        val cleaned = EXTRACT_CODE_REGEX.replace(text) { match ->
            val code = match.groupValues[1]
            codes.add(code)
            " "
        }
        return ExtractedCodes(cleaned, codes)
    }

    private fun isUrlAsciiChar(ch: Char): Boolean {
        if (ch.code !in 0x21..0x7E) return false
        return when (ch) {
            '<', '>', '"', '{', '}', '|', '\\', '^', '`', '[', ']' -> false
            else -> true
        }
    }

    private fun tokenizeUrlRuns(text: String): List<UrlToken> {
        val tokens = ArrayList<UrlToken>()
        val gap = StringBuilder()
        val run = StringBuilder()
        for (ch in text) {
            if (isUrlAsciiChar(ch)) {
                run.append(ch)
            } else {
                if (run.isNotEmpty()) {
                    tokens.add(UrlToken(run.toString(), gap.toString()))
                    run.setLength(0)
                    gap.setLength(0)
                }
                gap.append(ch)
            }
        }
        if (run.isNotEmpty()) {
            tokens.add(UrlToken(run.toString(), gap.toString()))
        }
        return tokens
    }

    private fun stitchTokensIntoStreams(tokens: List<UrlToken>): List<String> {
        if (tokens.isEmpty()) return emptyList()
        val streams = ArrayList<String>()
        val current = StringBuilder()

        for (idx in tokens.indices) {
            val tok = tokens[idx]
            if (current.isEmpty()) {
                current.append(tok.text)
                continue
            }

            val curStr = current.toString()
            val shouldBreak = shouldBreakBeforeToken(curStr, tok, tokens, idx)
            if (shouldBreak) {
                streams.add(curStr)
                current.setLength(0)
                current.append(tok.text)
            } else {
                current.append(tok.text)
            }
        }
        if (current.isNotEmpty()) {
            streams.add(current.toString())
        }
        return streams
    }

    private fun shouldBreakBeforeToken(
        current: String,
        next: UrlToken,
        allTokens: List<UrlToken>,
        nextIdx: Int,
    ): Boolean {
        val gap = next.gapBefore
        val nextText = next.text
        val hasCurrentComplete = hasCompleteUrl(current)

        // 1. 新 token 本身以完整协议开头，且当前已经形成有效链接（或当前只是乱序前置路径）→ 拆成新流
        if (SCHEME_START_TOKEN_REGEX.containsMatchIn(nextText) &&
            (hasCurrentComplete || SHARE_PATH_REGEX.containsMatchIn(current))
        ) {
            return true
        }

        // 2. 当前已经形成有效链接，且接下来两片会组合成新协议（如 ht + tps://）
        if (hasCurrentComplete && nextIdx + 1 < allTokens.size) {
            val pair = nextText + allTokens[nextIdx + 1].text
            if (SCHEME_START_TOKEN_REGEX.containsMatchIn(pair) &&
                !SCHEME_START_TOKEN_REGEX.containsMatchIn(allTokens[nextIdx + 1].text)
            ) {
                return true
            }
        }

        // 3. 当前已完整闭合为已知网盘分享链接，除非后继是 query/fragment/路径续接，否则断开
        if (isClosedCloudLink(current) && !CONTINUATION_PREFIX_REGEX.containsMatchIn(nextText)) {
            return true
        }

        // 4. 当前已有完整链接（或前置分享路径）且后继直接是另一个已知域名开头 → 断开
        val nextBody = nextText.trimStart(':')
        if ((hasCurrentComplete || SHARE_PATH_REGEX.containsMatchIn(current)) &&
            KNOWN_HOST_REGEX.find(nextBody)?.range?.first == 0
        ) {
            return true
        }

        // 5. 若当前已是完整 URL（且在 host 之后已有路径），且间隙是换行或较长普通中文叙述（不含防吞提示词），
        //    同时后继不是符号/路径续接 → 断开，防止把后面的英文闲聊粘进 URL
        val hasPath = hasPathAfterHost(current)
        if (hasCurrentComplete && hasPath && !CONTINUATION_PREFIX_REGEX.containsMatchIn(nextText)) {
            val isAntiCensorGap = ANTI_CENSOR_HINT_REGEX.containsMatchIn(gap)
            if (!isAntiCensorGap) {
                val cjkCount = CJK_CHAR_REGEX.findAll(gap).count()
                val endsWithJoiner = current.endsWith("/") || current.endsWith(".") || current.endsWith(":")
                if (gap.contains('\n') && !endsWithJoiner) {
                    return true
                }
                if (cjkCount >= 4 && !endsWithJoiner) {
                    return true
                }
                // 纯空格隔开的常见英文礼貌词 / 备注词（如 "https://pan.quark.cn/s/xxx thanks"）
                if (gap.isNotEmpty() && gap.all { it == ' ' || it == '\t' } &&
                    !endsWithJoiner &&
                    nextText.matches(Regex("(?i)[a-z]{3,}")) &&
                    !nextText.equals("com", ignoreCase = true) &&
                    !nextText.equals("cn", ignoreCase = true) &&
                    !nextText.equals("net", ignoreCase = true)
                ) {
                    return true
                }
            }
        }

        return false
    }

    private fun hasPathAfterHost(s: String): Boolean {
        val scheme = SCHEME_ANCHOR_REGEX.find(s)
        val afterScheme = if (scheme != null) s.substring(scheme.range.last + 1) else s
        return afterScheme.contains('/')
    }

    private fun hasCompleteUrl(s: String): Boolean {
        val scheme = SCHEME_ANCHOR_REGEX.find(s)
        if (scheme != null) {
            val after = s.substring(scheme.range.last + 1)
            if (scheme.value.startsWith("magnet:", ignoreCase = true)) {
                return after.length >= 32
            }
            val hostPart = after.substringBefore('/').substringBefore('?').substringBefore('#')
                .substringBefore(':').lowercase(Locale.ROOT)
            return isValidHost(hostPart) && KNOWN_TLD_REGEX.containsMatchIn(hostPart)
        }
        return KNOWN_HOST_REGEX.containsMatchIn(s)
    }

    private val KNOWN_TLD_REGEX = Regex(
        "\\.(?:com|cn|net|org|io|tv|me|cc|xyz|top|app|dev|uk|jp|gg|hk|tw|edu|gov|info|biz|pro|site|club|store|online|vip|ltd|work)$",
    )

    private fun isClosedCloudLink(s: String): Boolean {
        val match = CLOSED_CLOUD_LINK_REGEX.find(s) ?: return false
        return match.range.last >= s.length - 1
    }

    private fun extractLinksFromStream(stream: String, out: MutableSet<String>) {
        if (stream.isBlank()) return

        // 优先查找所有协议锚点（从锚点切分，天然切除前面的 hxy: / 昵称前缀）
        val schemeMatches = SCHEME_ANCHOR_REGEX.findAll(stream).toList()
        if (schemeMatches.isNotEmpty()) {
            for (i in schemeMatches.indices) {
                val start = schemeMatches[i].range.first
                val end = if (i + 1 < schemeMatches.size) {
                    schemeMatches[i + 1].range.first
                } else {
                    stream.length
                }
                val slice = trimTrailingGarbage(stream.substring(start, end))
                val normalized = normalizeUrlCandidate(slice)
                if (normalized != null) {
                    out.add(normalized)
                }
            }
            return
        }

        // 次选：残缺协议锚点（如 tps://pan.quark.cn/s/... 或 //pan.quark.cn/s/...）
        val brokenMatches = BROKEN_SCHEME_ANCHOR_REGEX.findAll(stream).toList()
        if (brokenMatches.isNotEmpty()) {
            for (i in brokenMatches.indices) {
                val bodyStart = brokenMatches[i].range.last + 1
                val end = if (i + 1 < brokenMatches.size) {
                    brokenMatches[i + 1].range.first
                } else {
                    stream.length
                }
                val slice = "https://" + trimTrailingGarbage(stream.substring(bodyStart, end))
                val normalized = normalizeUrlCandidate(slice)
                if (normalized != null) {
                    out.add(normalized)
                }
            }
            return
        }

        // 第三选：无协议头的已知网盘/常见域名
        val knownMatches = KNOWN_HOST_REGEX.findAll(stream).toList()
        if (knownMatches.isNotEmpty()) {
            for (m in knownMatches) {
                val slice = "https://" + trimTrailingGarbage(m.value)
                val normalized = normalizeUrlCandidate(slice)
                if (normalized != null) {
                    out.add(normalized)
                }
            }
            return
        }

        // 第四选：通用域名（要求带路径或至少二级域名 + 常见 TLD）
        val genericMatches = GENERIC_DOMAIN_REGEX.findAll(stream).toList()
        for (m in genericMatches) {
            val raw = trimTrailingGarbage(m.value)
            val slice = "https://$raw"
            val normalized = normalizeUrlCandidate(slice)
            if (normalized != null) {
                out.add(normalized)
            }
        }
    }

    private fun trimTrailingGarbage(raw: String): String {
        var s = raw.trim()
        // 去掉末尾常见的标点、括号、引号
        while (s.isNotEmpty()) {
            val last = s.last()
            val shouldDrop = when (last) {
                ',', '.', ';', '!', '?', '\'', '"', ':', ')', ']', '}' -> {
                    // 保留平衡括号，如维基百科 URL
                    if (last == ')' && s.count { it == '(' } >= s.count { it == ')' }) {
                        false
                    } else {
                        true
                    }
                }
                else -> false
            }
            if (shouldDrop) {
                s = s.dropLast(1)
            } else {
                break
            }
        }
        return s
    }

    private fun normalizeUrlCandidate(candidate: String): String? {
        if (candidate.length < 8) return null
        if (candidate.startsWith("magnet:", ignoreCase = true)) {
            return if (candidate.length >= 45) candidate else null
        }
        if (candidate.startsWith("ed2k://", ignoreCase = true) ||
            candidate.startsWith("thunder://", ignoreCase = true)
        ) {
            return if (candidate.length >= 16) candidate else null
        }

        val schemeEnd = candidate.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = candidate.substring(0, schemeEnd).lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https" && scheme != "ftp") return null

        val rest = candidate.substring(schemeEnd + 3)
        if (rest.isEmpty()) return null
        val hostEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val hostPort = if (hostEnd == -1) rest else rest.substring(0, hostEnd)
        val pathAndMore = if (hostEnd == -1) "" else rest.substring(hostEnd)

        val host = hostPort.substringBefore(':').lowercase(Locale.ROOT)
        if (!isValidHost(host)) return null

        val rebuilt = "$scheme://${hostPort.lowercase(Locale.ROOT)}$pathAndMore"
        return clampKnownCloudTail(rebuilt)
    }

    private fun isValidHost(host: String): Boolean {
        if (host.length < 4 || !host.contains('.') || host.startsWith('.') || host.endsWith('.')) {
            return false
        }
        val labels = host.split('.')
        if (labels.size < 2) return false
        val tld = labels.last()
        if (tld.length < 2 || !tld.all { it in 'a'..'z' }) return false
        return labels.all { label ->
            label.isNotEmpty() &&
                label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' } &&
                !label.startsWith('-') && !label.endsWith('-')
        }
    }

    /**
     * 防止已知网盘定长分享码尾部误粘无关英文字母（保留合法的 ?/# 参数）。
     */
    private fun clampKnownCloudTail(url: String): String {
        val quark = Regex("^(https?://pan\\.quark\\.cn/s/[0-9a-fA-F]{12})([A-Za-z0-9]+)(.*)$")
            .matchEntire(url)
        if (quark != null) {
            val extra = quark.groupValues[2]
            val rest = quark.groupValues[3]
            // 若紧跟的是非 query/fragment 的多余英文字母，直接裁掉
            if (rest.isEmpty() || rest.startsWith("?") || rest.startsWith("#")) {
                if (extra.isNotEmpty()) {
                    return quark.groupValues[1] + rest
                }
            }
        }
        return url
    }

    private fun isIncompleteShareUrl(url: String): Boolean {
        return url.endsWith("/s", ignoreCase = true) ||
            url.endsWith("/s/", ignoreCase = true) ||
            Regex("(?i)^https?://(?:pan\\.quark\\.cn|pan\\.baidu\\.com|(?:www\\.)?(?:alipan|aliyundrive)\\.com|drive\\.uc\\.cn|pan\\.xunlei\\.com)/?$")
                .matches(url)
    }

    /**
     * 乱序碎片重组：处理把域名和 /s/xxxx 分享码拆开甚至倒序写的场景，
     * 或只给了 /s/xxxx + 网盘名称关键词（夸克/百度/阿里/UC/123/迅雷）的场景。
     */
    private fun tryReassembleOutOfOrder(
        rawText: String,
        workingText: String,
        tokens: List<UrlToken>,
    ): List<String> {
        val compact = tokens.joinToString(" ") { it.text }

        // 1. 找可用 host（先查文本里有没有真实域名，再按网盘关键词兜底）
        val host = KNOWN_HOST_REGEX.find(compact)?.value?.substringBefore('/')?.lowercase(Locale.ROOT)
            ?: inferCloudHostFromKeywords(rawText)
            ?: return emptyList()

        // 2. 找分享路径 /s/xxxx 或孤立分享码
        val shareMatch = SHARE_PATH_REGEX.find(compact)
            ?: SHARE_PATH_REGEX.find(workingText.replace(Regex("\\s+"), ""))
        val shareId = shareMatch?.groupValues?.get(1) ?: findOrphanShareId(host, tokens)
            ?: return emptyList()

        val assembled = normalizeUrlCandidate("https://$host/s/$shareId") ?: return emptyList()
        return listOf(assembled)
    }

    private fun inferCloudHostFromKeywords(rawText: String): String? {
        return when {
            rawText.contains("夸克") || rawText.contains("quark", ignoreCase = true) -> "pan.quark.cn"
            rawText.contains("百度") || rawText.contains("度盘") || rawText.contains("baidu", ignoreCase = true) -> "pan.baidu.com"
            rawText.contains("阿里") || rawText.contains("alipan", ignoreCase = true) -> "www.alipan.com"
            rawText.contains("123云盘") || rawText.contains("123网盘") || rawText.contains("123pan", ignoreCase = true) -> "www.123pan.com"
            rawText.contains("UC网盘", ignoreCase = true) || rawText.contains("uc盘", ignoreCase = true) -> "drive.uc.cn"
            rawText.contains("迅雷") -> "pan.xunlei.com"
            else -> null
        }
    }

    private fun findOrphanShareId(host: String, tokens: List<UrlToken>): String? {
        return when (host) {
            "pan.quark.cn" -> tokens.firstOrNull { it.text.matches(Regex("[0-9a-fA-F]{12}")) }?.text
            "pan.baidu.com" -> tokens.firstOrNull { it.text.matches(Regex("1[A-Za-z0-9_-]{21,22}")) }?.text
            "www.alipan.com" -> tokens.firstOrNull { it.text.matches(Regex("[A-Za-z0-9]{11}")) }?.text
            "drive.uc.cn" -> tokens.firstOrNull { it.text.matches(Regex("[0-9a-fA-F]{16}")) }?.text
            "www.123pan.com" -> tokens.firstOrNull { it.text.matches(Regex("[A-Za-z0-9]{4,12}-[A-Za-z0-9]{4,12}")) }?.text
            else -> null
        }
    }

    private fun attachExtractCodes(urls: List<String>, codes: List<String>): List<CleanedLink> {
        return urls.mapIndexed { index, baseUrl ->
            val embeddedCode = URL_QUERY_PWD_REGEX.find(baseUrl)?.groupValues?.get(1)
            val assignedCode = embeddedCode ?: codes.getOrNull(index) ?: codes.firstOrNull()
            val finalUrl = if (!assignedCode.isNullOrBlank() &&
                embeddedCode == null &&
                PWD_PARAM_HOST_REGEX.containsMatchIn(baseUrl)
            ) {
                appendPwdParam(baseUrl, assignedCode)
            } else {
                baseUrl
            }
            CleanedLink(
                url = finalUrl,
                baseUrl = baseUrl,
                extractCode = assignedCode,
            )
        }
    }

    private fun appendPwdParam(url: String, code: String): String {
        val hashIdx = url.indexOf('#')
        val beforeHash = if (hashIdx >= 0) url.substring(0, hashIdx) else url
        val hashPart = if (hashIdx >= 0) url.substring(hashIdx) else ""
        val sep = if (beforeHash.contains('?')) '&' else '?'
        return "$beforeHash${sep}pwd=$code$hashPart"
    }
}
