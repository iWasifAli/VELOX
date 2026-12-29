#!/usr/bin/env python3
"""Check all selectable years and trims without treating body previews as exact cars."""

import argparse
from collections import Counter
from hashlib import sha256
import json
from pathlib import Path
import re
import struct

ROOT = Path(__file__).resolve().parents[1]
BODIES = {"sedan", "hatchback", "suv", "pickup", "van", "wagon", "coupe"}


def identity(row):
    return tuple(row[k] for k in ("make", "model", "generation", "market"))


def scopes(row, catalog=False):
    trims = row["variants"]
    if (
        not isinstance(trims, list)
        or not trims
        or any(type(t) is not str for t in trims)
        or len(set(trims)) != len(trims)
    ):
        raise ValueError(f"Invalid trim list for {identity(row)}")
    if catalog:
        if "" in trims:
            raise ValueError("A blank trim is reserved for unspecified selections")
        trims = ["", *trims]
    if (
        type(row["from"]) is not int
        or type(row["to"]) is not int
        or not 1900 <= row["from"] <= row["to"] <= 2100
    ):
        raise ValueError(f"Invalid years for {identity(row)}")
    return {(*identity(row), y, t) for y in range(row["from"], row["to"] + 1) for t in trims}


def asset(path):
    if path.is_symlink() or not path.is_file():
        raise ValueError(f"Expected regular file for {path.name}")
    return path.read_bytes()


def check_pair(folder, name):
    glb = asset(folder / (name + ".glb"))
    webp = asset(folder / (name + ".webp"))
    if len(glb) < 28 or struct.unpack_from("<4sII", glb) != (b"glTF", 2, len(glb)):
        raise ValueError(f"Invalid GLB header for {name}")
    length, kind = struct.unpack_from("<I4s", glb, 12)
    end = 20 + length
    if kind != b"JSON" or length % 4 or end + 8 > len(glb):
        raise ValueError(f"Invalid GLB metadata for {name}")
    size, kind = struct.unpack_from("<I4s", glb, end)
    if kind != b"BIN\0" or not size or size % 4 or end + 8 + size != len(glb):
        raise ValueError(f"Invalid GLB binary chunk for {name}")
    doc = json.loads(glb[20:end])
    buffers = doc.get("buffers")
    if not isinstance(buffers, list) or len(buffers) != 1 or not isinstance(buffers[0], dict):
        raise ValueError(f"Expected one GLB buffer for {name}")
    declared = buffers[0].get("byteLength")
    if type(declared) is not int or not 0 <= size - declared <= 3:
        raise ValueError(f"Invalid GLB buffer length for {name}")
    if any("uri" in part for k in ("buffers", "images") for part in doc.get(k, [])):
        raise ValueError(f"External resources in {name}")
    paint = {i for i, m in enumerate(doc["materials"]) if m.get("name") == "Paint"}
    if not any(p.get("material") in paint for m in doc["meshes"] for p in m["primitives"]):
        raise ValueError(f"No repaintable body for {name}")
    if len(webp) < 24 or struct.unpack_from("<4sI4s", webp) != (b"RIFF", len(webp) - 8, b"WEBP"):
        raise ValueError(f"Invalid poster for {name}")
    return sha256(glb).hexdigest(), sha256(webp).hexdigest()


def mappings(catalog, art):
    expected, covered, models = {}, {}, {}
    for car in catalog:
        keys = scopes(car, catalog=True)
        if car["body"] not in BODIES or keys.intersection(expected):
            raise ValueError(f"Unknown body or overlapping catalog scopes for {identity(car)}")
        expected.update(dict.fromkeys(keys, car["body"]))
    for row in art:
        name = row["asset"]
        if name in BODIES or not re.fullmatch("[a-z0-9]+(?:-[a-z0-9]+)*", name):
            raise ValueError(f"Invalid dedicated asset {name}")
        keys = scopes(row)
        if not keys <= expected.keys() or keys.intersection(covered):
            raise ValueError(f"Invalid or ambiguous mapping for {name}")
        if row["status"] not in ("study", "verified"):
            raise ValueError(f"Unknown status for {name}")
        owner = (row["make"], row["model"], row["market"], row["status"])
        if models.setdefault(name, owner) != owner:
            raise ValueError(f"Conflicting identity or status for {name}")
        covered.update(dict.fromkeys(keys, name))
    return expected, covered, models


def check(root, release=False, listing=False):
    records = root / "assets/vehicles"
    assets = root / "web/site/public/models"
    if assets.is_symlink() or records.is_symlink() or (records / "reviews").is_symlink():
        raise ValueError("Use real artwork and review directories")
    catalog = json.loads(asset(records / "pakistan.json"))
    art = json.loads(asset(records / "artwork.json"))
    expected, covered, models = mappings(catalog, art)
    known = BODIES | models.keys()
    files = {f"{name}.{ext}" for name in known for ext in ("glb", "webp")}
    if {p.name for p in assets.iterdir()} != files:
        raise ValueError("Missing or unregistered artwork. Check " + str(assets))
    digests = {name: check_pair(assets, name) for name in sorted(known)}
    if len({glb for glb, _ in digests.values()}) != len(known):
        raise ValueError("Two distinct models have identical geometry files")
    pending = []
    for name, (_, _, _, status) in models.items():
        scope = json.dumps([r for r in art if r["asset"] == name], sort_keys=True).encode()
        scope_digest = sha256(scope).hexdigest()
        if listing:
            print(name, "scope", scope_digest)
        if status == "study":
            pending.append(name)
            continue
        evidence = asset(records / "reviews" / (name + ".md")).decode("utf-8")
        if not all(value in evidence for value in (*digests[name], scope_digest)):
            raise ValueError(f"Missing or stale asset review for {name}")
    fallbacks = Counter(body for k, body in expected.items() if k not in covered)
    if listing:
        for body, n in sorted(fallbacks.items()):
            print(f"{body}: {n} selections using a generic preview")
        for name, (mesh, image) in digests.items():
            print(name, mesh, image)
    print(
        f"{len(expected)} selections including unspecified trims, {len(covered)} dedicated, "
        f"{sum(fallbacks.values())} generic. {len(models)} dedicated models, {len(BODIES)} body styles."
    )
    if pending:
        print("Pending model reviews:", ", ".join(sorted(pending)))
        if release:
            raise ValueError("Unapproved studies cannot ship. Complete and document the model reviews.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--list", action="store_true", help="show fallback counts and file digests")
    parser.add_argument("--release", action="store_true", help="also require reviewed dedicated artwork")
    args = parser.parse_args()
    try:
        check(ROOT, args.release, args.list)
    except (ValueError, KeyError, OSError, TypeError) as err:
        raise SystemExit(str(err)) from err
