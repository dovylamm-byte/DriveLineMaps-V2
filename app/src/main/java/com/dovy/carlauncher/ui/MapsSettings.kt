package com.dovy.carlauncher.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.InstalledPack
import com.dovy.carlauncher.data.Regions
import com.dovy.carlauncher.data.Storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun mb(bytes: Long) = if (bytes >= 1_000_000_000) String.format(Locale.US, "%.1f GB", bytes / 1e9) else "${bytes / 1_000_000} MB"
private fun packId(r: Regions.Region) = r.id.replace(Regex("[^A-Za-z0-9_-]+"), "-")

/** Settings → Offline maps: installed regions, downloads, and USB import. */
@Composable
internal fun OfflineMapsSettings(
    app: CarApp, importMsg: String?, importProgress: Float?, importDir: (File) -> Unit, onSystemImport: () -> Unit,
) {
    app.prefs.version.collectAsState().value
    var picking by remember { mutableStateOf(false) }
    if (picking) RegionPicker(app) { picking = false }
    else MapsHome(app, importMsg, importProgress, importDir, onSystemImport) { picking = true }
}

@Composable
private fun MapsHome(
    app: CarApp, importMsg: String?, importProgress: Float?, importDir: (File) -> Unit, onSystemImport: () -> Unit, onAdd: () -> Unit,
) {
    val installed by app.pack.installed.collectAsState()
    val status by app.pack.status.collectAsState()
    val dl by app.maps.state.collectAsState()
    val online by app.connectivity.online.collectAsState()
    val scope = rememberCoroutineScope()

    dl?.let { DownloadCard(app, it) }

    SubHead("Your maps")
    if (installed.isEmpty()) {
        Hint("No offline maps yet. Download your area below — maps, search and turn-by-turn directions then work without internet.")
    }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    for (p in installed) {
        PackRow(
            p, active = p.id == status.activeId, pinned = app.prefs.activePack == p.id,
            confirmingDelete = confirmDelete == p.id,
            onUse = { app.pack.pin(p.id) },
            onUpdate = if (p.dir.resolve("pack.json").readTextOrNull()?.contains("\"region\"") == true && online && dl?.running != true) {
                {
                    scope.launch {
                        val id = org.json.JSONObject(p.dir.resolve("pack.json").readText()).optString("region")
                        val regions = try { app.maps.regions.load() } catch (e: Exception) { null }
                        regions?.firstOrNull { it.id == id }?.let { app.maps.start(it) }
                    }
                }
            } else null,
            onDelete = { if (confirmDelete == p.id) { confirmDelete = null; app.pack.delete(p.id) } else confirmDelete = p.id },
            onAddDirections = if (dl?.running != true) { { app.maps.addDirections(p) } } else null,
            hasAddresses = remember(p.id, p.poiDb.lastModified(), p.route.lastModified()) {
                p.hasDirections && app.poi.hasAddresses(p.poiDb) && p.hasDriveExtras
            },
        )
    }
    if (installed.size > 1) {
        Toggle("Switch maps automatically as you drive", app.prefs.activePack.isEmpty()) { auto ->
            app.pack.pin(if (auto) "" else status.activeId ?: "")
        }
    }
    if (installed.isNotEmpty()) Hint("${mb(app.pack.totalBytes())} used on this unit")

    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PillButton("Download a region", icon = Icons.Filled.CloudDownload, onClick = onAdd)
        if (!online) Text("Connect to Wi-Fi or a hotspot first", color = Ac.Amber, fontSize = 13.sp)
    }
    Hint("Pick a state, province or country. The map, search and routing data are downloaded and set up on the unit.")

    // ------------------------------------------------ USB / SD
    UsbImport(importMsg, importProgress, importDir, onSystemImport)
    Hint("Map data © OpenStreetMap contributors · map tiles by Protomaps")
}

private fun File.readTextOrNull() = try { readText() } catch (e: Exception) { null }

