package com.dovy.carlauncher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.graphics.drawable.toBitmap
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Launcher features that can sit on the dock. */
enum class BuiltIn(val label: String, val icon: ImageVector) {
    CARPLAY("AA/CarPlay", Icons.Filled.PhoneIphone),
    NAVIGATE("Navigate", Icons.Filled.Navigation),
    MUSIC("Music", Icons.Filled.MusicNote),
    PHONE("Phone", Icons.Filled.Phone),
    WEATHER("Weather", Icons.Filled.WbSunny),
    TIRES("Tires", Icons.Filled.Warning),
    SETTINGS("Settings", Icons.Filled.Settings),
    SPLIT("Split view", Icons.Filled.VerticalSplit),
}

private fun builtInOf(id: String): BuiltIn? =
    if (id.startsWith("b:")) BuiltIn.values().firstOrNull { it.name == id.removePrefix("b:") } else null

/** Visual position 0..6 -> slot index 0..5 (position 3 is the fixed Apps button). */
private fun slotAt(pos: Int) = if (pos < 3) pos else pos - 1
private fun posOf(slot: Int) = if (slot < 3) slot else slot + 1

/**
 * Bottom dock: three slots, Apps, three slots.
 * Long-press any slot to edit: drag sideways to reorder, tap a slot to replace it.
 */
