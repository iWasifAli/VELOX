"""Offline release checks. No account, Android project or production secrets required."""
import base64
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
from zipfile import ZipFile
import tempfile
import unittest
from unittest.mock import patch

import release


TAG = "v1.2.3"
REPO = "owner/VELOX"
PACKAGE = "work.example.velox"
PIN = "1a" * 32
BADGING = ("package: name='work.example.velox' versionCode='1002003' versionName='1.2.3' "
           "platformBuildVersionName='15'\nsdkVersion:'28'\ntargetSdkVersion:'35'\n"
           "native-code: 'arm64-v8a' 'armeabi-v7a' 'x86' 'x86_64'")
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

    def test_stable_requires_exactly_four_abis(self):
        base, targets = BADGING.split("native-code: ")
        reordered = " ".join(reversed(targets.split()))
        self.assertEqual(release.check_package(base + "native-code: " + reordered, PACKAGE, TAG), 28)
        for bad in (base, BADGING + " 'x86'", BADGING + " 'mips'", BADGING + "\nnative-code: " + targets,
                    *(BADGING.replace(abi, "") for abi in targets.split())):
            with self.subTest(badging=bad), self.assertRaisesRegex(ValueError, "ABI"):
                release.check_package(bad, PACKAGE, TAG)

    def test_panel_size_budget(self):
        with tempfile.TemporaryDirectory() as folder:
            apk = Path(folder) / "velox.apk"
            with apk.open("wb") as output:
                output.truncate(256 * 1024 * 1024 + 1)
            with self.assertRaisesRegex(ValueError, "size limit"):
                release.inspect(apk, PACKAGE, TAG, REPO)

    def test_certificate_pin(self):
        release.check_signer(CERT, PIN)
        for report in ("", CERT.replace(PIN, "b"*64), CERT + "\n" + CERT.replace("#1", "#2")):
            with self.assertRaises(ValueError):
                release.check_signer(report, PIN)

    @patch("release.command")
    def test_guard_rejects_stale_or_non_public_releases(self, run):
        for responses in (["private"], ["public", "bad", "head"],
                          ["public", "head", "head", f"1\t{TAG}\tfalse\tfalse"],
                          ["public", "head", "head", f"2\t{TAG}\ttrue\tfalse"],
                          ["public", "head", "head", f"3\t{TAG}\tfalse\ttrue"]):
            run.side_effect = responses
            with self.assertRaises(ValueError):
                release.guard(TAG, REPO)
        run.side_effect = ["public", "head", "head", "1\tv1.0.0\tfalse\tfalse\n2\tv1.2.4\ttrue\tfalse"]
        release.guard(TAG, REPO)
        run.side_effect = ["public", "head", "head", f"2\t{TAG}\ttrue\tfalse"]
        release.guard(TAG, REPO, "2")
        run.side_effect = ["public", "head", "head", f"3\t{TAG}\ttrue\tfalse"]
        with self.assertRaises(ValueError):
            release.guard(TAG, REPO, "2")

    @patch("release.command")
    @patch("release.guard")
    def test_only_complete_new_draft_is_promoted_by_id(self, guard, run):
        with tempfile.TemporaryDirectory() as d:
            out = Path(d)
            assets = []
            for file in ("velox.apk", "update.json", "update.json.sig"):
                (out / file).write_bytes(b"data")
                assets.append(dict(name=file, size=4, state="uploaded",
                                   digest="sha256:" + hashlib.sha256(b"data").hexdigest()))
            known = dict(id=12, tag_name=TAG, draft=True, prerelease=False, assets=assets)
            guard.side_effect = [None, ValueError("newer release")]
            run.side_effect = ["12", "", "", ""]
            with self.assertRaisesRegex(ValueError, "newer"):
                release.publish(TAG, REPO, out)
            guard.side_effect = None
            for bad in (dict(id=13), dict(draft=False), dict(tag_name="v0.0.1"), dict(assets=assets[:2]),
                        dict(assets=[dict(assets[0], state="new")] + assets[1:]),
                        dict(assets=[dict(assets[0], digest="wrong")] + assets[1:])):
                run.side_effect = ["12", "", "", "", json.dumps(dict(known, **bad))]
                with self.assertRaises(ValueError):
                    release.publish(TAG, REPO, out)
            self.assertFalse(any("PATCH" in call.args for call in run.call_args_list))
            run.side_effect = ["12", "", "", "", json.dumps(known), ""]
            release.publish(TAG, REPO, out)
            guard.assert_called_with(TAG, REPO, "12", preview=False)
            self.assertIn(f"repos/{REPO}/releases/12", run.call_args.args)
            self.assertIn("PATCH", run.call_args.args)
            self.assertIn("draft=false", run.call_args.args)
            for call in run.call_args_list:
                self.assertIn(f"repos/{REPO}/releases", call.args[2])

    @patch("release.command")
    @patch("release.native.inspect")
    @patch("release.subprocess.run")
    def test_protected_inspection_requires_the_exact_build_config(self, dump, native, command):
        tree = "E: application (line=50)"
        command.side_effect = lambda *args: tree if "xmltree" in args else BADGING
        settings = {"UPDATE_REPOSITORY": REPO, "ANDROID_SIGNER_SHA256": PIN, "UPDATE_PUBLIC_KEY_B64": "public"}
        fields = "".join(f'<field name="{name}" value="{value}" type="java.lang.String" visibility="public" '
                         'static="true" final="true"/>' for name, value in settings.items())
        config = f'<class name="BuildConfig" visibility="public" final="true">{fields}</class>'
        group = f'<package name="{PACKAGE}">{config}</package>'
        decoy = group.replace("BuildConfig", "Unrelated")

        def report(args, **kwargs):
            self.assertEqual(args[:4], ["dexdump", "-n", "-l", "xml"])
            self.assertNotIn("UPDATE_PRIVATE_KEY_B64", kwargs["env"])
            kwargs["stdout"].write(f"<api>{decoy}{content}</api>".encode())
            return subprocess.CompletedProcess(args, 0)

        dump.side_effect = report
        with tempfile.TemporaryDirectory() as d, patch.dict(os.environ, **settings):
            apk = Path(d) / "test.apk"
            with ZipFile(apk, "w") as archive:
                archive.writestr("classes.dex", b"x" * 112)
                archive.writestr("classes2.dex", b"x" * 112)
            for content in ["", group.replace(PACKAGE, "wrong.package"), group + group,
                            group.replace(fields, fields + fields), group.replace("static=", "other="),
                            group.replace("java.lang.String", "java.lang.Object"),
                            group.replace('final="true"', 'final="false"'), "<invalid>",
                            *(group.replace(f'value="{value}"', 'value="wrong"') for value in settings.values())]:
                with self.subTest(content=content), self.assertRaises(ValueError):
                    release.inspect(apk, PACKAGE, TAG, REPO)
            content = group
            self.assertEqual(28, release.inspect(apk, PACKAGE, TAG, REPO))
            native.assert_called_with(apk)
            tree += "\n  A: android:extractNativeLibs(0x010104ea)=(type 0x12)0x0"
            with self.assertRaisesRegex(ValueError, "extractNativeLibs"):
                release.inspect(apk, PACKAGE, TAG, REPO)
            tree = "E: application (line=50)"
            native.side_effect = ValueError("bad ELF")
            with self.assertRaisesRegex(ValueError, "bad ELF"):
                release.inspect(apk, PACKAGE, TAG, REPO)

    @unittest.skipUnless(all(shutil.which(name) for name in ("javac", "d8", "dexdump")),
                         "Needs Java and Android build tools on PATH")
    def test_real_multidex_ignores_unrelated_settings(self):
        key = "a" * 700
        fields = (f'public static final String UPDATE_REPOSITORY = "{REPO}";'
                  f'public static final String ANDROID_SIGNER_SHA256 = "{PIN}";'
                  f'public static final String UPDATE_PUBLIC_KEY_B64 = "{key}";')
        with tempfile.TemporaryDirectory() as d, patch.dict(os.environ, ANDROID_SIGNER_SHA256=PIN,
                                                             UPDATE_PUBLIC_KEY_B64=key):
            def compile_dex(folder, name, values):
                root = Path(d) / folder
                root.mkdir()
                java = root / f"{name}.java"
                java.write_text(f"package {PACKAGE}; public final class {name} {{ {values} }}", encoding="ascii")
                subprocess.run(["javac", "--release", "8", java.name], cwd=root, check=True)
                subprocess.run(["d8", "--release", "--min-api", "28", f"{name}.class"], cwd=root, check=True)
                return (root / "classes.dex").read_bytes()

            apk = Path(d) / "test.apk"
            decoy = compile_dex("decoy", "Fixture", fields)
            broken = compile_dex("broken", "BuildConfig", fields.replace(key, ""))
            valid = compile_dex("valid", "BuildConfig", fields)
            for entries in [[decoy], [decoy, broken], [broken, valid], [valid, valid], [decoy, valid]]:
                with ZipFile(apk, "w") as archive:
                    for index, data in enumerate(entries, 1):
                        archive.writestr("classes.dex" if index == 1 else f"classes{index}.dex", data)
                if entries == [decoy, valid]:
                    release.check_compiled_settings(apk, PACKAGE, REPO)
                else:
                    with self.assertRaises(ValueError):
                        release.check_compiled_settings(apk, PACKAGE, REPO)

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
                patch("release.inspect"), patch("subprocess.check_output", return_value=b"unexpected certificate"):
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
