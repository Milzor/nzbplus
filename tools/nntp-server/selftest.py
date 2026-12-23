#!/usr/bin/env python3
"""End-to-end check of the NNTP test server and the fixtures (stdlib only, raw sockets).

For every fixture nzb: fetch all articles over plain and TLS, unstuff, yEnc-decode, check
part CRCs, reassemble the files and compare them with the sha256/crc32 in expected.json.
Articles listed as missing must answer 430. With --postproc (default on when par2/unrar are
available) the downloaded files are also repaired/extracted and the content is verified
against NAME.sha256, so the expected outcome of each fixture is proven too.

Usage: selftest.py [--host 127.0.0.1] [--user nzbplus --password test123] [nzb ...]
"""

from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time
import xml.etree.ElementTree as ET
import zipfile
import zlib
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

HERE = Path(__file__).resolve().parent
TOOLS = HERE.parent
sys.path.insert(0, str(TOOLS / "fixtures"))
sys.path.insert(0, str(TOOLS))
from yenc import decode_body  # noqa: E402
from verify_download import verify  # noqa: E402

NS = "{http://www.newzbin.com/DTD/2003/nzb}"


class NntpError(Exception):
  def __init__(self, code: int, line: str):
    super().__init__(line)
    self.code = code


class Client:
  def __init__(self, host, port, use_tls, user=None, password=None, timeout=30):
    sock = socket.create_connection((host, port), timeout=timeout)
    if use_tls:
      ctx = ssl.create_default_context()
      ctx.check_hostname = False
      ctx.verify_mode = ssl.CERT_NONE
      sock = ctx.wrap_socket(sock, server_hostname=host)
    self.sock = sock
    self.f = sock.makefile("rb", buffering=1 << 20)
    self.leading_dot_lines = 0
    code, line = self.read_status()
    if code not in (200, 201):
      raise NntpError(code, line)
    if user:
      code, line = self.cmd(f"AUTHINFO USER {user}")
      if code == 381:
        code, line = self.cmd(f"AUTHINFO PASS {password}")
      if code != 281:
        raise NntpError(code, line)

  def read_status(self):
    line = self.f.readline().decode("utf-8", "replace").rstrip("\r\n")
    if not line:
      raise ConnectionError("connection closed")
    return int(line[:3]), line

  def cmd(self, text):
    self.sock.sendall(text.encode() + b"\r\n")
    return self.read_status()

  def read_multiline(self) -> bytes:
    out = []
    readline = self.f.readline
    while True:
      line = readline()
      if not line:
        raise ConnectionError("connection closed during multi-line response")
      if not line.endswith(b"\r\n"):
        raise ValueError(f"line without CRLF: {line[:40]!r}")
      if line[0] == 0x2E:  # '.'
        if line == b".\r\n":
          break
        if line[1] != 0x2E:
          raise ValueError(f"line with single leading dot not stuffed: {line[:40]!r}")
        self.leading_dot_lines += 1
        line = line[1:]
      out.append(line)
    return b"".join(out)

  def body(self, msgid: str) -> bytes:
    code, line = self.cmd(f"BODY <{msgid}>")
    if code != 222:
      raise NntpError(code, line)
    return self.read_multiline()

  def quit(self):
    try:
      self.cmd("QUIT")
    finally:
      self.sock.close()


def parse_nzb(path: Path):
  root = ET.parse(path).getroot()
  meta = {m.get("type"): m.text for m in root.iter(f"{NS}meta")}
  files = []
  for f in root.iter(f"{NS}file"):
    subject = f.get("subject")
    name = subject.split('"')[1]
    segs = sorted(
      ((int(s.get("number")), s.text.strip()) for s in f.iter(f"{NS}segment")), key=lambda x: x[0]
    )
    files.append((name, segs))
  return meta, files