@Composable
fun Dock(app: CarApp, onBuiltIn: (BuiltIn) -> Unit, onApp: (String) -> Unit, onApps: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val prefsV by app.prefs.version.collectAsState()
    var items by remember { mutableStateOf(app.prefs.dock) }
    var editing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Int?>(null) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var rowW by remember { mutableIntStateOf(0) }
    // pick up "Reset dock" from Settings
    LaunchedEffect(prefsV) { if (dragId == null) items = app.prefs.dock }

    fun save() { app.prefs.dock = items }

    Column(Modifier.fillMaxWidth()) {
        if (editing) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(12.dp))
                    .background(Ac.Blue.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.SwapHoriz, null, tint = Ac.Blue)
                Spacer(Modifier.width(8.dp))
                Text("Drag to reorder · Tap a button to replace it", color = Ac.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                PillButton("Reset", primary = false) { items = Prefs.DEFAULT_DOCK; save() }
                Spacer(Modifier.width(8.dp))
                PillButton("Done") { save(); editing = false }
            }
        }
        Row(
            Modifier.fillMaxWidth()
                .then(if (Ac.day && !Ac.wallpaper) Modifier.shadow(10.dp, PanelShape, ambientColor = Color(0x33202833), spotColor = Color(0x22202833)) else Modifier)
                .clip(PanelShape).background(Ac.Panel)
                .border(1.dp, if (editing) Ac.Blue else Ac.Line, PanelShape)
                .onSizeChanged { rowW = it.width }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (pos in 0 until 7) {
                if (pos == 3) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { AppsDockButton(onApps) }
                    continue
                }
                val id = items[slotAt(pos)]
                key(id) {
                    val dragging = dragId == id
                    var m = Modifier.weight(1f).zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationX = if (dragging) dragX else 0f; scaleX = if (dragging) 1.1f else 1f; scaleY = scaleX }
                    if (editing) m = m.pointerInput(id) {
                        detectDragGestures(
                            onDragStart = { dragId = id; dragX = 0f },
                            onDragEnd = { dragId = null; dragX = 0f; save() },
                            onDragCancel = { dragId = null; dragX = 0f },
                        ) { change, amount ->
                            change.consume()
                            dragX += amount.x
                            val slotW = rowW / 7f
                            if (slotW <= 0f) return@detectDragGestures
                            val cur = items.indexOf(id)
                            val p = posOf(cur)
                            val target = when {
                                dragX > slotW / 2 -> (p + 1).let { if (it == 3) 4 else it }
                                dragX < -slotW / 2 -> (p - 1).let { if (it == 3) 2 else it }
                                else -> -1
                            }
                            if (target in 0..6 && target != 3) {
                                val other = slotAt(target)
                                items = items.toMutableList().also { l -> val t = l[cur]; l[cur] = l[other]; l[other] = t }
                                dragX -= (target - p) * slotW
                            }
                        }
                    }
                    Box(m, contentAlignment = Alignment.Center) {
                        DockSlot(id, editing,
                            onClick = {
                                if (editing) picking = items.indexOf(id)
                                else builtInOf(id)?.let(onBuiltIn) ?: onApp(id.removePrefix("a:"))
                            },
                            onLongClick = { editing = true },
                        )
                    }
                }
            }
        }
    }

    picking?.let { slot ->
        DockPicker(app, items[slot], onDismiss = { picking = null }) { chosen ->
            val l = items.toMutableList()
            val existing = l.indexOf(chosen)
            if (existing >= 0 && existing != slot) l[existing] = l[slot] // swap instead of duplicating
            l[slot] = chosen
            items = l
            save()
            picking = null
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockSlot(id: String, editing: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val b = builtInOf(id)
    val appInfo = rememberAppInfo(if (b == null) id.removePrefix("a:") else null)
    val label = b?.label ?: appInfo?.first ?: "Missing app"
    val appIcon = appInfo?.second
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 5.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val highlight = b == BuiltIn.CARPLAY
        Box(
            // plain icons, no circles; a blue ring shows only while rearranging
            Modifier.size(48.dp).clip(CircleShape)
                .then(if (editing) Modifier.border(2.dp, Ac.Blue, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            when {
                b != null -> Icon(b.icon, label, tint = if (highlight) Ac.Blue else Ac.Silver, modifier = Modifier.size(30.dp))
                appIcon != null -> Image(appIcon, label, Modifier.size(38.dp))
                else -> Icon(Icons.Filled.Help, label, tint = Ac.Muted)
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 12.sp, color = Ac.SilverDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(84.dp), textAlign = TextAlign.Center)
    }
}

@Composable
internal fun rememberAppInfo(pkg: String?): Pair<String, ImageBitmap?>? {
    val ctx = LocalContext.current
    val state = produceState<Pair<String, ImageBitmap?>?>(null, pkg) {
        value = if (pkg == null) null else withContext(Dispatchers.IO) {
            try {
                val pm = ctx.packageManager
                val ai = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(ai).toString() to pm.getApplicationIcon(ai).toBitmap(96, 96).asImageBitmap()
            } catch (e: Exception) { null }
        }
    }
    return state.value
}

/** Large Apps button that always sits in the middle of the dock. */
@Composable
fun AppsDockButton(onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 5.dp, horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(48.dp),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Apps, "Apps", tint = Ac.Text, modifier = Modifier.size(32.dp)) }
        Spacer(Modifier.height(3.dp))
        Text("Apps", fontSize = 12.sp, color = Ac.Silver, fontWeight = FontWeight.Medium)
    }
}

/** Full-width chooser: launcher features first, then every installed app. */
@Composable
private fun DockPicker(app: CarApp, current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    LaunchedEffect(Unit) { apps = loadLaunchableApps(ctx, 120) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(900.dp).height(540.dp).clip(PanelShape).background(Ac.Panel)
                .border(1.dp, Ac.Line, PanelShape).padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Choose a dock button", color = Ac.Text, fontSize = 22.sp, modifier = Modifier.weight(1f))
                PillButton("Cancel", primary = false, onClick = onDismiss)
            }
            Spacer(Modifier.height(10.dp))
            LazyVerticalGrid(GridCells.Fixed(7), Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) { Label("Launcher features", Modifier.padding(vertical = 6.dp)) }
                items(BuiltIn.values().toList()) { b ->
                    PickTile(b.label, current == "b:${b.name}", { onPick("b:${b.name}") }) {
                        Icon(b.icon, null, tint = Ac.Silver, modifier = Modifier.size(32.dp))
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { Label("Installed apps", Modifier.padding(top = 14.dp, bottom = 6.dp)) }
                items(apps, key = { it.pkg }) { a ->
                    PickTile(a.label, current == "a:${a.pkg}", { onPick("a:${a.pkg}") }) {
                        if (a.icon != null) Image(a.icon, null, Modifier.size(44.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PickTile(label: String, selected: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (selected) Ac.Blue.copy(alpha = 0.15f) else Ac.PanelHi)
            .border(1.dp, if (selected) Ac.Blue else Ac.Line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.height(6.dp))
        Text(label, color = Ac.Text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}
