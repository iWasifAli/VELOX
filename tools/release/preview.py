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


def digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def verify(apk, tag, abi):
    preview_apk.inspect(apk, *preview_version(tag), abi)
    release.check_signer(command("apksigner", "verify", "--verbose", "--print-certs", apk), PIN)


def check_public(row, tag, url, size, sha):
    require(row["tag_name"] == tag and row["prerelease"] is True and row["draft"] is False
            and row["published_at"] and row["html_url"] == f"https://github.com/{REPO}/releases/tag/{tag}",
            "Expected a published VELOX prerelease")
    matches = [item for item in row["assets"] if item["name"] == APKS["arm64-v8a"]]
    require(len(matches) == 1 and matches[0]["state"] == "uploaded" and matches[0]["size"] == size
            and matches[0].get("digest") == "sha256:" + sha and matches[0]["browser_download_url"] == url,
            "Public APK metadata mismatch")


def metadata(tag):
    name, _ = preview_version(tag)
    base = f"https://github.com/{REPO}/releases"
    with tempfile.TemporaryDirectory() as tmp:
        apk = Path(tmp) / APKS["arm64-v8a"]
        url = f"{base}/download/{tag}/{apk.name}"
        for source, target, limit in [(url, apk, 256 << 20), (url + ".sha256", apk.with_suffix(".apk.sha256"), 256)]:
            command("curl", "-q", "-fsSL", "--proto", "=https", "--max-time", "180", "--retry", "3",
                    "--max-filesize", str(limit), "-o", target, source)
        verify(apk, tag, "arm64-v8a")
        sha = digest(apk)
        require(apk.with_suffix(".apk.sha256").read_text().split() == [sha, apk.name], "Bad public checksum")
        row = json.loads(command("curl", "-q", "-fsS", "--max-filesize", "262144", "--max-time", "30",
                                 f"https://api.github.com/repos/{REPO}/releases/tags/{tag}"))
        check_public(row, tag, url, apk.stat().st_size, sha)
        return dict(version=name, packageName=preview_apk.PREVIEW_PACKAGE, url=url,
                    sha256=sha, certificateSha256=PIN, sizeBytes=apk.stat().st_size)


def main(task, tag):
    name, code = preview_version(tag)
    if task == "version":
        print(f"VERSION_NAME={name}\nVERSION_CODE={code}")
        return
    if task == "metadata":
        print(json.dumps(metadata(tag), indent=2))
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
            checksum.write_text(f"{digest(apk)}  {filename}\n")
        else:
            raise ValueError("Unknown preview task")
    if task == "publish":
        release.publish(tag, REPO, out, preview=True)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2] if len(sys.argv) == 3 else required("GITHUB_REF_NAME"))
