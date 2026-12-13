package io.github.seancheung.airplayer.viewmodel

import java.io.File

/** Single writer. Compact occasionally instead of rewriting the full history for every packet. */
internal class PlaybackLog(private val file: File, private val capacity: Int = 9999) {
    private val lines = ArrayDeque<String>()
    private var discarded = 0

    fun load(): List<String> {
        lines.clear()
        discarded = 0
        runCatching { if (file.exists()) file.forEachLine { remember(it) } }
        return snapshot()
    }

    private fun remember(line: String) {
        if (lines.size == capacity) {
            lines.removeFirst()
            discarded++
        }
        lines.addLast(line)
    }

    fun append(line: String) {
        val separator = if (lines.isEmpty()) "" else "\n"
        remember(line)
        runCatching {
            if (discarded >= minOf(capacity, 256)) {
                file.writeText(lines.joinToString("\n"))
                discarded = 0
            } else file.appendText(separator + line)
        }
    }

    fun snapshot() = lines.toList()

    fun clear() {
        lines.clear()
        discarded = 0
        file.delete()
    }
}
