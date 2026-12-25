import com.dovy.carlauncher.data.osm.PackBuilder
import com.dovy.carlauncher.data.osm.PoiSink
import com.dovy.carlauncher.data.osm.StreetKey
import java.io.File

/**
 * packtool <region.osm.pbf> <out dir>
 * Writes route.bin plus tab-separated search data (pois.tsv, places.tsv, addr.tsv, streets.tsv, center.txt)
 * that tools/build_packs.py turns into poi.sqlite with the same layout the app's PoiSqlite writes.
 */
fun main(args: Array<String>) {
    require(args.size == 2) { "usage: packtool <pbf> <outdir>" }
    val pbf = File(args[0]); val out = File(args[1]).apply { mkdirs() }
    fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
    val pois = File(out, "pois.tsv").bufferedWriter()
    val places = File(out, "places.tsv").bufferedWriter()
    val addrs = File(out, "addr.tsv").bufferedWriter()
    val streets = File(out, "streets.tsv").bufferedWriter()
    val sink = object : PoiSink {
        override fun poi(name: String, cat: String, lat: Double, lon: Double, addr: String, extra: String) {
            pois.write("${clean(name)}\t${clean(cat)}\t$lat\t$lon\t${clean(addr)}\t${clean(extra)}\n")
        }
        override fun place(name: String, kind: String, lat: Double, lon: Double, pop: Long) {
            places.write("${clean(name)}\t${clean(kind)}\t$lat\t$lon\t$pop\n")
        }
        override fun address(num: String, street: String, city: String, lat: Double, lon: Double) {
            addrs.write("${clean(num.trim())}\t${clean(street)}\t${clean(city)}\t$lat\t$lon\t${clean(StreetKey.key(street))}\n")
        }
        override fun street(name: String, lat: Double, lon: Double) {
            streets.write("${clean(name)}\t$lat\t$lon\t${clean(StreetKey.key(name))}\n")
        }
    }
    var lastStage = ""
    val t0 = System.currentTimeMillis()
    val r = PackBuilder(pbf, sink, File(out, "scratch")) { stage, f ->
        if (stage != lastStage) { lastStage = stage; println("  $stage…") }
    }.build(File(out, "route.bin"))
    listOf(pois, places, addrs, streets).forEach { it.close() }
    File(out, "center.txt").writeText("${r.centerLat},${r.centerLon}\n")
    File(out, "scratch").deleteRecursively()
    println("Built ${pbf.name}: ${r.pois} places of interest, ${r.places} towns, ${r.nodes} road nodes, ${r.segments} road segments " +
        "in ${(System.currentTimeMillis() - t0) / 1000}s")
}
