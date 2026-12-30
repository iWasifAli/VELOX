"""Build and publish the signed VELOX stable update feed on a protected runner."""
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from zipfile import ZipFile

import native

PREVIEW_APKS = {"arm64-v8a": "velox-preview.apk", "x86_64": "velox-preview-x86_64.apk"}
PREVIEW_PIN = "d9ec2228eb1c6c37f7958f333bd937321cb42c04842571f2d2ccf9f9f69e8092"
LEGACY_PIN = "24e23208e9f7c9b35d10dcd3df7e4283fde369877d7fcf96173bb94e99a6eea0"


def require(ok, message):
    if not ok:
        raise ValueError(message)


def required(name):
    value = os.environ.get(name, "")
    require(value.strip(), f"Missing release setting {name}")
    return value


def version(tag):
    match = re.fullmatch(r"v(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})", tag)
    require(match, "Use a stable vMAJOR.MINOR.PATCH tag with minor and patch below 1000")
    major, minor, patch = map(int, match.groups())
    code = major * 1_000_000 + minor * 1_000 + patch
    require(1 <= code <= 2_100_000_000, "Android versionCode outside the supported range")
    return tag[1:], code


def preview_version(tag):
    match = re.fullmatch(r"(v[0-9.]+)-(alpha|beta|rc)\.([1-9][0-9]?)", tag)
    require(match, "Expected vMAJOR.MINOR.PATCH-(alpha|beta|rc).1 through .99")
    base, stage, number = match.groups()
    # Reserve 100 codes per stage and preserve the published alpha.1 code of 1.
    code = (version(base)[1] - 1000) * 300 + ("alpha", "beta", "rc").index(stage) * 100 + int(number)
    require(1 <= code <= 2_100_000_000, "Preview version outside Android range")
    return tag[1:], code


def command(*args):
    return subprocess.check_output(args, text=True).strip()


def check_order(tag, releases):
    code = version(tag)[1]
    for previous in releases:
        require(code > version(previous)[1], "A stable release already has this or a higher version")


def guard(tag, repo, draft_id=None, *, preview=False):
    path = f"repos/{repo}"
    require(command("gh", "api", path, "--jq", ".visibility") == "public",
            "Account-free downloads require a public distribution repository")
    require(command("gh", "api", f"{path}/commits/refs%2Ftags%2F{tag}", "--jq", ".sha")
            == command("git", "rev-parse", "HEAD"), "Remote tag changed after checkout")
    rows = command("gh", "api", "--paginate", f"{path}/releases?per_page=100", "--jq",
                   ".[] | [.id, .tag_name, .draft, .prerelease] | @tsv")
    history = []
    for line in rows.splitlines():
        identifier, name, draft, prerelease = line.split("\t")
        if name == tag:
            require(identifier == draft_id and draft == "true" and prerelease == str(preview).lower(),
                    "Release tag already in use. Review existing drafts and prereleases.")
        if draft == "false" and prerelease == str(preview).lower():
            history.append(name)
    if preview:
        for previous in history:
            require(preview_version(tag)[1] > preview_version(previous)[1], "Preview must increase")
    else:
        check_order(tag, history)


def check_package(badging, package, tag):
    name, code = version(tag)
    require(re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+", package),
            "Invalid ANDROID_PACKAGE_NAME")
    expected = f"package: name='{package}' versionCode='{code}' versionName='{name}'"
    require(badging.startswith(expected), "APK package, versionCode or versionName mismatch")
    require("application-debuggable" not in badging and " split='" not in badging,
            "Refusing a debuggable or split APK")
    sdk = re.search(r"^sdkVersion:'([0-9]+)'$", badging, re.MULTILINE)
    require(sdk and 0 < int(sdk[1]) <= 28, "APK must support Android 9")
    native = re.search(r'^native-code:(.*)$', badging, re.MULTILINE)
    require(native and "'arm64-v8a'" in native[1], "Native libraries must include ARM64")
    return int(sdk[1])


def check_build_config(xml, package, expected):
    # Decode the static field values, not a string pool that can also contain
    # unrelated classes, sample data or fields left over from another build.
    definitions = 0
    for _, group in ET.iterparse(xml):
        if group.tag != "package":
            continue
        if group.get("name") == package:
            for config in group.findall("class[@name='BuildConfig']"):
                definitions += 1
                require(config.get("visibility") == "public" and config.get("final") == "true",
                        "Unexpected BuildConfig class")
                for name, value in expected.items():
                    fields = config.findall(f"field[@name='{name}']")
                    require(len(fields) == 1 and fields[0].get("type") == (
                            "boolean" if name == "PARKED_PREVIEW" else "java.lang.String")
                            and fields[0].get("visibility") == "public"
                            and fields[0].get("static") == fields[0].get("final") == "true"
                            and fields[0].get("value") == value, f"Invalid compiled updater setting {name}")
        # dexdump can emit multiple packages of the same name across DEX files.
        group.clear()
    require(definitions == 1, "Expected exactly one compiled BuildConfig")


