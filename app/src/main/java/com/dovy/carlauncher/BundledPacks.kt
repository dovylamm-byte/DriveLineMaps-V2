package com.dovy.carlauncher

import android.content.Context
import android.content.res.AssetManager
import java.io.File

/**
 * The offline maps that ship inside the APK, under assets/maps/:
 *   maps/fonts/...                     map label fonts
 *   maps/packs/<id>/map.pmtiles, poi.sqlite, route.bin, pack.json, region.json
 * On first start (and after an update that carries new maps) they are copied into the app's maps folder,
 * the same place downloaded maps live, so everything else works exactly like the launcher.
 */
object BundledPacks {
    private const val ROOT = "maps"
    private const val PREFS = "bundled_packs"

    private fun stamp(c: Context): String = try {
        c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime.toString()
    } catch (e: Exception) { "0" }

    fun needsInstall(c: Context): Boolean {
        val done = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("done", null)
        if (done == stamp(c)) return false
        return try { !c.assets.list("$ROOT/packs").isNullOrEmpty() } catch (e: Exception) { false }
    }

    /** Copies the bundled maps. Returns an error message, or null when everything went fine. */
    fun install(app: CarApp, progress: (Float) -> Unit): String? {
        val am = app.assets
        val dest = app.pack.root
        return try {
            val files = ArrayList<String>()
            fun walk(path: String) {
                val kids = am.list(path) ?: return
                if (kids.isEmpty()) { files += path; return }
                for (k in kids) walk("$path/$k")
            }
            walk(ROOT)
            val sizes = files.map { f -> try { am.openFd(f).use { it.length } } catch (e: Exception) { 1L } }
            val total = sizes.sum().coerceAtLeast(1L)
            var copied = 0L
            val buf = ByteArray(1 shl 20)
            var last = -1
            for ((i, f) in files.withIndex()) {
                val out = File(dest, f.removePrefix("$ROOT/"))
                val size = sizes[i]
                if (out.isFile && size > 1 && out.length() == size) { copied += size; continue }
                out.parentFile?.mkdirs()
                val tmp = File(out.path + ".part")
                am.open(f, AssetManager.ACCESS_STREAMING).use { input ->
                    tmp.outputStream().use { o ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            o.write(buf, 0, n)
                            copied += n
                            val pct = (copied * 100 / total).toInt()
                            if (pct != last) { last = pct; progress(pct / 100f) }
                        }
                    }
                }
                out.delete()
                if (!tmp.renameTo(out)) throw java.io.IOException("Couldn't save ${out.name}")
            }
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("done", stamp(app)).apply()
            progress(1f)
            null
        } catch (e: Throwable) {
            "Couldn't set up the built-in maps: ${e.message}. Free up some storage and reopen the app."
        }
    }
}
