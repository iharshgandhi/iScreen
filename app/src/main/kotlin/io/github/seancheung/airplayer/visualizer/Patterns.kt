package io.github.seancheung.airplayer.visualizer

internal class Signal {
    val bands = FloatArray(32)
    val wave = FloatArray(256)
    var bass = 0f
    var mid = 0f
    var treble = 0f
    var beat = 0f

    // Integrate velocity over time. Multiplying a whole song's elapsed time by
    // instantaneous energy makes the camera jump further on every beat.
    var bassTime = 0f
        private set
    var midTime = 0f
        private set
    var beatTime = 0f
        private set

    fun advance(seconds: Float) {
        bassTime += seconds * bass
        midTime += seconds * mid
        beatTime += seconds * beat
    }
}

internal interface Plot {
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float)
    fun circle(x: Float, y: Float, radius: Float, color: Int, width: Float)
    fun rect(left: Float, top: Float, right: Float, bottom: Float, color: Int)
    fun begin(x: Float, y: Float)
    fun to(x: Float, y: Float)
    fun stroke(color: Int, width: Float)
    fun ink(hue: Float, alpha: Float = 1f, saturation: Float = 0.85f): Int
}

/** A step coprime to 100 visits all scenes and mixes banks on consecutive tracks. */
internal object Patterns {
    fun select(sequence: Long, offset: Int): Int =
        Math.floorMod((sequence % 100).toInt() * 37 + offset, 100)

    fun name(id: Int) = when (id / 25) {
        0 -> Classic.names
        1 -> Orbit.names
        2 -> Space.names
        else -> Flux.names
    }[id % 25]

    fun draw(p: Plot, id: Int, t: Float, s: Signal) {
        when (id / 25) {
            0 -> Classic.draw(p, id, t, s)
            1 -> Orbit.draw(p, id - 25, t, s)
            2 -> Space.draw(p, id - 50, t, s)
            else -> Flux.draw(p, id - 75, t, s)
        }
    }
}
