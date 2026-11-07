#!/usr/bin/env python3
"""Stream a root-readable data backup to the host; never flash or unlock."""
import datetime
import gzip
import hashlib
import os
from pathlib import Path
from paths import BACKUP
import subprocess
import shlex
import sys
import tarfile

os.umask(0o077)
adb = ['adb', '-s', 'TZ240901YMX00166']
dest = BACKUP
dest.mkdir(parents=True, exist_ok=True)

def shell(command):
    return subprocess.check_output(adb + ['shell', command])

def save(name, command):
    (dest / name).write_bytes(shell(command))

save('device.txt', 'getprop; df -h /data; dumpsys battery')
save('packages.txt', 'pm list packages -f -U -u; cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME')
save('package-state.txt', 'dumpsys package')
save('settings.txt', 'settings list system; settings list secure; settings list global')
save('partitions.txt', 'su 0 ls -l /dev/block/by-name')
packages = shell('pm list packages -3').decode().splitlines()
packages += shell('pm list packages | grep com.wisky').decode().splitlines()
for entry in packages:
    package = entry.removeprefix('package:').strip()
    if package and all(c.isalnum() or c in '._' for c in package):
        shell('am force-stop ' + package)
print('Apps stopped; saving stock boot and security partitions.', flush=True)
parts = ['boot_a', 'boot_b', 'init_boot_a', 'init_boot_b', 'vendor_boot_a', 'vendor_boot_b', 'lk_a', 'lk_b', 'vbmeta_a', 'vbmeta_b', 'vbmeta_system_a', 'vbmeta_system_b', 'vbmeta_vendor_a', 'vbmeta_vendor_b', 'seccfg', 'frp', 'para', 'nvram', 'nvdata', 'nvcfg', 'protect1', 'protect2']
if '--data-only' in sys.argv:
    if not all((dest / 'partitions' / (p + '.img')).is_file() for p in ['boot_a', 'boot_b', 'lk_b', 'frp', 'seccfg']):
        raise RuntimeError('Previously verified partition backups missing')
    parts = []
partdir = dest / 'partitions'
partdir.mkdir(exist_ok=True)
for name in parts:
    path = '/dev/block/by-name/' + name
    if subprocess.run(adb + ['shell', 'su 0 test -e ' + path], capture_output=True).returncode:
        continue
    target = partdir / (name + '.img')
    temporary = target.with_suffix('.img.partial')
    with temporary.open('wb') as out:
        subprocess.run(adb + ['exec-out', 'su', '0', 'cat', path], stdout=out, check=True)
    expected = shell('su 0 sha256sum ' + path).decode().split()[0]
    actual = hashlib.file_digest(temporary.open('rb'), 'sha256').hexdigest()
    if expected != actual:
        raise RuntimeError('Partition hash mismatch: ' + name)
    temporary.replace(target)
    print('Verified partition ' + name, flush=True)

# /data/data is an alias of /data/user/0; include the latter exactly once.
candidates = ['user', 'user_de', 'media', 'app', 'system', 'system_ce', 'system_de', 'misc', 'misc_ce', 'misc_de', 'vendor', 'vendor_ce', 'vendor_de', 'property', 'local', 'fonts', 'adb', 'backup', 'drm', 'mediadrm', 'gf_data', 'unencrypted', 'ss']
present = shell('su 0 ls /data').decode().splitlines()
paths = [p for p in candidates if p in present]
remote_script = ('set -o pipefail; tar -cf - -C /data ' + ' '.join(paths)
                 + ' 2>/data/local/tmp/preunlock-tar-stderr.txt | gzip -1')
remote = 'su 0 sh -c ' + shlex.quote(remote_script)
archive = dest / 'data.tar.gz.partial'
print('Streaming app data, installed APKs, notes, books and shared storage.', flush=True)
with (dest / 'tar-stderr.txt').open('wb') as err:
    proc = subprocess.Popen(adb + ['exec-out', remote], stdout=subprocess.PIPE, stderr=err)
    total = 0
    with archive.open('wb') as out:
        while chunk := proc.stdout.read(4 * 1024 * 1024):
            out.write(chunk)
            total += len(chunk)
            if total % (256 * 1024 * 1024) < len(chunk):
                print(f'Streamed {total / 1024**3:.2f} GiB compressed', flush=True)
    status = proc.wait()
save('remote-tar-stderr.txt', 'su 0 cat /data/local/tmp/preunlock-tar-stderr.txt')
if status:
    raise RuntimeError(f'Remote tar failed ({status}); inspect tar-stderr.txt')
print('Verifying every archive member and gzip checksum.', flush=True)
count = 0
seen = set()
with tarfile.open(archive, 'r|gz') as tar:
    with (dest / 'archive-members.txt').open('w') as listing:
        for member in tar:
            listing.write(member.name + '\n')
            seen.add(member.name.rstrip('/'))
            if member.isfile():
                source = tar.extractfile(member)
                while source.read(4 * 1024 * 1024):
                    pass
            count += 1
required = {'user/0/com.wisky.read', 'media/0', 'app', 'system/packages.xml'}
if count < 1000 or not required.issubset(seen):
    raise RuntimeError(f'Incomplete archive: {count} members; missing {required - seen}')
# Read to the physical gzip EOF as an additional integrity check.
with gzip.open(archive, 'rb') as source:
    while source.read(8 * 1024 * 1024):
        pass
archive.replace(dest / 'data.tar.gz')
with (dest / 'SHA256SUMS').open('w') as hashes:
    for path in sorted(dest.rglob('*')):
        if path.is_file() and path.name not in ('SHA256SUMS', 'VERIFIED.txt'):
            with path.open('rb') as source:
                digest = hashlib.file_digest(source, 'sha256').hexdigest()
            hashes.write(f'{digest}  {path.relative_to(dest)}\n')
(dest / 'VERIFIED.txt').write_text(f'Completed {datetime.datetime.now().isoformat()}\n{count} archive members\nPartition hashes match device; archive fully read and gzip integrity verified.\n')
print(f'BACKUP VERIFIED: {dest} ({count} members)', flush=True)
