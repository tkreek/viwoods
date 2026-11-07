#!/usr/bin/env python3
"""Extract selected data/APKs safely; do not restore Android system credentials."""
import json
import os
from pathlib import Path, PurePosixPath
from paths import BACKUP, RESTORE_WORK
import shutil
import sqlite3
import tarfile

os.umask(0o077)
backup = BACKUP
work = RESTORE_WORK
work.mkdir(exist_ok=True)
packages = {}
for line in (backup / 'packages.txt').read_text().splitlines():
    if not line.startswith('package:') or ' uid:' not in line:
        continue
    pair, uid = line.rsplit(' uid:', 1)
    path, package = pair[len('package:'):].rsplit('=', 1)
    packages[package] = {'old_uid': int(uid), 'apk_path': path}
saved = {p for p, info in packages.items() if info['apk_path'].startswith('/data/app/')}
platform = {'com.google.android.gms', 'com.android.vending', 'com.google.android.apps.restore',
            'com.google.android.apps.wellbeing', 'com.google.android.inputmethod.pinyin',
            'com.google.android.contactkeys', 'com.google.android.verifier'}
data_packages = (saved - platform) | {p for p in packages if p.startswith(('com.wisky.', 'com.viwoods.'))}
metadata = []
files = 0
total = 0
with tarfile.open(backup / 'data.tar.gz', 'r|gz') as archive:
    for member in archive:
        parts = PurePosixPath(member.name).parts
        if not parts or '..' in parts or member.name.startswith('/'):
            raise RuntimeError('Unsafe archive path')
        app_data = (len(parts) >= 3 and parts[0] in ('user', 'user_de')
                    and parts[1] == '0' and parts[2] in data_packages
                    and not any(p in ('cache', 'code_cache') for p in parts[3:]))
        media = len(parts) >= 2 and parts[:2] == ('media', '0')
        apk = parts[0] == 'app' and member.name.endswith('.apk')
        if not (app_data or media or apk) or not (member.isdir() or member.isfile()):
            continue
        destination = work / member.name
        if member.isdir():
            destination.mkdir(parents=True, exist_ok=True)
        else:
            destination.parent.mkdir(parents=True, exist_ok=True)
            source = archive.extractfile(member)
            with destination.open('wb') as output:
                shutil.copyfileobj(source, output, 4 * 1024 * 1024)
            files += 1
            total += member.size
        if app_data or media:
            metadata.append({'name': member.name, 'mode': member.mode, 'uid': member.uid,
                             'gid': member.gid, 'mtime': member.mtime, 'directory': member.isdir()})
        if files and files % 1000 == 0 and not member.isdir():
            print(f'Extracted {files} files, {total / 1024**3:.2f} GiB', flush=True)
(work / 'restore-manifest.json').write_text(json.dumps({'packages': packages,
    'saved_apk_packages': sorted(saved), 'data_packages': sorted(data_packages),
    'metadata': metadata}, indent=2))
db_report = []
for package in ('com.wisky.notewriter', 'com.wisky.read'):
    directory = work / 'user/0' / package / 'databases'
    if directory.exists():
        for db in sorted(directory.iterdir()):
            if not db.is_file() or db.name.endswith(('-wal', '-shm', '-journal')):
                continue
            with db.open('rb') as source:
                if source.read(16) != b'SQLite format 3\x00':
                    continue
            connection = sqlite3.connect(f'file:{db}?mode=ro', uri=True)
            status = connection.execute('PRAGMA quick_check').fetchall()
            tables = connection.execute("SELECT name FROM sqlite_master WHERE type='table'").fetchall()
            counts = {table: connection.execute('SELECT count(*) FROM "' + table.replace('"', '""') + '"').fetchone()[0]
                      for (table,) in tables}
            connection.close()
            db_report.append({'database': str(db.relative_to(work)), 'quick_check': status, 'counts': counts})
(work / 'database-baseline.json').write_text(json.dumps(db_report, indent=2))
print(f'Restore prepared: {files} files, {total / 1024**3:.2f} GiB; {len(db_report)} SQLite databases checked.', flush=True)
