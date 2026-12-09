#!/usr/bin/env python3
"""Read-only syntax and layout checks; never contact the tablet."""
import ast
from pathlib import Path
import subprocess

root = Path(__file__).resolve().parents[1]
files = subprocess.check_output(['git', 'ls-files', '-co', '--exclude-standard', '-z'], cwd=root).decode().split('\0')
checked = 0
for name in sorted(set(files)):
    path = root / name
    if not name or not path.is_file():
        continue
    if path.suffix == '.py':
        ast.parse(path.read_text(), filename=name)
        checked += 1
    elif path.suffix == '.sh':
        subprocess.run(['bash', '-n', str(path)], check=True)
        checked += 1
for name in ['apps/home/AndroidManifest.xml', 'apps/reader/patches/0001-highlighting.patch',
             'apps/inkdraw/web/package.json', 'apps/books/android/AndroidManifest.xml', 'apps/reader/persistent-reader/service.sh']:
    assert (root / name).is_file(), name
assert subprocess.run(['git', 'check-ignore', '-q', 'local/reader/keys/readlab.jks'], cwd=root).returncode == 0
print(f'Passed syntax checks for {checked} scripts and verified app layout/private-data ignore rules.')
