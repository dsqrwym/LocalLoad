package org.dsqrwym.localload.storage

sealed interface JsonElement {
    data class JsonObject(val entries: Map<String, JsonElement>) : JsonElement
    data class JsonArray(val items: List<JsonElement>) : JsonElement
    data class JsonString(val value: String) : JsonElement
    data class JsonNumber(val raw: String) : JsonElement {
        fun toLongOrNull(): Long? = raw.toLongOrNull() ?: raw.toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong()
        fun toIntOrNull(): Int? = toLongOrNull()?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
        fun toDoubleOrNull(): Double? = raw.toDoubleOrNull()?.takeIf { it.isFinite() }
    }
    data class JsonBoolean(val value: Boolean) : JsonElement
    data object JsonNull : JsonElement
}

/**
 * 零第三方依赖的纯 Kotlin JSON 编解码器（RFC 8259 子集，支持完整转义与严格解析错误）。
 */
object JsonCodec {
    fun encode(element: JsonElement, pretty: Boolean = false): String = buildString {
        writeElement(this, element, pretty, depth = 0)
    }

    fun parse(input: String): Result<JsonElement> = runCatching {
        val parser = Parser(input)
        val result = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.isAtEnd) {
            throw IllegalArgumentException("Unexpected trailing character at index ${parser.pos}")
        }
        result
    }

    private fun writeElement(out: StringBuilder, element: JsonElement, pretty: Boolean, depth: Int) {
        when (element) {
            is JsonElement.JsonNull -> out.append("null")
            is JsonElement.JsonBoolean -> out.append(if (element.value) "true" else "false")
            is JsonElement.JsonNumber -> out.append(element.raw)
            is JsonElement.JsonString -> writeString(out, element.value)
            is JsonElement.JsonArray -> {
                if (element.items.isEmpty()) {
                    out.append("[]")
                    return
                }
                out.append('[')
                element.items.forEachIndexed { index, item ->
                    if (index > 0) out.append(',')
                    if (pretty) {
                        out.append('\n')
                        appendIndent(out, depth + 1)
                    }
                    writeElement(out, item, pretty, depth + 1)
                }
                if (pretty) {
                    out.append('\n')
                    appendIndent(out, depth)
                }
                out.append(']')
            }
            is JsonElement.JsonObject -> {
                if (element.entries.isEmpty()) {
                    out.append("{}")
                    return
                }
                out.append('{')
                var first = true
                for ((key, value) in element.entries) {
                    if (!first) out.append(',')
                    first = false
                    if (pretty) {
                        out.append('\n')
                        appendIndent(out, depth + 1)
                    }
                    writeString(out, key)
                    out.append(if (pretty) ": " else ":")
                    writeElement(out, value, pretty, depth + 1)
                }
                if (pretty) {
                    out.append('\n')
                    appendIndent(out, depth)
                }
                out.append('}')
            }
        }
    }

    private fun appendIndent(out: StringBuilder, depth: Int) {
        repeat(depth) { out.append("  ") }
    }

    private fun writeString(out: StringBuilder, value: String) {
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        out.append("\\u")
                        out.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        out.append(ch)
                    }
                }
            }
        }
        out.append('"')
    }

    private class Parser(private val src: String) {
        var pos: Int = 0
        val isAtEnd: Boolean
            get() = pos >= src.length

        fun skipWhitespace() {
            while (pos < src.length && (src[pos] == ' ' || src[pos] == '\n' || src[pos] == '\r' || src[pos] == '\t')) {
                pos++
            }
        }

        fun parseValue(): JsonElement {
            skipWhitespace()
            if (isAtEnd) throw IllegalArgumentException("Unexpected end of JSON input")
            return when (val ch = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonElement.JsonString(parseString())
                't' -> parseLiteral("true", JsonElement.JsonBoolean(true))
                'f' -> parseLiteral("false", JsonElement.JsonBoolean(false))
                'n' -> parseLiteral("null", JsonElement.JsonNull)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '$ch' at index $pos")
            }
        }

        private fun parseObject(): JsonElement.JsonObject {
            expect('{')
            skipWhitespace()
            val map = LinkedHashMap<String, JsonElement>()
            if (!isAtEnd && src[pos] == '}') {
                pos++
                return JsonElement.JsonObject(map)
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (isAtEnd) throw IllegalArgumentException("Unterminated JSON object")
                when (val sep = src[pos++]) {
                    '}' -> return JsonElement.JsonObject(map)
                    ',' -> continue
                    else -> throw IllegalArgumentException("Expected ',' or '}' at index ${pos - 1}, got '$sep'")
                }
            }
        }

        private fun parseArray(): JsonElement.JsonArray {
            expect('[')
            skipWhitespace()
            val items = mutableListOf<JsonElement>()
            if (!isAtEnd && src[pos] == ']') {
                pos++
                return JsonElement.JsonArray(items)
            }
            while (true) {
                items.add(parseValue())
                skipWhitespace()
                if (isAtEnd) throw IllegalArgumentException("Unterminated JSON array")
                when (val sep = src[pos++]) {
                    ']' -> return JsonElement.JsonArray(items)
                    ',' -> continue
                    else -> throw IllegalArgumentException("Expected ',' or ']' at index ${pos - 1}, got '$sep'")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val out = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (isAtEnd) throw IllegalArgumentException("Unterminated escape sequence")
                        when (val esc = src[pos++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Incomplete unicode escape")
                                val hex = src.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw IllegalArgumentException("Invalid unicode escape '\\u$hex'")
                                out.append(code.toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Invalid escape '\\$esc'")
                        }
                    }
                    else -> {
                        if (ch.code < 0x20) {
                            throw IllegalArgumentException("Unescaped control character at index ${pos - 1}")
                        }
                        out.append(ch)
                    }
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun parseNumber(): JsonElement.JsonNumber {
            val start = pos
            if (src[pos] == '-') pos++
            if (isAtEnd) throw IllegalArgumentException("Invalid number at index $start")
            if (src[pos] == '0') {
                pos++
            } else if (src[pos] in '1'..'9') {
                while (!isAtEnd && src[pos] in '0'..'9') pos++
            } else {
                throw IllegalArgumentException("Invalid number at index $pos")
            }
            if (!isAtEnd && src[pos] == '.') {
                pos++
                if (isAtEnd || src[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Invalid fraction in number at index $pos")
                }
                while (!isAtEnd && src[pos] in '0'..'9') pos++
            }
            if (!isAtEnd && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (!isAtEnd && (src[pos] == '+' || src[pos] == '-')) pos++
                if (isAtEnd || src[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Invalid exponent in number at index $pos")
                }
                while (!isAtEnd && src[pos] in '0'..'9') pos++
            }
            val raw = src.substring(start, pos)
            if (raw.toDoubleOrNull()?.isFinite() != true) {
                throw IllegalArgumentException("Non-finite number '$raw'")
            }
            return JsonElement.JsonNumber(raw)
        }

        private fun parseLiteral(literal: String, value: JsonElement): JsonElement {
            if (!src.startsWith(literal, startIndex = pos)) {
                throw IllegalArgumentException("Expected '$literal' at index $pos")
            }
            pos += literal.length
            return value
        }

        private fun expect(expected: Char) {
            if (isAtEnd || src[pos] != expected) {
                throw IllegalArgumentException("Expected '$expected' at index $pos")
            }
            pos++
        }
    }
}
