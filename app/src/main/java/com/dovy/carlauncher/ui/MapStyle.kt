package com.dovy.carlauncher.ui

import com.dovy.carlauncher.data.DataPack

/**
 * Map styles (night + light grey day) for both tile schemas:
 *  - "protomaps": regions downloaded in the app (Protomaps basemap layers)
 *  - "omt": packs built on a PC with planetiler (OpenMapTiles layers)
 * Everything is read from local files: no internet needed.
 */
object MapStyle {
    fun json(pack: DataPack, day: Boolean = false, accent: String = "#2F8CFF", accentDeep: String = "#0A3A7A", classic: Boolean = false): String {
        // night is always the dark map; by day either light grey or the classic colour map
        val c = if (!day) NIGHT else if (classic) CLASSIC else DAY
        // every installed region is drawn, so the map continues past the state line (active region first)
        val regions = pack.installed.value.filter { it.tiles.isFile }.sortedBy { if (it.id == pack.activePack?.id) 0 else 1 }
        val sources = buildString {
            append("\"route\":{\"type\":\"geojson\",\"data\":{\"type\":\"FeatureCollection\",\"features\":[]}},")
            append("\"pois\":{\"type\":\"geojson\",\"data\":{\"type\":\"FeatureCollection\",\"features\":[]}}")
            for ((i, r) in regions.withIndex()) {
                val pm = r.schema == "protomaps"
                append(",\"${srcId(pm, i)}\":{\"type\":\"vector\",\"url\":\"pmtiles://file://${r.tiles.absolutePath}\",")
                append(if (pm) "\"attribution\":\"© Protomaps © OpenStreetMap contributors\"}" else "\"attribution\":\"© OpenMapTiles © OpenStreetMap contributors\"}")
            }
        }
        // same kind of layer from each region next to each other (all water, then all roads, … labels last)
        val perRegion = regions.mapIndexed { i, r ->
            val pm = r.schema == "protomaps"
            val raw = if (pm) pmLayers(c) else baseLayers(c)
            val src = if (pm) "pm" else "omt"
            splitObjects(raw).map { l ->
                val withSrc = l.replace("\"source\":\"$src\"", "\"source\":\"${srcId(pm, i)}\"")
                if (i == 0) withSrc else withSrc.replaceFirst(Regex("\"id\":\"([^\"]+)\""), "\"id\":\"$1@$i\"")
            } to pm
        }
        val merged = ArrayList<String>()
        for (pmGroup in listOf(false, true)) {
            val group = perRegion.filter { it.second == pmGroup }.map { it.first }
            val n = group.maxOfOrNull { it.size } ?: 0
            for (k in 0 until n) for (g in group) g.getOrNull(k)?.let { merged += it }
        }
        val baseLayers = merged.joinToString("") { ",$it" }
        return """
{
  "version": 8,
  "name": "Driveline",
  "glyphs": "file://${pack.fonts.absolutePath}/{fontstack}/{range}.pbf",
  "sources": { $sources },
  "layers": [
    {"id":"background","type":"background","paint":{"background-color":"${c.bg}"}}
    $baseLayers
    ,{"id":"route-casing","type":"line","source":"route","layout":{"line-cap":"round","line-join":"round"},
      "paint":{"line-color":"$accentDeep","line-width":["interpolate",["linear"],["zoom"],10,6,16,16,19,30]}}
    ,{"id":"route-line","type":"line","source":"route","layout":{"line-cap":"round","line-join":"round"},
      "paint":{"line-color":"$accent","line-width":["interpolate",["linear"],["zoom"],10,3,16,9,19,18]}}
    ,{"id":"poi-circles","type":"circle","source":"pois",
      "paint":{"circle-radius":["case",["==",["get","sel"],1],11,7],"circle-color":["case",["==",["get","sel"],1],"$accent","$accentDeep"],
               "circle-stroke-color":"${c.label}","circle-stroke-width":2}}
    ,{"id":"poi-labels","type":"symbol","source":"pois",
      "layout":{"text-field":["get","name"],"text-font":["NotoSansRegular"],"text-size":13,"text-offset":[0,1.3],"text-anchor":"top","text-optional":true},
      "paint":{"text-color":"${c.label}","text-halo-color":"${c.bg}","text-halo-width":1.5}}
  ]
}
"""
    }

