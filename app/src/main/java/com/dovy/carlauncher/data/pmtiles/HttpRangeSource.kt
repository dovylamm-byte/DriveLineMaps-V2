package com.dovy.carlauncher.data.pmtiles

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Reads byte ranges of a remote file over HTTP(S). */
class HttpRangeSource(private val url: String) : PmTiles.Source {
    private fun connect(offset: Long, length: Long): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Driveline/1.0 (Android head unit)")
        c.setRequestProperty("Range", "bytes=$offset-${offset + length - 1}")
        val code = c.responseCode
        if (code != 206) {
            c.disconnect()
            throw IOException(if (code == 200) "Server doesn't support partial downloads" else "HTTP $code")
        }
        return c
    }

    override fun read(offset: Long, length: Int): ByteArray {
        var attempt = 0
        while (true) {
            try {
                val c = connect(offset, length.toLong())
                try { return c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
            } catch (e: IOException) {
                if (++attempt >= 5) throw e
                Thread.sleep(1000L * attempt)
            }
        }
    }

    override fun open(offset: Long, length: Long): InputStream {
        val c = connect(offset, length)
        return object : FilterInputStream(c.inputStream) {
            override fun close() { try { super.close() } finally { c.disconnect() } }
        }
    }
}
