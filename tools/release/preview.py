"""Build metadata only from the actual, anonymously downloadable signed preview."""
import base64
import hashlib
import json
import re
import shutil
from pathlib import Path
import sys
import tempfile
import time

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


def certificate(tag):
    return release.LEGACY_PIN if tag == ALPHA1 else PIN


def notice(tag, folder):
    name, code = preview_version(tag)
    require(tag != ALPHA1, "Legacy previews cannot use this feed")
    arm = folder / APKS["arm64-v8a"]
    emulator = folder / APKS["x86_64"]
    base = f"https://github.com/{REPO}/releases"
    doc = dict(schemaVersion=1, channel="preview", rolloutPercent=100,
               versionName=name, versionCode=code, packageName=preview_apk.PREVIEW_PACKAGE,
               minSdk=29, signerSha256=PIN, apkSizeBytes=arm.stat().st_size, apkSha256=digest(arm),
               emulatorSizeBytes=emulator.stat().st_size, emulatorSha256=digest(emulator),
               apkUrl=f"{base}/download/{tag}/{arm.name}", releaseNotesUrl=f"{base}/tag/{tag}")
    return (json.dumps(doc, sort_keys=True, indent=2) + "\n").encode("ascii")


class NoticeMismatch(ValueError):
    """The local preview assets differ from the notice."""


def check_notice(tag, folder, *, sign=False):
    doc = folder / "preview.json"
    expected = notice(tag, folder)
    with tempfile.TemporaryDirectory() as tmp:
        public = Path(tmp) / "public.pem"
        public.write_bytes(base64.b64decode(preview_apk.PUBLIC_KEY.read_text().strip(), validate=True))
        if sign:
            doc.write_bytes(expected)
            key = Path(tmp) / "private.pem"
            key.write_bytes(base64.b64decode(required("PREVIEW_UPDATE_PRIVATE_KEY_B64"), validate=True))
            release.sign_manifest(doc, key, public)
        else:
            if doc.read_bytes() != expected:
                raise NoticeMismatch("Preview feed does not match both APKs")
            command("openssl", "dgst", "-sha256", "-verify", public, "-signature", folder / "preview.json.sig", doc)


def verify(apk, tag, abi):
    abis = preview_apk.inspect(apk, *preview_version(tag), abi)
    release.check_signer(command("apksigner", "verify", "--verbose", "--print-certs", apk), certificate(tag))
    return abis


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
    return following(latest())


def following(previous):
    prefix, sequence = previous.rsplit(".", 1)
    if sequence != "99":
        return f"{prefix}.{int(sequence) + 1}"
    base, stage = prefix.split("-")
    if stage == "rc":
        code = release.version(base)[1] + 1
        base = f"v{code // 1000000}.{code // 1000 % 1000}.{code % 1000}"
    candidate = base + "-" + {"alpha": "beta", "beta": "rc", "rc": "alpha"}[stage] + ".1"
    preview_version(candidate)
    return candidate


def wait_for_predecessor(before):
    # A scheduler can start the newer run first. Wait for the actual push chain
    # before selecting a version, outside the signing job's concurrency group.
    require(re.fullmatch("[0-9a-f]{40}", before) and before != "0" * 40, "Missing prior main SHA")
    runs = f"repos/{REPO}/actions/workflows/preview.yml/runs?event=push&branch=main"
    for attempt in range(480):
        status = command("gh", "api", f"{runs}&head_sha={before}", "--jq",
                         ".workflow_runs[0].status // \"missing\"")
        if status == "completed":
            # A cancelled or failed predecessor may itself have been waiting.
            pending = command("gh", "api", "--paginate", runs + "&per_page=100", "--jq",
                              '.workflow_runs[] | select(.status != "completed") | .head_sha')
            if not pending or not set(pending.splitlines()).intersection(
                    command("git", "rev-list", before).splitlines()):
                return
        require(status != "missing" or attempt < 10, "Missing prior preview run. Inspect main push history.")
        time.sleep(30)
    raise ValueError("Prior preview runs still active. Rerun when complete.")


def candidate(tag, reserve=False):
    require(required("GITHUB_REF") == "refs/heads/main" and required("GITHUB_EVENT_NAME") == "push",
            "Only main pushes may create preview tags")
    sha = required("GITHUB_SHA")
    require(command("git", "rev-parse", "HEAD") == sha, "Unexpected checkout")
    previous = latest()
    require(tag == following(previous), "Preview changed during build")
    if previous != ALPHA1:
        prior = command("git", "rev-parse", f"refs/tags/{previous}^{{commit}}")
        require(prior != sha and command("git", "merge-base", prior, sha) == prior,
                "Commit already published or older than the previous preview")
    if reserve:
        ref = f"refs/tags/{tag}"
        existing = command("git", "ls-remote", "--refs", "origin", ref)
        if existing:
            require(existing == f"{sha}\t{ref}", "Reserved tag points to another commit")
        else:
            command("gh", "api", f"repos/{REPO}/git/refs", "--method", "POST",
                    "-f", f"ref={ref}", "-f", f"sha={sha}", "--silent")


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


def metadata(tag, *, keep=None):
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
        if tag != ALPHA1:
            for filename, limit in [("preview.json", 16384), ("preview.json.sig", 1024)]:
                path = root / filename
                command("curl", "-q", "-fsSL", "--proto", "=https", "--max-time", "30", "--retry", "3",
                        "--max-filesize", str(limit), "-o", path, f"{base}/download/{tag}/{filename}")
                expected[filename] = (path.stat().st_size, digest(path))
            check_notice(tag, root)
        # Keep file downloads anonymous. Avoid GitHub's shared-IP metadata limit on CI runners.
        row = json.loads(command("gh", "api", f"repos/{REPO}/releases/tags/{tag}"))
        check_public(row, tag, expected)
        if keep is not None:
            shutil.copytree(root, keep)
        arm_size, arm_sha = expected[APKS["arm64-v8a"]]
        arm = dict(version=name, packageName=preview_apk.PREVIEW_PACKAGE,
                    url=f"{base}/download/{tag}/{APKS['arm64-v8a']}",
                    sha256=arm_sha, certificateSha256=certificate(tag), sizeBytes=arm_size)
        emulator = {}
        if tag != ALPHA1:
            size, sha = expected[APKS["x86_64"]]
            emulator = dict(size=size, sha=sha, notice=expected["preview.json"][1],
                            signature=expected["preview.json.sig"][1])
        return dict(arm=arm, emulator=emulator)


def main(task, tag=None):
    if task == "wait":
        wait_for_predecessor(tag)
        return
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
    if task in ("candidate", "reserve"):
        candidate(tag, reserve=task == "reserve")
        return
    if task == "guard":
        release.guard(tag, REPO, preview=True)
        return
    root = Path(required("RUNNER_TEMP"))
    if task == "baseline":
        previous = latest()
        require(1 < preview_version(previous)[1] < code, "Expected an older preview with a signed notice")
        metadata(previous, keep=root / "baseline")
        print(previous)
        return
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
    if task in ("sign", "publish"):
        check_notice(tag, out, sign=task == "sign")
    if task == "publish":
        release.publish(tag, REPO, out, preview=True)


if __name__ == "__main__":
    main(*sys.argv[1:])
