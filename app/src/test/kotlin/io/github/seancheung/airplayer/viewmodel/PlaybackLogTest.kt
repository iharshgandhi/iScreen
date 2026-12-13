package io.github.seancheung.airplayer.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaybackLogTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun boundedAcrossCompactionAndRestart() {
        val file = tmp.newFile()
        val history = PlaybackLog(file, 4)
        repeat(28) { history.append("event $it") }
        assertEquals((24..27).map { "event $it" }, PlaybackLog(file, 4).load())
        history.clear()
        history.append("fresh")
        assertEquals(listOf("fresh"), PlaybackLog(file, 4).load())
    }
}
