"""filelist.py <VibeBox-Windows.zip> <VibeBox-Windows.json>

Writes the list of files inside the Windows archive: size, SHA-256 and the place of the packed bytes. The program compares
it with its own files and downloads only the changed ones. Publish it together with the archive it was made from.
"""
import hashlib
import json
import struct
import sys
import zipfile

source, target = sys.argv[1:3]
with open(source, "rb") as raw:
    archive = hashlib.file_digest(raw, "sha256").hexdigest()
    files = []
    with zipfile.ZipFile(source) as content:
        for entry in content.infolist():
            if entry.is_dir():
                continue
            if entry.compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED) or entry.flag_bits & 1:
                sys.exit(f"cannot describe {entry.filename}")
            raw.seek(entry.header_offset)
            header = raw.read(30)
            assert header[:4] == b"PK\x03\x04", entry.filename
            name, extra = struct.unpack("<HH", header[26:30])
            with content.open(entry) as data:
                digest = hashlib.file_digest(data, "sha256").hexdigest()
            files.append(
                {
                    "path": entry.filename,
                    "size": entry.file_size,
                    "sha256": digest,
                    "offset": entry.header_offset + 30 + name + extra,
                    "packed": entry.compress_size,
                    "deflated": entry.compress_type == zipfile.ZIP_DEFLATED,
                }
            )
with open(target, "w", encoding="utf-8", newline="\n") as output:
    json.dump({"archive": archive, "files": files}, output, ensure_ascii=False, separators=(",", ":"))
print(f"{len(files)} files, {sum(f['packed'] for f in files)} packed bytes")
