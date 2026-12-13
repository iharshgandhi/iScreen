package io.github.seancheung.airplayer.visualizer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.os.SystemClock
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView

/** The UI hands over a texture and playback state. All analysis, drawing, and buffer
 * swaps run on one worker, including when Compose replaces the room mid-frame. */
internal class PhosphorView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    private var scene = -1
    private var listening = false
    private var moving = false
    private var renderer: PhosphorRenderer? = null

    init {
        surfaceTextureListener = this
    }

    fun show(id: Int, music: Boolean, playing: Boolean) {
        if (id == scene && music == listening && playing == moving) return
        scene = id
        listening = music
        moving = playing
        submit()
    }

    private fun submit() {
        val id = scene
        val music = listening
        val play = moving
        val visible = isShown && windowVisibility == VISIBLE
        worker.post { renderer?.show(id, music, play, visible) }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (isAvailable) submit()
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        texture.setDefaultBufferSize(640, 360)
        worker.post { renderer = PhosphorRenderer(Surface(texture), worker) }
        submit()
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        texture.setDefaultBufferSize(640, 360)
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        worker.post {
            renderer?.close()
            renderer = null
            texture.release()
        }
        return false
    }

    private companion object {
        val worker by lazy {
            Handler(HandlerThread("iScreen-visuals").apply { start() }.looper)
        }
    }
}

private class PhosphorRenderer(private val output: Surface, private val worker: Handler) : Plot, Runnable {
    private val buffers = Array(2) { Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888) }
    private val surfaces = Array(2) { Canvas(buffers[it]) }
    private val glow = Bitmap.createBitmap(96, 54, Bitmap.Config.ARGB_8888)
    private val blur = Canvas(glow)
    private val glowBounds = Rect(0, 0, glow.width, glow.height)
    private val screen = Rect()
    private val trail = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bloom = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        alpha = 116
    }
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val hsv = floatArrayOf(0f, 1f, 1f)
    private var frame = 0
    private val surface get() = surfaces[frame]
    private var scene = -1
    private var moving = false
    private var listening = false
    private var spectrum = Spectrum()
    private var elapsed = 0f
    private var last = 0L
    private var refresh = false

    fun show(id: Int, music: Boolean, playing: Boolean, visible: Boolean) {
        worker.removeCallbacks(this)
        if (MusicTap.sink === spectrum) MusicTap.sink = null
        if (!visible || id < 0) return
        if (scene != id || music != listening) {
            if (scene != -1) spectrum = Spectrum()
            elapsed = 0f
            refresh = true
        }
        scene = id
        listening = music
        moving = playing
        last = 0L
        if (music && playing) MusicTap.sink = spectrum
        if (refresh || playing || !music) worker.post(this)
    }

    fun close() {
        worker.removeCallbacks(this)
        if (MusicTap.sink === spectrum) MusicTap.sink = null
        output.release()
    }

    override fun run() {
        if (!output.isValid) return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0f else (now - last).coerceAtMost(120) * .001f
        elapsed += dt
        last = now
        spectrum.update()
        val s = spectrum.signal
        s.advance(dt)
        val previous = buffers[frame]
        frame = 1 - frame
        surface.drawColor(Color.BLACK)
        if (!refresh) {
            trail.alpha = if (scene < 10) 120 else 208
            surface.save()
            val zoom = if (scene < 10) 1f else 1.009f + s.beat * .024f
            surface.scale(zoom, zoom, 320f, 180f)
            if (scene >= 25) surface.rotate(.42f * kotlin.math.sin(elapsed), 320f, 180f)
            surface.drawBitmap(previous, 0f, 0f, trail)
            surface.restore()
        }
        refresh = false
        surface.save()
        surface.scale(2f / 3f, 2f / 3f)
        Patterns.draw(this, scene, elapsed, s)
        surface.restore()
        blur.drawBitmap(buffers[frame], null, glowBounds, image)
        val canvas = try {
            output.lockCanvas(null)
        } catch (_: Surface.OutOfResourcesException) {
            worker.postDelayed(this, 250)
            return
        }
        try {
            screen.set(0, 0, canvas.width, canvas.height)
            canvas.drawBitmap(buffers[frame], null, screen, image)
            canvas.drawBitmap(glow, null, screen, bloom)
        } finally {
            output.unlockCanvasAndPost(canvas)
        }
        if (moving || !listening) {
            val period = if (listening) 40L else 100L
            worker.postAtTime(this, maxOf(now + period, SystemClock.uptimeMillis() + 1))
        }
    }

    private fun brush(color: Int, width: Float): Paint {
        pen.style = if (width <= 0f) Paint.Style.FILL else Paint.Style.STROKE
        pen.strokeWidth = width.coerceAtLeast(0f)
        pen.color = color
        return pen
    }

    override fun ink(hue: Float, alpha: Float, saturation: Float): Int {
        hsv[0] = ((hue % 360f) + 360f) % 360f
        hsv[1] = saturation.coerceIn(0f, 1f)
        return Color.HSVToColor((255 * alpha).toInt().coerceIn(0, 255), hsv)
    }

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) =
        surface.drawLine(x1, y1, x2, y2, brush(color, width))

    override fun circle(x: Float, y: Float, radius: Float, color: Int, width: Float) =
        surface.drawCircle(x, y, radius, brush(color, width))

    override fun rect(left: Float, top: Float, right: Float, bottom: Float, color: Int) =
        surface.drawRect(left, top, right, bottom, brush(color, 0f))

    override fun begin(x: Float, y: Float) {
        path.rewind()
        path.moveTo(x, y)
    }

    override fun to(x: Float, y: Float) = path.lineTo(x, y)
    override fun stroke(color: Int, width: Float) = surface.drawPath(path, brush(color, width))
}
