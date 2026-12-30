"""Build metadata only from the actual, anonymously downloadable signed preview."""
import hashlib
import json
from pathlib import Path
import sys
import tempfile

import preview_apk
import release
from release import PREVIEW_APKS as APKS, PREVIEW_PIN as PIN, command, preview_version, require, required

REPO = "iWasifAli/VELOX"
ALPHA1 = "v0.1.0-alpha.1"


def preview_abis(tag):
    preview_version(tag)
    return ("arm64-v8a",) if tag == ALPHA1 else tuple(APKS)


def digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def verify(apk, tag, abi):
    preview_apk.inspect(apk, *preview_version(tag), abi)
    release.check_signer(command("apksigner", "verify", "--verbose", "--print-certs", apk), PIN)


def check_public(row, tag, expected):
    base = f"https://github.com/{REPO}/releases"
    require(row.get("tag_name") == tag and row.get("prerelease") is True and row.get("draft") is False
            and row.get("published_at") and row.get("html_url") == f"{base}/tag/{tag}",
            "Expected a published VELOX prerelease")
    assets = row.get("assets")
    require(isinstance(assets, list) and len(assets) == len(expected)
            and {item.get("name") for item in assets} == set(expected), "Incomplete or duplicate release assets")
    for item in assets:
        name = item["name"]
        size, sha = expected[name]
        require(item.get("state") == "uploaded" and item.get("size") == size
                and item.get("digest") == "sha256:" + sha
                and item.get("browser_download_url") == f"{base}/download/{tag}/{name}",
                "Public APK metadata mismatch")


def latest():
    tags = command("gh", "api", "--paginate", f"repos/{REPO}/releases?per_page=100",
                   "--jq", ".[] | select(.draft == false and .prerelease == true) | .tag_name")
    return max(tags.splitlines(), key=lambda tag: preview_version(tag)[1])


def next_candidate():
    prefix, sequence = latest().rsplit(".", 1)
    if sequence != "99":
        return f"{prefix}.{int(sequence) + 1}"
    base, stage = prefix.split("-")
    if stage == "rc":
        code = release.version(base)[1] + 1
        base = f"v{code // 1000000}.{code // 1000 % 1000}.{code % 1000}"
    candidate = base + "-" + {"alpha": "beta", "beta": "rc", "rc": "alpha"}[stage] + ".1"
    preview_version(candidate)
    return candidate


def site(pinned):
    if pinned == {}:
        return {"arm": {}, "emulator": {}}
    tag = latest()
    floor = preview_version("v" + pinned["version"])[1]
    code = preview_version(tag)[1]
    require(code >= floor, "Refusing an older preview")
    verified = metadata(tag)
    require(code > floor or verified["arm"] == pinned, "Pinned preview changed")
    return verified


def metadata(tag):
    name, _ = preview_version(tag)
    base = f"https://github.com/{REPO}/releases"
    expected = {}
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        for abi in preview_abis(tag):
            filename = APKS[abi]
            apk = root / filename
            sidecar = root / (filename + ".sha256")
            url = f"{base}/download/{tag}/{filename}"
            for source, target, limit in [(url, apk, 256 << 20), (url + ".sha256", sidecar, 256)]:
                command("curl", "-q", "-fsSL", "--proto", "=https", "--max-time", "180", "--retry", "3",
                        "--max-filesize", str(limit), "-o", target, source)
            require(apk.is_file() and not apk.is_symlink()
                    and sidecar.is_file() and not sidecar.is_symlink(), "Missing public asset")
            verify(apk, tag, abi)
            sha = digest(apk)
            require(sidecar.read_bytes() == f"{sha}  {filename}\n".encode("ascii"), "Bad public checksum")
            expected[filename] = (apk.stat().st_size, sha)
            expected[sidecar.name] = (sidecar.stat().st_size, digest(sidecar))
        row = json.loads(command("curl", "-q", "-fsS", "--max-filesize", "262144", "--max-time", "30",
                                 f"https://api.github.com/repos/{REPO}/releases/tags/{tag}"))
        check_public(row, tag, expected)
        arm_size, arm_sha = expected[APKS["arm64-v8a"]]
        arm = dict(version=name, packageName=preview_apk.PREVIEW_PACKAGE,
                    url=f"{base}/download/{tag}/{APKS['arm64-v8a']}",
                    sha256=arm_sha, certificateSha256=PIN, sizeBytes=arm_size)
        emulator = {}
        if tag != ALPHA1:
            size, sha = expected[APKS["x86_64"]]
            emulator = dict(size=size, sha=sha)
        return dict(arm=arm, emulator=emulator)


def main(task, tag=None):
    if task == "next":
        print(next_candidate())
        return
    if task in ("site", "check-site"):
        pinned = json.loads(Path("web/site/src/parked-preview.json").read_text())
        if task == "site":
            print(json.dumps(site(pinned), separators=(",", ":")))
        elif pinned != {}:
            require(latest() == "v" + pinned["version"], "Preview changed during deployment. Retry main.")
        return
    tag = tag or required("GITHUB_REF_NAME")
    name, code = preview_version(tag)
    if task == "version":
        print(f"VERSION_NAME={name}\nVERSION_CODE={code}")
        return
    if task == "metadata":
        print(json.dumps(metadata(tag)["arm"], indent=2))
        return
    require(required("GITHUB_REPOSITORY") == REPO, "Unexpected repository")
    if task == "guard":
        release.guard(tag, REPO, preview=True)
        return
    root = Path(required("RUNNER_TEMP"))
    out = root / "signed"
    if task == "sign":
        out.mkdir(mode=0o700)
    for abi, filename in APKS.items():
        unsigned = root / "unsigned" / filename
        apk = out / filename
        if task in ("inspect", "sign"):
            preview_apk.inspect(unsigned, name, code, abi)
            if task == "sign":
                release.sign_apk(unsigned, apk, PIN)
                verify(apk, tag, abi)
        elif task == "publish":
            verify(apk, tag, abi)
            checksum = out / (filename + ".sha256")
            checksum.write_bytes(f"{digest(apk)}  {filename}\n".encode("ascii"))
        else:
            raise ValueError("Unknown preview task")
    if task == "publish":
        release.publish(tag, REPO, out, preview=True)


if __name__ == "__main__":
    main(*sys.argv[1:])
