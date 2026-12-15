package com.sunmi.tapro.taplink.communication.logstore

/**
 * 交易原始报文的日志遮蔽（SPEC-SDK-LOG-PULL-001 v1.2 R14）。
 *
 * 把 JSON 文本中 [MASKED_KEYS] 的值整体替换为 `"***"`，其余内容逐字保留。支持：
 * - 普通 JSON，值为字符串、对象、数组、null、数字或布尔；
 * - 嵌套在字符串里的转义 JSON（如请求帧的 `bizData`），任意嵌套层数：同一层的引号前反斜杠数相同，
 *   因此以“键的开引号前反斜杠数”作为该层的转义级别，值的边界按同一级别判断；
 * - 截断或不合法的文本：找不到值的结束位置、或值区间为空时，把键之后的剩余内容全部视为该值并遮蔽（fail-closed），
 *   宁可多遮不泄漏；
 * - 引号判定按转义层级：第 L 层（L 个反斜杠，L = 2^d - 1）的闭引号前反斜杠数 b 满足 `b >= L` 且
 *   `(b - L) % (2 * (L + 1)) == 0`，从而值末尾的转义反斜杠（如 `"a\\"`）不会被误判。
 *
 * 不做 JSON 解析与重建，避免改变字段顺序、数字格式与转义方式，保证非敏感字段逐字不变。
 * 本对象不调用 `LogUtil`。
 */
object SdkLogRedactor {

    /** 单条原始报文 INFO 输出的字符上限（R20）。 */
    const val MAX_FRAME_LOG_CHARS = 16 * 1024

    /** 遮蔽后的值内容。 */
    const val MASK = "***"

    /** 需遮蔽的 JSON 键（R14）；secretKey 正常不会出现在报文中，作为防御性兜底。 */
    private val MASKED_KEYS = listOf("cardholderName", "expiryDate", "receiptJson", "appSign", "secretKey")

    /** 冒号两侧允许的空白：真实空白，以及嵌套 JSON 中被转义的换行/回车/制表符（如 `\n`）。 */
    private const val GAP = "(?:\\s|\\\\+[nrt])*"

    /**
     * 匹配“键 + 冒号”：开引号前的反斜杠串（第 1 组）即该层转义级别，闭引号前须为同样的反斜杠串（\1）。
     * 负向后顾保证第 1 组取到了开引号前的全部反斜杠。
     */
    private val KEY_REGEX = Regex(
        "(?<!\\\\)(\\\\*)\"(" + MASKED_KEYS.joinToString("|") + ")\\1\"" + GAP + ":" + GAP
    )

    /**
     * 遮蔽 JSON 文本中的敏感键值。
     *
     * @param text 原始报文文本；null 时返回字符串 "null"
     * @return 遮蔽后的文本；非 JSON 或不含敏感键时原样返回
     */
    @JvmStatic
    fun redact(text: String?): String {
        if (text == null) return "null"
        if (text.isEmpty()) return text
        var match = KEY_REGEX.find(text) ?: return text
        val out = StringBuilder(text.length)
        var cursor = 0
        while (true) {
            val level = match.groupValues[1].length
            val valueStart = match.range.last + 1
            val found = valueEndOf(text, valueStart, level)
            // 值区间为空（无法识别值的起点）时 fail-closed：遮蔽到文本末尾
            val valueEnd = if (found <= valueStart) text.length else found
            val quote = "\\".repeat(level) + "\""
            out.append(text, cursor, valueStart).append(quote).append(MASK).append(quote)
            cursor = valueEnd
            if (cursor >= text.length) break
            match = KEY_REGEX.find(text, cursor) ?: break
        }
        if (cursor < text.length) out.append(text, cursor, text.length)
        return out.toString()
    }

    /**
     * 供 INFO 输出：先遮蔽，再截断到 [MAX_FRAME_LOG_CHARS] 字符并标注被截掉的长度。
     *
     * @param text 原始报文文本
     * @return 可直接写入日志的文本
     */
    @JvmStatic
    fun forLog(text: String?): String = forLog(text, ::redact)

