package com.dovy.carlauncher.data

import android.database.sqlite.SQLiteDatabase
import com.dovy.carlauncher.data.osm.PoiSink
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Writes poi.sqlite in the same layout tools/build_datapack.py produces. */
class PoiSqlite(private val file: File) : PoiSink {
    private val db: SQLiteDatabase
    private var id = 0L
    private var pending = 0

    init {
        file.delete()
        db = SQLiteDatabase.openOrCreateDatabase(file, null)
        db.execSQL("PRAGMA page_size=4096")
        db.execSQL("CREATE TABLE poi(id INTEGER PRIMARY KEY, name TEXT, cat TEXT, lat REAL, lon REAL, addr TEXT)")
        db.execSQL("CREATE VIRTUAL TABLE poi_fts USING fts4(name, extra)")
        db.execSQL("CREATE TABLE place(id INTEGER PRIMARY KEY, name TEXT, kind TEXT, lat REAL, lon REAL, pop INTEGER)")
        db.execSQL("CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT)")
        db.execSQL("CREATE TABLE addr(id INTEGER PRIMARY KEY, num TEXT, street TEXT, city TEXT, lat REAL, lon REAL)")
        db.execSQL("CREATE VIRTUAL TABLE addr_fts USING fts4(key)")
        db.execSQL("CREATE TABLE street(id INTEGER PRIMARY KEY, name TEXT, lat REAL, lon REAL)")
        db.execSQL("CREATE VIRTUAL TABLE street_fts USING fts4(key)")
        db.beginTransaction()
    }
    private val insPoi = db.compileStatement("INSERT INTO poi VALUES(?,?,?,?,?,?)")
    private val insFts = db.compileStatement("INSERT INTO poi_fts(docid,name,extra) VALUES(?,?,?)")
    private val insPlace = db.compileStatement("INSERT INTO place(name,kind,lat,lon,pop) VALUES(?,?,?,?,?)")
    private val insAddr = db.compileStatement("INSERT INTO addr VALUES(?,?,?,?,?,?)")
    private val insAddrFts = db.compileStatement("INSERT INTO addr_fts(docid,key) VALUES(?,?)")
    private val insStreet = db.compileStatement("INSERT INTO street VALUES(?,?,?,?)")
    private val insStreetFts = db.compileStatement("INSERT INTO street_fts(docid,key) VALUES(?,?)")
    private var addrId = 0L
    private var streetId = 0L

    override fun address(num: String, street: String, city: String, lat: Double, lon: Double) {
        addrId++
        insAddr.bindLong(1, addrId); insAddr.bindString(2, num.trim()); insAddr.bindString(3, street); insAddr.bindString(4, city)
        insAddr.bindDouble(5, lat); insAddr.bindDouble(6, lon); insAddr.executeInsert()
        insAddrFts.bindLong(1, addrId); insAddrFts.bindString(2, com.dovy.carlauncher.data.osm.StreetKey.key(street)); insAddrFts.executeInsert()
        tick()
    }

    override fun street(name: String, lat: Double, lon: Double) {
        streetId++
        insStreet.bindLong(1, streetId); insStreet.bindString(2, name); insStreet.bindDouble(3, lat); insStreet.bindDouble(4, lon); insStreet.executeInsert()
        insStreetFts.bindLong(1, streetId); insStreetFts.bindString(2, com.dovy.carlauncher.data.osm.StreetKey.key(name)); insStreetFts.executeInsert()
        tick()
    }

    private fun tick() {
        if (++pending >= 20_000) { db.setTransactionSuccessful(); db.endTransaction(); db.beginTransaction(); pending = 0 }
    }

    override fun poi(name: String, cat: String, lat: Double, lon: Double, addr: String, extra: String) {
        id++
        insPoi.bindLong(1, id); insPoi.bindString(2, name); insPoi.bindString(3, cat)
        insPoi.bindDouble(4, lat); insPoi.bindDouble(5, lon); insPoi.bindString(6, addr); insPoi.executeInsert()
        insFts.bindLong(1, id); insFts.bindString(2, name); insFts.bindString(3, extra); insFts.executeInsert()
        tick()
    }

    override fun place(name: String, kind: String, lat: Double, lon: Double, pop: Long) {
        insPlace.bindString(1, name); insPlace.bindString(2, kind); insPlace.bindDouble(3, lat)
        insPlace.bindDouble(4, lon); insPlace.bindLong(5, pop); insPlace.executeInsert()
        tick()
    }

    fun finish(region: String, centerLat: Double, centerLon: Double) {
        db.setTransactionSuccessful(); db.endTransaction()
        db.execSQL("CREATE INDEX poi_cat_lat ON poi(cat, lat)")
        db.execSQL("CREATE INDEX place_name ON place(name COLLATE NOCASE)")
        db.execSQL("INSERT INTO poi_fts(poi_fts) VALUES('optimize')")
        db.execSQL("CREATE INDEX addr_num ON addr(num)")
        db.execSQL("INSERT INTO addr_fts(addr_fts) VALUES('optimize')")
        db.execSQL("INSERT INTO street_fts(street_fts) VALUES('optimize')")
        val ins = db.compileStatement("INSERT INTO meta VALUES(?,?)")
        fun meta(k: String, v: String) { ins.bindString(1, k); ins.bindString(2, v); ins.executeInsert() }
        meta("built", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
        meta("region", region)
        meta("center", String.format(Locale.US, "%.5f,%.5f", centerLat, centerLon))
        db.execSQL("VACUUM")
        db.close()
    }

    fun abort() { try { db.endTransaction(); db.close() } catch (e: Exception) { }; file.delete() }
}