@Composable
private fun PackRow(
    p: InstalledPack, active: Boolean, pinned: Boolean, confirmingDelete: Boolean,
    onUse: () -> Unit, onUpdate: (() -> Unit)?, onDelete: () -> Unit, onAddDirections: (() -> Unit)? = null,
    hasAddresses: Boolean = true,
) {
    val date = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(p.installed))
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp))
            .background(if (active) Ac.Blue.copy(alpha = 0.10f) else Ac.PanelHi.copy(alpha = 0.6f))
            .border(1.dp, if (active) Ac.Blue.copy(alpha = 0.5f) else Ac.Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Public, null, tint = if (active) Ac.Blue else Ac.SilverDim, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, color = Ac.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (active) Text(if (pinned) "  IN USE · PINNED" else "  IN USE", color = Ac.Blue, fontSize = 11.sp, letterSpacing = 1.sp)
            }
            Text(
                listOfNotNull(mb(p.sizeBytes), "added $date", p.osmDate?.let { "data from $it" }).joinToString(" · "),
                color = Ac.Muted, fontSize = 12.sp,
            )
            if (!p.hasDirections) Text("Map only — no search or directions yet", color = Ac.Amber, fontSize = 12.sp)
            else if (!hasAddresses) Text("Needs an update for address search, speed limits, exits and lanes", color = Ac.Amber, fontSize = 12.sp)
        }
        if (!p.hasDirections) onAddDirections?.let { PillButton("Add directions", onClick = it); Spacer(Modifier.width(6.dp)) }
        else if (!hasAddresses) onAddDirections?.let { PillButton("Update directions", onClick = it); Spacer(Modifier.width(6.dp)) }
        if (!active || !pinned) PillButton("Use", primary = false, onClick = onUse)
        onUpdate?.let { Spacer(Modifier.width(6.dp)); PillButton("Update", primary = false, onClick = it) }
        Spacer(Modifier.width(6.dp))
        PillButton(if (confirmingDelete) "Tap again to delete" else "Delete", primary = confirmingDelete, onClick = onDelete)
    }
}

@Composable
private fun DownloadCard(app: CarApp, s: com.dovy.carlauncher.data.MapDownloader.State) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(14.dp)).background(Ac.PanelHi)
            .border(1.dp, if (s.error != null) Ac.Red else Ac.Blue, RoundedCornerShape(14.dp)).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.name, color = Ac.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Text(
                    when { s.error != null -> "Download failed"; s.finished -> "Ready to use offline"; else -> s.stage },
                    color = if (s.error != null) Ac.Red else Ac.Silver, fontSize = 14.sp,
                )
            }
            when {
                s.running -> PillButton("Cancel", primary = false) { app.maps.cancel() }
                s.error != null -> {
                    PillButton("Retry") {
                        if (s.regionId.startsWith("fix:")) app.pack.installed.value.firstOrNull { "fix:" + it.id == s.regionId }?.let { app.maps.addDirections(it) }
                        else app.maps.regions.byId(s.regionId)?.let { app.maps.start(it) }
                    }
                    Spacer(Modifier.width(6.dp))
                    PillButton("Close", primary = false) { app.maps.dismiss() }
                }
                else -> PillButton("Done", primary = false) { app.maps.dismiss() }
            }
        }
        if (s.running) {
            LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), color = Ac.Blue, trackColor = Ac.Panel)
            Text("${(s.fraction * 100).toInt()}%  ${s.detail}", color = Ac.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            Hint("You can leave Settings or use CarPlay meanwhile — keep the unit powered on.")
        } else {
            (s.error ?: s.detail).takeIf { it.isNotEmpty() }?.let { Text(it, color = Ac.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
        }
    }
}

// ------------------------------------------------------------------ region picker
@Composable
private fun RegionPicker(app: CarApp, onClose: () -> Unit) {
    val regions = app.maps.regions
    val online by app.connectivity.online.collectAsState()
    val installed by app.pack.installed.collectAsState()
    val dl by app.maps.state.collectAsState()
    var loading by remember { mutableStateOf(!regions.loaded) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var parent by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(retry) {
        if (regions.loaded) { loading = false; return@LaunchedEffect }
        loading = true; error = null
        error = try { regions.load(); null } catch (e: Exception) {
            if (!online) "Connect to the internet to see the list of regions." else "Couldn't load the region list (${e.message})."
        }
        loading = false
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Ac.PanelHi).border(1.dp, Ac.Line, CircleShape)
                .clickable { if (parent != null && query.isEmpty()) parent = regions.byId(parent!!)?.parent else onClose() },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.ArrowBack, "Back", tint = Ac.Text) }
        Spacer(Modifier.width(12.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            modifier = Modifier.weight(1f), placeholder = { Text("Search a state, province or country", color = Ac.Muted) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = Ac.SilverDim) },
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Ac.Blue, unfocusedBorderColor = Ac.Line,
                focusedTextColor = Ac.Text, unfocusedTextColor = Ac.Text),
        )
    }
    dl?.takeIf { it.running }?.let { Spacer(Modifier.height(8.dp)); DownloadCard(app, it) }

    when {
        loading -> Row(Modifier.padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(24.dp), color = Ac.Blue, strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp)); Text("Loading regions…", color = Ac.Silver, fontSize = 15.sp)
        }
        error != null -> {
            Text(error!!, color = Ac.Amber, fontSize = 15.sp, modifier = Modifier.padding(top = 20.dp))
            PillButton("Try again", modifier = Modifier.padding(top = 10.dp)) { retry++ }
        }
        else -> {
            val installedIds = installed.map { it.id }.toSet()
            val busy = dl?.running == true
            fun startDl(r: Regions.Region) { app.maps.start(r); onClose() }
            if (query.isNotBlank()) {
                val res = remember(query) { regions.search(query) }
                if (res.isEmpty()) Hint("No region called \"$query\".")
                for (r in res) RegionRow(r, regions.path(r), regions.hasChildren(r.id), packId(r) in installedIds, busy,
                    onOpen = { query = ""; parent = r.id }, onDownload = { startDl(r) })
            } else if (parent == null) {
                // near you
                var near by remember { mutableStateOf<List<Regions.Region>>(emptyList()) }
                LaunchedEffect(Unit) {
                    val (lat, lon) = app.location.bestLatLon()
                    near = withContext(Dispatchers.Default) { regions.containing(lat, lon) }
                }
                if (near.isNotEmpty()) {
                    Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.MyLocation, null, tint = Ac.Blue, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("NEAR YOU", color = Ac.Blue, fontSize = 12.sp, letterSpacing = 2.sp)
                    }
                    for (r in near) RegionRow(r, regions.path(r), regions.hasChildren(r.id), packId(r) in installedIds, busy,
                        onOpen = { parent = r.id }, onDownload = { startDl(r) })
                }
                Text("ALL REGIONS", color = Ac.SilverDim, fontSize = 12.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 16.dp))
                for (r in regions.children(null)) RegionRow(r, null, true, packId(r) in installedIds, busy,
                    onOpen = { parent = r.id }, onDownload = { startDl(r) })
            } else {
                val p = regions.byId(parent!!)
                Text(listOf(p?.let { regions.path(it) }, p?.name).filter { !it.isNullOrEmpty() }.joinToString(" › "),
                    color = Ac.Silver, fontSize = 15.sp, modifier = Modifier.padding(top = 14.dp))
                for (r in regions.children(parent)) RegionRow(r, null, regions.hasChildren(r.id), packId(r) in installedIds, busy,
                    onOpen = { parent = r.id }, onDownload = { startDl(r) })
            }
            Hint("Large areas (continents, and countries split into states or provinces) are too big for a head unit, so open them and pick the area inside.")
        }
    }
}