    private class Pal(
        val bg: String, val wood: String, val park: String, val landuse: String, val water: String, val aero: String,
        val bld: String, val bldLine: String, val ext0: String, val ext1: String, val ext2: String,
        val motorway: String, val trunk: String, val primary: String, val secondary: String, val tertiary: String, val minor: String,
        val rail: String, val label: String, val roadLabel: String, val placeMinor: String,
        val casing: String? = null,
    )
    private val NIGHT = Pal("#07090C", "#0B130F", "#0C1611", "#0C0F14", "#0A1828", "#10141A",
        "#141922", "#1E2530", "#151B25", "#1F2938", "#2B3A52",
        "#56657C", "#4A586C", "#3D4859", "#323B48", "#2A323D", "#20262F",
        "#1B2029", "#E3E6EA", "#9BA3AE", "#7E8794")
    // Light grey day map
    // Classic colour map: cream land, orange/yellow main roads with soft outlines, green parks, blue water
    private val CLASSIC = Pal("#F2EFE9", "#ADD19E", "#C8FACC", "#EAE2DC", "#AAD3DF", "#E4E1DB",
        "#D9D0C9", "#C4B6AB", "#E0D6CC", "#D2C4B6", "#BFAE9E",
        "#E892A2", "#F9B29C", "#FCD6A4", "#F7FABF", "#FFFFFF", "#FFFFFF",
        "#9A9A9A", "#222222", "#333333", "#555555", casing = "#BFB4A6")
    private val DAY = Pal("#E4E6E9", "#D3DDD5", "#CFDDD2", "#DCDEE2", "#B9CCDD", "#D7D9DD",
        "#D2D5DA", "#C2C6CD", "#D9DCE1", "#C9CDD4", "#B5BBC4",
        "#FFFFFF", "#FFFFFF", "#FFFFFF", "#FFFFFF", "#FAFBFC", "#F4F5F7",
        "#B8BCC3", "#1B2028", "#4A525D", "#5A6470")

    private fun roadColor(c: Pal) = """["match",["get","class"],"motorway","${c.motorway}","trunk","${c.trunk}","primary","${c.primary}","secondary","${c.secondary}","tertiary","${c.tertiary}","${c.minor}"]"""
    private const val ROAD_WIDTH = """["interpolate",["exponential",1.5],["zoom"],
        8,["match",["get","class"],["motorway","trunk"],1.6,["primary"],1.0,0.3],
        13,["match",["get","class"],["motorway","trunk"],4,["primary","secondary"],3,["tertiary"],2,1.2],
        16,["match",["get","class"],["motorway","trunk"],12,["primary","secondary"],10,["tertiary"],8,["minor"],6,3],
        19,["match",["get","class"],["motorway","trunk"],34,["primary","secondary"],30,["tertiary"],26,["minor"],20,10]]"""

