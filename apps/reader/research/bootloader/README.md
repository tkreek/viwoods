# AiPaper bootloader investigation — 2026-11-06

## Executed result

The user subsequently authorized a refreshed backup and the unlock/reset.
Unlock completed successfully on 2026-11-06. Fastboot reported `unlocked: yes`;
Android subsequently reported `ro.boot.flash.locked=0`, verified boot `orange`,
and vbmeta device state `unlocked`. Factory root remains available. The reset
cleared vendor debug access; its previously saved setting was reapplied to
verify Android's state. No Magisk or modified boot image has been installed.
Android then completed startup (`sys.boot_completed=1`, bootanimation stopped)
and reached the vendor's first-run BootGuideActivity. The user confirmed it was up.

Verified replacement backup:
`/home/tkreek/Work/viwoods-reader/backups/pre-unlock-current/`.
It includes a ~5.7 GiB compressed data archive (31,664 members), metadata,
both slots' boot-related partitions, and original security partitions.
Partition hashes match the tablet; all archive contents and the gzip checksum
were read successfully. Four live Unix sockets were omitted by tar. SELinux
labels are not preserved; any app-data restoration must repair ownership and
run restorecon. Keystore-bound logins may require signing in again.

The older reader-only backups were replaced after the new backup passed.
An initial archive using this firmware's broken `tar --selinux` output was
discarded; the replacement used a tested pipeline with stderr redirected on
the device. Do not use `adb exec-out` alone to separate remote stderr.

Runtime quirk: `fastboot flashing get_unlock_ability` returns **16777216**
(0x01000000) when Android's OEM-unlock permission is enabled. This matches LK
reading the final four FRP bytes as a little-endian integer while Android writes
the final byte. The first guarded attempt stopped and rebooted without unlocking;
the second accepted this verified encoding and successfully unlocked. No physical
confirmation was required. See backup `unlock-log.txt` for command output.

The sections below preserve the earlier, pre-unlock investigation.

Scope: research and read-only inspection. No reboot, unlock, permission changes,
partition writes, or flashing were performed.

## Device evidence

- Viwoods AiPaper, firmware 3.15.15, Android 13.
- `ro.board.platform=mt6771`, `ro.hardware=mt8788`.
- `ro.boot.flash.locked=1`, verified boot `green`, vbmeta state `locked`.
- Active slot `_b`; `lk_b` is 1,048,576 bytes.
- `ro.oem_unlock_supported` is absent, `sys.oem_unlock_allowed=0`.
- The last byte of the 1 MiB FRP partition is 0 (OEM unlock permission disabled).
- Android exposes both `oem_lock` and `persistent_data_block` binder services;
  neither implements shell commands. `dumpsys` supplied no useful output.
- SECCFG header: magic 0x4d4d4d4d, version 4, size 0x3c,
  lock state 1, end marker 0x45454545. This matches MTKClient's V4 parser.

Read-only copy of active bootloader: `lk_b.img` (gitignored).
SHA-256: `75395a22a3e7833cdcd02b9d448850c67ca52bec59bcb9179ac58224d8112b6a`.

## Unlock path found in the actual firmware

The binary contains fastboot command names `flashing unlock`, `flashing lock`,
and `flashing get_unlock_ability`. This is stronger evidence than assuming a
Reader/Reader C guide applies to the AiPaper, but runtime success is untested.

Static inspection with LLVM's Thumb disassembler identifies the apparent unlock
handler at file offset 0x3613c. It displays the generic volume-button warning,
then calls the erase routine at 0x35d6c without an intervening key-input loop.
The erase routine references `userdata`, `metadata`, `md_udc`, and `cache`, and
records `unlock_erase` state. The success path then calls 0x6096c with argument
0; that path sets the security lock state to 3 (unlocked).

This is a static-analysis inference, not an executed unlock test. Treat
`fastboot flashing unlock` as immediately destructive: do not count on a physical
confirmation prompt or missing volume buttons to prevent data erasure.

## Proposed sequence, not yet executed

1. Complete and verify backups of notes, books, annotations, shared storage, app
   data, and the stock boot-related images. Existing reader-only backups do not
   establish that the whole tablet is recoverable after a reset.
2. Enable OEM unlocking through Android's Settings/service mechanism. The UI's
   availability on this build has not been checked; changing a global settings
   value alone is not sufficient evidence of permission.
3. Reboot into bootloader fastboot (not userspace fastbootd).
4. Query `fastboot flashing get_unlock_ability`, and confirm it returns 1;
   inspect `fastboot getvar unlocked` / `fastboot getvar is-userspace` as supported.
5. Only with explicit approval for the factory reset, execute
   `fastboot flashing unlock`. Expect immediate erasure based on the code above.
6. Reboot and verify the resulting lock state. Unlocking alone does not install
   Magisk or make the reader bind mount persistent.

If the normal route is blocked, MTKClient documents `python mtk.py da seccfg
unlock`. Our SECCFG format matches its parser, but bootrom/preloader connectivity,
authentication bypass, and crypto compatibility remain untested. Do not treat it
as a verified fallback or write an edited SECCFG by hand.

## Sources

- Android unlock requirements and reset behavior:
  https://source.android.com/docs/core/architecture/bootloader/locking_unlocking
- MTKClient unlock flow:
  https://github.com/bkerler/mtkclient/blob/main/README-USAGE.md
- V4 security configuration parser:
  https://github.com/bkerler/mtkclient/blob/main/mtkclient/Library/Hardware/seccfg.py
- Community Reader guide (different device; page fetch failed in this session):
  https://xdaforums.com/t/guide-unlock-bootloader-root-viwoods-reader-with-magisk.4772639/

The previously found Cuttle walkthrough has inconsistent Android/display details
and does not establish an exact procedure for firmware 3.15.15. Use the device's
own firmware evidence over its generic hardware description.
