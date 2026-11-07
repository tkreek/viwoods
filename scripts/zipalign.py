#!/usr/bin/env python3
"""Minimal `zipalign -p 4` replacement (Google's zipalign has no aarch64 build).

Stored entries are aligned to 4 bytes, stored .so files to 4096 (page aligned),
by padding the local-header extra field. Usage: zipalign.py in.apk out.apk
"""
import shutil
import sys
import zipfile

src, dst = sys.argv[1:3]
with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w", allowZip64=False) as zout:
    for info in zin.infolist():
        new = zipfile.ZipInfo(info.filename, info.date_time)
        new.compress_type = info.compress_type
        new.external_attr = info.external_attr
        new.create_system = info.create_system
        extra = b""
        if info.compress_type == zipfile.ZIP_STORED:
            align = 4096 if info.filename.endswith(".so") else 4
            header_end = zout.fp.tell() + 30 + len(info.filename.encode())
            pad = (-header_end) % align
            if pad and pad < 4:  # an extra-field record needs at least 4 bytes
                pad += align
            if pad:
                extra = b"\x35\xd9" + (pad - 4).to_bytes(2, "little") + b"\0" * (pad - 4)
        new.extra = extra
        with zin.open(info) as fin, zout.open(new, "w") as fout:
            shutil.copyfileobj(fin, fout, 1 << 20)
