#!/usr/bin/env python3
"""Turn a decoded Wread tree into an isolated side-by-side clone.

Usage: clone.py <decoded-apktool-dir>

The clone must never touch the stock app's data, providers, or cloud account:
- new package name, unique provider authorities and custom permissions
- no INTERNET (no cloud sync), no MANAGE_EXTERNAL_STORAGE (falls back to its
  own app-private storage), no access to the system login-info provider
- no VIEW / login-state intent filters, so it never intercepts system intents
"""
import pathlib
import re
import shutil
import sys

STOCK = "com.wisky.read"
CLONE = "com.wisky.readlab"
SUFFIX = ".readlab"
LABEL = "Wread Lab"

root = pathlib.Path(sys.argv[1])
manifest_path = root / "AndroidManifest.xml"
m = manifest_path.read_text()

# --- authorities ------------------------------------------------------------
authorities = set()


def _auth(match):
    parts = match.group(1).split(";")
    authorities.update(parts)
    return 'android:authorities="' + ";".join(p + SUFFIX for p in parts) + '"'


m = re.sub(r'android:authorities="([^"]*)"', _auth, m)

# --- custom permissions and the app's own actions ---------------------------
own_permissions = re.findall(r'<permission [^>]*android:name="([^"]*)"', m)
own_actions = [
    "com.wisky.read.service.action.INoteMigrationService",
    "com.wisky.read.service.action.ISelfCloudSyncService",
    "com.wisky.read.service.action.READER_SERVICE",
    "com.wisky.read.messenger",
]
renames = {p: p.replace(STOCK, CLONE, 1) for p in own_permissions + own_actions}
for old, new in renames.items():
    m = m.replace(f'"{old}"', f'"{new}"')

m = m.replace(f'package="{STOCK}"', f'package="{CLONE}"', 1)

for perm in ("android.permission.INTERNET", "android.permission.MANAGE_EXTERNAL_STORAGE"):
    m, n = re.subn(rf'\s*<uses-permission android:name="{re.escape(perm)}"\s*/>', "", m)
    assert n == 1, perm


def drop_filters(component):
    global m
    pat = re.compile(
        rf'(<(activity|receiver|service)\s[^>]*android:name="{re.escape(component)}"[^>]*>)(.*?)(</\2>)',
        re.S,
    )
    m, n = pat.subn(lambda x: x.group(1) + re.sub(r"<intent-filter.*?</intent-filter>", "", x.group(3), flags=re.S) + x.group(4), m)
    assert n == 1, component


drop_filters("com.wisky.moduleread.activity.LocalBookOpenActivity")
drop_filters("com.wisky.modulebookshelf.async.UserReceiver")

# A stub provider answering every login/server query with an empty cursor.
m = m.replace(
    "</application>",
    '<provider android:name="com.wisky.readlab.LoggedOutUserProvider" android:exported="false" '
    'android:authorities="com.wisky.readlab.loggedout.UserInfoContentProvider;'
    'com.wisky.readlab.loggedout.ChangeServerContentProvider"/></application>',
    1,
)
shutil.copytree(pathlib.Path(__file__).resolve().parent.parent / "clone-smali", root / "smali_classes4", dirs_exist_ok=True)

m = re.sub(r'(<application\b[^>]*?)android:label="[^"]*"', rf'\1android:label="{LABEL}"', m, count=1)
manifest_path.write_text(m)

# --- smali string rewrites ----------------------------------------------------
# Exact quoted literals, plus "content://<authority>..." URIs.
literal = {f'"{a}"': f'"{a}{SUFFIX}"' for a in authorities}
literal.update({f'"{o}"': f'"{n}"' for o, n in renames.items()})
uri_prefix = {f'"content://{a}': f'"content://{a}{SUFFIX}' for a in authorities}
# System-wide account providers: point them at nothing so the clone is logged out.
uri_prefix['"content://com.wisky.moduleuser.'] = '"content://com.wisky.readlab.loggedout.'

# Places where "com.wisky.read" means "this app" (e-ink mode, launcher refresh).
self_pkg_files = [
    "com/foobnix/widget/image/BasePageImageView.smali",
    "com/foobnix/widget/image/BasePageImageView$ScaleListener.smali",
    "com/wisky/read/BuildConfig.smali",
    "com/wisky/moduleread/activity/ReaderMainActivityEx.smali",
    "com/wisky/moduleread/manager/BookConfigManager$setPageRecord$1.smali",
    "com/wisky/modulebookshelf/async/UserReceiver.smali",
    "com/wisky/modulebookshelf/async/MergeService$closeMergeTasks$1.smali",
    "com/wisky/modulebookshelf/async/MergeService$retryMergeTasks$newJob$1.smali",
]

uri_re = re.compile("|".join(re.escape(k) for k in sorted(uri_prefix, key=len, reverse=True)))
lit_re = re.compile("|".join(re.escape(k) for k in sorted(literal, key=len, reverse=True)))
changed = 0
for smali_dir in sorted(root.glob("smali*")):
    for f in smali_dir.rglob("*.smali"):
        rel = f.relative_to(smali_dir).as_posix()
        t = f.read_text(encoding="utf-8", errors="surrogateescape")
        if "content://" not in t and "com.wisky" not in t:
            continue
        orig = t
        t = uri_re.sub(lambda x: uri_prefix[x.group(0)], t)
        t = lit_re.sub(lambda x: literal[x.group(0)], t)
        if rel in self_pkg_files:
            t = t.replace(f'"{STOCK}"', f'"{CLONE}"')
        if t != orig:
            f.write_text(t, encoding="utf-8", errors="surrogateescape")
            changed += 1

# Startup gates demand all-files access, which the clone deliberately lacks.
# Only these gates are bypassed; MyFileUtils still sees no access and keeps
# everything in the clone's private storage.
gate_re = re.compile(r"invoke-static \{\}, Landroid/os/Environment;->isExternalStorageManager\(\)Z\s+move-result ([vp]\d+)")
for f in list(root.glob("smali*/com/wisky/modulebookshelf/activity/BookShelfActivity.smali")) + list(
    root.glob("smali*/com/wisky/myapplication/StartActivity.smali")
):
    t, n = gate_re.subn(r"const/4 \1, 0x1", f.read_text())
    assert n >= 1, f
    f.write_text(t)

print(f"clone: package {CLONE}, {len(authorities)} authorities, {len(renames)} names renamed, {changed} smali files rewritten")
