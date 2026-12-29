"""Local build, verification and transactional activation for a private pilot."""
import argparse
from contextlib import contextmanager
import fcntl
import os
from pathlib import Path
import re
import shutil
import stat
import tempfile

from region import encode, inventory, load_json, require, verify


def sync_directory(path):
    fd = os.open(path, os.O_DIRECTORY | os.O_RDONLY)
    try:
        os.fsync(fd)
    finally:
        os.close(fd)


@contextmanager
def store_lock(store):
    store.mkdir(mode=0o700, exist_ok=True)
    require(not store.is_symlink() and store.is_dir(), "Use a private store directory")
    fd = os.open(store / ".lock", os.O_WRONLY | os.O_CREAT | os.O_NOFOLLOW | os.O_NONBLOCK, 0o600)
    with os.fdopen(fd, "wb") as lock:
        require(stat.S_ISREG(os.fstat(fd).st_mode), "Invalid lock file")
        fcntl.flock(lock, fcntl.LOCK_EX)
        path = store / "state.json"
        if not os.path.lexists(path):
            yield None
            return
        state = load_json(path)
        require(isinstance(state, dict) and set(state) == {"region", "highWater", "active", "previous"} and
                isinstance(state["region"], str) and re.fullmatch("[a-z][a-z0-9-]{0,47}", state["region"]) and
                type(state["highWater"]) is int and 1 <= state["highWater"] <= 2147483647, "Bad store state")
        for key in ("active", "previous"):
            value = state[key]
            if key == "previous" and value is None:
                continue
            require(isinstance(value, str) and re.fullmatch("[0-9a-f]{64}", value), "Bad edition pointer")
        require(state["previous"] != state["active"], "Duplicate edition pointer")
        yield state


def switch(store, state):
    with tempfile.NamedTemporaryFile(dir=store, delete=False) as pending:
        pending.write(encode(state))
        pending.flush()
        os.fsync(pending.fileno())
    try:
        os.replace(pending.name, store / "state.json")
        sync_directory(store)
    finally:
        Path(pending.name).unlink(missing_ok=True)


def install(folder, pin, version_code, store):
    data = inventory(folder, pin, version_code)
    with store_lock(store) as state:
        if state is not None:
            require(state["region"] == data["region"], "Use one store per region")
            require(data["edition"] > state["highWater"], "Edition replay")
        target = store / pin
        if target.exists():
            # A previous run may have stopped just before committing its active pointer.
            verify(target, pin, version_code)
        else:
            total = sum(item["bytes"] for item in data["files"].values())
            require(shutil.disk_usage(store).free >= total + (1 << 20), "Insufficient free space")
            with tempfile.TemporaryDirectory(dir=store) as scratch:
                staged = Path(scratch)
                (staged / "manifest.json").write_bytes(encode(data))
                for name, record in data["files"].items():
                    source = folder / name
                    require(source.is_file() and source.stat().st_size == record["bytes"],
                            "Incomplete component")
                    fd = os.open(source, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
                    with os.fdopen(fd, "rb") as src, (staged / name).open("xb") as dst:
                        remaining = record["bytes"]
                        while remaining:
                            block = src.read(min(remaining, 1 << 20))
                            require(block, "Interrupted copy")
                            dst.write(block)
                            remaining -= len(block)
                        require(not src.read(1), "Component grew during transfer")
                verify(staged, pin, version_code)
                for file in staged.iterdir():
                    with file.open("rb") as fp:
                        os.fsync(fp.fileno())
                sync_directory(staged)
                staged.rename(target)
                sync_directory(store)
        switch(store, {"region": data["region"], "highWater": data["edition"],
                       "active": pin, "previous": state["active"] if state is not None else None})
        return target


def rollback(store, version_code):
    with store_lock(store) as state:
        require(state and state["previous"], "No previous edition")
        pin = state["previous"]
        previous = verify(store / pin, pin, version_code)
        require(state["region"] == previous["region"] and
                previous["edition"] < state["highWater"], "Incompatible previous edition")
        switch(store, dict(state, active=pin, previous=None))
        return store / pin


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="action", required=True)
    create = commands.add_parser("build")
    for name in ("source", "recipe", "output"):
        create.add_argument(name, type=Path)
    for name in ("verify", "install", "rollback"):
        command = commands.add_parser(name)
        if name != "rollback":
            command.add_argument("folder", type=Path)
            command.add_argument("--sha256", required=True, help="Independently trusted manifest digest")
        if name != "verify":
            command.add_argument("store", type=Path)
        command.add_argument("--version-code", type=int, required=True)
    args = parser.parse_args()
    if args.action == "build":
        from build import build
        print(build(args.source, args.recipe, args.output))
    elif args.action == "verify":
        data = verify(args.folder, args.sha256, args.version_code)
        print(f"Private pilot {data['region']} edition {data['edition']} verified")
    elif args.action == "install":
        print(install(args.folder, args.sha256, args.version_code, args.store))
    else:
        print(rollback(args.store, args.version_code))


if __name__ == "__main__":
    main()
