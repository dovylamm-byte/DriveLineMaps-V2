package com.dovy.carlauncher.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.data.Storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class BrowseMode { IMAGE, FOLDER }

/**
 * A file browser drawn inside the launcher, so picking a photo or a map folder never leaves it.
 * IMAGE: tap a picture to choose it. FOLDER: open folders, then "Use this folder".
 */
@Composable
fun FileBrowser(mode: BrowseMode, title: String, onPick: (File) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(Storage.canRead(ctx)) }
    var refresh by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; refresh++ }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Storage.readPermission()) }

    val roots by produceState(emptyList<Storage.Root>(), granted, refresh) {
        value = withContext(Dispatchers.IO) { Storage.roots(ctx) }
    }
    var root by remember { mutableStateOf<Storage.Root?>(null) }
    var cwd by remember { mutableStateOf<File?>(null) }
    LaunchedEffect(roots) {
        if (cwd == null) {
            // start on a removable drive if one is plugged in — that's usually where the files are
            val first = roots.firstOrNull { it.removable } ?: roots.firstOrNull()
            root = first; cwd = first?.dir
        }
    }
    val entries by produceState(emptyList<File>(), cwd, refresh) {
        value = withContext(Dispatchers.IO) {
            val d = cwd ?: return@withContext emptyList()
            (d.listFiles() ?: emptyArray()).filter { f ->
                !f.name.startsWith(".") && (f.isDirectory || (mode == BrowseMode.IMAGE && Storage.isImage(f)) ||
                    (mode == BrowseMode.FOLDER && f.name in Storage.PACK_FILES))
            }.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
        }
    }

    Box(Modifier.fillMaxSize().background(Ac.Black.copy(alpha = 0.97f)).clickable(enabled = false) {}.padding(12.dp)) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // ---------------------------------------------------------------- drives
            Panel(Modifier.width(240.dp).fillMaxHeight(), padding = 10.dp) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)) {
                        Box(
                            Modifier.size(46.dp).clip(CircleShape).background(Ac.PanelHi).border(1.dp, Ac.Line, CircleShape).clickable(onClick = onCancel),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.Close, "Cancel", tint = Ac.Text) }
                        Spacer(Modifier.width(12.dp))
                        Text(title, color = Ac.Text, fontSize = 20.sp, fontWeight = FontWeight.Light, maxLines = 2)
                    }
                    for (r in roots) {
                        val sel = r == root
                        Row(
                            Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (sel) Ac.Blue.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable { root = r; cwd = r.dir }.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val icon = when {
                                !r.removable -> Icons.Filled.PhoneAndroid
                                r.label.contains("USB", true) -> Icons.Filled.Usb
                                else -> Icons.Filled.SdCard
                            }
                            Icon(icon, null, tint = if (sel) Ac.Blue else Ac.SilverDim, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(r.label, color = if (sel) Ac.Text else Ac.Silver, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (!granted) {
                        Text("Storage access is needed to see your files.", color = Ac.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                        PillButton("Allow access", modifier = Modifier.padding(top = 6.dp)) { ask.launch(Storage.readPermission()) }
                    } else if (roots.none { it.removable }) {
                        Text("No SD card or USB drive found. Plug one in, then tap Refresh.", color = Ac.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    PillButton("Refresh", primary = false) { refresh++ }
                }
            }

            // ---------------------------------------------------------------- files
            Panel(Modifier.weight(1f).fillMaxHeight(), padding = 14.dp) {
                Column(Modifier.fillMaxSize()) {
                    val d = cwd
                    val r = root
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val canUp = d != null && r != null && d.path != r.dir.path && d.parentFile?.canRead() == true
                        Box(
                            Modifier.size(46.dp).clip(CircleShape).background(Ac.PanelHi).border(1.dp, Ac.Line, CircleShape)
                                .clickable(enabled = canUp) { cwd = d?.parentFile },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.ArrowUpward, "Up", tint = if (canUp) Ac.Text else Ac.Muted) }
                        Spacer(Modifier.width(12.dp))
                        val crumb = if (d != null && r != null) (r.label + d.path.removePrefix(r.dir.path)).replace("/", "  ›  ") else ""
                        Text(crumb, color = Ac.Silver, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (mode == BrowseMode.FOLDER && d != null) {
                            val isPack = remember(d, entries) { Storage.isPackDir(d) }
                            PillButton(if (isPack) "Use this folder ✓" else "Use this folder", primary = isPack) { onPick(d) }
                        }
                    }
                    AccentLine(Modifier.padding(top = 10.dp, bottom = 6.dp))
                    if (entries.isEmpty()) {
                        Text(
                            if (mode == BrowseMode.IMAGE) "No pictures or folders here." else "This folder is empty.",
                            color = Ac.Muted, fontSize = 15.sp, modifier = Modifier.padding(top = 20.dp),
                        )
                    }
                    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(entries, key = { it.path }) { f ->
                            FileRow(f, mode) {
                                if (f.isDirectory) cwd = f else if (mode == BrowseMode.IMAGE) onPick(f)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileRow(f: File, mode: BrowseMode, onClick: () -> Unit) {
    val isPack = remember(f) { f.isDirectory && mode == BrowseMode.FOLDER && Storage.isPackDir(f) }
    Row(
        Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(12.dp)).background(Ac.PanelHi.copy(alpha = 0.6f))
            .clickable(enabled = f.isDirectory || mode == BrowseMode.IMAGE, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(Ac.Panel), contentAlignment = Alignment.Center) {
            if (!f.isDirectory && Storage.isImage(f)) {
                val thumb by produceState<ImageBitmap?>(null, f) { value = withContext(Dispatchers.IO) { thumbnail(f) } }
                thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    ?: Icon(Icons.Filled.Image, null, tint = Ac.SilverDim)
            } else {
                Icon(
                    when { isPack -> Icons.Filled.Map; f.isDirectory -> Icons.Filled.Folder; else -> Icons.Filled.Map },
                    null, tint = if (isPack) Ac.Blue else Ac.SilverDim,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, color = Ac.Text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = when {
                isPack -> "Offline map"
                f.isDirectory -> null
                else -> "${(f.length() / 1024).coerceAtLeast(1)} KB".let { if (f.length() > 10_000_000) "${f.length() / 1_000_000} MB" else it }
            }
            sub?.let { Text(it, color = if (isPack) Ac.Blue else Ac.Muted, fontSize = 13.sp) }
        }
    }
}

private fun thumbnail(f: File): ImageBitmap? = runCatching {
    val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, b)
    var s = 1
    while (b.outWidth / (s * 2) >= 96 && b.outHeight / (s * 2) >= 96) s *= 2
    BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
}.getOrNull()

class BrowseRequest(val mode: BrowseMode, val title: String, val onPick: (File) -> Unit)

/** Lets any settings section open the in-launcher file browser. */
val LocalFileBrowser = androidx.compose.runtime.staticCompositionLocalOf<(BrowseRequest) -> Unit> { {} }
