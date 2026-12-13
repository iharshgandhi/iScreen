package io.github.seancheung.airplayer.renderer

/** Parameter sets and SEI can precede a picture. Neither is itself a sync frame. */
internal object MirrorSync {
    fun isRandomAccess(data: ByteArray, hevc: Boolean): Boolean {
        var zeros = 0
        for (i in 0 until data.lastIndex) {
            val byte = data[i].toInt()
            if (byte == 1 && zeros >= 2) {
                val header = data[i + 1].toInt()
                if (hevc) {
                    val type = (header ushr 1) and 63
                    if (type <= 31) return type in 16..21
                } else {
                    val type = header and 31
                    if (type in 1..5) return type == 5
                }
            }
            zeros = if (byte == 0) zeros + 1 else 0
        }
        return false
    }
}
