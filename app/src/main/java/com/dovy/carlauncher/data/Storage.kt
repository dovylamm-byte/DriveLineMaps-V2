package com.dovy.carlauncher.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import java.io.File

/**
 * Finds the unit's storage (internal, SD card, USB sticks) so files can be browsed inside the
 * launcher instead of handing off to Android's file picker, which on some head units (ATOTO)
 * drops back to the stock UI and resets the default home app.
 */
object Storage {
    data class Root(val label: String, val dir: File, val removable: Boolean)

    val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "heic")
    val PACK_FILES = listOf("map.pmtiles", "poi.sqlite", "route.bin")

    fun readPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    fun canRead(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, readPermission()) == PackageManager.PERMISSION_GRANTED

    fun roots(ctx: Context): List<Root> {
        val out = LinkedHashMap<String, Root>()
        fun add(label: String, f: File?, removable: Boolean) {
            val c = f?.let { runCatching { it.canonicalFile }.getOrNull() } ?: return
            if (!c.isDirectory || !c.canRead()) return
            if (out.values.any { it.dir.path == c.path }) return
            // skip mount points that are empty shells (no stick inserted)
            if (removable && c.list().isNullOrEmpty()) return
            out[c.path] = Root(label, c, removable)
        }
        add("Internal storage", Environment.getExternalStorageDirectory(), false)

        val sm = ctx.getSystemService(StorageManager::class.java)
        runCatching {
            sm?.storageVolumes?.forEach { v ->
                if (v.isPrimary) return@forEach
                val dir = if (Build.VERSION.SDK_INT >= 30) v.directory
                else runCatching { v.javaClass.getMethod("getPath").invoke(v) as? String }.getOrNull()?.let(::File)
                add(v.getDescription(ctx) ?: dir?.name ?: "Storage", dir, true)
            }
        }
        ctx.getExternalFilesDirs(null).filterNotNull().forEach { f ->
            val base = f.path.substringBefore("/Android/data")
            if (!base.contains("emulated")) add(labelFor(File(base)), File(base), true)
        }
        File("/storage").listFiles()?.forEach {
            if (it.name != "self" && it.name != "emulated") add(labelFor(it), it, true)
        }
        // Common mount points on Chinese head units
        listOf(
            "/mnt/usb_storage", "/mnt/usbhost", "/mnt/usbhost1", "/mnt/usbhost2", "/mnt/udisk", "/mnt/udisk1",
            "/mnt/extsd", "/mnt/external_sd", "/mnt/sdcard2", "/storage/usbotg", "/storage/udisk",
        ).forEach { add(labelFor(File(it)), File(it), true) }
        return out.values.toList()
    }

    private fun labelFor(f: File): String {
        val n = f.name.lowercase()
        return when {
            "usb" in n || "udisk" in n || "otg" in n -> "USB drive"
            "sd" in n -> "SD card"
            Regex("[0-9A-F]{4}-[0-9A-F]{4}", RegexOption.IGNORE_CASE).matches(f.name) -> "SD / USB (${f.name})"
            else -> f.name
        }
    }

    /** True when [f] is on an SD card / USB stick rather than the unit's own storage. */
    fun isRemovable(ctx: Context, f: File): Boolean {
        val path = runCatching { f.canonicalPath }.getOrDefault(f.path)
        return roots(ctx).filter { path.startsWith(it.dir.path) }.maxByOrNull { it.dir.path.length }?.removable ?: true
    }

    fun canWrite(ctx: Context) = Build.VERSION.SDK_INT > 29 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun isImage(f: File) = f.extension.lowercase() in IMAGE_EXT
    fun isPackDir(dir: File) = PACK_FILES.any { File(dir, it).isFile } || File(dir, "datapack").isDirectory

    /** Folders on removable storage (and internal Download/Maps) that hold a data pack. */
    fun findPacks(ctx: Context, maxDepth: Int = 4): List<File> {
        val found = mutableListOf<File>()
        fun walk(dir: File, depth: Int) {
            if (depth > maxDepth || found.size >= 10) return
            if (PACK_FILES.any { File(dir, it).isFile }) { found += dir; return }
            val kids = dir.listFiles { f -> f.isDirectory && !f.name.startsWith(".") && f.name != "Android" } ?: return
            for (k in kids.sortedBy { it.name.lowercase() }) walk(k, depth + 1)
        }
        for (r in roots(ctx)) walk(r.dir, 0)
        return found
    }
}