    /**
     * [forLog] 的实现：遮蔽函数可注入以便测试异常兜底。
     *
     * 遮蔽过程意外抛出异常时不向调用方抛出（日志不得影响交易），也绝不输出原文，只给出长度与异常类名。
     *
     * @param text 原始报文文本
     * @param redactor 遮蔽函数
     * @return 可直接写入日志的文本
     */
    internal fun forLog(text: String?, redactor: (String?) -> String): String {
        val redacted = try {
            redactor(text)
        } catch (t: Throwable) {
            return "[redaction failed: ${text?.length ?: 0} chars, ${t.javaClass.simpleName}]"
        }
        if (redacted.length <= MAX_FRAME_LOG_CHARS) return redacted
        return redacted.substring(0, MAX_FRAME_LOG_CHARS) +
            "…[truncated ${redacted.length - MAX_FRAME_LOG_CHARS} chars]"
    }

    /**
     * 计算值的结束位置（不含）。
     *
     * @param text 全文
     * @param start 值的起始位置（冒号与空白之后）
     * @param level 该层转义级别（引号前的反斜杠数）
     * @return 值之后第一个字符的位置；找不到结束时返回 `text.length`
     */
    private fun valueEndOf(text: String, start: Int, level: Int): Int {
        if (start >= text.length) return text.length
        return when {
            isQuoteAt(text, start, level) -> stringEnd(text, start + level + 1, level)
            text[start] == '{' || text[start] == '[' -> containerEnd(text, start, level)
            else -> scalarEnd(text, start)
        }
    }

    /** 判断 [index] 处是否为该层的引号：[level] 个反斜杠后紧跟 `"`。 */
    private fun isQuoteAt(text: String, index: Int, level: Int): Boolean {
        if (index + level >= text.length) return false
        for (i in index until index + level) {
            if (text[i] != '\\') return false
        }
        return text[index + level] == '"'
    }

    /**
     * 该层引号的判定：`"` 前的反斜杠数 b 满足 `b >= level` 且 `(b - level)` 是该层“转义反斜杠”长度
     * `2 * (level + 1)` 的整数倍；多出的部分是值末尾的转义反斜杠，不属于更深层的引号。
     */
    private fun isLevelQuoteEnd(text: String, quoteIndex: Int, level: Int): Boolean {
        if (text[quoteIndex] != '"') return false
        val backslashes = backslashesBefore(text, quoteIndex)
        return backslashes >= level && (backslashes - level) % (2 * (level + 1)) == 0
    }

    /** 统计 [index] 之前连续的反斜杠个数。 */
    private fun backslashesBefore(text: String, index: Int): Int {
        var count = 0
        var i = index - 1
        while (i >= 0 && text[i] == '\\') {
            count++
            i--
        }
        return count
    }

    /** 字符串值：从开引号之后找该层的闭引号，返回闭引号之后的位置。 */
    private fun stringEnd(text: String, contentStart: Int, level: Int): Int {
        var i = contentStart
        while (i < text.length) {
            if (isLevelQuoteEnd(text, i, level)) return i + 1
            i++
        }
        return text.length
    }

    /** 对象或数组：按该层引号判断是否在字符串内，统计括号深度直到归零。 */
    private fun containerEnd(text: String, start: Int, level: Int): Int {
        var depth = 0
        var inString = false
        var i = start
        while (i < text.length) {
            val c = text[i]
            if (c == '"' && isLevelQuoteEnd(text, i, level)) {
                inString = !inString
            } else if (!inString) {
                if (c == '{' || c == '[') depth++
                if (c == '}' || c == ']') {
                    depth--
                    if (depth == 0) return i + 1
                }
            }
            i++
        }
        return text.length
    }

    /** null、数字、布尔：延伸到下一个分隔符。 */
    private fun scalarEnd(text: String, start: Int): Int {
        var i = start
        while (i < text.length) {
            val c = text[i]
            if (c == ',' || c == '}' || c == ']' || c == '\\' || c.isWhitespace()) return i
            i++
        }
        return text.length
    }
}
