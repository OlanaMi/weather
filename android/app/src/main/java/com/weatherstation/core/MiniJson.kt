package com.weatherstation.core

/**
 * Minimal pure-Kotlin RFC-8259 JSON parser.
 * Avoids Android's `org.json` JVM unit-test stub with zero external dependencies.
 */
object MiniJson {

    fun parse(input: String): Any? {
        val parser = Parser(input)
        val value = parser.parseValue()
        parser.skipWs()
        if (!parser.eof()) error("Unexpected trailing JSON at index ${parser.pos}")
        return value
    }

    @Suppress("UNCHECKED_CAST")
    fun asObject(value: Any?): Map<String, Any?> =
        value as? Map<String, Any?> ?: error("Expected JSON object")

    private class Parser(private val s: String) {
        var pos = 0

        fun eof(): Boolean = pos >= s.length

        fun skipWs() {
            while (pos < s.length && (s[pos] == ' ' || s[pos] == '\t' || s[pos] == '\r' || s[pos] == '\n')) {
                pos++
            }
        }

        fun parseValue(): Any? {
            skipWs()
            if (eof()) error("Unexpected end of JSON")
            return when (val ch = s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> error("Unexpected char '$ch' at index $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (!eof() && s[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                if (eof() || s[pos] != '"') error("Expected string key at index $pos")
                val key = parseString()
                skipWs()
                if (eof() || s[pos] != ':') error("Expected ':' at index $pos")
                pos++
                val v = parseValue()
                map[key] = v
                skipWs()
                if (eof()) error("Unterminated object")
                when (s[pos++]) {
                    '}' -> return map
                    ',' -> continue
                    else -> error("Expected ',' or '}' at index ${pos - 1}")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (!eof() && s[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (eof()) error("Unterminated array")
                when (s[pos++]) {
                    ']' -> return list
                    ',' -> continue
                    else -> error("Expected ',' or ']' at index ${pos - 1}")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                if (ch == '"') return sb.toString()
                if (ch == '\\') {
                    if (eof()) error("Unterminated escape")
                    when (val esc = s[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > s.length) error("Short unicode escape")
                            val code = s.substring(pos, pos + 4).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> error("Invalid escape '\\$esc'")
                    }
                } else {
                    sb.append(ch)
                }
            }
            error("Unterminated string")
        }

        private fun parseLiteral(lit: String, value: Any?): Any? {
            if (!s.startsWith(lit, pos)) error("Expected '$lit' at index $pos")
            pos += lit.length
            return value
        }

        private fun parseNumber(): Double {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && s[pos] in '0'..'9') pos++
            if (pos < s.length && s[pos] == '.') {
                pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            val num = s.substring(start, pos).toDouble()
            if (!num.isFinite()) error("Non-finite JSON number at index $start")
            return num
        }
    }
}

fun Map<String, Any?>.optDouble(key: String): Double? = (this[key] as? Number)?.toDouble()
fun Map<String, Any?>.optInt(key: String): Int? = (this[key] as? Number)?.toInt()
fun Map<String, Any?>.optLong(key: String): Long? = (this[key] as? Number)?.toLong()
fun Map<String, Any?>.optString(key: String): String? = this[key] as? String
fun Map<String, Any?>.optBool(key: String): Boolean? = this[key] as? Boolean
@Suppress("UNCHECKED_CAST")
fun Map<String, Any?>.optObject(key: String): Map<String, Any?>? = this[key] as? Map<String, Any?>
fun Map<String, Any?>.optList(key: String): List<Any?>? = this[key] as? List<Any?>
