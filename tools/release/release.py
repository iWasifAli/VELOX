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


def command(*args):
    return subprocess.check_output(args, text=True).strip()


def check_order(tag, releases):
    code = version(tag)[1]
    for previous in releases:
        require(code > version(previous)[1], "A stable release already has this or a higher version")


def guard(tag, repo):
    path = f"repos/{repo}"
    require(command("gh", "api", path, "--jq", ".visibility") == "public",
            "Account-free downloads require a public distribution repository")
    require(command("gh", "api", f"{path}/commits/refs%2Ftags%2F{tag}", "--jq", ".sha")
            == command("git", "rev-parse", "HEAD"), "Remote tag changed after checkout")
    published = command("gh", "api", "--paginate", f"{path}/releases?per_page=100",
                        "--jq", ".[] | select(.draft == false and .prerelease == false) | .tag_name")
    check_order(tag, published.splitlines())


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
    require(not native or "'arm64-v8a'" in native[1], "Native libraries must include ARM64")
    return int(sdk[1])


def inspect(apk, package, tag):
    require(apk.is_file() and not apk.is_symlink() and apk.stat().st_size,
            "Expected one nonempty production APK")
    require(apk.stat().st_size <= 256 * 1024 * 1024, "APK exceeds the update client size limit")
    command("zipalign", "-c", "-P", "16", "4", apk)
    return check_package(command("aapt", "dump", "badging", apk), package, tag)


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


def sign(tag, repo, unsigned, out):
    package = required("PACKAGE_NAME")
    pin = required("ANDROID_SIGNER_SHA256").lower()
    alias = required("ANDROID_KEY_ALIAS")
    required("ANDROID_STORE_PASSWORD")
    required("ANDROID_KEY_PASSWORD")
    out.mkdir(mode=0o700)
    apk = out / "velox.apk"
    with tempfile.TemporaryDirectory() as temp:
        store, key, public = [Path(temp) / fn for fn in ("release.jks", "key.pem", "public.pem")]
        for file, var in [(store, "ANDROID_KEYSTORE_B64"), (key, "UPDATE_PRIVATE_KEY_B64"),
                          (public, "UPDATE_PUBLIC_KEY_B64")]:
            file.write_bytes(base64.b64decode(required(var), validate=True))
        cert = subprocess.check_output(["keytool", "-exportcert", "-keystore", store,
                                        "-alias", alias, "-storepass:env", "ANDROID_STORE_PASSWORD"])
        require(hashlib.sha256(cert).hexdigest() == pin, "Signing key does not match certificate pin")
        command("apksigner", "sign", "--ks", store, "--ks-key-alias", alias,
                "--ks-pass", "env:ANDROID_STORE_PASSWORD", "--key-pass", "env:ANDROID_KEY_PASSWORD",
                "--out", apk, unsigned)
        check_signer(command("apksigner", "verify", "--verbose", "--print-certs", apk), pin)
        sdk = inspect(apk, package, tag)
        doc = out / "update.json"
        doc.write_text(json.dumps(manifest(tag, repo, package, pin, sdk, apk),
                                  sort_keys=True, indent=2) + "\n", encoding="utf-8")
        sign_manifest(doc, key, public)


def publish(tag, repo, out):
    guard(tag, repo)
    assets = [out / name for name in ("velox.apk", "update.json", "update.json.sig")]
    require(all(asset.stat().st_size for asset in assets), "Empty release asset")
    command("gh", "release", "create", tag, "--draft", "--verify-tag",
            "--title", f"VELOX {tag}", "--generate-notes", *assets)
    guard(tag, repo)
    command("gh", "release", "edit", tag, "--draft=false", "--latest", "--verify-tag")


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
    if task == "guard":
        guard(tag, repo)
    elif task == "inspect":
        inspect(unsigned, required("PACKAGE_NAME"), tag)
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
