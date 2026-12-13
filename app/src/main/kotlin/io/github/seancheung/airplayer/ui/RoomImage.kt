package io.github.seancheung.airplayer.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// One full-size backdrop plus small artwork. Decoding a PNG must never block a remote press.
private val roomImages = object : LruCache<Long, Bitmap>(10 * 1024 * 1024) {
    override fun sizeOf(key: Long, value: Bitmap) = value.allocationByteCount
}

@Composable
internal fun RoomImage(@DrawableRes id: Int, modifier: Modifier, sample: Int = 1,
                       scale: ContentScale = ContentScale.FillBounds) {
    val resources = LocalContext.current.resources
    val key = id.toLong() * 16 + sample
    var image by remember(key) { mutableStateOf(roomImages.get(key)) }
    LaunchedEffect(key) {
        if (image != null) return@LaunchedEffect
        image = withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeResource(resources, id, options)?.also {
                it.prepareToDraw()
                roomImages.put(key, it)
            }
        }
    }
    image?.let { Image(it.asImageBitmap(), null, modifier, contentScale = scale) }
}
