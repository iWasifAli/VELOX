"""Offline release checks. No account, Android project or production secrets required."""
import base64
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import release


TAG = "v1.2.3"
REPO = "owner/VELOX"
PACKAGE = "work.example.velox"
PIN = "1a" * 32
BADGING = ("package: name='work.example.velox' versionCode='1002003' versionName='1.2.3' "
           "platformBuildVersionName='15'\nsdkVersion:'28'\ntargetSdkVersion:'35'")
CERT = f"Signer #1 certificate SHA-256 digest: {PIN}"


class ReleaseTests(unittest.TestCase):
    def test_stable_tags_and_android_ordering(self):
        self.assertEqual(release.version(TAG), ("1.2.3", 1002003))
        self.assertEqual(release.version("v0.0.1")[1], 1)
        self.assertEqual(release.version("v2100.0.0")[1], 2_100_000_000)
        release.check_order("v1.0.0", ["v0.999.999"])
        release.check_order("v1.11.0", ["v1.10.999", "v1.9.1"])
        for bad in ("v0.0.0", "v2100.0.1", "v1.1000.0", "v1.0.1000", "1.2.3", "v1.0",
                    "v01.0.0", "v1.02.0", "v1.2.03", "v1.2.3-rc1", "v1.2.3+build", "v1.2.3\n"):
            with self.subTest(tag=bad), self.assertRaises(ValueError):
                release.version(bad)
        for history in ([TAG], ["v2.3.4", "v1.2.1"], ["unknown"]):
            with self.assertRaises(ValueError):
                release.check_order(TAG, history)

    def test_identity_and_sdk(self):
        self.assertEqual(release.check_package(BADGING, PACKAGE, TAG), 28)
        for bad in [BADGING.replace(value, "29") for value in (PACKAGE, "1002003", "1.2.3", "28")] + [
                BADGING + "\napplication-debuggable", BADGING + " split='x86'", ""]:
            with self.subTest(badging=bad), self.assertRaises(ValueError):
                release.check_package(bad, PACKAGE, TAG)

    def test_arm64_compatibility(self):
        for abi in ("x86_64", "armeabi-v7a"):
            with self.assertRaisesRegex(ValueError, "ARM64"):
                release.check_package(BADGING + f"\nnative-code: '{abi}'", PACKAGE, TAG)
        multi = BADGING + "\nnative-code: 'x86_64' 'arm64-v8a'"
        self.assertEqual(release.check_package(multi, PACKAGE, TAG), 28)

    def test_panel_size_budget(self):
        with tempfile.TemporaryDirectory() as folder:
            apk = Path(folder) / "velox.apk"
            with apk.open("wb") as output:
                output.truncate(256 * 1024 * 1024 + 1)
            with self.assertRaisesRegex(ValueError, "size limit"):
                release.inspect(apk, PACKAGE, TAG)

    def test_certificate_pin(self):
        release.check_signer(CERT, PIN)
        for report in ("", CERT.replace(PIN, "b"*64), CERT + "\n" + CERT.replace("#1", "#2")):
            with self.assertRaises(ValueError):
                release.check_signer(report, PIN)

    @patch("release.command")
    def test_guard_rejects_stale_or_non_public_releases(self, run):
        for responses in (["private"], ["public", "bad", "head"], ["public", "head", "head", TAG]):
            run.side_effect = responses
            with self.assertRaises(ValueError):
                release.guard(TAG, REPO)
        run.side_effect = ["public", "head", "head", "v1.0.0\nv1.0.1"]
        release.guard(TAG, REPO)

    @patch("release.command")
    @patch("release.guard")
    def test_publish_stops_after_draft_if_newer_version_arrives(self, guard, run):
        with tempfile.TemporaryDirectory() as d:
            out = Path(d)
            for file in ("velox.apk", "update.json", "update.json.sig"):
                (out / file).write_bytes(b"data")
            guard.side_effect = [None, ValueError("newer release")]
            with self.assertRaises(ValueError):
                release.publish(TAG, REPO, out)
            self.assertEqual(run.call_count, 1)
            self.assertIn("--draft", run.call_args.args)
            guard.side_effect = None
            release.publish(TAG, REPO, out)
            self.assertIn("--latest", run.call_args.args)
            self.assertIn("--draft=false", run.call_args.args)

    def test_missing_secret_produces_no_signed_files(self):
        with tempfile.TemporaryDirectory() as d, patch.dict(os.environ, {}, clear=True):
            out = Path(d) / "signed"
            with self.assertRaisesRegex(ValueError, "PACKAGE_NAME"):
                release.sign(TAG, REPO, Path("absent"), out)
            self.assertFalse(out.exists())

    @patch("release.command")
    def test_wrong_keystore_never_reaches_apksigner(self, run):
        fake = base64.b64encode(b"test").decode()
        env = dict(PACKAGE_NAME=PACKAGE, ANDROID_SIGNER_SHA256=PIN, ANDROID_KEY_ALIAS="test",
                   ANDROID_STORE_PASSWORD="test", ANDROID_KEY_PASSWORD="test",
                   ANDROID_KEYSTORE_B64=fake, UPDATE_PRIVATE_KEY_B64=fake, UPDATE_PUBLIC_KEY_B64=fake)
        with tempfile.TemporaryDirectory() as d, patch.dict(os.environ, env), \
                patch("subprocess.check_output", return_value=b"unexpected certificate"):
            with self.assertRaisesRegex(ValueError, "certificate pin"):
                release.sign(TAG, REPO, Path("unsigned"), Path(d) / "signed")
            run.assert_not_called()

    def test_manifest_binds_exact_bytes_and_versioned_download(self):
        with tempfile.TemporaryDirectory() as d:
            apk, key, public, doc = [Path(d) / name for name in
                                     ("velox.apk", "test.pem", "test.pub", "update.json")]
            apk.write_bytes(b"unit test payload")
            data = release.manifest(TAG, REPO, PACKAGE, PIN, 28, apk)
            self.assertEqual(data["apkSha256"], hashlib.sha256(apk.read_bytes()).hexdigest())
            self.assertEqual(data["apkUrl"], f"https://github.com/{REPO}/releases/download/{TAG}/velox.apk")
            self.assertEqual(data["rolloutPercent"], 100)
            doc.write_text(json.dumps(data))
            subprocess.run(["openssl", "genpkey", "-algorithm", "RSA", "-out", key],
                           check=True, stderr=subprocess.PIPE)
            release.command("openssl", "pkey", "-in", key, "-pubout", "-out", public)
            release.sign_manifest(doc, key, public)
            doc.write_text(doc.read_text()+" ")
            tamper = subprocess.run(["openssl", "dgst", "-sha256", "-verify", public,
                                     "-signature", doc.with_suffix(".json.sig"), doc], capture_output=True)
            self.assertNotEqual(tamper.returncode, 0)


if __name__ == "__main__":
    unittest.main()
