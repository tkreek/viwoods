#!/usr/bin/env python3
"""Restore selected APKs and data, translating app IDs after the factory reset."""
import copy
import gzip
import hashlib
import json
import os
from pathlib import Path
from paths import BACKUP, RESTORE_WORK
import re
import shlex
import subprocess
import tarfile

os.umask(0o077)
work = RESTORE_WORK
backup = BACKUP
manifest = json.loads((work / 'restore-manifest.json').read_text())
adb = ['adb', '-s', 'TZ240901YMX00166']
log = (work / 'restore-log.txt').open('a', buffering=1)

def run(args, check=True):
    result = subprocess.run(adb + args, capture_output=True, text=True)
    log.write(' '.join(args) + '\n' + result.stdout + result.stderr + '\n')
    if check and result.returncode:
        raise RuntimeError(result.stdout + result.stderr)
    return result.stdout

def root(script):
    return run(['shell', 'su 0 sh -c ' + shlex.quote('set -e\numask 077\n' + script)])

assert run(['shell', 'getprop sys.boot_completed']).strip() == '1'
assert run(['shell', 'settings get secure user_setup_complete']).strip() == '1'
for package in manifest['saved_apk_packages']:
    source = work / Path(manifest['packages'][package]['apk_path']).relative_to('/data')
    apks = sorted(source.parent.glob('*.apk'))
    assert source in apks and apks, package
    args = ['install-multiple', '-r'] + [str(p) for p in apks]
    result = run(args)
    if 'Success' not in result:
        raise RuntimeError('APK installation did not report success: ' + package + ': ' + result)
    print('Installed ' + package, flush=True)

current = {}
for line in run(['shell', 'pm list packages -U']).splitlines():
    match = re.fullmatch(r'package:(\S+) uid:(\d+)', line.strip())
    if match:
        current[match[1]] = int(match[2])
targets = [p for p in manifest['data_packages'] if p in current]
uid_map = {info['old_uid']: current[p] for p, info in manifest['packages'].items() if p in current}
(work / 'uid-map.json').write_text(json.dumps({'packages': current, 'uid_map': uid_map}, indent=2))
for package in targets:
    run(['shell', 'am force-stop ' + package])

directories = sorted({entry['name'].split('/')[0] + '/0/' + entry['name'].split('/')[2]
                      for entry in manifest['metadata'] if entry['name'].startswith(('user/0/', 'user_de/0/'))
                      and entry['name'].split('/')[2] in targets})
existing = [d for d in directories if subprocess.run(adb + ['shell', 'su 0 test -d /data/' + d],
                                                     capture_output=True).returncode == 0]
# Preserve a small local rollback snapshot of the newly initialized app dirs.
root('tar -czf /data/local/tmp/prerestore-fresh-app-data.tgz -C /data '
     + ' '.join(shlex.quote(d) for d in existing) + ' 2>/data/local/tmp/prerestore-fresh-errors.txt\ntrue')

archive_path = work / 'selected-data.tar.gz'
file_hashes = {}
with tarfile.open(archive_path, 'w:gz', compresslevel=1, format=tarfile.PAX_FORMAT) as output:
    for entry in manifest['metadata']:
        name = entry['name']
        parts = name.split('/')
        private = parts[0] in ('user', 'user_de')
        if private and parts[2] not in targets:
            continue
        member = tarfile.TarInfo(name)
        member.mode, member.mtime = entry['mode'], entry['mtime']
        member.uid, member.gid = entry['uid'], entry['gid']
        if private:
            member.uid = member.gid = current[parts[2]]
        else:
            member.uid = uid_map.get(member.uid, member.uid)
            member.gid = uid_map.get(member.gid, member.gid)
        source = work / name
        if entry['directory']:
            member.type = tarfile.DIRTYPE
            output.addfile(member)
        else:
            member.size = source.stat().st_size
            with source.open('rb') as data:
                output.addfile(member, data)
            if name.startswith('media/0/') or name.startswith(('user/0/com.wisky.read/', 'user/0/com.wisky.notewriter/')):
                with source.open('rb') as data:
                    file_hashes[name] = hashlib.file_digest(data, 'sha256').hexdigest()
print(f'Prepared restore stream: {archive_path.stat().st_size / 1024**3:.2f} GiB compressed.', flush=True)
(work / 'restored-file-hashes.json').write_text(json.dumps(file_hashes, indent=2))
with (work / 'device-checksums.txt').open('w') as output:
    for name, digest in file_hashes.items():
        if '\n' not in name and '\\' not in name:
            output.write(digest + '  /data/' + name + '\n')

for directory in directories:
    # Preserve package-created directory inodes and file-encryption policies.
    root('if [ -d /data/' + directory + ' ]; then find /data/' + directory
         + ' -mindepth 1 -maxdepth 1 -exec rm -rf {} \\;; fi')
remote = 'su 0 sh -c ' + shlex.quote('set -o pipefail; gzip -d | tar -xpf - -C /data 2>/data/local/tmp/inkrestore-errors.txt')
with archive_path.open('rb') as source:
    proc = subprocess.Popen(adb + ['shell', '-T', remote], stdin=subprocess.PIPE,
                            stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    total = 0
    while chunk := source.read(4 * 1024 * 1024):
        proc.stdin.write(chunk)
        total += len(chunk)
        if total % (256 * 1024 * 1024) < len(chunk):
            print(f'Restored stream {total / 1024**3:.2f} GiB', flush=True)
    proc.stdin.close()
    stdout = proc.stdout.read()
    stderr = proc.stderr.read()
    status = proc.wait()
    log.write(stdout.decode(errors='replace') + stderr.decode(errors='replace'))
    if status:
        raise RuntimeError('Data extraction failed')
errors = root('cat /data/local/tmp/inkrestore-errors.txt')
if errors.strip():
    raise RuntimeError('Device tar reported: ' + errors)
for directory in directories:
    root('restorecon -RF /data/' + directory)
root('restorecon -RF /data/media/0')
# Providers may restart during restore and cache the freshly initialized state.
# Clear those processes after all their files and permissions are in place.
for package in targets:
    run(['shell', 'am force-stop --user 0 ' + package])
print('Files restored and SELinux contexts repaired.', flush=True)

# Reapply only runtime grants previously held by the restored apps.
state = (backup / 'package-state.txt').read_text()
for package in targets:
    match = re.search(r'^  Package \[' + re.escape(package) + r'\].*?(?=^  Package \[|\Z)', state, re.M | re.S)
    if not match:
        continue
    user = re.search(r'^    User 0:.*?(?=^    User \d+:|\Z)', match.group(0), re.M | re.S)
    if not user or 'runtime permissions:' not in user.group(0):
        continue
    runtime = user.group(0).split('runtime permissions:', 1)[1]
    for permission in re.findall(r'^        (android\.permission\.\S+): granted=true', runtime, re.M):
        run(['shell', 'pm grant --user 0 ' + package + ' ' + permission], check=False)
for package in ('com.wisky.schedule', 'com.wisky.memo', 'com.wisky.meeting'):
    run(['shell', 'pm uninstall -k --user 0 ' + package])
run(['shell', 'pm disable-user --user 0 com.google.android.apps.wellbeing'])
run(['shell', 'cmd package set-home-activity local.inkhome/.HomeActivity'])
(work / 'RESTORED.txt').write_text('Selected app/private/shared data restored; ownership remapped and restorecon run.\n')
print('RESTORE COMPLETE. Library/content verification still required.', flush=True)
