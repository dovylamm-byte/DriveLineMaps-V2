#!/usr/bin/env python3
"""
Builds the offline maps that ship inside the Driveline Maps APK. Runs on GitHub's build server.

    python3 tools/build_packs.py <packtool launcher script> <work dir> <assets out dir>

For every region in maps.json it makes exactly what the app makes when it downloads a region on the unit:
    <assets>/maps/packs/<id>/map.pmtiles   map picture (Protomaps world map, cut to the region)
    <assets>/maps/packs/<id>/route.bin     road network for directions (built by packtool = the app's own code)
    <assets>/maps/packs/<id>/poi.sqlite    search: places, addresses, streets
    <assets>/maps/packs/<id>/region.json   region outline (picks the active map by GPS)
    <assets>/maps/packs/<id>/pack.json     name, dates
    <assets>/maps/fonts/...                label fonts
"""
import email.utils
import json
import os
import re
import sqlite3
import subprocess
import sys
import tarfile
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path

import socket

# GitHub's build machines have no IPv6 route; some servers answer with IPv6 first ("Network is unreachable").
_orig_getaddrinfo = socket.getaddrinfo
def _ipv4_first(host, *args, **kw):
    res = _orig_getaddrinfo(host, *args, **kw)
    v4 = [r for r in res if r[0] == socket.AF_INET]
    return v4 or res
socket.getaddrinfo = _ipv4_first

HERE = Path(__file__).resolve().parent.parent
UA = {"User-Agent": "DrivelineMaps-build/1.0 (github actions)"}


def get(url, dest=None, tries=8):
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers=UA)
            with urllib.request.urlopen(req, timeout=120) as r:
                if dest is None:
                    return r.read(), r.headers
                tmp = Path(str(dest) + ".part")
                with open(tmp, "wb") as f:
                    while True:
                        b = r.read(1 << 20)
                        if not b:
                            break
                        f.write(b)
                tmp.rename(dest)
                return None, r.headers
        except Exception as e:
            if i == tries - 1:
                raise
            print(f"  retry {url} ({e})")
            time.sleep(min(60, 5 * (i + 1)))


def latest_protomaps_build():
    txt, _ = get("https://build-metadata.protomaps.dev/builds.json")
    builds = sorted(set(re.findall(r"(\d{8})\.pmtiles", txt.decode())))
    if not builds:
        sys.exit("No Protomaps builds found")
    return builds[-1]


def pmtiles_tool(work: Path) -> Path:
    exe = work / "pmtiles"
    if exe.exists():
        return exe
    rel, _ = get("https://api.github.com/repos/protomaps/go-pmtiles/releases/latest")
    assets = json.loads(rel)["assets"]
    url = next(a["browser_download_url"] for a in assets if re.search(r"Linux_x86_64\.tar\.gz$", a["name"]))
    tgz = work / "pmtiles.tgz"
    get(url, tgz)
    with tarfile.open(tgz) as t:
        t.extract("pmtiles", work)
    exe.chmod(0o755)
    return exe


def fonts(dest: Path):
    stacks = {"Noto Sans Regular": "NotoSansRegular", "Noto Sans Medium": "NotoSansBold"}
    jobs = []
    for remote, local in stacks.items():
        (dest / local).mkdir(parents=True, exist_ok=True)
        for i in range(256):
            rng = f"{i * 256}-{i * 256 + 255}"
            jobs.append((f"https://protomaps.github.io/basemaps-assets/fonts/{remote.replace(' ', '%20')}/{rng}.pbf", dest / local / f"{rng}.pbf"))

    def one(j):
        url, out = j
        if out.exists():
            return
        try:
            get(url, out, tries=3)
        except Exception:
            pass   # that block of characters isn't in the font
    with ThreadPoolExecutor(16) as ex:
        list(ex.map(one, jobs))
    if not (dest / "NotoSansRegular" / "0-255.pbf").exists():
        sys.exit("Couldn't download the map fonts")


