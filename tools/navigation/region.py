"""Shared v1 pilot format, integrity checks and offline probes."""
from contextlib import closing
import gzip
import hashlib
import json
import math
import os
import stat
import re
import sqlite3
import tarfile

import mapbox_vector_tile as mvt
from pmtiles.reader import MemorySource, Reader
from pmtiles.tile import Compression, TileType
import valhalla

ZOOM = 13
FILES = ("map.pmtiles", "style.json", "search.sqlite", "valhalla.tar")
COMPONENTS = {"map": "pmtiles-v3", "search": "fts4-rtree-v1", "routing": "valhalla-3.6.1"}
SERVICES = {"map": True, "search": True, "routing": True, "lanes": False, "traffic": False}
STYLE = {
    "version": 8,
    "sources": {"region": {"type": "vector", "url": "pmtiles://file://{REGION}/map.pmtiles"}},
    "layers": [
        {"id": "base", "type": "background", "paint": {"background-color": "#0b1320"}},
        {"id": "roads", "type": "line", "source": "region", "source-layer": "roads",
         "paint": {"line-color": "#99bded", "line-width": 3}},
    ],
}
MAX_BYTES = 128 << 20


def require(condition, message):
    if not condition:
        raise ValueError(message)


def encode(data):
    return json.dumps(data, sort_keys=True, separators=(",", ":"), allow_nan=False).encode() + b"\n"


def bounded_file(path, limit):
    # Validate the opened descriptor, including the final read if the input grows.
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    with os.fdopen(fd, "rb") as src:
        info = os.fstat(fd)
        require(stat.S_ISREG(info.st_mode) and 0 < info.st_size <= limit, "Expected a bounded regular file")
        data = src.read(limit + 1)
        require(len(data) == info.st_size, "File size changed while reading")
        return data


def load_json(path):
    return json.loads(bounded_file(path, 16384).decode("utf-8"))


