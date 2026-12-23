#!/usr/bin/env python3
"""Creates an NZB+ test job: content -> (rar5 | zip | plain) -> par2 -> yEnc articles + .nzb.

Output for --name NAME in --out DIR:
  DIR/NAME/NAME.nzb             the nzb to load in the app
  DIR/NAME/NAME.sha256          sha256 of the original content files (sha256sum format)
  DIR/NAME/NAME.expected.json   expected outcome, password, posted files, missing articles
  STORE/<message-id>            one raw article per message-id (served by nntp-server/server.py)

External tools: `rar` (RAR5 archives) and `par2` (par2cmdline). Everything else is stdlib.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import random
import shutil
import subprocess
import sys
import time
import zipfile
import zlib
from email.utils import formatdate
from pathlib import Path
from xml.sax.saxutils import escape

sys.path.insert(0, str(Path(__file__).resolve().parent))
from yenc import encode_part  # noqa: E402

HERE = Path(__file__).resolve().parent
DEFAULT_OUT = HERE / "out"
DEFAULT_STORE = DEFAULT_OUT / "store"
POSTER = "NZB+ Tester <tester@nzbplus.test>"
DOMAIN = "nzbplus.test"


def parse_size(s: str) -> int:
  s = s.strip().upper().removesuffix("B")
  mult = {"K": 1024, "M": 1024**2, "G": 1024**3}
  if s and s[-1] in mult:
    return int(float(s[:-1]) * mult[s[-1]])
  return int(s)


def sha256(path: Path) -> str:
  h = hashlib.sha256()
  with path.open("rb") as f:
    for chunk in iter(lambda: f.read(1 << 20), b""):
      h.update(chunk)
  return h.hexdigest()


def run(cmd: list[str], cwd: Path):
  res = subprocess.run(cmd, cwd=cwd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
  if res.returncode != 0:
    sys.exit(f"command failed ({res.returncode}): {' '.join(cmd)}\n{res.stdout[-2000:]}")


def need(tool: str):
  if not shutil.which(tool):
    sys.exit(f"'{tool}' not found in PATH (see tools/README.md)")


def make_content(dst: Path, name: str, files: int, total: int, rng: random.Random) -> list[Path]:
  dst.mkdir(parents=True)
  # Unequal sizes so files do not line up with par2 blocks or article boundaries.
  weights = [rng.uniform(0.6, 1.4) for _ in range(files)]
  sizes = [int(total * w / sum(weights)) for w in weights]
  sizes[-1] += total - sum(sizes)
  exts = [".mkv", ".nfo", ".srt", ".bin", ".dat"]
  paths = []
  for i, size in enumerate(sizes):
    ext = exts[i % len(exts)] if files > 1 else ".mkv"
    p = dst / f"{name}.{i + 1:02d}{ext}" if files > 1 else dst / f"{name}{ext}"
    with p.open("wb") as f:
      left = size
      while left:
        n = min(left, 1 << 20)
        f.write(rng.randbytes(n))
        left -= n
    paths.append(p)
  return paths


def make_post_files(args, content: list[Path], post: Path) -> list[Path]:
  post.mkdir(parents=True)
  if args.archive == "rar5":
    need("rar")
    cmd = ["rar", "a", "-ma5", "-m0", "-ep1", "-idq", "-y", f"-v{args.volume_size}"]
    if args.password:
      cmd.append(f"-hp{args.password}")
    cmd += [str(post / f"{args.name}.rar")] + [str(p) for p in content]
    run(cmd, post)
  elif args.archive == "zip":
    if args.password:
      sys.exit("zip with password is not supported (stdlib zipfile cannot encrypt)")
    with zipfile.ZipFile(post / f"{args.name}.zip", "w", zipfile.ZIP_STORED) as z:
      for p in content:
        z.write(p, p.name)
  else:
    for p in content:
      shutil.copy2(p, post / p.name)
  data_files = sorted(post.iterdir())
  if args.par2 is not None:
    need("par2")
    cmd = ["par2", "create", "-q", "-q", f"-r{args.par2}"]
    if args.par2 == 0:
      cmd = ["par2", "create", "-q", "-q", "-c0"]
    cmd += ["-a", f"{args.name}.par2", "--"] + [p.name for p in data_files]
    run(cmd, post)
  pars = sorted(p for p in post.iterdir() if p.suffix == ".par2")
  # Posting order like real posts: data files first, then the small index, then the volumes.
  index = [p for p in pars if p.name == f"{args.name}.par2"]
  vols = [p for p in pars if p not in index]
  return data_files + index + vols


def build(args) -> dict:
  rng = random.Random(args.seed if args.seed is not None else args.name)
  out = Path(args.out).resolve() / args.name
  store = Path(args.store).resolve()
  store.mkdir(parents=True, exist_ok=True)
  if out.exists():
    shutil.rmtree(out)
  work = out / "work"
  content = make_content(work / "content", args.name, args.files, parse_size(args.size), rng)
  content_sha = {p.name: sha256(p) for p in content}
  posted = make_post_files(args, content, work / "post")

  article_size = parse_size(args.article_size)
  date = int(time.time())
  nfiles = len(posted)
  entries = []  # (file entry for nzb, list of (msgid, article bytes, is_data))
  for idx, path in enumerate(posted, start=1):
    data = path.read_bytes()
    file_crc = zlib.crc32(data)
    total = max(1, -(-len(data) // article_size))
    segs = []
    for part in range(1, total + 1):
      begin = (part - 1) * article_size
      chunk = data[begin : begin + article_size]
      body = encode_part(
        chunk, name=path.name, part=part, total=total, file_size=len(data), begin=begin,
        file_crc=file_crc,
      )
      msgid = f"{rng.getrandbits(96):024x}.{args.name}.{idx}.{part}@{DOMAIN}"
      subject = f'[{idx}/{nfiles}] - "{path.name}" yEnc ({part}/{total})'
      nlines = body.count(b"\r\n")
      headers = (
        f"Path: nzbplus!not-for-mail\r\n"
        f"From: {POSTER}\r\n"
        f"Newsgroups: {args.group}\r\n"
        f"Subject: {subject}\r\n"
        f"Message-ID: <{msgid}>\r\n"
        f"Date: {formatdate(date, usegmt=True)}\r\n"
        f"Lines: {nlines}\r\n"
        f"X-Newsposter: NZB+ make_fixture.py\r\n"
      ).encode()
      segs.append((part, msgid, headers + b"\r\n" + body, len(body)))
    entries.append({
      "name": path.name,
      "subject": f'[{idx}/{nfiles}] - "{path.name}" yEnc (1/{total})',
      "size": len(data),
      "sha256": hashlib.sha256(data).hexdigest(),
      "crc32": f"{file_crc:08x}",
      "par2": path.suffix == ".par2",
      "segments": segs,
    })

  # Damage: leave N articles of data files out of the store, spread over the data files.
  missing: list[str] = []
  if args.damage:
    candidates = [(e, s) for e in entries if not e["par2"] for s in e["segments"]]
    step = max(1, len(candidates) // args.damage)
    picks = [candidates[(i * step + step // 2) % len(candidates)] for i in range(args.damage)]
    missing = [s[1] for _, s in picks]

  for e in entries:
    for _, msgid, article, _ in e["segments"]:
      if msgid not in missing:
        (store / msgid).write_bytes(article)

  nzb_path = out / f"{args.name}.nzb"
  write_nzb(nzb_path, args, entries, date)
  (out / f"{args.name}.sha256").write_text(
    "".join(f"{h}  {n}\n" for n, h in sorted(content_sha.items()))
  )
  if missing:
    (out / f"{args.name}.missing").write_text("".join(f"{m}\n" for m in missing))

  expected = {
    "name": args.name,
    "nzb": str(nzb_path),
    "expect": args.expect,
    "description": args.description,
    "archive": args.archive,
    "password": args.password,
    "par2_percent": args.par2,
    "content": content_sha,
    "posted": {e["name"]: {"size": e["size"], "sha256": e["sha256"], "crc32": e["crc32"],
                           "articles": len(e["segments"])} for e in entries},
    "articles": sum(len(e["segments"]) for e in entries),
    "missing": missing,
  }
  (out / f"{args.name}.expected.json").write_text(json.dumps(expected, indent=2) + "\n")
  if args.keep_work:
    print(f"work files kept in {work}")
  else:
    shutil.rmtree(work)
  return expected


def attr(value: str) -> str:
  return '"' + escape(value, {'"': "&quot;"}) + '"'


def write_nzb(path: Path, args, entries, date: int):
  lines = [
    '<?xml version="1.0" encoding="utf-8"?>',
    '<!DOCTYPE nzb PUBLIC "-//newzBin//DTD NZB 1.1//EN" "http://www.newzbin.com/DTD/nzb/nzb-1.1.dtd">',
    '<nzb xmlns="http://www.newzbin.com/DTD/2003/nzb">',
    "  <head>",
    f'    <meta type="title">{escape(args.title or args.name)}</meta>',
  ]
  if args.password:
    lines.append(f'    <meta type="password">{escape(args.password)}</meta>')
  lines.append(f'    <meta type="category">{escape(args.category)}</meta>')
  lines.append("  </head>")
  for e in entries:
    lines.append(
      f"  <file poster={attr(POSTER)} date=\"{date}\" subject={attr(e['subject'])}>"
    )
    lines.append(f"    <groups>\n      <group>{escape(args.group)}</group>\n    </groups>")
    lines.append("    <segments>")
    for part, msgid, _, nbytes in e["segments"]:
      lines.append(f'      <segment bytes="{nbytes}" number="{part}">{escape(msgid)}</segment>')
    lines.append("    </segments>")
    lines.append("  </file>")
  lines.append("</nzb>")
  path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def main(argv=None):
  p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
  p.add_argument("--name", required=True, help="job name (file names, nzb name)")
  p.add_argument("--out", default=str(DEFAULT_OUT), help="output directory (default tools/fixtures/out)")
  p.add_argument("--store", default=str(DEFAULT_STORE), help="NNTP article store (default out/store)")
  p.add_argument("--files", type=int, default=3, help="number of content files")
  p.add_argument("--size", default="5M", help="total content size, e.g. 5M, 60M")
  p.add_argument("--archive", choices=["none", "rar5", "zip"], default="none")
  p.add_argument("--volume-size", default="10m", help="rar volume size (rar -v syntax, default 10m)")
  p.add_argument("--password", help="rar password (rar -hp, also in nzb meta)")
  p.add_argument("--par2", type=int, help="par2 redundancy in percent (omit for no par2)")
  p.add_argument("--damage", type=int, default=0, help="leave N data articles out of the store")
  p.add_argument("--article-size", default="700K", help="raw bytes per article (default 700K)")
  p.add_argument("--group", default="alt.binaries.nzbplus")
  p.add_argument("--title", help="nzb title meta (default: name)")
  p.add_argument("--category", default="test")
  p.add_argument("--expect", default="ok", help="expected outcome label stored in expected.json")
  p.add_argument("--description", default="", help="free text stored in expected.json")
  p.add_argument("--seed", help="random seed (default: name)")
  p.add_argument("--keep-work", action="store_true", help="keep content/ and post/ work dirs")
  args = p.parse_args(argv)
  exp = build(args)
  print(f"{args.name}: {exp['articles']} articles, {len(exp['missing'])} missing -> {exp['nzb']}")


if __name__ == "__main__":
  main()
