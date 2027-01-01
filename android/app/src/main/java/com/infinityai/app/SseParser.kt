package com.infinityai.app

/** Parseur SSE minimal, sans dépendance (testable en JVM pur). */
object SseParser {
    data class Event(val type: String, val fields: Map<String, String>)

    fun parseLine(line: String): Event? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("data:")) return null
        val json = trimmed.substring(5).trim()
        if (json.isEmpty() || json == "[DONE]") return null
        val fields = mutableMapOf<String, String>()
        var i = 0
        while (i < json.length) {
            if (json[i] == '"') {
                val (key, afterKey) = readString(json, i) ?: break
                var j = afterKey
                while (j < json.length && (json[j] == ' ' || json[j] == ':')) j++
                if (j < json.length && json[j] == '"') {
                    val (value, afterValue) = readString(json, j) ?: break
                    fields[key] = value
                    i = afterValue
                } else if (j < json.length && (json[j].isDigit() || json[j] == '-')) {
                    var k = j
                    while (k < json.length && (json[k].isDigit() || json[k] == '.' || json[k] == '-')) k++
                    fields[key] = json.substring(j, k)
                    i = k
                } else {
                    i = afterKey
                }
            } else i++
        }
        val type = fields["type"] ?: return null
        return Event(type, fields)
    }

    private fun readString(s: String, start: Int): Pair<String, Int>? {
        if (s[start] != '"') return null
        val sb = StringBuilder()
        var i = start + 1
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> return sb.toString() to (i + 1)
                c == '\\' && i + 1 < s.length -> {
                    when (val e = s[i + 1]) {
                        'n' -> { sb.append('\n'); i += 2 }
                        't' -> { sb.append('\t'); i += 2 }
                        'r' -> { sb.append('\r'); i += 2 }
                        'u' -> {
                            if (i + 5 < s.length) {
                                sb.append(s.substring(i + 2, i + 6).toInt(16).toChar()); i += 6
                            } else { sb.append(e); i += 2 }
                        }
                        else -> { sb.append(e); i += 2 }
                    }
                }
                else -> { sb.append(c); i++ }
            }
        }
        return null
    }
}
