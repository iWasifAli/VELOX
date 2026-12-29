"""Compile a bounded local OSM extract into a private offline pilot."""
from collections import defaultdict
from copy import deepcopy
import gzip
import math
from pathlib import Path
import sqlite3
import subprocess
import sys
import tarfile
import tempfile

import mapbox_vector_tile as mvt
import osmium
from pmtiles.tile import Compression, TileType, zxy_to_tileid
from pmtiles.writer import write
from shapely.geometry import LineString, Polygon, box
import valhalla

from region import (
    COMPONENTS, FILES, SERVICES, STYLE, ZOOM, digest, encode, inside, load_json, require,
    bounded_file, validate_recipe, verify, xy,
)


def search_index(path, places):
    db = sqlite3.connect(path)
    try:
        db.executescript("""
            CREATE TABLE places(id INTEGER PRIMARY KEY, name TEXT, address TEXT,
                                locality TEXT, lat REAL, lon REAL);
            CREATE VIRTUAL TABLE places_fts USING fts4(name,address,locality,category,tokenize=unicode61);
            CREATE VIRTUAL TABLE places_geo USING rtree(id,minLon,maxLon,minLat,maxLat);
        """)
        with db:
            db.executemany("INSERT INTO places VALUES (?,?,?,?,?,?)", (row[:6] for row in places))
            db.executemany("INSERT INTO places_fts(docid,name,address,locality,category) VALUES (?,?,?,?,?)",
                           (row[:4] + (row[6],) for row in places))
            db.execute("INSERT INTO places_geo SELECT id,lon,lon,lat,lat FROM places")
    finally:
        db.close()


def coordinates(nodes, bounds):
    points = []
    for node in nodes:
        require(node.location.valid(), "Missing node location")
        point = node.location.lon, node.location.lat
        require(inside(bounds, point), "Source exceeds declared bounds")
        points.append(point)
    return points


def add_road(tiles, way, bounds):
    line = LineString([xy(*point) for point in coordinates(way.nodes, bounds)])
    x0, y0, x1, y1 = map(math.floor, line.bounds)
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            piece = line.intersection(box(x, y, x + 1, y + 1))
            if not piece.is_empty and piece.geom_type in ("LineString", "MultiLineString"):
                tiles[x, y].append({"geometry": piece, "properties": {}})


def index_place(places, item, bounds):
    tags = item.tags
    if item.is_node():
        lon, lat = coordinates([item], bounds)[0]
    address = " ".join(filter(None, (tags.get("addr:housenumber"), tags.get("addr:street"))))
    name = tags.get("name", "")
    if not address and not (name and ("amenity" in tags or "shop" in tags)):
        return
    if item.is_way():
        if tags.get("area") == "no" or len(item.nodes) < 4 or not item.is_closed():
            return
        polygon = Polygon(coordinates(item.nodes, bounds))
        if not polygon.is_valid or polygon.is_empty:
            return
        # A centroid can fall outside a concave shop or forecourt.
        point = polygon.representative_point()
        lon, lat = point.x, point.y
    public = all(tags.get(key, "yes") in ("yes", "permissive", "customers", "designated")
                 and key + ":conditional" not in tags
                 for key in ("access", "vehicle", "motor_vehicle", "motorcar"))
    category = "fuel" if name and tags.get("amenity") == "fuel" and public else ""
    places.append((len(places) + 1, name, address, tags.get("addr:city", ""), lat, lon, category))


def map_and_search(pbf, out, recipe):
    tiles = defaultdict(list)
    places = []
    for item in osmium.FileProcessor(str(pbf)).with_locations():
        if item.is_node() or item.is_way():
            index_place(places, item, recipe["bounds"])
        if item.is_way() and "highway" in item.tags and len(item.nodes) >= 2:
            add_road(tiles, item, recipe["bounds"])
    require(places and tiles, "Empty map or search index")
    search_index(out / "search.sqlite", places)

    with write(out / "map.pmtiles") as writer:
        for x, y in sorted(tiles, key=lambda pos: zxy_to_tileid(ZOOM, *pos)):
            tile = mvt.encode({"name": "roads", "features": tiles[x, y]}, default_options={
                "quantize_bounds": (x, y, x + 1, y + 1), "y_coord_down": True,
            })
            writer.write_tile(zxy_to_tileid(ZOOM, x, y), gzip.compress(tile, mtime=0))
        west, south, east, north = [round(v * 1e7) for v in recipe["bounds"]]
        writer.finalize({
            "tile_type": TileType.MVT, "tile_compression": Compression.GZIP,
            "min_lon_e7": west, "min_lat_e7": south, "max_lon_e7": east, "max_lat_e7": north,
        }, {
            "attribution": recipe["source"]["attribution"],
            "vector_layers": [{"id": "roads", "fields": {}, "minzoom": ZOOM, "maxzoom": ZOOM}],
        })
    (out / "style.json").write_bytes(encode(STYLE))


def graph(pbf, work, out):
    tiles = work / "tiles"
    tiles.mkdir()
    config = deepcopy(valhalla.get_config("", tiles))
    config["mjolnir"].update(max_cache_size=64000000, id_table_size=1000000,
                             traffic_extract="", timezone="", admin="")
    config["mjolnir"]["data_processing"]["use_admin_db"] = False
    config_path = work / "config.json"
    config_path.write_bytes(encode(config))
    # Use the matching executable installed by the pinned pyvalhalla wheel.
    compiler = Path(sys.executable).with_name("valhalla_build_tiles")
    subprocess.run([compiler, "-j", "1", "-c", config_path, pbf], cwd=work, check=True, timeout=300, stdout=sys.stderr)
    with tarfile.open(out / "valhalla.tar", "w", format=tarfile.USTAR_FORMAT) as archive:
        for tile in sorted(tiles.rglob("*.gph")):
            entry = tarfile.TarInfo(tile.relative_to(tiles).as_posix())
            entry.size = tile.stat().st_size
            with tile.open("rb") as fp:
                archive.addfile(entry, fp)


def build(source, recipe_path, output):
    recipe = load_json(recipe_path)
    validate_recipe(recipe)
    require(not output.exists() and not output.is_symlink(), "Output already exists")
    with tempfile.TemporaryDirectory(dir=output.parent) as scratch:
        work = Path(scratch).resolve()
        out = work / "edition"
        out.mkdir()
        pbf = work / "input.osm.pbf"
        # Snapshot once before sending identical bytes to the map, search and routing compilers.
        snapshot = work / "pilot.osm" if recipe["source"]["kind"] == "synthetic" else pbf
        snapshot.write_bytes(bounded_file(source, 16 << 20))
        require(digest(snapshot) == recipe["source"]["sha256"], "Source SHA-256 mismatch")
        if snapshot != pbf:
            with osmium.SimpleWriter(str(pbf)) as writer:
                for item in osmium.FileProcessor(str(snapshot)):
                    writer.add(item)
        map_and_search(pbf, out, recipe)
        graph(pbf, work, out)
        files = {name: {"bytes": (out / name).stat().st_size, "sha256": digest(out / name)}
                 for name in FILES}
        manifest = dict(recipe, schema=1, pilotOnly=True, components=COMPONENTS, services=SERVICES,
                        files=files)
        (out / "manifest.json").write_bytes(encode(manifest))
        pin = digest(out / "manifest.json")
        verify(out, pin, recipe["minVersionCode"])
        out.rename(output)
        return pin
