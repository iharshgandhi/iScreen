package io.github.seancheung.airplayer.renderer

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Media3 [DataSource] that strictly permits only HTTP(S) network fetches approved by
 * [OutboundSessionPolicy]. Rejects `file://`, `content://`, `asset://`, `android.resource://`,
 * `data:`, and schemeless URIs before delegating to the wrapped HTTP data source (defending
 * against malicious HLS playlist entries referencing local device storage).
 */
@OptIn(UnstableApi::class)
internal class GuardedHttpDataSource(
    private val delegate: DataSource,
    private val policy: OutboundSessionPolicy,
) : DataSource {

    override fun addTransferListener(transferListener: TransferListener) {
        delegate.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            throw OutboundMediaException("Blocked non-HTTP(S) media source scheme")
        }
        val raw = uri.toString()
        if (raw.length > OutboundMediaPolicy.MAX_URL_LENGTH || raw.any { it.isISOControl() }) {
            throw OutboundMediaException("Blocked invalid media source URI")
        }
        val parsed = raw.toHttpUrlOrNull()
            ?: throw OutboundMediaException("Blocked malformed media source URL")
        if (!policy.validateRequestUrl(parsed)) {
            throw OutboundMediaException("Blocked unauthorized media source URL")
        }
        return delegate.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate.read(buffer, offset, length)

    override fun getUri(): Uri? = delegate.uri

    override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders

    override fun close() = delegate.close()

    class Factory(
        private val delegateFactory: DataSource.Factory,
        private val policy: OutboundSessionPolicy,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            GuardedHttpDataSource(delegateFactory.createDataSource(), policy)
    }
}
