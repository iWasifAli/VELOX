"""Offline preview identity, ordering and publication tests."""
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
native-code: 'arm64-v8a'"""
TREE = "E: queries\n  android.intent.category.HOME\nE: application (line=50)\n  work.velox.launcher.preview.TEST"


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
        for part in (".preview", "Code='2'", "alpha.2", "29", "Parked Test", "arm64-v8a"):
            with self.assertRaises(ValueError):
                inspect(BADGING.replace(part, "bad"))
        for extra in ("application-debuggable", " split='base'", "android.permission.REQUEST_INSTALL_PACKAGES",
                      "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION"):
            with self.assertRaises(ValueError):
                inspect(BADGING + "\n" + extra)
        with self.assertRaises(ValueError):
            inspect(tree=TREE + "\n  android.intent.category.HOME")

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
            for item in files:
                item.write_bytes(b"fixture")
            assets = [dict(name=f.name, size=7, state="uploaded", digest="sha256:" + preview.digest(f)) for f in files]
            draft = dict(id=3, tag_name=TAG, draft=True, prerelease=True, assets=assets)
            run.side_effect = ["3", "", "", "", "", json.dumps(draft), ""]
            release.publish(TAG, preview.REPO, root, preview=True)
            self.assertIn("prerelease=true", run.call_args_list[0].args)
            self.assertIn("make_latest=false", run.call_args.args)
            guard.assert_called_with(TAG, preview.REPO, "3", preview=True)

    def test_metadata_requires_live_prerelease_and_matching_asset(self):
        base = f"https://github.com/{preview.REPO}/releases"
        url = f"{base}/download/{TAG}/velox-preview.apk"
        asset = dict(name="velox-preview.apk", size=7, state="uploaded", digest="sha256:abc", browser_download_url=url)
        row = dict(tag_name=TAG, html_url=f"{base}/tag/{TAG}", published_at="today",
                   draft=False, prerelease=True, assets=[asset])
        preview.check_public(row, TAG, url, 7, "abc")
        for change in [dict(prerelease=False), dict(draft=True), dict(tag_name="v1"), dict(assets=[]),
                       dict(assets=[dict(asset, digest=None)]), dict(assets=[dict(asset, size=8)])]:
            with self.assertRaises(ValueError):
                preview.check_public({**row, **change}, TAG, url, 7, "abc")