    private fun baseLayers(c: Pal) = """
    ,{"id":"landcover-wood","type":"fill","source":"omt","source-layer":"landcover","filter":["in",["get","class"],["literal",["wood","forest"]]],
      "paint":{"fill-color":"${c.wood}","fill-opacity":0.8}}
    ,{"id":"park","type":"fill","source":"omt","source-layer":"park","paint":{"fill-color":"${c.park}","fill-opacity":0.9}}
    ,{"id":"landuse","type":"fill","source":"omt","source-layer":"landuse","filter":["in",["get","class"],["literal",["commercial","retail","industrial"]]],
      "paint":{"fill-color":"${c.landuse}"}}
    ,{"id":"water","type":"fill","source":"omt","source-layer":"water","paint":{"fill-color":"${c.water}"}}
    ,{"id":"waterway","type":"line","source":"omt","source-layer":"waterway","paint":{"line-color":"${c.water}","line-width":1.2}}
    ,{"id":"aeroway","type":"fill","source":"omt","source-layer":"aeroway","filter":["==",["geometry-type"],"Polygon"],"paint":{"fill-color":"${c.aero}"}}
    ,{"id":"building-flat","type":"fill","source":"omt","source-layer":"building","minzoom":14,
      "paint":{"fill-color":"${c.bld}","fill-outline-color":"${c.bldLine}"}}
    ${omtCasing(c)}
    ,{"id":"road","type":"line","source":"omt","source-layer":"transportation",
      "filter":["in",["get","class"],["literal",["motorway","trunk","primary","secondary","tertiary","minor","service"]]],
      "layout":{"line-cap":"round","line-join":"round"},
      "paint":{"line-color":${roadColor(c)},"line-width":$ROAD_WIDTH,"line-opacity":["case",["==",["get","brunnel"],"tunnel"],0.4,1]}}
    ,{"id":"rail","type":"line","source":"omt","source-layer":"transportation","filter":["==",["get","class"],"rail"],
      "paint":{"line-color":"${c.rail}","line-width":1,"line-dasharray":[3,3]}}
    ,{"id":"building-3d","type":"fill-extrusion","source":"omt","source-layer":"building","minzoom":14,
      "layout":{"visibility":"none"},
      "paint":{"fill-extrusion-color":["interpolate",["linear"],["coalesce",["get","render_height"],6],0,"${c.ext0}",40,"${c.ext1}",150,"${c.ext2}"],
               "fill-extrusion-height":["coalesce",["get","render_height"],6],
               "fill-extrusion-base":["coalesce",["get","render_min_height"],0],
               "fill-extrusion-opacity":0.9}}
    ,{"id":"road-labels","type":"symbol","source":"omt","source-layer":"transportation_name","minzoom":13,
      "layout":{"symbol-placement":"line","text-field":["coalesce",["get","name"],["get","ref"]],"text-font":["NotoSansRegular"],
                "text-size":["interpolate",["linear"],["zoom"],13,11,18,15],"text-max-angle":30},
      "paint":{"text-color":"${c.roadLabel}","text-halo-color":"${c.bg}","text-halo-width":1.5}}
    ,{"id":"highway-shields","type":"symbol","source":"omt","source-layer":"transportation_name","minzoom":9,
      "filter":["all",["has","ref"],["in",["get","class"],["literal",["motorway","trunk"]]]],
      "layout":{"symbol-placement":"line","symbol-spacing":400,"text-field":["get","ref"],"text-font":["NotoSansBold"],"text-size":11,"text-rotation-alignment":"viewport"},
      "paint":{"text-color":"#FFFFFF","text-halo-color":"#0E3E7E","text-halo-width":3}}
    ,{"id":"place-minor","type":"symbol","source":"omt","source-layer":"place","filter":["in",["get","class"],["literal",["village","hamlet","suburb","neighbourhood"]]],
      "minzoom":11,
      "layout":{"text-field":["get","name"],"text-font":["NotoSansRegular"],"text-size":13,"text-transform":"uppercase","text-letter-spacing":0.1},
      "paint":{"text-color":"${c.placeMinor}","text-halo-color":"${c.bg}","text-halo-width":1.5}}
    ,{"id":"place-major","type":"symbol","source":"omt","source-layer":"place","filter":["in",["get","class"],["literal",["city","town"]]],
      "layout":{"text-field":["get","name"],"text-font":["NotoSansBold"],"text-size":["interpolate",["linear"],["zoom"],6,12,12,18]},
      "paint":{"text-color":"${c.label}","text-halo-color":"${c.bg}","text-halo-width":2}}
    """

    /** Road outline drawn under the roads (classic look), a little wider than the road. */
    private fun casingWidth(cls: String) = """["interpolate",["exponential",1.5],["zoom"],
        8,["match",$cls,["motorway","trunk"],2.6,["primary"],1.8,0.6],
        13,["match",$cls,["motorway","trunk"],6,["primary","secondary"],4.8,["tertiary"],3.6,2.4],
        16,["match",$cls,["motorway","trunk"],15,["primary","secondary"],13,["tertiary"],11,["minor"],8.5,5],
        19,["match",$cls,["motorway","trunk"],38,["primary","secondary"],34,["tertiary"],30,["minor"],24,13]]"""

    private fun pmCasing(c: Pal) = c.casing?.let { col -> """,{"id":"road-casing","type":"line","source":"pm","source-layer":"roads",
      "filter":["in",["get","kind"],["literal",["highway","major_road","minor_road"]]],"minzoom":11,
      "layout":{"line-cap":"round","line-join":"round"},
      "paint":{"line-color":"$col","line-width":${casingWidth(PM_CLS)}}}""" } ?: ""

    private fun omtCasing(c: Pal) = c.casing?.let { col -> """,{"id":"road-casing","type":"line","source":"omt","source-layer":"transportation",
      "filter":["in",["get","class"],["literal",["motorway","trunk","primary","secondary","tertiary","minor","service"]]],"minzoom":11,
      "layout":{"line-cap":"round","line-join":"round"},
      "paint":{"line-color":"$col","line-width":${casingWidth("[\"get\",\"class\"]")}}}""" } ?: ""

    private fun srcId(pm: Boolean, i: Int) = (if (pm) "pm" else "omt") + i

