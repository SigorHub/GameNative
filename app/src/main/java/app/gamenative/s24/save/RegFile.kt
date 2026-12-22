package app.gamenative.s24.save

import java.io.File
import java.io.IOException

/**
 * Wine 레지스트리 파일(`system.reg`, `user.reg`)의 문자열 값을 읽고 쓴다.
 *
 * 베이스의 `WineRegistryEditor`는 한글·일본어 이름을 Wine 형식(`\x30b4`)으로 바꾸지 않아 따로 둔다.
 * 고치지 않은 줄은 원래 바이트 그대로 남는다.
 */
class RegFile private constructor(private val lines: MutableList<String>) {

    fun getString(key: String, name: String): String? {
        val section = findSection(key) ?: return null
        val line = findValue(section, name) ?: return null
        val raw = lines[line].substringAfterName() ?: return null
        if (!raw.startsWith("\"")) return null
        return readQuoted(raw)?.first
    }

    fun setString(key: String, name: String, value: String) {
        val entry = "\"${escape(name)}\"=\"${escape(value)}\""
        val section = findSection(key)
        if (section == null) {
            if (lines.lastOrNull().isNullOrEmpty().not()) lines.add("")
            lines.add("[${escape(key)}] ${System.currentTimeMillis() / 1000}")
            lines.add(entry)
            return
        }
        val existing = findValue(section, name)
        if (existing != null) {
            lines[existing] = entry
            return
        }
        // 구역 머리글 바로 아래의 "#time=" 줄은 머리글에 붙어 있어야 한다.
        var at = section.first + 1
        while (at < section.last && lines[at].startsWith("#")) at++
        lines.add(at, entry)
    }

    /** [key]와 그 아래 키를 모두 원문 그대로 꺼낸다. 없으면 null. */
    fun exportTree(key: String): String? =
        treeSections(key).flatMap { lines.subList(it.first, it.last) }.ifEmpty { null }?.joinToString("\n")

    /** [key]와 그 아래 키를 지우고 [text]로 바꾼다. */
    fun replaceTree(key: String, text: String) {
        treeSections(key).asReversed().forEach { lines.subList(it.first, it.last).clear() }
        if (lines.lastOrNull().isNullOrEmpty().not()) lines.add("")
        lines.addAll(text.split("\n"))
    }

    private fun treeSections(key: String): List<Section> {
        val exact = "[${escape(key)}]"
        val below = "[${escape(key)}\\\\"
        return lines.indices
            .filter { lines[it].startsWith(exact, ignoreCase = true) || lines[it].startsWith(below, ignoreCase = true) }
            .map { first ->
                var last = first + 1
                while (last < lines.size && !lines[last].startsWith("[")) last++
                Section(first, last)
            }
    }

    fun toText(): String = lines.joinToString("\n", postfix = "\n")

    fun writeTo(file: File) {
        val temp = File(file.parentFile, "${file.name}.s24tmp")
        temp.writeText(toText(), Charsets.ISO_8859_1)
        if (!temp.renameTo(file)) {
            temp.delete()
            throw IOException("Unable to replace ${file.name}")
        }
    }

    /** first = 머리글 줄, last = 구역이 끝난 다음 줄. */
    private class Section(val first: Int, val last: Int)

    private fun findSection(key: String): Section? {
        val header = "[${escape(key)}]"
        val first = lines.indexOfFirst { it.startsWith(header, ignoreCase = true) }
        if (first < 0) return null
        var last = first + 1
        while (last < lines.size && !lines[last].startsWith("[")) last++
        return Section(first, last)
    }

    private fun findValue(section: Section, name: String): Int? =
        (section.first + 1 until section.last).firstOrNull { index ->
            val line = lines[index]
            line.startsWith("\"") && readQuoted(line)?.first.equals(name, ignoreCase = true)
        }

    private fun String.substringAfterName(): String? {
        val end = readQuoted(this)?.second ?: return null
        return if (getOrNull(end) == '=') substring(end + 1) else null
    }

    companion object {
        fun parse(text: String): RegFile =
            RegFile(text.removeSuffix("\n").split("\n").toMutableList())

        fun read(file: File): RegFile = parse(file.readText(Charsets.ISO_8859_1))

        internal fun escape(value: String): String = buildString {
            for (c in value) {
                when {
                    c == '\\' || c == '"' -> append('\\').append(c)
                    c.code in 0x20..0x7e -> append(c)
                    else -> append("\\x").append(c.code.toString(16).padStart(4, '0'))
                }
            }
        }

        /** 따옴표로 시작하는 문자열을 읽어 (값, 닫는 따옴표 다음 위치)를 돌려준다. */
        private fun readQuoted(text: String): Pair<String, Int>? {
            val out = StringBuilder()
            var i = 1
            while (i < text.length) {
                val c = text[i++]
                if (c == '"') return out.toString() to i
                if (c != '\\' || i >= text.length) {
                    out.append(c)
                    continue
                }
                when (val escaped = text[i++]) {
                    'x' -> {
                        val start = i
                        while (i < text.length && i - start < 4 && text[i].digitToIntOrNull(16) != null) i++
                        if (i > start) out.append(text.substring(start, i).toInt(16).toChar())
                    }
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    else -> out.append(escaped)
                }
            }
            return null
        }
    }
}