def check_compiled_settings(apk, package, repo):
    pin = required("ANDROID_SIGNER_SHA256").lower()
    require(re.fullmatch("[a-f0-9]{64}", pin), "Invalid signing certificate pin")
    expected = {"UPDATE_REPOSITORY": repo, "ANDROID_SIGNER_SHA256": pin,
                "UPDATE_PUBLIC_KEY_B64": required("UPDATE_PUBLIC_KEY_B64")}
    check_dex(apk, package, expected)


def check_dex(apk, package, expected):
    with ZipFile(apk) as archive:
        dex = [f for f in archive.infolist() if re.fullmatch(r"classes(?:[2-9]|[1-9][0-9]+)?\.dex", f.filename)]
        names = {"classes.dex"} | {f"classes{i}.dex" for i in range(2, len(dex) + 1)}
        require({f.filename for f in dex} == names and all(112 <= f.file_size <= 128 << 20 for f in dex)
                and sum(f.file_size for f in dex) <= 512 << 20, "Missing, duplicate or oversized APK bytecode")

    # The platform tool checks each DEX and emits a single API document. Avoid
    # buffering the complete report in memory or passing signing material on.
    with tempfile.TemporaryFile() as report:
        result = subprocess.run(["dexdump", "-n", "-l", "xml", apk], stdout=report,
                                stderr=subprocess.DEVNULL, timeout=120,
                                env={"PATH": os.environ.get("PATH", os.defpath), "LC_ALL": "C"})
        require(result.returncode == 0, "Could not inspect APK bytecode")
        report.seek(0)
        try:
            check_build_config(report, package, expected)
        except ET.ParseError as error:
            raise ValueError("Invalid dexdump report") from error


def inspect(apk, package, tag, repo):
    require(apk.is_file() and not apk.is_symlink() and apk.stat().st_size,
            "Expected one nonempty production APK")
    require(apk.stat().st_size <= 256 * 1024 * 1024, "APK exceeds the update client size limit")
    command("zipalign", "-c", "-P", "16", "4", apk)
    sdk = check_package(command("aapt", "dump", "badging", apk), package, tag)
    native.inspect(apk)
    check_compiled_settings(apk, package, repo)
    return sdk


def check_signer(report, pin):
    signers = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9A-Fa-f]+)$",
                         report, re.MULTILINE)
    require(re.fullmatch("[a-f0-9]{64}", pin) and [s.lower() for s in signers] == [pin],
            "APK must have exactly one trusted signing certificate")


def manifest(tag, repo, package, pin, sdk, apk):
    name, code = version(tag)
    base = f"https://github.com/{repo}/releases"
    with apk.open("rb") as source:
        digest = hashlib.file_digest(source, "sha256").hexdigest()
    return {"schemaVersion": 1, "channel": "stable", "rolloutPercent": 100,
            "versionName": name, "versionCode": code, "packageName": package,
            "minSdk": sdk, "signerSha256": pin, "apkSizeBytes": apk.stat().st_size,
            "apkSha256": digest, "apkUrl": f"{base}/download/{tag}/velox.apk",
            "releaseNotesUrl": f"{base}/tag/{tag}"}


def sign_manifest(doc, key, public):
    sig = doc.with_suffix(".json.sig")
    command("openssl", "rsa", "-pubin", "-in", public, "-noout")
    command("openssl", "dgst", "-sha256", "-sign", key, "-out", sig, doc)
    command("openssl", "dgst", "-sha256", "-verify", public, "-signature", sig, doc)


def sign_apk(unsigned, apk, pin):
    alias = required("ANDROID_KEY_ALIAS")
    required("ANDROID_STORE_PASSWORD")
    required("ANDROID_KEY_PASSWORD")
    with tempfile.TemporaryDirectory() as temp:
        store = Path(temp) / "release.jks"
        store.write_bytes(base64.b64decode(required("ANDROID_KEYSTORE_B64"), validate=True))
        cert = subprocess.check_output(["keytool", "-exportcert", "-keystore", store,
                                        "-alias", alias, "-storepass:env", "ANDROID_STORE_PASSWORD"])
        require(hashlib.sha256(cert).hexdigest() == pin, "Signing key does not match certificate pin")
        command("apksigner", "sign", "--ks", store, "--ks-key-alias", alias,
                "--ks-pass", "env:ANDROID_STORE_PASSWORD", "--key-pass", "env:ANDROID_KEY_PASSWORD",
                "--out", apk, unsigned)
        check_signer(command("apksigner", "verify", "--verbose", "--print-certs", apk), pin)


