#!/usr/bin/env python3
"""Stage the late-start Magisk module; never put a resigned APK in a boot scan."""
from pathlib import Path
import hashlib
import shlex
import shutil
import subprocess

repo = Path(__file__).resolve().parents[1]
source = repo / 'build/wread-patched.apk'
stage = repo / 'build/reader-module'
stage.mkdir(exist_ok=True)
for name in ['module.prop', 'service.sh', 'skip_mount']:
    shutil.copyfile(repo / 'persistent-reader' / name, stage / name)
digest = hashlib.sha256(source.read_bytes()).hexdigest()
target = '/product/app/Wread_SE03_2.10.12.53_20260905_21-41-28/Wread_SE03_2.10.12.53_20260905_21-41-28.apk'
(stage / 'reader.conf').write_text(
    'SOURCE=/data/local/readlab/wread-patched.apk\n'
    + 'TARGET=' + target + '\n'
    + 'STOCK_SHA256=be4c94287299a32dcb8d803919cd83bc8f2ab5a0eabd0c1e9ce53949dae2327b\n'
    + 'PATCHED_SHA256=' + digest + '\n')
adb = ['adb', '-s', 'TZ240901YMX00166']
# A leftover staging directory would make `adb push` nest the new one inside it.
subprocess.run(adb + ['shell', 'rm -rf /data/local/tmp/inkreader-module'], check=True)
subprocess.run(adb + ['push', str(source), '/data/local/tmp/inkreader-patched.apk'], check=True)
subprocess.run(adb + ['push', str(stage), '/data/local/tmp/inkreader-module'], check=True)
script = '''set -e
mkdir -p /data/local/readlab /data/adb/modules/inkreader
cp /data/local/tmp/inkreader-patched.apk /data/local/readlab/wread-patched.apk.new
chmod 644 /data/local/readlab/wread-patched.apk.new
chcon u:object_r:system_file:s0 /data/local/readlab/wread-patched.apk.new
mv /data/local/readlab/wread-patched.apk.new /data/local/readlab/wread-patched.apk
rm -rf /data/adb/modules/inkreader/reader-module
cp -a /data/local/tmp/inkreader-module/. /data/adb/modules/inkreader/
rm -rf /data/local/tmp/inkreader-module /data/local/tmp/inkreader-patched.apk
chown -R 0:0 /data/adb/modules/inkreader /data/local/readlab
chmod 755 /data/local/readlab /data/adb/modules/inkreader
chmod 644 /data/local/readlab/wread-patched.apk /data/adb/modules/inkreader/*
chmod 755 /data/adb/modules/inkreader/service.sh
restorecon -RF /data/adb/modules/inkreader
chcon u:object_r:system_file:s0 /data/local/readlab/wread-patched.apk
sha256sum /data/local/readlab/wread-patched.apk
sed -n 's/^PATCHED_SHA256=//p' /data/adb/modules/inkreader/reader.conf
'''
has_magisk = subprocess.run(adb + ['shell', 'command -v magisk'], capture_output=True).returncode == 0
root_command = ('su -c ' if has_magisk else 'su 0 sh -c ') + shlex.quote(script)
result = subprocess.check_output(adb + ['shell', root_command], text=True)
print(result)
apk_sha, conf_sha = result.split()[-3], result.split()[-1]
assert apk_sha == digest and conf_sha == digest, (apk_sha, conf_sha, digest)
print('Reader module staged for the next Magisk boot.')
