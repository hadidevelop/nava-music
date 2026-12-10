package com.navamusic.app.playback

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.navamusic.app.catalog.Mirrors
import java.io.IOException

// Opens a catalog file through the first mirror that answers (jsDelivr,
// then raw.githubusercontent.com, then github.com). Other urls pass through.
@UnstableApi
class MirrorDataSource(private val upstream: DataSource) : DataSource {
    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val scheme = dataSpec.uri.scheme
        if (scheme != "http" && scheme != "https") return upstream.open(dataSpec)
        var last: IOException? = null
        for (alt in Mirrors.alternatives(dataSpec.uri.toString())) {
            try {
                return upstream.open(dataSpec.buildUpon().setUri(Uri.parse(alt)).build())
            } catch (e: IOException) {
                last = e
                runCatching { upstream.close() }
            }
        }
        throw last ?: IOException("no mirror")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = upstream.read(buffer, offset, length)
    override fun getUri(): Uri? = upstream.uri
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders
    override fun close() = upstream.close()

    class Factory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = MirrorDataSource(upstream.createDataSource())
    }
}