    /** Splits ",{...},{...}" into the top-level JSON objects. */
    internal fun splitObjects(s: String): List<String> {
        val out = ArrayList<String>()
        var depth = 0; var start = -1; var inStr = false; var esc = false
        for ((i, ch) in s.withIndex()) {
            if (inStr) { if (esc) esc = false else if (ch == '\\') esc = true else if (ch == '"') inStr = false; continue }
            when (ch) {
                '"' -> inStr = true
                '{' -> { if (depth == 0) start = i; depth++ }
                '}' -> { depth--; if (depth == 0 && start >= 0) { out += s.substring(start, i + 1); start = -1 } }
            }
        }
        return out
    }

    // ------------------------------------------------------------------ Protomaps basemap schema
    /** motorway / trunk / primary / secondary / tertiary / minor / service / other */
    private const val PM_CLS = """["case",
        ["==",["get","kind"],"highway"],"motorway",
        ["==",["get","kind"],"major_road"],["match",["get","kind_detail"],["trunk","trunk_link"],"trunk",["primary","primary_link"],"primary",["secondary","secondary_link"],"secondary","tertiary"],
        ["==",["get","kind"],"minor_road"],["match",["get","kind_detail"],["service","driveway","parking_aisle","alley","drive-through","emergency_access"],"service","minor"],
        "other"]"""

    private fun pmRoadColor(c: Pal) = """["match",$PM_CLS,"motorway","${c.motorway}","trunk","${c.trunk}","primary","${c.primary}","secondary","${c.secondary}","tertiary","${c.tertiary}","${c.minor}"]"""
    private val PM_ROAD_WIDTH = """["interpolate",["exponential",1.5],["zoom"],
        8,["match",$PM_CLS,["motorway","trunk"],1.6,["primary"],1.0,0.3],
        13,["match",$PM_CLS,["motorway","trunk"],4,["primary","secondary"],3,["tertiary"],2,["minor"],1.2,0.8],
        16,["match",$PM_CLS,["motorway","trunk"],12,["primary","secondary"],10,["tertiary"],8,["minor"],6,3],
        19,["match",$PM_CLS,["motorway","trunk"],34,["primary","secondary"],30,["tertiary"],26,["minor"],20,10]]"""

