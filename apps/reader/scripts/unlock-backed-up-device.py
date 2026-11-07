#!/usr/bin/env python3
"""Perform the user-authorized, potentially data-erasing bootloader unlock."""
from pathlib import Path
from paths import BACKUP
import re
import subprocess
import time

serial = 'TZ240901YMX00166'
backup = BACKUP
if not (backup / 'VERIFIED.txt').is_file():
    raise SystemExit('Refusing unlock: backup verification marker missing')
log = (backup / 'unlock-log.txt').open('a', buffering=1)

def run(argv, timeout=30, check=True):
    result = subprocess.run(argv, text=True, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, timeout=timeout)
    print(result.stdout, end='', flush=True)
    log.write(' '.join(argv) + '\n' + result.stdout + '\n')
    if check and result.returncode:
        raise RuntimeError(f'Command failed with status {result.returncode}')
    return result.stdout

adb = ['adb', '-s', serial]
fastboot = ['fastboot', '-s', serial]
if run(adb + ['shell', 'getprop ro.build.display.id']).strip() != '3.15.15':
    raise SystemExit('Unexpected firmware; stopping')
response = run(adb + ['shell', 'su 0 service call oem_lock 4 i32 1'])
if 'Exception' in response or 'Parcel(00000000' not in response:
    raise SystemExit('Android refused the OEM unlocking setting')
response = run(adb + ['shell', 'su 0 service call oem_lock 5'])
if '00000000 00000001' not in response:
    raise SystemExit('OEM unlocking did not become enabled')
flag = run(adb + ['shell', 'su 0 sh -c "tail -c 1 /dev/block/by-name/frp | od -An -tu1"'])
if flag.strip() != '1':
    raise SystemExit('Persistent OEM-unlock flag did not become 1')
run(adb + ['reboot', 'bootloader'])
in_bootloader = False
try:
    for _ in range(45):
        devices = subprocess.check_output(['fastboot', 'devices'], text=True)
        if any(line.split() and line.split()[0] == serial for line in devices.splitlines()):
            in_bootloader = True
            break
        time.sleep(1)
    if not in_bootloader:
        raise RuntimeError('Expected tablet not detected in fastboot')
    mode = run(fastboot + ['getvar', 'is-userspace'], check=False)
    if re.search(r'is-userspace:\s*yes', mode):
        raise RuntimeError('Unexpected userspace fastbootd; refusing unlock')
    run(fastboot + ['getvar', 'unlocked'], check=False)
    ability = run(fastboot + ['flashing', 'get_unlock_ability'])
    match = re.search(r'unlock_ability\s*[:=]\s*(\d+)\b', ability)
    # This LK reads the final four FRP bytes as little-endian uint32; Android
    # writes its boolean into the final byte, so enabled is 0x01000000.
    # The persistent byte and Android's boolean were independently checked above.
    if not match or int(match.group(1)) not in (1, 0x01000000):
        raise RuntimeError('Bootloader did not grant unlock ability')
    print('Verified backup and unlock permission. Executing authorized unlock/reset.', flush=True)
    run(fastboot + ['flashing', 'unlock'], timeout=120)
    run(fastboot + ['getvar', 'unlocked'], check=False)
finally:
    if in_bootloader:
        run(fastboot + ['reboot'], check=False)
        print('Tablet reboot requested. Android lock state still needs verification.', flush=True)
