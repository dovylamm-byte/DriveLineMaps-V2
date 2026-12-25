package com.dovy.carlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import com.dovy.carlauncher.nav.Route
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.LocalPharmacy
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import com.dovy.carlauncher.data.SavedPlace
import com.dovy.carlauncher.data.SavedPlaces
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Traffic
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.Category
import com.dovy.carlauncher.data.Place
import com.dovy.carlauncher.data.Units
import com.dovy.carlauncher.nav.formatDistance
import com.dovy.carlauncher.nav.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.format.DateTimeFormatter

fun categoryIcon(c: Category): ImageVector = when (c) {
    Category.GAS -> Icons.Filled.LocalGasStation
    Category.GROCERY, Category.CONVENIENCE -> Icons.Filled.LocalGroceryStore
    Category.COFFEE -> Icons.Filled.LocalCafe
    Category.FOOD -> Icons.Filled.Restaurant
    Category.PARKING -> Icons.Filled.LocalParking
    Category.EV -> Icons.Filled.EvStation
    Category.PHARMACY, Category.HOSPITAL -> Icons.Filled.LocalPharmacy
    else -> Icons.Filled.Search
}

@Composable
fun NavScreen(app: CarApp, initialCategory: Category?, onBack: () -> Unit, backIcon: ImageVector = Icons.Filled.ArrowBack) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val nav by app.navigator.state.collectAsState()
    val prefsV by app.prefs.version.collectAsState()
    val threeD = remember(prefsV) { app.prefs.map3d }
    val voiceOn = remember(prefsV) { app.prefs.voice }
    val traffic = remember(prefsV) { app.prefs.trafficOverlay }
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(initialCategory) }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var selected by remember { mutableStateOf<Place?>(null) }
    var searching by remember { mutableStateOf(false) }
    var recenter by remember { mutableIntStateOf(0) }
    /** "home" / "work" / "fav" while the user is picking a place to save. */
    var saving by remember { mutableStateOf<String?>(null) }
    var savedMsg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(savedMsg) { if (savedMsg != null) { delay(2500); savedMsg = null } }
    var following by remember { mutableStateOf(true) }

    fun runSearch() {
        val (lat, lon) = app.location.bestLatLon()
        searching = true
        scope.launch {
            results = withContext(Dispatchers.IO) {
                val c = category
                if (query.isNotBlank()) {
                    val off = app.poi.search(query, lat, lon)
                    // house number not in the offline data? ask TomTom when online (exact matches only come first)
                    val exactOffline = off.any { it.cat == "address" && !it.addr.contains("approximate") && !it.addr.contains("not in map") }
                    if (app.poi.looksLikeAddress(query) && !exactOffline && app.connectivity.online.value && app.prefs.tomtomKey.isNotBlank())
                        app.poi.onlineAddress(query, lat, lon, app.prefs.tomtomKey) + off
                    else off
                } else if (c != null) app.poi.byCategory(c, lat, lon) else emptyList()
            }
            selected = null
            searching = false
        }
    }
    LaunchedEffect(category) { if (category != null) { query = ""; runSearch() } }
    LaunchedEffect(query) { if (query.length >= 2) { delay(350); runSearch() } else if (query.isEmpty() && category == null) results = emptyList() }

    val showingRoute = nav.route != null
    Box(Modifier.fillMaxSize().background(Ac.ScreenBg)) {
        CarMap(
            app, Modifier.fillMaxSize(), threeD = threeD, navigating = nav.active,
            route = nav.route, previewRoute = showingRoute && !nav.active,
            markers = if (showingRoute) listOfNotNull(nav.destination) else results,
            selected = if (showingRoute) null else selected,
            showTraffic = traffic, recenterSignal = recenter,
            onMarkerClick = { selected = it }, onFollowChanged = { following = it },
        )

        // ------------------------------------------------ right-side controls
        Column(
            Modifier.align(Alignment.TopEnd).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End,
        ) {
            RoundBtn(icon = backIcon) { onBack() }
            RoundBtn(text = if (threeD) "3D" else "2D", active = threeD) { app.prefs.map3d = !threeD }
            RoundBtn(icon = Icons.Filled.Traffic, active = traffic) { app.prefs.trafficOverlay = !traffic }
            RoundBtn(icon = if (voiceOn) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff, active = voiceOn) { app.prefs.voice = !voiceOn }
            if (!following) RoundBtn(icon = Icons.Filled.MyLocation, active = true) { recenter++ }
        }

        when {
            nav.active -> ActiveGuidance(app, Modifier.fillMaxSize())
            nav.computing || nav.route != null || nav.error != null -> RoutePreview(app, Modifier.align(Alignment.BottomStart).padding(12.dp))
            else -> SearchPanel(
                app, Modifier.align(Alignment.TopStart).padding(12.dp).widthIn(max = 400.dp).fillMaxHeight(),
                query, { query = it; if (it.isNotEmpty()) category = null }, category, { category = it },
                results, selected, searching, onSearch = { runSearch() },
                onPick = { p ->
                    val k = saving
                    if (k != null) {
                        SavedPlaces.put(app.prefs, k, p); saving = null; query = ""; results = emptyList()
                        savedMsg = "Saved as ${if (k == SavedPlace.HOME) "Home" else if (k == SavedPlace.WORK) "Work" else "a favorite"}"
                    } else if (selected == p) app.navigator.preview(p) else selected = p
                },
                onGo = { p -> app.navigator.preview(p) },
                saving = saving, onSaving = { saving = it; selected = null },
                onSave = { kind, p ->
                    SavedPlaces.put(app.prefs, kind, p)
                    savedMsg = "Saved as ${if (kind == SavedPlace.HOME) "Home" else if (kind == SavedPlace.WORK) "Work" else "a favorite"}"
                },
            )
        }
        SavedToast(savedMsg, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp))
    }
}