def poi_sqlite(tsv: Path, out: Path, region: str):
    """Same tables, ids and indexes as the app's PoiSqlite.kt."""
    out.unlink(missing_ok=True)
    db = sqlite3.connect(out)
    c = db.cursor()
    c.execute("PRAGMA page_size=4096")
    c.execute("CREATE TABLE poi(id INTEGER PRIMARY KEY, name TEXT, cat TEXT, lat REAL, lon REAL, addr TEXT)")
    c.execute("CREATE VIRTUAL TABLE poi_fts USING fts4(name, extra)")
    c.execute("CREATE TABLE place(id INTEGER PRIMARY KEY, name TEXT, kind TEXT, lat REAL, lon REAL, pop INTEGER)")
    c.execute("CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT)")
    c.execute("CREATE TABLE addr(id INTEGER PRIMARY KEY, num TEXT, street TEXT, city TEXT, lat REAL, lon REAL)")
    c.execute("CREATE VIRTUAL TABLE addr_fts USING fts4(key)")
    c.execute("CREATE TABLE street(id INTEGER PRIMARY KEY, name TEXT, lat REAL, lon REAL)")
    c.execute("CREATE VIRTUAL TABLE street_fts USING fts4(key)")

    def rows(name):
        with open(tsv / name, encoding="utf-8") as f:
            for line in f:
                yield line.rstrip("\n").split("\t")

    for i, r in enumerate(rows("pois.tsv"), 1):
        name, cat, lat, lon, addr, extra = (r + [""] * 6)[:6]
        c.execute("INSERT INTO poi VALUES(?,?,?,?,?,?)", (i, name, cat, float(lat), float(lon), addr))
        c.execute("INSERT INTO poi_fts(docid,name,extra) VALUES(?,?,?)", (i, name, extra))
    for r in rows("places.tsv"):
        name, kind, lat, lon, pop = (r + [""] * 5)[:5]
        c.execute("INSERT INTO place(name,kind,lat,lon,pop) VALUES(?,?,?,?,?)", (name, kind, float(lat), float(lon), int(pop or 0)))
    for i, r in enumerate(rows("addr.tsv"), 1):
        num, street, city, lat, lon, key = (r + [""] * 6)[:6]
        c.execute("INSERT INTO addr VALUES(?,?,?,?,?,?)", (i, num, street, city, float(lat), float(lon)))
        c.execute("INSERT INTO addr_fts(docid,key) VALUES(?,?)", (i, key))
    for i, r in enumerate(rows("streets.tsv"), 1):
        name, lat, lon, key = (r + [""] * 4)[:4]
        c.execute("INSERT INTO street VALUES(?,?,?,?)", (i, name, float(lat), float(lon)))
        c.execute("INSERT INTO street_fts(docid,key) VALUES(?,?)", (i, key))
    db.commit()
    c.execute("CREATE INDEX poi_cat_lat ON poi(cat, lat)")
    c.execute("CREATE INDEX place_name ON place(name COLLATE NOCASE)")
    c.execute("INSERT INTO poi_fts(poi_fts) VALUES('optimize')")
    c.execute("CREATE INDEX addr_num ON addr(num)")
    c.execute("INSERT INTO addr_fts(addr_fts) VALUES('optimize')")
    c.execute("INSERT INTO street_fts(street_fts) VALUES('optimize')")
    lat, lon = (tsv / "center.txt").read_text().strip().split(",")
    for k, v in (("built", datetime.now(timezone.utc).strftime("%Y-%m-%d")), ("region", region),
                 ("center", f"{float(lat):.5f},{float(lon):.5f}")):
        c.execute("INSERT INTO meta VALUES(?,?)", (k, v))
    db.commit()
    c.execute("VACUUM")
    db.close()