    private fun pmLayers(c: Pal) = """
    ,{"id":"earth","type":"fill","source":"pm","source-layer":"earth","paint":{"fill-color":"${c.bg}"}}
    ,{"id":"landcover-wood","type":"fill","source":"pm","source-layer":"landcover","filter":["in",["get","kind"],["literal",["forest"]]],
      "paint":{"fill-color":"${c.wood}","fill-opacity":0.8}}
    ,{"id":"landuse-wood","type":"fill","source":"pm","source-layer":"landuse","filter":["in",["get","kind"],["literal",["forest","wood","nature_reserve","national_park","protected_area"]]],
      "paint":{"fill-color":"${c.wood}","fill-opacity":0.8}}
    ,{"id":"park","type":"fill","source":"pm","source-layer":"landuse",
      "filter":["in",["get","kind"],["literal",["park","garden","golf_course","recreation_ground","playground","pitch","cemetery","grass","dog_park","zoo"]]],
      "paint":{"fill-color":"${c.park}","fill-opacity":0.9}}
    ,{"id":"landuse","type":"fill","source":"pm","source-layer":"landuse",
      "filter":["in",["get","kind"],["literal",["commercial","industrial","retail","railway","military","hospital","school","college","university"]]],
      "paint":{"fill-color":"${c.landuse}"}}
    ,{"id":"aeroway","type":"fill","source":"pm","source-layer":"landuse","filter":["in",["get","kind"],["literal",["aerodrome","runway","taxiway"]]],
      "paint":{"fill-color":"${c.aero}"}}
    ,{"id":"water","type":"fill","source":"pm","source-layer":"water","filter":["==",["geometry-type"],"Polygon"],"paint":{"fill-color":"${c.water}"}}
    ,{"id":"waterway","type":"line","source":"pm","source-layer":"water","filter":["==",["geometry-type"],"LineString"],
      "paint":{"line-color":"${c.water}","line-width":["interpolate",["linear"],["zoom"],10,0.6,16,2.5]}}
    ,{"id":"building-flat","type":"fill","source":"pm","source-layer":"buildings","minzoom":14,
      "filter":["!=",["get","kind"],"address"],
      "paint":{"fill-color":"${c.bld}","fill-outline-color":"${c.bldLine}"}}
    ${pmCasing(c)}
    ,{"id":"road","type":"line","source":"pm","source-layer":"roads",
      "filter":["in",["get","kind"],["literal",["highway","major_road","minor_road"]]],
      "layout":{"line-cap":"round","line-join":"round","line-sort-key":["match",$PM_CLS,"motorway",9,"trunk",8,"primary",7,"secondary",6,"tertiary",5,"minor",4,3]},
      "paint":{"line-color":${pmRoadColor(c)},"line-width":$PM_ROAD_WIDTH,"line-opacity":["case",["boolean",["get","is_tunnel"],false],0.4,1]}}
    ,{"id":"rail","type":"line","source":"pm","source-layer":"roads","filter":["==",["get","kind"],"rail"],"minzoom":10,
      "paint":{"line-color":"${c.rail}","line-width":1,"line-dasharray":[3,3]}}
    ,{"id":"building-3d","type":"fill-extrusion","source":"pm","source-layer":"buildings","minzoom":14,
      "filter":["!=",["get","kind"],"address"],
      "layout":{"visibility":"none"},
      "paint":{"fill-extrusion-color":["interpolate",["linear"],["coalesce",["get","height"],6],0,"${c.ext0}",40,"${c.ext1}",150,"${c.ext2}"],
               "fill-extrusion-height":["coalesce",["get","height"],6],
               "fill-extrusion-base":["coalesce",["get","min_height"],0],
               "fill-extrusion-opacity":0.9}}
    ,{"id":"boundary","type":"line","source":"pm","source-layer":"boundaries","filter":["in",["get","kind"],["literal",["country","region"]]],
      "paint":{"line-color":"${c.placeMinor}","line-width":["match",["get","kind"],"country",1.4,0.8],"line-dasharray":[4,3],"line-opacity":0.6}}
    ,{"id":"road-labels","type":"symbol","source":"pm","source-layer":"roads","minzoom":13,
      "filter":["all",["has","name"],["in",["get","kind"],["literal",["highway","major_road","minor_road"]]]],
      "layout":{"symbol-placement":"line","text-field":["get","name"],"text-font":["NotoSansRegular"],
                "text-size":["interpolate",["linear"],["zoom"],13,11,18,15],"text-max-angle":30},
      "paint":{"text-color":"${c.roadLabel}","text-halo-color":"${c.bg}","text-halo-width":1.5}}
    ,{"id":"highway-shields","type":"symbol","source":"pm","source-layer":"roads","minzoom":9,
      "filter":["all",["has","ref"],["in",["get","kind"],["literal",["highway","major_road"]]]],
      "layout":{"symbol-placement":"line","symbol-spacing":400,"text-field":["coalesce",["get","shield_text"],["get","ref"]],
                "text-font":["NotoSansBold"],"text-size":11,"text-rotation-alignment":"viewport"},
      "paint":{"text-color":"#FFFFFF","text-halo-color":"#0E3E7E","text-halo-width":3}}
    ,{"id":"place-minor","type":"symbol","source":"pm","source-layer":"places","filter":["in",["get","kind"],["literal",["neighbourhood","macrohood"]]],
      "minzoom":12,
      "layout":{"text-field":["get","name"],"text-font":["NotoSansRegular"],"text-size":13,"text-transform":"uppercase","text-letter-spacing":0.1},
      "paint":{"text-color":"${c.placeMinor}","text-halo-color":"${c.bg}","text-halo-width":1.5}}
    ,{"id":"place-major","type":"symbol","source":"pm","source-layer":"places","filter":["==",["get","kind"],"locality"],
      "layout":{"text-field":["get","name"],"text-font":["NotoSansBold"],
                "symbol-sort-key":["-",20,["coalesce",["get","population_rank"],0]],
                "text-size":["interpolate",["linear"],["zoom"],6,["case",[">=",["coalesce",["get","population_rank"],0],10],13,11],12,18]},
      "paint":{"text-color":"${c.label}","text-halo-color":"${c.bg}","text-halo-width":2}}
    ,{"id":"place-region","type":"symbol","source":"pm","source-layer":"places","filter":["==",["get","kind"],"region"],"maxzoom":8,
      "layout":{"text-field":["get","name"],"text-font":["NotoSansRegular"],"text-size":13,"text-transform":"uppercase","text-letter-spacing":0.15},
      "paint":{"text-color":"${c.placeMinor}","text-halo-color":"${c.bg}","text-halo-width":1.5}}
    """
}