def sign(tag, repo, unsigned, out):
    package = required("PACKAGE_NAME")
    pin = required("ANDROID_SIGNER_SHA256").lower()
    require(pin not in (PREVIEW_PIN, LEGACY_PIN), "Preview signer cannot sign stable builds")
    inspect(unsigned, package, tag, repo)
    out.mkdir(mode=0o700)
    apk = out / "velox.apk"
    sign_apk(unsigned, apk, pin)
    with tempfile.TemporaryDirectory() as temp:
        key, public = Path(temp) / "key.pem", Path(temp) / "public.pem"
        for file, var in [(key, "UPDATE_PRIVATE_KEY_B64"), (public, "UPDATE_PUBLIC_KEY_B64")]:
            file.write_bytes(base64.b64decode(required(var), validate=True))
        sdk = inspect(apk, package, tag, repo)
        doc = out / "update.json"
        doc.write_text(json.dumps(manifest(tag, repo, package, pin, sdk, apk),
                                  sort_keys=True, indent=2) + "\n", encoding="utf-8")
        sign_manifest(doc, key, public)


def publish(tag, repo, out, *, preview=False):
    if preview:
        preview_version(tag)
        guard(tag, repo, preview=True)
        assets = [out / (n + suffix) for n in PREVIEW_APKS.values() for suffix in ("", ".sha256")]
        assets.extend([out / "preview.json", out / "preview.json.sig"])
        notes = ("Public test prerelease for parked evaluation only. No qualified panels. "
                 "Android 10+, work.velox.launcher.preview. No Home role or stable updates. "
                 "Use velox-preview.apk for ARM64, x86_64 only for the emulator. "
                 "New preview certificate since alpha.1. Save local data before removing a legacy install. "
                 "Future preview updates download automatically by default. Approve restart in App updates.")
        options = ["-F", "prerelease=true", "-f", "body=" + notes]
    else:
        version(tag)
        guard(tag, repo)
        assets = [out / name for name in ("velox.apk", "update.json", "update.json.sig")]
        options = ["-F", "generate_release_notes=true"]
    expected = {}
    for asset in assets:
        require(asset.is_file() and not asset.is_symlink() and asset.stat().st_size, "Invalid release asset")
        with asset.open("rb") as source:
            expected[asset.name] = (asset.stat().st_size, "sha256:" + hashlib.file_digest(source, "sha256").hexdigest())

    # Explicit REST paths scope every operation to the selected repo and the newly created ID.
    path = f"repos/{repo}/releases"
    identifier = command("gh", "api", path, "--method", "POST", "-f", f"tag_name={tag}",
                         "-f", f"name=VELOX {tag}", "-F", "draft=true", *options,
                         "--jq", ".id")
    require(re.fullmatch("[1-9][0-9]*", identifier), "Expected the new draft ID")
    resource = f"{path}/{identifier}"
    for asset in assets:
        command("gh", "api", f"https://uploads.github.com/{resource}/assets?name={asset.name}",
                "--method", "POST", "-H", "Content-Type: application/octet-stream", "--input", asset, "--silent")
    guard(tag, repo, identifier, preview=preview)
    draft = json.loads(command("gh", "api", resource))
    require(draft["id"] == int(identifier) and draft["tag_name"] == tag and draft["draft"] is True
            and draft["prerelease"] is preview, "Unexpected draft identity")
    remote = draft["assets"]
    require(len(remote) == len(expected) and
            {item["name"]: (item["size"], item.get("digest")) for item in remote
             if item["state"] == "uploaded"} == expected, "Draft assets do not match signed files")
    command("gh", "api", resource, "--method", "PATCH", "-F", "draft=false", "-f", "make_latest=" + str(not preview).lower(), "--silent")


def main(task):
    tag = required("GITHUB_REF_NAME")
    name, code = version(tag)
    if task == "version":
        print(f"VERSION_NAME={name}\nVERSION_CODE={code}")
        return
    repo = required("GITHUB_REPOSITORY")
    root = Path(required("RUNNER_TEMP"))
    unsigned = root / "unsigned/app-release-unsigned.apk"
    out = root / "signed"
    require(required("PACKAGE_NAME") == "work.velox.launcher", "Wrong production package")
    if task == "guard":
        guard(tag, repo)
    elif task == "inspect":
        inspect(unsigned, required("PACKAGE_NAME"), tag, repo)
    elif task == "sign":
        sign(tag, repo, unsigned, out)
    elif task == "publish":
        publish(tag, repo, out)
    else:
        raise ValueError("Unknown release command")


if __name__ == "__main__":
    try:
        main(sys.argv[1])
    except ValueError as exc:
        sys.exit(str(exc))
