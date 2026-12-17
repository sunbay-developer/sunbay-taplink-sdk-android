package com.sunmi.tapro.taplink.communication.lan.session

/**
 * Syntax check for negotiated controls before Android's lenient JSONTokener is used for fields.
 * Iterative traversal avoids a recursive validator stack for unknown nested extensions. Business
 * payloads keep their existing parser. No extra JSON library is added to the communication AAR.
 */
internal object StrictControlJson {
    private data class Container(val objectValue: Boolean, var phase: Int = 0)
    private val number = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")

    fun validate(text: String) {
        var offset = 0
        val stack = java.util.ArrayDeque<Container>()
        fun whitespace() { while (offset < text.length && text[offset] in " \t\r\n") offset++ }
        fun consume(char: Char) { require(offset < text.length && text[offset] == char); offset++ }
        fun string() {
            consume('"')
            while (offset < text.length) {
                val char = text[offset++]
                if (char == '"') return
                require(char >= ' ')
                if (char == '\\') {
                    require(offset < text.length)
                    val escaped = text[offset++]
                    if (escaped == 'u') {
                        require(offset + 4 <= text.length)
                        repeat(4) { require(text[offset++] in "0123456789abcdefABCDEF") }
                    } else require(escaped in "\"\\/bfnrt")
                }
            }
            error("Unterminated JSON string")
        }
        fun value() {
            whitespace(); require(offset < text.length)
            when (text[offset]) {
                '{' -> { offset++; stack.addLast(Container(true)) }
                '[' -> { offset++; stack.addLast(Container(false)) }
                '"' -> string()
                't', 'f', 'n' -> {
                    val literal = when (text[offset]) { 't' -> "true"; 'f' -> "false"; else -> "null" }
                    require(text.startsWith(literal, offset)); offset += literal.length
                }
                else -> {
                    val match = number.find(text, offset)
                    require(match != null && match.range.first == offset)
                    offset = match.range.last + 1
                }
            }
        }
        value()
        while (!stack.isEmpty()) {
            whitespace(); require(offset < text.length)
            val current = stack.peekLast()
            if (current.objectValue) when (current.phase) {
                0, 4 -> {
                    if (current.phase == 0 && text[offset] == '}') { offset++; stack.removeLast() }
                    else { string(); current.phase = 1 }
                }
                1 -> { consume(':'); current.phase = 2 }
                2 -> { current.phase = 3; value() }
                3 -> {
                    if (text[offset] == '}') { offset++; stack.removeLast() }
                    else { consume(','); current.phase = 4 }
                }
            } else when (current.phase) {
                0, 2 -> {
                    if (current.phase == 0 && text[offset] == ']') { offset++; stack.removeLast() }
                    else { current.phase = 1; value() }
                }
                1 -> {
                    if (text[offset] == ']') { offset++; stack.removeLast() }
                    else { consume(','); current.phase = 2 }
                }
            }
        }
        whitespace(); require(offset == text.length)
    }
}