def protocol_checks(args, port, use_tls) -> list[str]:
  """Small checks of the command set: auth required, CAPABILITIES, DATE, 430, STAT, HEAD."""
  errors = []
  c = Client(args.host, port, use_tls)
  code, _ = c.cmd("CAPABILITIES")
  caps = c.read_multiline().decode()
  if code != 101 or "READER" not in caps:
    errors.append(f"CAPABILITIES: {code} {caps!r}")
  if args.user:
    if "AUTHINFO" not in caps:
      errors.append("CAPABILITIES does not advertise AUTHINFO")
    code, _ = c.cmd("STAT <x@y>")
    if code != 480:
      errors.append(f"STAT without auth returned {code}, expected 480")
    code, _ = c.cmd("AUTHINFO USER wrong")
    code, _ = c.cmd("AUTHINFO PASS wrong")
    if code != 481:
      errors.append(f"wrong password returned {code}, expected 481")
    code, _ = c.cmd(f"AUTHINFO USER {args.user}")
    code, _ = c.cmd(f"AUTHINFO PASS {args.password}")
    if code != 281:
      errors.append(f"correct password returned {code}, expected 281")
  code, line = c.cmd("MODE READER")
  if code not in (200, 201):
    errors.append(f"MODE READER: {line}")
  code, line = c.cmd("DATE")
  if code != 111 or len(line.split()[1]) != 14:
    errors.append(f"DATE: {line}")
  code, line = c.cmd("GROUP alt.binaries.nzbplus")
  if code != 211:
    errors.append(f"GROUP: {line}")
  code, _ = c.cmd("BODY <does-not-exist@nzbplus.test>")
  if code != 430:
    errors.append(f"unknown message-id returned {code}, expected 430")
  c.quit()
  return errors


def check_fixture(args, nzb: Path, port: int, use_tls: bool, dest: Path) -> tuple[list[str], dict]:
  exp_path = nzb.with_name(nzb.stem + ".expected.json")
  exp = json.loads(exp_path.read_text())
  missing_expected = set(exp["missing"])
  meta, files = parse_nzb(nzb)
  errors = []
  stats = {"articles": 0, "bytes": 0, "missing": 0, "dots": 0}
  if exp.get("password") and meta.get("password") != exp["password"]:
    errors.append("nzb password meta does not match")

  local = threading.local()
  clients = []
  lock = threading.Lock()

  def client():
    if not hasattr(local, "c"):
      local.c = Client(args.host, port, use_tls, args.user, args.password)
      with lock:
        clients.append(local.c)
    return local.c

  def fetch(msgid):
    try:
      return msgid, client().body(msgid)
    except NntpError as e:
      return msgid, e.code

  dest.mkdir(parents=True, exist_ok=True)
  with ThreadPoolExecutor(args.connections) as pool:
    for name, segs in files:
      posted = exp["posted"].get(name)
      if posted is None:
        errors.append(f"{name}: not in expected.json")
        continue
      buf = bytearray(posted["size"])
      complete = True
      for msgid, res in pool.map(fetch, [m for _, m in segs]):
        stats["articles"] += 1
        if isinstance(res, int):
          if res == 430 and msgid in missing_expected:
            stats["missing"] += 1
          else:
            errors.append(f"{name}: <{msgid}> answered {res}")
          complete = False
          continue
        if msgid in missing_expected:
          errors.append(f"{name}: <{msgid}> should be missing but was served")
        stats["bytes"] += len(res)
        try:
          part = decode_body(res)
        except Exception as e:
          errors.append(f"{name}: <{msgid}> decode error {e}")
          complete = False
          continue
        if part["name"] != name or not part["size_ok"] or not part["pcrc_ok"]:
          errors.append(f"{name}: <{msgid}> bad part (name={part['name']} size_ok={part['size_ok']} pcrc_ok={part['pcrc_ok']})")
        buf[part["begin"] : part["end"]] = part["data"]
      data = bytes(buf)
      (dest / name).write_bytes(data)
      if complete:
        if f"{zlib.crc32(data):08x}" != posted["crc32"]:
          errors.append(f"{name}: crc32 mismatch")
        if hashlib.sha256(data).hexdigest() != posted["sha256"]:
          errors.append(f"{name}: sha256 mismatch")
  for c in clients:
    stats["dots"] += c.leading_dot_lines
    c.quit()
  if stats["missing"] != len(missing_expected):
    errors.append(f"expected {len(missing_expected)} missing articles, got {stats['missing']}")
  return errors, stats


