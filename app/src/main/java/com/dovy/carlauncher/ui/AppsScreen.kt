package com.dovy.carlauncher.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import com.dovy.carlauncher.CarApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppEntry(val label: String, val pkg: String, val icon: ImageBitmap?)

/** All launchable apps except this launcher, sorted by name. */
suspend fun loadLaunchableApps(ctx: android.content.Context, iconPx: Int = 160): List<AppEntry> = withContext(Dispatchers.IO) {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    pm.queryIntentActivities(intent, 0)
        .filter { it.activityInfo.packageName != ctx.packageName }
        .map {
            val icon = try { it.loadIcon(pm).toBitmap(iconPx, iconPx).asImageBitmap() } catch (e: Exception) { null }
            AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName, icon)
        }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }
}

private const val COLS = 6
private const val ROWS = 3
private const val PER_PAGE = COLS * ROWS

/**
 * App drawer sized for a 10.1" head unit: big icons, 6 x 3 per page, swipe between pages.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppsScreen(app: CarApp, hint: String?, onBack: () -> Unit, launch: (String) -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var menuFor by remember { mutableStateOf<AppEntry?>(null) }
    var query by remember { mutableStateOf("") }
    var showHidden by remember { mutableStateOf(false) }
    val prefsV by app.prefs.version.collectAsState()
    LaunchedEffect(Unit) { apps = loadLaunchableApps(ctx) }
    val hidden = remember(prefsV) { app.prefs.hiddenApps }
    val sort = remember(prefsV) { app.prefs.drawerSort }
    val shown = remember(apps, query, hidden, sort, showHidden) {
        val base = apps.filter { if (showHidden) it.pkg in hidden else it.pkg !in hidden }
        val filtered = if (query.isBlank()) base else base.filter { it.label.contains(query.trim(), ignoreCase = true) }
        if (sort == "used") filtered.sortedByDescending { app.prefs.launchCount(it.pkg) } else filtered
    }
    val pageCount = maxOf(1, (shown.size + PER_PAGE - 1) / PER_PAGE)
    val pager = rememberPagerState(pageCount = { pageCount })
    val scope = rememberCoroutineScope()
    LaunchedEffect(query) { if (pager.currentPage != 0) pager.scrollToPage(0) }

    Column(Modifier.fillMaxSize().background(Ac.ScreenBg).padding(horizontal = 12.dp, vertical = 10.dp)) {
        // ---------------- top bar
        Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(54.dp).clip(CircleShape).background(Ac.Panel).border(1.dp, Ac.Line, CircleShape).clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.ArrowBack, "Back", tint = Ac.Text, modifier = Modifier.size(28.dp)) }
            Spacer(Modifier.width(14.dp))
            Text("Apps", color = Ac.Text, fontSize = 26.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.width(10.dp))
            Text("${shown.size}", color = Ac.SilverDim, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.width(16.dp))
            Chip(if (sort == "used") "Most used" else "A–Z", Icons.Filled.Sort) {
                app.prefs.drawerSort = if (sort == "used") "az" else "used"
            }
            if (hidden.isNotEmpty() || showHidden) {
                Spacer(Modifier.width(8.dp))
                Chip(if (showHidden) "Hidden apps" else "Hidden (${hidden.size})", Icons.Filled.VisibilityOff, selected = showHidden) {
                    showHidden = !showHidden
                }
            }
            Spacer(Modifier.weight(1f))
            // search
            Row(
                Modifier.width(380.dp).height(52.dp).clip(RoundedCornerShape(50)).background(Ac.Panel)
                    .border(1.dp, if (query.isNotEmpty()) Ac.Blue else Ac.Line, RoundedCornerShape(50)).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, tint = Ac.Blue)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search apps", color = Ac.Muted, fontSize = 18.sp)
                    BasicTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        textStyle = TextStyle(color = Ac.Text, fontSize = 18.sp),
                        cursorBrush = SolidColor(Ac.Blue), modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) Icon(Icons.Filled.Close, "Clear", tint = Ac.SilverDim,
                    modifier = Modifier.size(28.dp).clip(CircleShape).clickable { query = "" })
            }
        }
        if (hint != null) {
            Text(hint, color = Ac.Blue, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(8.dp))

        // ---------------- paged grid
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
            val slice = shown.drop(page * PER_PAGE).take(PER_PAGE)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (r in 0 until ROWS) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0 until COLS) {
                            val a = slice.getOrNull(r * COLS + c)
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                if (a != null) AppTile(a, { launch(a.pkg) }, { menuFor = a })
                            }
                        }
                    }
                }
            }
        }

        // ---------------- page dots (tap to jump)
        Row(Modifier.fillMaxWidth().height(30.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (pageCount > 1) for (i in 0 until pageCount) {
                val sel = i == pager.currentPage
                Box(
                    Modifier.padding(horizontal = 5.dp).size(if (sel) 28.dp else 10.dp, 10.dp).clip(RoundedCornerShape(50))
                        .background(if (sel) Ac.Blue else Ac.Muted)
                        .clickable { scope.launch { pager.animateScrollToPage(i) } },
                )
            }
        }
    }

    menuFor?.let { a -> AppMenu(app, a) { menuFor = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppTile(a: AppEntry, onClick: () -> Unit, onLong: () -> Unit) {
    Column(
        Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(84.dp).clip(RoundedCornerShape(22.dp)).background(Ac.Panel).border(1.dp, Ac.Line, RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (a.icon != null) Image(a.icon, a.label, Modifier.size(64.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            a.label, color = Ac.Text, fontSize = 15.sp, lineHeight = 17.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

/** Long-press menu with big touch targets. */
@Composable
private fun AppMenu(app: CarApp, a: AppEntry, dismiss: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val ctx = LocalContext.current
    Dialog(onDismissRequest = dismiss) {
        Column(
            Modifier.width(460.dp).clip(PanelShape).background(Ac.Panel).border(1.dp, Ac.Line, PanelShape).padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (a.icon != null) Image(a.icon, null, Modifier.size(52.dp))
                Spacer(Modifier.width(14.dp))
                Text(a.label, color = Ac.Text, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(12.dp))
            MenuRow(Icons.Filled.PhoneIphone, "Use for the CarPlay button", app.prefs.androidAutoPkg == a.pkg) { app.prefs.androidAutoPkg = a.pkg; dismiss() }
            MenuRow(Icons.Filled.MusicNote, "Use for the Music button", app.prefs.musicPkg == a.pkg) { app.prefs.musicPkg = a.pkg; dismiss() }
            MenuRow(Icons.Filled.Phone, "Use for the Phone button", app.prefs.phonePkg == a.pkg) { app.prefs.phonePkg = a.pkg; dismiss() }
            val isHidden = a.pkg in app.prefs.hiddenApps
            MenuRow(Icons.Filled.VisibilityOff, if (isHidden) "Show in app drawer" else "Hide from app drawer", false) {
                app.prefs.hiddenApps = if (isHidden) app.prefs.hiddenApps - a.pkg else app.prefs.hiddenApps + a.pkg
                dismiss()
            }
            MenuRow(Icons.Filled.Info, "App info", false) {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.pkg}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                dismiss()
            }
            Spacer(Modifier.height(8.dp))
            PillButton("Close", Modifier.align(Alignment.End), primary = false, onClick = dismiss)
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(12.dp))
            .background(if (active) Ac.Blue.copy(alpha = 0.15f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (active) Ac.Blue else Ac.Silver, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, color = Ac.Text, fontSize = 18.sp, modifier = Modifier.weight(1f))
        if (active) Text("Current", color = Ac.Blue, fontSize = 14.sp)
    }
}
