"""Offline preview identity, ordering and publication tests."""
import base64
import hashlib
import subprocess
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import preview
import preview_apk
import release


TAG = "v0.1.0-alpha.2"
BADGING = """package: name='work.velox.launcher.preview' versionCode='2' versionName='0.1.0-alpha.2'
sdkVersion:'29'
application-label:'VELOX · Parked Test'
native-code: 'arm64-v8a'
uses-permission: name='android.permission.REQUEST_INSTALL_PACKAGES'"""
TREE = "E: queries\n  android.intent.category.HOME\nE: application (line=50)\n  work.velox.launcher.preview.TEST"
UNIVERSAL = "'arm64-v8a' 'armeabi-v7a' 'x86' 'x86_64'"
EXTRACT = "\n  A: android:extractNativeLibs(0x010104ea)=(type 0x12)"


class PreviewTests(unittest.TestCase):
    def test_version_order_and_isolation(self):
        for tag, code in [("v0.1.0-alpha.1", 1), (TAG, 2), ("v0.1.0-alpha.99", 99),
                          ("v0.1.0-beta.1", 101), ("v0.1.0-rc.1", 201), ("v0.1.1-alpha.1", 301)]:
            self.assertEqual(release.preview_version(tag), (tag[1:], code))
            with self.assertRaises(ValueError):
                release.version(tag)
        for tag in ("v0.1.0", TAG + "\n", "v0.0.1-alpha.1", "v8.0.0-beta.1", "v0.1.0-rc.0",
                    "v0.1.0-dev.2", "v0.1.0-beta.01", "v0.1.0-beta.100"):
            with self.assertRaises(ValueError):
                release.preview_version(tag)

    def test_stable_signing_rejects_preview_pin(self):
        with patch.dict("os.environ", PACKAGE_NAME="work.velox.launcher", ANDROID_SIGNER_SHA256=preview.PIN):
            with self.assertRaisesRegex(ValueError, "Preview signer"):
                release.sign("v1.2.3", preview.REPO, Path("absent"), Path("absent"))

    def test_preview_package_only(self):
        def inspect(badging=BADGING, tree=TREE):
            preview_apk.check_identity(badging, tree, TAG[1:], 2, "arm64-v8a")
        inspect()
        with self.assertRaises(ValueError):
            inspect(BADGING.split("uses-permission")[0])
        for part in (".preview", "Code='2'", "alpha.2", "29", "Parked Test", "arm64-v8a"):
            with self.assertRaises(ValueError):
                inspect(BADGING.replace(part, "bad"))
        for extra in ("application-debuggable", " split='base'", "android.permission.INSTALL_PACKAGES",
                      "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION"):
            with self.assertRaises(ValueError):
                inspect(BADGING + "\n" + extra)
        with self.assertRaises(ValueError):
            inspect(tree=TREE + "\n  android.intent.category.HOME")

    def test_only_new_primary_apks_are_universal_and_require_extraction(self):
        def check(code, targets, slot="arm64-v8a", tree=TREE):
            name = f"0.1.0-alpha.{code}"
            badging = BADGING.replace(TAG[1:], name).replace("Code='2'", f"Code='{code}'")
            if code == 1:
                badging = badging.split("uses-permission")[0]
            return preview_apk.check_identity(badging.replace("'arm64-v8a'", targets), tree, name, code, slot)

        for code in range(1, 6):
            self.assertEqual(check(code, "'arm64-v8a'"), ("arm64-v8a",))
            with self.assertRaises(ValueError):
                check(code, UNIVERSAL)
        for code in (5, 6):
            self.assertEqual(check(code, "'x86_64'", "x86_64", TREE + EXTRACT + "0x0"), ("x86_64",))
            with self.assertRaises(ValueError):
                check(code, UNIVERSAL, "x86_64")
        self.assertEqual(set(check(6, UNIVERSAL)), {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"})
        check(6, UNIVERSAL, tree=TREE + EXTRACT + "0xffffffff")
        with self.assertRaises(ValueError):
            check(6, UNIVERSAL, tree=TREE + EXTRACT + "0x0")
        with self.assertRaises(ValueError):
            check(6, "'arm64-v8a'")

    @patch("release.command")
    def test_existing_draft_or_newer_prerelease_blocks_publication(self, run):
        for tag, draft in [(TAG, "true"), (TAG, "false"), ("v0.1.0-rc.1", "false")]:
            run.side_effect = ["public", "head", "head", f"1\t{tag}\t{draft}\ttrue"]
            with self.assertRaises(ValueError):
                release.guard(TAG, preview.REPO, preview=True)
        run.side_effect = ["public", "head", "head", f"1\t{TAG}\ttrue\ttrue\n2\tv1.0.0\tfalse\tfalse"]
        release.guard(TAG, preview.REPO, "1", preview=True)

    @patch("release.guard")
    @patch("release.command")
    def test_never_latest_or_stable_assets(self, run, guard):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            files = [root / (n + suffix) for n in preview.APKS.values() for suffix in ("", ".sha256")]
            files.extend([root / "preview.json", root / "preview.json.sig"])
            for item in files:
                item.write_bytes(b"fixture")
            assets = [dict(name=f.name, size=7, state="uploaded", digest="sha256:" + preview.digest(f)) for f in files]
            draft = dict(id=3, tag_name=TAG, draft=True, prerelease=True, assets=assets)
            run.side_effect = ["3"] + [""] * 6 + [json.dumps(draft), ""]
            release.publish(TAG, preview.REPO, root, preview=True)
            self.assertIn("prerelease=true", run.call_args_list[0].args)
            self.assertIn("make_latest=false", run.call_args.args)
            guard.assert_called_with(TAG, preview.REPO, "3", preview=True)

    def public_fixture(self, tag=TAG):
        base = f"https://github.com/{preview.REPO}/releases"
        files, assets = {}, []
        for abi in preview.preview_abis(tag):
            name = preview.APKS[abi]
            files[name] = abi.encode()
            sha = hashlib.sha256(files[name]).hexdigest()
            files[name + ".sha256"] = f"{sha}  {name}\n".encode()
        if tag != preview.ALPHA1:
            with tempfile.TemporaryDirectory() as folder:
                for name, data in files.items():
                    (Path(folder) / name).write_bytes(data)
                files["preview.json"] = preview.notice(tag, Path(folder))
            files["preview.json.sig"] = b"fixture"
        for name, data in files.items():
            assets.append(dict(name=name, size=len(data), state="uploaded",
                               digest="sha256:" + hashlib.sha256(data).hexdigest(),
                               browser_download_url=f"{base}/download/{tag}/{name}"))
        return files, dict(tag_name=tag, html_url=f"{base}/tag/{tag}", published_at="2026-12-30",
                           draft=False, prerelease=True, assets=assets)

    def read_public(self, files, row, tag=TAG, signer=None, keep=None):
        def command(*args):
            if args[0] == "apksigner":
                return f"Signer #1 certificate SHA-256 digest: {signer or preview.certificate(tag)}"
            if "-o" in args:
                target = Path(args[args.index("-o")+1])
                self.assertEqual(args[-1], f"https://github.com/{preview.REPO}/releases/download/{tag}/{target.name}")
                target.write_bytes(files[target.name])
                return ""
            return json.dumps(row)

        with patch("preview_apk.inspect") as inspect, patch("preview.command", side_effect=command):
            result = preview.metadata(tag, keep=keep)
            self.assertEqual([c.args[-1] for c in inspect.call_args_list], list(preview.preview_abis(tag)))
            return result

    def test_upgrade_fixture_only_retains_a_verified_public_release(self):
        files, row = self.public_fixture()
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder) / "baseline"
            with self.assertRaises(ValueError):
                self.read_public(files, dict(row, draft=True), keep=target)
            self.assertFalse(target.exists())
            self.read_public(files, row, keep=target)
            self.assertEqual({p.name: p.read_bytes() for p in target.iterdir()}, files)
            with self.assertRaises(FileExistsError):
                self.read_public(files, row, keep=target)

    @patch.dict("os.environ", {"GITHUB_REPOSITORY": preview.REPO, "RUNNER_TEMP": "/runner"})
    @patch("preview.metadata")
    @patch("preview.latest")
    def test_upgrade_baseline_requires_an_older_nonlegacy_release(self, latest, metadata):
        for previous in (preview.ALPHA1, TAG, "v0.1.0-alpha.3"):
            latest.return_value = previous
            with self.assertRaises(ValueError):
                preview.main("baseline", TAG)
        metadata.assert_not_called()
        latest.return_value = TAG
        with patch("builtins.print") as output:
            preview.main("baseline", "v0.1.0-alpha.3")
        metadata.assert_called_once_with(TAG, keep=Path("/runner/baseline"))
        output.assert_called_once_with(TAG)

    def test_verified_abi_set_and_site_metadata(self):
        for tag, count in [(preview.ALPHA1, 2), (TAG, 6), ("v0.1.1-alpha.1", 6)]:
            files, row = self.public_fixture(tag)
            self.assertEqual(len(files), count)
            result = self.read_public(files, row, tag)
            expected = {}
            if tag != preview.ALPHA1:
                data = files["velox-preview-x86_64.apk"]
                expected = dict(size=len(data), sha=hashlib.sha256(data).hexdigest(),
                                notice=hashlib.sha256(files["preview.json"]).hexdigest(),
                                signature=hashlib.sha256(files["preview.json.sig"]).hexdigest())
            self.assertEqual(result["emulator"], expected)
            self.assertEqual(result["arm"], dict(version=tag[1:], packageName="work.velox.launcher.preview",
                             url=row["assets"][0]["browser_download_url"], certificateSha256=preview.certificate(tag),
                             sha256=hashlib.sha256(files["velox-preview.apk"]).hexdigest(),
                             sizeBytes=len(files["velox-preview.apk"])))

    def test_preview_notice_binds_both_architectures_and_requires_its_own_key(self):
        with tempfile.TemporaryDirectory() as temp:
            folder = Path(temp)
            for abi, filename in preview.APKS.items():
                (folder / filename).write_bytes(abi.encode())
            private = release.command("openssl", "genrsa", "2048").encode()
            public = subprocess.check_output(["openssl", "pkey", "-pubout"], input=private)
            pin = folder / "public.b64"
            pin.write_bytes(base64.b64encode(public))
            with patch.object(preview_apk, "PUBLIC_KEY", pin), patch.dict("os.environ", clear=False) as env:
                env["PREVIEW_UPDATE_PRIVATE_KEY_B64"] = ""
                with self.assertRaises(ValueError):
                    preview.check_notice(TAG, folder, sign=True)
                env["PREVIEW_UPDATE_PRIVATE_KEY_B64"] = base64.b64encode(private).decode()
                preview.check_notice(TAG, folder, sign=True)
                preview.check_notice(TAG, folder)
                sig = folder / "preview.json.sig"
                sig.write_bytes(bytes(sig.stat().st_size))
                with self.assertRaises(subprocess.CalledProcessError):
                    preview.check_notice(TAG, folder)
                (folder / preview.APKS["x86_64"]).write_bytes(b"changed")
                with self.assertRaises(ValueError):
                    preview.check_notice(TAG, folder)

    def test_reject_incomplete_or_modified_publication(self):
        files, row = self.public_fixture()
        assets = row["assets"]
        for change in [dict(prerelease=False), dict(draft=True), dict(tag_name="v1.0.0"), dict(published_at=None),
                       dict(assets=assets[:2]), dict(assets=assets + [assets[0]])]:
            with self.assertRaises(ValueError):
                self.read_public(files, {**row, **change})
        for asset in assets:
            name = asset["name"]
            with self.assertRaises(ValueError):
                self.read_public({**files, name: files[name] + b" "}, row)
            for change in [dict(size=1), dict(digest=None), dict(state="new"), dict(browser_download_url="wrong"),
                           dict(name="update.json"), dict(name=assets[(assets.index(asset)+1)%4]["name"])]:
                mutated = [{**item, **change} if item is asset else item for item in assets]
                with self.assertRaises(ValueError):
                    self.read_public(files, {**row, "assets": mutated})
        with self.assertRaises(ValueError):
            self.read_public(files, row, signer="1a" * 32)

    @patch("preview.metadata")
    @patch("preview.command")
    def test_site_only_advances_to_a_verified_newer_preview(self, run, verify):
        pinned = {"version": "0.1.0-alpha.1", "sha256": "original"}
        self.assertEqual(preview.site({}), {"arm": {}, "emulator": {}})
        run.assert_not_called()
        run.return_value = "v0.1.0-beta.2\nv0.1.0-beta.10\n" + TAG
        verify.return_value = {"arm": {"version": "0.1.0-beta.10"}, "emulator": {}}
        self.assertEqual(preview.site(pinned), verify.return_value)
        verify.assert_called_once_with("v0.1.0-beta.10")
        for tags in ["", "v1.2.3", preview.ALPHA1]:
            run.return_value = tags
            with self.assertRaises(ValueError):
                preview.site(pinned)
        verify.return_value = {"arm": pinned, "emulator": {}}
        self.assertEqual(preview.site(pinned), verify.return_value)
        with self.assertRaises(ValueError):
            preview.site({"version": "0.1.0-alpha.2"})

    @patch("preview.command")
    def test_candidate_increases_across_series(self, run):
        run.return_value = preview.ALPHA1
        self.assertEqual(preview.next_candidate(), TAG)
        run.return_value = "v0.1.0-beta.9\n" + TAG
        self.assertEqual(preview.next_candidate(), "v0.1.0-beta.10")
        for previous, candidate in [("v0.1.0-alpha.99", "v0.1.0-beta.1"), ("v0.1.0-beta.99", "v0.1.0-rc.1"),
                                    ("v0.999.999-rc.99", "v1.0.0-alpha.1")]:
            run.return_value = previous
            self.assertEqual(preview.next_candidate(), candidate)

    @patch.dict("os.environ", GITHUB_REF="refs/heads/main", GITHUB_EVENT_NAME="push", GITHUB_SHA="commit")
    @patch("preview.command")
    def test_reservation_requires_ancestry_and_never_moves_a_tag(self, run):
        target = "v0.1.0-alpha.3"
        calls = ["commit", TAG, "prior", "prior"]
        run.side_effect = [*calls, "", ""]
        preview.candidate(target, reserve=True)
        self.assertIn("sha=commit", run.call_args.args)
        self.assertIn("ref=refs/tags/" + target, run.call_args.args)
        run.side_effect = [*calls, "commit\trefs/tags/" + target]
        preview.candidate(target, reserve=True)
        self.assertIn("ls-remote", run.call_args.args)
        for responses in [["wrong"], ["commit", target], ["commit", TAG, "commit"],
                          ["commit", TAG, "prior", "unrelated"], [*calls, "other\trefs/tags/" + target]]:
            run.side_effect = responses
            with self.assertRaises(ValueError):
                preview.candidate(target, reserve=True)
        for ref in ("refs/tags/" + target, "refs/heads/topic"):
            with patch.dict("os.environ", GITHUB_REF=ref), self.assertRaises(ValueError):
                preview.candidate(target, reserve=True)

    @patch("preview.time.sleep")
    @patch("preview.command")
    def test_push_order_waits_for_missing_running_and_indirect_predecessors(self, run, sleep):
        before = "a" * 40
        run.side_effect = ["missing", "in_progress", "completed", "ancestor\nnewer", before + "\nancestor",
                           "completed", "newer", before + "\nancestor"]
        preview.wait_for_predecessor(before)
        self.assertEqual(sleep.call_count, 3)
        self.assertIn("head_sha=" + before, run.call_args_list[0].args[2])
        run.side_effect = ["missing"] * 11
        with self.assertRaisesRegex(ValueError, "Missing prior preview"):
            preview.wait_for_predecessor(before)
        with self.assertRaises(ValueError):
            preview.wait_for_predecessor("0" * 40)