@Composable
private fun RegionRow(
    r: Regions.Region, sub: String?, hasChildren: Boolean, installed: Boolean, busy: Boolean,
    onOpen: () -> Unit, onDownload: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).height(60.dp).clip(RoundedCornerShape(12.dp))
            .background(Ac.PanelHi.copy(alpha = 0.6f))
            .clickable(enabled = hasChildren, onClick = onOpen).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(r.name, color = Ac.Text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.takeIf { it.isNotEmpty() }?.let { Text(it, color = Ac.Muted, fontSize = 12.sp, maxLines = 1) }
        }
        // areas that are split into smaller ones (continents, big countries) are too large for a head unit: browse into them
        if (installed) Text("DOWNLOADED  ", color = Ac.Green, fontSize = 11.sp, letterSpacing = 1.sp)
        else if (!busy && !hasChildren) PillButton("Download", primary = false, icon = Icons.Filled.CloudDownload, onClick = onDownload)
        else if (hasChildren) Text("Choose an area", color = Ac.Muted, fontSize = 13.sp)
        if (hasChildren) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Filled.ChevronRight, "Open", tint = Ac.SilverDim)
        }
    }
}

// ------------------------------------------------------------------ USB / SD import (packs built on a PC)
@Composable
private fun UsbImport(importMsg: String?, importProgress: Float?, importDir: (File) -> Unit, onSystemImport: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val browser = LocalFileBrowser.current
    var found by remember { mutableStateOf<List<File>?>(null) }
    var searching by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun search() {
        if (!Storage.canRead(ctx)) { ask.launch(Storage.readPermission()); return }
        searching = true
        scope.launch {
            found = withContext(Dispatchers.IO) { Storage.findPacks(ctx) }
            searching = false
        }
    }
    SubHead("Import from USB / SD")
    Hint("For maps built on a PC with build-datapack.bat.")
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(if (searching) "Searching…" else "Find maps on USB / SD", primary = false, icon = Icons.Filled.Search) { if (!searching) search() }
        PillButton("Browse…", primary = false, icon = Icons.Filled.FolderOpen) {
            browser(BrowseRequest(BrowseMode.FOLDER, "Choose the map folder") { importDir(it) })
        }
        PillButton("Android picker", primary = false, onClick = onSystemImport)
    }
    found?.let { list ->
        if (list.isEmpty()) Hint("No maps found. Make sure the USB stick / SD card is plugged in, or use Browse….")
        for (f in list) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.name, color = Ac.Text, fontSize = 16.sp)
                    Text(f.path, color = Ac.Muted, fontSize = 12.sp, maxLines = 1)
                }
                PillButton("Import") { found = null; importDir(f) }
            }
        }
    }
    importProgress?.let {
        LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), color = Ac.Blue, trackColor = Ac.PanelHi)
    }
    importMsg?.let { Text(it, color = Ac.Silver, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp)) }
}
