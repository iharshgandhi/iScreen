package io.github.seancheung.airplayer.renderer

import org.junit.Assert.*
import org.junit.Test

class MirrorSyncTest {
    @Test fun avcRequiresPictureAfterHeaders() {
        val config = byteArrayOf(0,0,0,1,7, 0,0,1,8)
        assertFalse(MirrorSync.isRandomAccess(config, false))
        assertFalse(MirrorSync.isRandomAccess(config + byteArrayOf(0,0,1,65), false))
        assertTrue(MirrorSync.isRandomAccess(config + byteArrayOf(0,0,0,1,101), false))
    }

    @Test fun hevcAcceptsIdrAndCraButNotParameterSets() {
        val prefix = byteArrayOf(0,0,1,64,1, 0,0,1)
        assertFalse(MirrorSync.isRandomAccess(prefix, true))
        assertTrue(MirrorSync.isRandomAccess(prefix + byteArrayOf(38,1), true))
        assertTrue(MirrorSync.isRandomAccess(prefix + byteArrayOf(42,1), true))
        assertFalse(MirrorSync.isRandomAccess(prefix + byteArrayOf(2,1), true))
    }
}