def find_region(idx, by_path, wanted):
    """Geofabrik moves things around now and then: match the full path, then the last part ("new-york"),
    then the region id, then the name."""
    if wanted in by_path:
        return by_path[wanted]
    slug = wanted.rstrip("/").split("/")[-1].lower()
    for path, feat in by_path.items():
        if path.split("/")[-1].lower() == slug:
            return feat
    for feat in idx["features"]:
        p = feat["properties"]
        if p.get("id", "").lower() in (slug, wanted.lower()) or p.get("id", "").lower().endswith("/" + slug):
            if p.get("urls", {}).get("pbf"):
                return feat
    for feat in idx["features"]:
        p = feat["properties"]
        if p.get("name", "").lower().replace(" ", "-") == slug and p.get("urls", {}).get("pbf"):
            return feat
    near = sorted(path for path in by_path if slug.split("-")[0] in path.lower())[:15]
    sys.exit(f"'{wanted}' isn't in the Geofabrik list. Close matches: {near}")


def main():
    packtool, work, assets = sys.argv[1], Path(sys.argv[2]), Path(sys.argv[3])
    cfg = json.loads((HERE / "maps.json").read_text())
    work.mkdir(parents=True, exist_ok=True)
    maps = assets / "maps"
    (maps / "packs").mkdir(parents=True, exist_ok=True)

    print("Map label fonts…")
    fonts(maps / "fonts")

    print("Geofabrik region list…")
    idx = json.loads(get("https://download.geofabrik.de/index-v1.json")[0])
    by_path = {}
    for feat in idx["features"]:
        url = feat["properties"].get("urls", {}).get("pbf", "")
        m = re.match(r"https://download\.geofabrik\.de/(.+)-latest\.osm\.pbf$", url)
        if m:
            by_path[m.group(1)] = feat

    build = latest_protomaps_build()
    tool = pmtiles_tool(work)
    print(f"World map build {build}")

    for region_path in cfg["regions"]:
        feat = find_region(idx, by_path, region_path)
        props = feat["properties"]
        region_path = re.match(r"https://download\.geofabrik\.de/(.+)-latest\.osm\.pbf$", props["urls"]["pbf"]).group(1)
        rid = props["id"]
        pid = re.sub(r"[^A-Za-z0-9_-]+", "-", rid)
        name = props["name"]
        print(f"\n== {name} ({region_path})")
        rw = work / pid
        rw.mkdir(exist_ok=True)
        dest = maps / "packs" / pid
        dest.mkdir(parents=True, exist_ok=True)

        # outline
        geom = feat["geometry"]
        (dest / "region.json").write_text(json.dumps(geom))
        (rw / "region.geojson").write_text(json.dumps({"type": "FeatureCollection", "features": [
            {"type": "Feature", "properties": {}, "geometry": geom}]}))

        # map picture
        print("  map tiles…")
        subprocess.run([str(tool), "extract", f"https://build.protomaps.com/{build}.pmtiles", str(dest / "map.pmtiles"),
                        f"--region={rw / 'region.geojson'}", f"--maxzoom={cfg.get('maxZoom', 15)}"], check=True)

        # roads and places
        print("  OpenStreetMap data…")
        pbf = rw / f"{pid}.osm.pbf"
        _, headers = get(props["urls"]["pbf"], pbf)
        try:
            osm_date = email.utils.parsedate_to_datetime(headers.get("Last-Modified")).strftime("%Y-%m-%d")
        except Exception:
            osm_date = datetime.now(timezone.utc).strftime("%Y-%m-%d")

        print("  directions + search…")
        subprocess.run([packtool, str(pbf), str(rw / "built")], check=True)
        (rw / "built" / "route.bin").replace(dest / "route.bin")
        poi_sqlite(rw / "built", dest / "poi.sqlite", name)
        pbf.unlink()

        (dest / "pack.json").write_text(json.dumps({
            "id": pid, "name": name, "schema": "protomaps", "installed": int(time.time() * 1000),
            "parent": props.get("parent", ""), "tilesBuild": build, "osmDate": osm_date,
            "region": rid, "regionPath": region_path, "source": "bundled",
        }, indent=2))
        sizes = {f.name: f.stat().st_size // 1_000_000 for f in dest.iterdir()}
        print(f"  done: {sizes} MB")

    total = sum(f.stat().st_size for f in maps.rglob("*") if f.is_file())
    print(f"\nAll maps: {total / 1e9:.2f} GB")


if __name__ == "__main__":
    main()