def digest(path):
    with path.open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def xy(lon, lat):
    scale = 2 ** ZOOM
    return ((lon + 180) / 360 * scale,
            (1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * scale)


def inside(bounds, point):
    west, south, east, north = bounds
    lon, lat = point
    return west <= lon <= east and south <= lat <= north


def validate_recipe(recipe):
    require(isinstance(recipe, dict) and set(recipe) == {"region", "edition", "minVersionCode", "bounds", "source", "checks"},
            "Unexpected recipe fields")
    require(isinstance(recipe["region"], str) and re.fullmatch(r"[a-z][a-z0-9-]{0,47}", recipe["region"]), "Bad region ID")
    for key in ("edition", "minVersionCode"):
        require(type(recipe[key]) is int and 1 <= recipe[key] <= 2147483647, "Bad version")
    source = recipe["source"]
    require(isinstance(source, dict) and set(source) == {"name", "sha256", "kind", "license", "attribution"} and
            all(isinstance(v, str) and 1 <= len(v.strip()) <= 256 and v.isprintable()
                for v in source.values()), "Missing source details")
    require(re.fullmatch("[a-f0-9]{64}", source["sha256"]), "Bad source digest")
    if source["kind"] == "osm":
        require(source["license"] == "ODbL-1.0" and
                "OpenStreetMap contributors" in source["attribution"], "OSM attribution required")
    else:
        require(source["kind"] == "synthetic" and recipe["region"].startswith("synthetic-"),
                "Unknown source or unmarked test data")
    bounds = recipe["bounds"]
    require(isinstance(bounds, list) and len(bounds) == 4, "Bad pilot extent")
    west, south, east, north = bounds
    require(all(type(x) in (int, float) for x in bounds) and
            -180 < west < east < 180 and -85 < south < north < 85 and
            east - west <= 1 and north - south <= 1, "Bad pilot extent")
    checks = recipe["checks"]
    require(isinstance(checks, dict) and set(checks) == {"query", "route"} and
            isinstance(checks["query"], str) and checks["query"].isalnum() and len(checks["query"]) <= 64 and
            isinstance(checks["route"], list) and len(checks["route"]) == 2, "Bad probes")
    for point in checks["route"]:
        require(isinstance(point, list) and len(point) == 2 and
                all(type(x) in (int, float) for x in point) and inside(bounds, point),
                "Probe outside coverage")


def search(folder, bounds, query):
    west, south, east, north = bounds
    require(query.isalnum(), "Expected one literal word")
    uri = (folder / "search.sqlite").resolve().as_uri() + "?mode=ro&immutable=1"
    with closing(sqlite3.connect(uri, uri=True)) as db:
        db.execute("PRAGMA trusted_schema=OFF")
        require(db.execute("PRAGMA quick_check").fetchone() == ("ok",), "Search database damaged")
        return db.execute("""
            SELECT p.name,p.address,p.locality,p.lon,p.lat FROM places_fts
            JOIN places p ON p.id=places_fts.docid JOIN places_geo g ON g.id=p.id
            WHERE places_fts MATCH ? AND g.maxLon>=? AND g.maxLat>=? AND g.minLon<=? AND g.minLat<=?
            AND p.lon BETWEEN ? AND ? AND p.lat BETWEEN ? AND ?
            ORDER BY p.id LIMIT 10
        """, ('"' + query + '"', west, south, east, north, west, east, south, north)).fetchall()


def route(folder, bounds, points):
    require(all(inside(bounds, point) for point in points), "Route outside coverage")
    cfg = valhalla.get_config(folder / "valhalla.tar", "")
    cfg["mjolnir"].update(max_cache_size=64000000, traffic_extract="", timezone="", admin="")
    answer = valhalla.Actor(cfg).route({
        "locations": [{"lon": lon, "lat": lat} for lon, lat in points],
        "costing": "auto", "format": "osrm",
    })
    require(answer["code"] == "Ok", "No local route")
    # A rectangular extent can include a long gap with no usable road.
    require(len(answer["waypoints"]) == len(points) and
            all(0 <= stop["distance"] <= 100 and inside(bounds, stop["location"])
                for stop in answer["waypoints"]), "Waypoint outside road coverage")
    result = answer["routes"][0]
    require(result["distance"] > 0 and result["duration"] > 0 and
            len(result["legs"]) == len(points) - 1 and all(leg["steps"] for leg in result["legs"]),
            "Missing route steps")
    return result


def inventory(folder, pin, version_code):
    require(folder.is_dir() and not folder.is_symlink() and
            {f.name for f in folder.iterdir()} == {*FILES, "manifest.json"}, "Unexpected files")
    manifest = folder / "manifest.json"
    require(not manifest.is_symlink() and manifest.is_file() and
            manifest.stat().st_size <= 16384, "Invalid manifest")
    raw = bounded_file(manifest, 16384)
    require(hashlib.sha256(raw).hexdigest() == pin, "Untrusted manifest")
    data = json.loads(raw)
    require(isinstance(data, dict) and raw == encode(data), "Noncanonical manifest")
    recipe = data.copy()
    expected = {"schema": 1, "pilotOnly": True, "components": COMPONENTS, "services": SERVICES}
    require(encode({key: recipe.pop(key, None) for key in expected}) == encode(expected) and
            valhalla.__version__ == "3.6.1", "Incompatible pilot")
    files = recipe.pop("files", None)
    require(isinstance(files, dict) and set(files) == set(FILES), "Wrong file set")
    validate_recipe(recipe)
    require(version_code >= recipe["minVersionCode"], "Incompatible app")
    for record in files.values():
        require(isinstance(record, dict) and set(record) == {"bytes", "sha256"} and
                isinstance(record["sha256"], str) and type(record["bytes"]) is int and 0 < record["bytes"] <= MAX_BYTES and
                re.fullmatch("[0-9a-f]{64}", record["sha256"]), "Invalid file metadata")
    return data


def verify(folder, pin, version_code):
    data = inventory(folder, pin, version_code)
    files = data["files"]
    for name in FILES:
        path = folder / name
        require(not path.is_symlink() and path.is_file() and 0 < path.stat().st_size <= MAX_BYTES and
                files[name] == {"bytes": path.stat().st_size, "sha256": digest(path)},
                "Corrupt or missing " + name)
    # Only parse native formats after authenticating every payload.
    require(load_json(folder / "style.json") == STYLE, "Unexpected style")
    archive = Reader(MemorySource((folder / "map.pmtiles").read_bytes()))
    header = archive.header()
    bounds, checks = data["bounds"], data["checks"]
    require(header["tile_type"] == TileType.MVT and header["tile_compression"] == Compression.GZIP
            and header["min_zoom"] == header["max_zoom"] == ZOOM
            and archive.metadata()["attribution"] == data["source"]["attribution"]
            and [header[k + "_e7"] for k in ("min_lon", "min_lat", "max_lon", "max_lat")]
                == [round(n * 1e7) for n in bounds], "Map edition mismatch")
    for endpoint in checks["route"]:
        tile = archive.get(ZOOM, *map(math.floor, xy(*endpoint)))
        require(tile and mvt.decode(gzip.decompress(tile))["roads"]["features"], "No map at probe")
    require(search(folder, bounds, checks["query"]), "No matching indexed place")
    with tarfile.open(folder / "valhalla.tar", "r:") as graph:
        entries = graph.getmembers()
        require(entries and all(m.isfile() and m.size > 0 and
                re.fullmatch(r"[012]/(?:[0-9]{3}/){1,2}[0-9]{3}\.gph", m.name)
                for m in entries), "Unexpected graph member")
    route(folder, bounds, checks["route"])
    return data
