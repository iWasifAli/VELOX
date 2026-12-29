"""Build and sign a disposable local VELOX APK and verify its notice. No publishing."""

import base64
import hashlib
import json
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import tempfile
from unittest.mock import patch
import zipfile

import native
import release


ROOT = Path(__file__).resolve().parents[2]
TAG = "v1.2.3"
PACKAGE = "work.velox.launcher"
REPOSITORY = "iWasifAli/VELOX"


def encoded(path):
    return base64.b64encode(path.read_bytes()).decode("ascii")


def test_release(folder):
    # Isolate build output from both normal development and the signing material.
    source = folder / "source"
    for part in ("android", "assets/vehicles", "web/site/public/models"):
        shutil.copytree(ROOT / part, source / part, ignore=shutil.ignore_patterns(
            "build", ".gradle", ".kotlin", "*.jks", "*.keystore", "local.properties", ".env*"))
    store = folder / "local.jks"
    private = folder / "test.pem"
    public = folder / "public.pem"
    password = secrets.token_hex(20)
    key_env = dict(os.environ, TEST_PASS=password)
    subprocess.run(["keytool", "-genkeypair", "-keystore", store, "-alias", "test", "-keyalg", "RSA",
                    "-dname", "CN=VELOX disposable local test", "-validity", "2", "-keysize", "2048",
                    "-storepass:env", "TEST_PASS", "-keypass:env", "TEST_PASS"], check=True, env=key_env)
    cert = subprocess.check_output(["keytool", "-exportcert", "-keystore", store, "-alias", "test",
                                    "-storepass:env", "TEST_PASS"], env=key_env)
    release.command("openssl", "genrsa", "-out", private, "2048")
    release.command("openssl", "rsa", "-in", private, "-pubout", "-out", public)
    pin = hashlib.sha256(cert).hexdigest()
    settings = dict(UPDATE_REPOSITORY=REPOSITORY, ANDROID_SIGNER_SHA256=pin,
                    UPDATE_PUBLIC_KEY_B64=encoded(public), VELOX_REQUIRE_UPDATE_PINS="true")
    name, code = release.version(TAG)
    subprocess.run(["./gradlew", "--max-workers=1", f"-PversionName={name}", f"-PversionCode={code}",
                    ":app:testReleaseUnitTest", ":app:assembleRelease"],
                   cwd=source / "android", check=True, env={**os.environ, **settings})
    unsigned = source / "android/app/build/outputs/apk/release/app-release-unsigned.apk"
    native.inspect(unsigned)
    release.inspect(unsigned, PACKAGE, TAG)
    with zipfile.ZipFile(unsigned) as archive:
        dex = [archive.read(path) for path in archive.namelist() if path.endswith(".dex")]
        for value in (pin, encoded(public), REPOSITORY):
            release.require(any(value.encode() in code for code in dex), "Missing compiled updater setting")
    out = folder / "signed"
    with patch.dict(os.environ, **settings, PACKAGE_NAME=PACKAGE, ANDROID_KEYSTORE_B64=encoded(store),
                    ANDROID_STORE_PASSWORD=password, ANDROID_KEY_PASSWORD=password, ANDROID_KEY_ALIAS="test",
                    UPDATE_PRIVATE_KEY_B64=encoded(private)):
        release.sign(TAG, REPOSITORY, unsigned, out)
    notice = json.loads((out / "update.json").read_bytes())
    apk = out / "velox.apk"
    release.require(notice["apkSha256"] == hashlib.sha256(apk.read_bytes()).hexdigest(), "Wrong APK digest")
    print(f"Verified {name} test APK ({apk.stat().st_size} bytes), embedded pins, signer and signed feed.")


if __name__ == "__main__":
    for sensitive in ("ANDROID_KEYSTORE_B64", "ANDROID_STORE_PASSWORD", "ANDROID_KEY_PASSWORD",
                      "ANDROID_KEY_ALIAS", "UPDATE_PRIVATE_KEY_B64"):
        os.environ.pop(sensitive, None)
    with tempfile.TemporaryDirectory() as folder:
        test_release(Path(folder))
