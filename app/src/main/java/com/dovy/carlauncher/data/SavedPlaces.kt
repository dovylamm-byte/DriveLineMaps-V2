package com.dovy.carlauncher.data

import org.json.JSONArray
import org.json.JSONObject

/** Home, Work and favourite places (kept in Settings, so they survive map updates). */
data class SavedPlace(val kind: String, val name: String, val addr: String, val lat: Double, val lon: Double) {
    fun toPlace() = Place(name, "saved:$kind", lat, lon, addr)
    val label get() = when (kind) { HOME -> "Home"; WORK -> "Work"; else -> name }

    companion object {
        const val HOME = "home"; const val WORK = "work"; const val FAV = "fav"
    }
}

object SavedPlaces {
    fun all(prefs: Prefs): List<SavedPlace> = try {
        val a = JSONArray(prefs.savedPlacesJson)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            SavedPlace(o.getString("kind"), o.getString("name"), o.optString("addr"), o.getDouble("lat"), o.getDouble("lon"))
        }
    } catch (e: Exception) { emptyList() }

    fun get(prefs: Prefs, kind: String) = all(prefs).firstOrNull { it.kind == kind }

    private fun save(prefs: Prefs, list: List<SavedPlace>) {
        val a = JSONArray()
        for (p in list) a.put(JSONObject().put("kind", p.kind).put("name", p.name).put("addr", p.addr).put("lat", p.lat).put("lon", p.lon))
        prefs.savedPlacesJson = a.toString()
    }

    /** Home/Work replace the old one; favourites are added (same spot isn't added twice). */
    fun put(prefs: Prefs, kind: String, p: Place) {
        val cur = all(prefs).filter {
            if (kind == SavedPlace.FAV) !(it.kind == SavedPlace.FAV && distanceM(it.lat, it.lon, p.lat, p.lon) < 15) else it.kind != kind
        }
        save(prefs, cur + SavedPlace(kind, p.name, p.addr, p.lat, p.lon))
    }

    fun remove(prefs: Prefs, sp: SavedPlace) = save(prefs, all(prefs).filter { it != sp })
}