@Composable
private fun SavedToast(msg: String?, modifier: Modifier) {
    if (msg == null) return
    Text(msg, modifier.clip(RoundedCornerShape(50)).background(Ac.Panel).border(1.dp, Ac.Blue, RoundedCornerShape(50))
        .padding(horizontal = 20.dp, vertical = 10.dp), color = Ac.Text, fontSize = 15.sp)
}

@Composable
private fun RoundBtn(icon: ImageVector? = null, text: String? = null, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(Ac.Black.copy(alpha = 0.85f))
            .border(1.dp, if (active) Ac.Blue else Ac.Line, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(icon, null, tint = if (active) Ac.Blue else Ac.Silver)
        if (text != null) Text(text, color = if (active) Ac.Blue else Ac.Silver, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable
private fun SearchPanel(
    app: CarApp, modifier: Modifier,
    query: String, onQuery: (String) -> Unit,
    category: Category?, onCategory: (Category?) -> Unit,
    results: List<Place>, selected: Place?, searching: Boolean,
    onSearch: () -> Unit, onPick: (Place) -> Unit, onGo: (Place) -> Unit,
    saving: String?, onSaving: (String?) -> Unit, onSave: (String, Place) -> Unit,
) {
    val saved = remember(app.prefs.version.collectAsState().value) { SavedPlaces.all(app.prefs) }
    val home = saved.firstOrNull { it.kind == SavedPlace.HOME }
    val work = saved.firstOrNull { it.kind == SavedPlace.WORK }
    Column(modifier.clip(PanelShape).background(Ac.Black.copy(alpha = 0.92f)).border(1.dp, Ac.Line, PanelShape).padding(12.dp)) {
        OutlinedTextField(
            value = query, onValueChange = onQuery, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(if (saving != null) "Search an address or place" else "Search addresses, businesses, towns", color = Ac.Muted) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = Ac.Blue) },
            trailingIcon = { if (query.isNotEmpty()) Icon(Icons.Filled.Close, null, tint = Ac.SilverDim, modifier = Modifier.clickable { onQuery("") }) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            shape = RoundedCornerShape(50),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Ac.Blue, unfocusedBorderColor = Ac.Line,
                focusedTextColor = Ac.Text, unfocusedTextColor = Ac.Text, cursorColor = Ac.Blue,
            ),
        )
        Spacer(Modifier.height(10.dp))
        if (saving != null) {
            // picking a place to save
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ac.Blue.copy(alpha = 0.12f)).border(1.dp, Ac.Blue, RoundedCornerShape(14.dp)).padding(12.dp)) {
                Text(when (saving) { SavedPlace.HOME -> "Set your Home"; SavedPlace.WORK -> "Set your Work"; else -> "Add a favorite" },
                    color = Ac.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Text("Search an address above and tap it, or use where the car is now.", color = Ac.SilverDim, fontSize = 13.sp)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Use current location", icon = Icons.Filled.MyLocation) {
                        val (lat, lon) = app.location.bestLatLon()
                        val town = app.poi.nearestPlaceName(lat, lon) ?: ""
                        val label = if (saving == SavedPlace.FAV) (if (town.isNotEmpty()) "Near $town" else "Saved spot") else "Current location"
                        onPick(Place(label, "saved", lat, lon, town))
                    }
                    PillButton("Cancel", primary = false) { onSaving(null) }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (saving == null) {
                Chip("Home", Icons.Filled.Home, selected = false) { if (home != null) onGo(home.toPlace()) else onSaving(SavedPlace.HOME) }
                Chip("Work", Icons.Filled.Work, selected = false) { if (work != null) onGo(work.toPlace()) else onSaving(SavedPlace.WORK) }
            }
            Category.values().forEach { c ->
                Chip(c.label, categoryIcon(c), selected = c == category) { onCategory(if (c == category) null else c) }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (!app.poi.available) {
            Text("Search needs offline map data. Settings → Offline maps → download your area, or tap Add directions on your map.", color = Ac.SilverDim, fontSize = 14.sp)
        }
        if (searching) CircularProgressIndicator(Modifier.size(28.dp).align(Alignment.CenterHorizontally), color = Ac.Blue)
        if (saving == null && query.isBlank() && category == null) {
            SavedList(app, saved, onGo, onSaving)
        }
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(results) { _, p ->
                val sel = p == selected
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (sel) Ac.Blue.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { onPick(p) }.padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, color = Ac.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(p.addr, prettyCat(p.cat)).filter { it.isNotBlank() }.joinToString(" · "),
                            color = Ac.SilverDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(formatDistance(p.distM), color = Ac.Silver, fontSize = 14.sp)
                    if (sel && saving == null) {
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.size(40.dp).clip(CircleShape).background(Ac.Blue).clickable { onGo(p) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Navigation, "Go", tint = Color.White)
                        }
                    }
                }
                if (sel && saving == null) {
                    Row(Modifier.padding(start = 10.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.StarBorder, null, tint = Ac.SilverDim, modifier = Modifier.size(18.dp))
                        Text("Save as", color = Ac.SilverDim, fontSize = 13.sp)
                        Chip("Home", null, selected = false) { onSave(SavedPlace.HOME, p) }
                        Chip("Work", null, selected = false) { onSave(SavedPlace.WORK, p) }
                        Chip("Favorite", null, selected = false) { onSave(SavedPlace.FAV, p) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedList(app: CarApp, saved: List<SavedPlace>, onGo: (Place) -> Unit, onSaving: (String?) -> Unit) {
    val home = saved.firstOrNull { it.kind == SavedPlace.HOME }
    val work = saved.firstOrNull { it.kind == SavedPlace.WORK }
    val favs = saved.filter { it.kind == SavedPlace.FAV }
    Label("Saved places", Modifier.padding(top = 4.dp, bottom = 4.dp))
    SavedRow(Icons.Filled.Home, "Home", home?.let { listOf(it.name, it.addr).filter { s -> s.isNotBlank() }.joinToString(", ") } ?: "Tap to set",
        { if (home != null) onGo(home.toPlace()) else onSaving(SavedPlace.HOME) }) {
        if (home != null) Text("Change", color = Ac.SilverDim, fontSize = 13.sp, modifier = Modifier.clickable { onSaving(SavedPlace.HOME) }.padding(6.dp))
    }
    SavedRow(Icons.Filled.Work, "Work", work?.let { listOf(it.name, it.addr).filter { s -> s.isNotBlank() }.joinToString(", ") } ?: "Tap to set",
        { if (work != null) onGo(work.toPlace()) else onSaving(SavedPlace.WORK) }) {
        if (work != null) Text("Change", color = Ac.SilverDim, fontSize = 13.sp, modifier = Modifier.clickable { onSaving(SavedPlace.WORK) }.padding(6.dp))
    }
    for (f in favs) {
        SavedRow(Icons.Filled.Star, f.name, f.addr, { onGo(f.toPlace()) }) {
            Icon(Icons.Filled.Close, "Remove", tint = Ac.Muted, modifier = Modifier.size(32.dp).clip(CircleShape).clickable { SavedPlaces.remove(app.prefs, f) }.padding(6.dp))
        }
    }
    Text("+ Add a favorite", color = Ac.Blue, fontSize = 14.sp, modifier = Modifier.clickable { onSaving(SavedPlace.FAV) }.padding(10.dp))
}

@Composable
private fun SavedRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Ac.Blue, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Ac.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, color = Ac.SilverDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

private fun prettyCat(c: String) = when {
    c == "address" -> "Address"; c == "street" -> "Street"
    c.startsWith("saved") -> "Saved"
    c.startsWith("place:") -> c.removePrefix("place:").replaceFirstChar { it.uppercase() }
    c == "gas" -> "Gas"; c == "grocery" -> "Grocery"; c == "coffee" -> "Coffee"; c == "food" -> "Restaurant"
    c == "fastfood" -> "Fast food"; c == "ev" -> "EV charging"; c == "parking" -> "Parking"
    c == "convenience" -> "Convenience"; c == "pharmacy" -> "Pharmacy"; c == "carrepair" -> "Auto repair"
    c == "carwash" -> "Car wash"; c == "hotel" -> "Hotel"; c == "hospital" -> "Hospital"
    c == "bank" -> "Bank"; c == "atm" -> "ATM"
    else -> ""
}

private val clockFmt get() = Units.clockFull

@Composable
private fun RoutePreview(app: CarApp, modifier: Modifier) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val nav by app.navigator.state.collectAsState()
    Column(
        modifier.widthIn(max = 420.dp).clip(PanelShape).background(Ac.Black.copy(alpha = 0.92f))
            .border(1.dp, Ac.Line, PanelShape).padding(16.dp),
    ) {
        Label("Destination")
        Text(nav.destination?.name ?: "", color = Ac.Text, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        nav.destination?.addr?.takeIf { it.isNotBlank() }?.let { Text(it, color = Ac.SilverDim, fontSize = 13.sp) }
        Spacer(Modifier.height(10.dp))
        when {
            nav.computing -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Ac.Blue, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp)); Text("Calculating route…", color = Ac.Silver)
            }
            nav.error != null -> Text(nav.error!!, color = Ac.Red)
            nav.route != null -> {
                val r = nav.route!!
                val delay = nav.trafficDelayS ?: 0
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(formatDuration(r.totalTimeS + delay), color = Ac.Blue, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(10.dp))
                    Text(formatDistance(r.totalDistM), color = Ac.Silver, fontSize = 16.sp, modifier = Modifier.padding(bottom = 3.dp))
                }
                Text("Arrive ${LocalTime.now().plusSeconds((r.totalTimeS + delay).toLong()).format(clockFmt)}" +
                    trafficNote(nav.trafficDelayS), color = Ac.SilverDim, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (nav.route != null) PillButton("Start", icon = Icons.Filled.Navigation) { app.navigator.start() }
            PillButton("Cancel", primary = false) { app.navigator.stop() }
        }
    }
}

private fun trafficNote(d: Int?): String = when {
    d == null -> " · traffic unavailable offline"
    d < 60 -> " · light traffic"
    else -> " · +${d / 60} min traffic"
}

@Composable
private fun ActiveGuidance(app: CarApp, modifier: Modifier) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val nav by app.navigator.state.collectAsState()
    val p = nav.progress
    val r = nav.route
    var alongOpen by remember { mutableStateOf(false) }
    Box(modifier.padding(12.dp)) {
        // Maneuver banner, with the exit sign and lane arrows when the map has them
        if (p != null) {
            Column(Modifier.align(Alignment.TopStart).widthIn(max = 470.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.clip(PanelShape).background(Brush2.banner).border(1.dp, Ac.Blue, PanelShape).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TurnArrow(p.next?.turnDeg ?: 0, p.next?.kind, Modifier.size(56.dp))
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(formatDistance(p.toNextM), color = Ac.Text, fontSize = 34.sp, fontWeight = FontWeight.Medium)
                        Text(p.next?.text ?: "", color = Ac.Silver, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                val next = p.next
                val hints = app.prefs.laneHints && next != null && p.toNextM < 2500
                if (hints) next?.sign?.let { ExitSignView(it) }
                if (hints) next?.lanes?.let { LaneRow(it) }
                // stop added on the way
                nav.finalDest?.let { fin ->
                    Row(
                        Modifier.clip(RoundedCornerShape(14.dp)).background(Ac.Black.copy(alpha = 0.9f)).border(1.dp, Ac.Line, RoundedCornerShape(14.dp))
                            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Stop: ${nav.destination?.name ?: ""}  ·  then ${fin.name}", color = Ac.Silver, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(8.dp))
                        PillButton("Skip stop", primary = false) { app.navigator.skipStop() }
                    }
                }
            }
        }
        if (alongOpen && r != null) AlongRoutePanel(app, r, p?.idx ?: 0, Modifier.align(Alignment.CenterStart).padding(top = 40.dp)) { alongOpen = false }

        // Bottom info bar
        Row(
            Modifier.align(Alignment.BottomStart).clip(PanelShape).background(Ac.Black.copy(alpha = 0.92f))
                .border(1.dp, Ac.Line, PanelShape).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (p != null && r != null) {
                val delay = nav.trafficDelayS ?: 0
                InfoCell("Arrive", LocalTime.now().plusSeconds((p.remainingS + delay).toLong()).format(clockFmt))
                InfoCell("Time", formatDuration(p.remainingS + delay))
                InfoCell("Distance", formatDistance(p.remainingM))
                if (nav.trafficDelayS != null) InfoCell("Traffic", if (delay < 60) "Clear" else "+${delay / 60} min",
                    if (delay >= 300) Ac.Red else if (delay >= 60) Ac.Amber else Ac.Green)
            }
            if (nav.arrived) InfoCell("", "Arrived", Ac.Green)
            Spacer(Modifier.width(8.dp))
            PillButton("On the way", primary = false, icon = Icons.Filled.Search) { alongOpen = !alongOpen }
            Spacer(Modifier.width(8.dp))
            PillButton("End", primary = false) { app.navigator.stop() }
        }

        // Speed (big) with the posted limit, bottom-right
        val fix by app.location.fix.collectAsState()
        val limit by app.navigator.limitKmh.collectAsState()
        val over by app.navigator.overLimit.collectAsState()
        Row(Modifier.align(Alignment.BottomEnd), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            limit?.let { LimitSign(it, 78.dp, estimated = app.navigator.limitEstimated.collectAsState().value) }
            Column(
                Modifier.size(96.dp).clip(CircleShape).background(if (over) Ac.Red.copy(alpha = 0.9f) else Ac.Black.copy(alpha = 0.9f))
                    .border(3.dp, if (over) Color.White else Ac.Blue, CircleShape),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text(fix?.let { "${Units.speed(it.speedMps)}" } ?: "—", color = Color.White, fontSize = 40.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
                Text(Units.speedLabel.uppercase(), color = if (over) Color.White else Ac.SilverDim, fontSize = 11.sp, letterSpacing = 1.sp)
            }
        }
    }
}

/** "On the way": gas / coffee / food … near the road ahead; tap one to add it as a stop. */
@Composable
private fun AlongRoutePanel(app: CarApp, route: Route, fromIdx: Int, modifier: Modifier, onClose: () -> Unit) {
    var cat by remember { mutableStateOf(Category.GAS) }
    var results by remember { mutableStateOf<List<com.dovy.carlauncher.data.PoiDb.Ahead>?>(null) }
    LaunchedEffect(cat, route) {
        results = null
        results = withContext(Dispatchers.IO) { app.poi.alongRoute(cat, route, fromIdx) }
    }
    Column(
        modifier.width(400.dp).heightIn(max = 380.dp).clip(PanelShape).background(Ac.Black.copy(alpha = 0.94f))
            .border(1.dp, Ac.Blue, PanelShape).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("On the way", color = Ac.Text, fontSize = 19.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.Close, "Close", tint = Ac.SilverDim, modifier = Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClose).padding(6.dp))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in listOf(Category.GAS, Category.COFFEE, Category.FOOD, Category.EV, Category.CONVENIENCE, Category.GROCERY, Category.PHARMACY, Category.PARKING, Category.HOTEL)) {
                Chip(c.label, categoryIcon(c), selected = c == cat) { cat = c }
            }
        }
        val list = results
        when {
            list == null -> CircularProgressIndicator(Modifier.size(26.dp).align(Alignment.CenterHorizontally), color = Ac.Blue)
            list.isEmpty() -> Text("Nothing found near the road in the next 50 miles.", color = Ac.SilverDim, fontSize = 14.sp)
            else -> LazyColumn {
                itemsIndexed(list) { _, a ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { app.navigator.addStop(a.place); onClose() }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(a.place.name, color = Ac.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("in ${formatDistance(a.aheadM)} · ${if (a.offM < 120) "on the route" else "${formatDistance(a.offM)} off route"}",
                                color = Ac.SilverDim, fontSize = 13.sp)
                        }
                        Text("Add stop", color = Ac.Blue, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

private object Brush2 {
    val banner get() = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Ac.BannerA, Ac.BannerB))
}

@Composable
private fun InfoCell(label: String, value: String, color: Color = Ac.Text) {
    Column(Modifier.padding(end = 22.dp)) {
        if (label.isNotEmpty()) Label(label)
        Text(value, color = color, fontSize = 20.sp)
    }
}
