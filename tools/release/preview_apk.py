"""Inspect a parked evaluation APK before and after preview signing."""
import re

import native
from release import check_dex, command, preview_version, require


PREVIEW_PACKAGE = "work.velox.launcher.preview"
EMPTY_FIELDS = ("UPDATE_PUBLIC_KEY_B64", "ANDROID_SIGNER_SHA256", "VELOX_API_ORIGIN",
                "VELOX_SITE_ORIGIN", "VELOX_SUPABASE_ORIGIN", "VELOX_SUPABASE_PUBLISHABLE_KEY")


def check_identity(badging, tree, name, code, abi):
    identity = f"package: name='{PREVIEW_PACKAGE}' versionCode='{code}' versionName='{name}'"
    require(badging.startswith(identity) and "application-debuggable" not in badging
            and " split=" not in badging, "Unexpected preview identity, debug or split APK")
    require(re.findall(r"^sdkVersion:(.*)$", badging, re.M) == ["'29'"], "Expected Android 10 minimum")
    require(re.findall(r"^native-code:\s*(.*)$", badging, re.M) == [f"'{abi}'"], "Wrong ABI")
    labels = re.findall(r"^application-label[^:]*:(.*)$", badging, re.M)
    require(set(labels) == {"'VELOX · Parked Test'"}, "Missing parked test label")
    require(not re.search(r"android\.permission\.(?:REQUEST_)?INSTALL_PACKAGES|UPDATE_PACKAGES_WITHOUT_USER_ACTION",
                          badging + tree), "Preview has installer permission")
    # HOME may appear in package visibility queries. Only application components can claim the role.
    apps = re.split(r"^\s*E: application\s", tree, flags=re.M)
    require(len(apps) == 2 and "android.intent.category.HOME" not in apps[1]
            and PREVIEW_PACKAGE + ".TEST" in apps[1], "Unexpected preview Home filter")


def inspect(apk, name, code, abi):
    require(apk.is_file() and not apk.is_symlink() and 0 < apk.stat().st_size <= 256 << 20, "Invalid APK")
    require(abi in ("arm64-v8a", "x86_64") and preview_version("v" + name)[1] == code, "Invalid build")
    command("zipalign", "-c", "-P", "16", "4", apk)
    native.inspect(apk, abi)
    check_identity(command("aapt", "dump", "badging", apk),
                   command("aapt", "dump", "xmltree", apk, "AndroidManifest.xml"), name, code, abi)
    check_dex(apk, "work.velox.launcher", {**dict.fromkeys(EMPTY_FIELDS, ""), "PARKED_PREVIEW": "true"})