def postproc(nzb: Path, dest: Path) -> tuple[str, str]:
  """Repairs and extracts the downloaded files like a downloader would. Returns (outcome, detail)."""
  exp = json.loads(nzb.with_name(nzb.stem + ".expected.json").read_text())
  name = exp["name"]
  log = []
  index = dest / f"{name}.par2"
  if index.exists():
    v = subprocess.run(["par2", "verify", "-q", "-q", index.name], cwd=dest, capture_output=True, text=True)
    if v.returncode != 0:
      r = subprocess.run(["par2", "repair", "-q", "-q", index.name], cwd=dest, capture_output=True, text=True)
      if r.returncode != 0:
        return "fail", "par2 repair failed (as an unrepairable job should)"
      log.append("par2 repaired")
    else:
      log.append("par2 ok")
  out = dest / "_extracted"
  out.mkdir(exist_ok=True)
  if exp["archive"] == "rar5":
    first = sorted(dest.glob(f"{name}.part*1.rar"))[0]
    pw = f"-p{exp['password']}" if exp.get("password") else "-p-"
    r = subprocess.run(["unrar", "x", "-idq", "-o+", pw, first.name, str(out) + "/"], cwd=dest,
                       capture_output=True, text=True)
    if r.returncode != 0:
      return "fail", f"unrar failed ({r.returncode}) {r.stdout.strip()} {r.stderr.strip()}"
    log.append("unrar ok")
  elif exp["archive"] == "zip":
    with zipfile.ZipFile(dest / f"{name}.zip") as z:
      z.extractall(out)
    log.append("unzip ok")
  else:
    for f in dest.iterdir():
      if f.is_file() and f.suffix != ".par2":
        shutil.copy2(f, out / f.name)
  ok, report = verify(nzb.with_name(nzb.stem + ".sha256"), out)
  if not ok:
    return "fail", "; ".join(log + report)
  return "ok", ", ".join(log + ["sha256 ok"])


def main():
  p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
  p.add_argument("nzb", nargs="*", help="nzb files (default: all in tools/fixtures/out)")
  p.add_argument("--host", default="127.0.0.1")
  p.add_argument("--port", type=int, default=1119)
  p.add_argument("--tls-port", type=int, default=1563)
  p.add_argument("--user", default="nzbplus")
  p.add_argument("--password", default="test123")
  p.add_argument("--connections", type=int, default=4)
  p.add_argument("--no-postproc", action="store_true", help="skip par2 repair / extraction")
  args = p.parse_args()
  if args.user == "":
    args.user = None
  nzbs = [Path(n) for n in args.nzb] or sorted((TOOLS / "fixtures" / "out").glob("*/*.nzb"))
  if not nzbs:
    sys.exit("no nzb files found; run tools/fixtures/make_all.sh first")
  do_post = not args.no_postproc and shutil.which("par2") and shutil.which("unrar")
  failures = 0
  modes = [("plain", args.port, False), ("tls", args.tls_port, True)]
  for mode, port, use_tls in modes:
    errs = protocol_checks(args, port, use_tls)
    print(f"[{'OK' if not errs else 'FAIL'}] protocol checks over {mode}:{port}")
    for e in errs:
      print("       " + e)
    failures += bool(errs)
  with tempfile.TemporaryDirectory(prefix="nzbplus-selftest-") as tmp:
    for nzb in nzbs:
      exp = json.loads(nzb.with_name(nzb.stem + ".expected.json").read_text())
      for mode, port, use_tls in modes:
        dest = Path(tmp) / f"{nzb.stem}-{mode}"
        t0 = time.monotonic()
        errs, st = check_fixture(args, nzb, port, use_tls, dest)
        dt = time.monotonic() - t0
        mb = st["bytes"] / 1e6
        status = "OK" if not errs else "FAIL"
        print(f"[{status}] {nzb.stem:<14} {mode:<5} {st['articles']:>4} articles "
              f"({st['missing']} missing as expected), {mb:6.1f} MB in {dt:4.1f}s, "
              f"{st['dots']} dot-stuffed lines")
        for e in errs[:10]:
          print("       " + e)
        failures += bool(errs)
        if do_post and mode == "plain":
          outcome, detail = postproc(nzb, dest)
          good = outcome == exp["expect"]
          print(f"[{'OK' if good else 'FAIL'}] {nzb.stem:<14} postproc: {outcome} "
                f"(expected {exp['expect']}): {detail}")
          failures += not good
  print("selftest " + ("PASSED" if not failures else f"FAILED ({failures} problems)"))
  sys.exit(1 if failures else 0)


if __name__ == "__main__":
  main()
