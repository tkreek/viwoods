"""Shared host-side paths for the Viwoods monorepo."""
import os
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
READER_DATA = Path(os.environ.get('VIWOODS_RE', ROOT / 'local/reader')).expanduser()
BACKUP = READER_DATA / 'backups/pre-unlock-current'
RESTORE_WORK = READER_DATA / 'restore-work'
