#!/usr/bin/env python3
"""Checks downloaded/extracted files against the sha256 list of a fixture.

Usage:
  verify_download.py <NAME.sha256 | NAME.nzb | NAME.expected.json> <directory>

Files are matched by base name anywhere below <directory> (extraction may create subfolders).
Exit code 0 when every listed file is present with the right sha256, 1 otherwise.
Extra files in the directory are reported but do not fail the check.
"""

from __future__ import annotations

import hashlib
import sys
from pathlib import Path


def sha256(path: Path) -> str:
  h = hashlib.sha256()
  with path.open("rb") as f:
    for chunk in iter(lambda: f.read(1 << 20), b""):
      h.update(chunk)
  return h.hexdigest()


def sha_file_for(path: Path) -> Path:
  if path.suffix == ".sha256":
    return path
  stem = path.name.removesuffix(".expected.json").removesuffix(".nzb")
  return path.with_name(stem + ".sha256")


def verify(sha_list: Path, directory: Path) -> tuple[bool, list[str]]:
  expected = {}
  for line in sha_file_for(Path(sha_list)).read_text().splitlines():
    if line.strip():
      digest, name = line.split(None, 1)
      expected[name.strip().lstrip("*")] = digest.lower()
  found: dict[str, list[Path]] = {}
  for p in Path(directory).rglob("*"):
    if p.is_file():
      found.setdefault(p.name, []).append(p)
  ok = True
  report = []
  for name, digest in sorted(expected.items()):
    candidates = found.get(name, [])
    if not candidates:
      ok = False
      report.append(f"MISSING   {name}")
      continue
    if any(sha256(c) == digest for c in candidates):
      report.append(f"OK        {name}")
    else:
      ok = False
      report.append(f"MISMATCH  {name}")
  extra = sorted(set(found) - set(expected))
  for name in extra:
    report.append(f"EXTRA     {name}")
  return ok, report


def main():
  if len(sys.argv) != 3:
    sys.exit(__doc__)
  ok, report = verify(Path(sys.argv[1]), Path(sys.argv[2]))
  print("\n".join(report))
  print("RESULT: " + ("OK" if ok else "FAILED"))
  sys.exit(0 if ok else 1)


if __name__ == "__main__":
  main()
