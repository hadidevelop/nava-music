package com.navamusic.app.playback

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.navamusic.app.catalog.Mirrors
import java.io.IOException

// Opens a catalog file through the mirror that answers first (all are asked
// at once), then the others in order. Other urls pass through.
@UnstableApi
class MirrorDataSource(private val upstream: DataSource) : DataSource {
    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val scheme = dataSpec.uri.scheme
        if (scheme != "http" && scheme != "https") return upstream.open(dataSpec)
        var last: IOException? = null
        val alts = Mirrors.alternatives(dataSpec.uri.toString())
        // The mirror that answers first, then the rest in order.
        val order = (listOfNotNull(Mirrors.fastest(alts)) + alts).distinct()
        for (alt in order) {
            try {
                return upstream.open(dataSpec.buildUpon().setUri(Uri.parse(alt)).build())
                    .also { com.navamusic.app.catalog.MirrorHealth.ok(Mirrors.mirrorName(alt)) }
            } catch (e: IOException) {
                com.navamusic.app.catalog.MirrorHealth.failed(Mirrors.mirrorName(alt))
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
