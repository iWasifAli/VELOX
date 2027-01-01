"""Inspect a parked evaluation APK before and after preview signing."""
import re
from pathlib import Path

import native
from release import check_dex, command, preview_version, require


PREVIEW_PACKAGE = "work.velox.launcher.preview"
EMPTY_FIELDS = ("UPDATE_PUBLIC_KEY_B64", "ANDROID_SIGNER_SHA256", "VELOX_API_ORIGIN",
                "VELOX_SITE_ORIGIN", "VELOX_SUPABASE_ORIGIN", "VELOX_SUPABASE_PUBLISHABLE_KEY")


PUBLIC_KEY = Path(__file__).resolve().parents[2] / "android/app/preview-public.b64"


def check_identity(badging, tree, name, code, abi):
    identity = f"package: name='{PREVIEW_PACKAGE}' versionCode='{code}' versionName='{name}'"
    require(badging.startswith(identity) and "application-debuggable" not in badging
            and " split=" not in badging, "Unexpected preview identity, debug or split APK")
    require(re.findall(r"^sdkVersion:(.*)$", badging, re.M) == ["'29'"], "Expected Android 10 minimum")
    # The original ARM64 slot keeps its filename and feed fields after alpha.5.
    abis = native.UNIVERSAL if abi == "arm64-v8a" and code > 5 else (abi,)
    native.check_abis(badging, abis)
    if abis == native.UNIVERSAL:
        native.check_extraction(tree)
    labels = re.findall(r"^application-label[^:]*:(.*)$", badging, re.M)
    require(set(labels) == {"'VELOX · Parked Test'"}, "Missing parked test label")
    require(not re.search(r"android\.permission\.(?:INSTALL_PACKAGES|UPDATE_PACKAGES_WITHOUT_USER_ACTION)",
                          badging + tree), "Privileged or unattended preview installation")
    require(("android.permission.REQUEST_INSTALL_PACKAGES" in badging) == (code > 1),
            "Unexpected preview installer permission")
    # HOME may appear in package visibility queries. Only application components can claim the role.
    apps = re.split(r"^\s*E: application\s", tree, flags=re.M)
    require(len(apps) == 2 and "android.intent.category.HOME" not in apps[1]
            and PREVIEW_PACKAGE + ".TEST" in apps[1], "Unexpected preview Home filter")
    return abis


def inspect(apk, name, code, abi):
    require(apk.is_file() and not apk.is_symlink() and 0 < apk.stat().st_size <= 256 << 20, "Invalid APK")
    require(abi in ("arm64-v8a", "x86_64") and preview_version("v" + name)[1] == code, "Invalid build")
    command("zipalign", "-c", "-P", "16", "4", apk)
    abis = check_identity(command("aapt", "dump", "badging", apk),
                          command("aapt", "dump", "xmltree", apk, "AndroidManifest.xml"), name, code, abi)
    native.inspect(apk, abis)
    expected = {**dict.fromkeys(EMPTY_FIELDS, ""), "PARKED_PREVIEW": "true"}
    if code > 1:
        expected["PREVIEW_PUBLIC_KEY_B64"] = PUBLIC_KEY.read_text().strip()
    check_dex(apk, "work.velox.launcher", expected)
    return abis
