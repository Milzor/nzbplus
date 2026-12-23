#!/usr/bin/env python3
"""Minimal NNTP server for NZB+ end-to-end tests (Python 3 stdlib only).

Serves articles from a store directory with one file per message-id (file name is the
message-id without angle brackets). Each file holds the raw article: headers, an empty
line and the body, with CRLF line endings and *without* dot-stuffing; the server stuffs
on the way out.

Supported commands: CAPABILITIES, MODE READER, AUTHINFO USER/PASS, GROUP, LIST, DATE,
HELP, STAT/HEAD/BODY/ARTICLE <message-id>, QUIT.
"""

from __future__ import annotations

import argparse
import asyncio
import logging
import os
import re
import ssl
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

HERE = Path(__file__).resolve().parent
DEFAULT_STORE = HERE.parent / "fixtures" / "out" / "store"
DEFAULT_CERTS = HERE / "certs"
DEFAULT_GROUP = "alt.binaries.nzbplus"

MSGID_RE = re.compile(r"^<([^<>\s/\\]+)>$")
CHUNK = 64 * 1024

log = logging.getLogger("nntp")


class DropList:
  """Message-ids that must answer 430. Reloaded when the file changes."""

  def __init__(self, path: Path | None):
    self.path = path
    self.mtime = None
    self.ids: set[str] = set()
    self.reload()

  def reload(self) -> None:
    if not self.path:
      return
    try:
      mtime = self.path.stat().st_mtime
    except FileNotFoundError:
      self.ids = set()
      self.mtime = None
      return
    if mtime == self.mtime:
      return
    ids = set()
    for line in self.path.read_text().splitlines():
      line = line.strip()
      if line and not line.startswith("#"):
        ids.add(line.strip("<>"))
    self.ids = ids
    self.mtime = mtime
    log.info("drop list loaded: %d message-ids", len(ids))

  def __contains__(self, msgid: str) -> bool:
    self.reload()
    return msgid in self.ids


def dot_stuff(data: bytes) -> bytes:
  if not data:
    return b""
  if not data.endswith(b"\r\n"):
    data += b"\r\n"
  data = data.replace(b"\r\n.", b"\r\n..")
  if data.startswith(b"."):
    data = b"." + data
  return data


class Server:
  def __init__(self, args: argparse.Namespace):
    self.args = args
    self.store = Path(args.store).resolve()
    self.drop = DropList(Path(args.drop).resolve() if args.drop else None)
    self.active = 0
    self.next_id = 0
    self.auth_required = bool(args.user)

  # ---------------------------------------------------------------- helpers

  def load_article(self, msgid: str) -> tuple[bytes, bytes] | None:
    if msgid in self.drop:
      return None
    path = self.store / msgid
    if path.parent != self.store or not path.is_file():
      return None
    raw = path.read_bytes()
    sep = raw.find(b"\r\n\r\n")
    if sep < 0:
      return raw, b""
    return raw[: sep + 2], raw[sep + 4 :]

  def article_count(self) -> int:
    try:
      return sum(1 for e in os.scandir(self.store) if e.is_file())
    except FileNotFoundError:
      return 0

  # ---------------------------------------------------------------- connection

  async def handle(self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter, tls: bool):
    self.next_id += 1
    cid = f"c{self.next_id}{'s' if tls else ''}"
    peer = writer.get_extra_info("peername")
    conn = Connection(self, cid, reader, writer)
    if self.args.max_connections and self.active >= self.args.max_connections:
      log.info("%s %s refused: too many connections (%d)", cid, peer, self.active)
      await conn.send_line("502 Too many connections")
      await conn.close()
      return
    self.active += 1
    log.info("%s connect from %s (%s), active=%d", cid, peer, "tls" if tls else "plain", self.active)
    try:
      await conn.run()
    except (ConnectionError, asyncio.IncompleteReadError, ssl.SSLError) as e:
      log.info("%s connection error: %s", cid, e)
    except Exception:
      log.exception("%s unexpected error", cid)
    finally:
      self.active -= 1
      log.info("%s closed, sent %d bytes, active=%d", cid, conn.bytes_sent, self.active)
      await conn.close()


class Connection:
  def __init__(self, server: Server, cid: str, reader, writer):
    self.server = server
    self.args = server.args
    self.cid = cid
    self.reader = reader
    self.writer = writer
    self.user: str | None = None
    self.authed = not server.auth_required
    self.group: str | None = None
    self.bytes_sent = 0

  async def close(self):
    try:
      self.writer.close()
      await self.writer.wait_closed()
    except Exception:
      pass

  async def send(self, data: bytes):
    rate = self.args.rate_limit
    if not rate:
      self.writer.write(data)
      await self.writer.drain()
      self.bytes_sent += len(data)
      return
    # Token-bucket-ish: write in small slices and sleep so we never exceed `rate` bytes/s.
    slice_size = max(1024, min(CHUNK, rate // 10))
    for i in range(0, len(data), slice_size):
      part = data[i : i + slice_size]
      start = time.monotonic()
      self.writer.write(part)
      await self.writer.drain()
      self.bytes_sent += len(part)
      wait = len(part) / rate - (time.monotonic() - start)
      if wait > 0:
        await asyncio.sleep(wait)

  async def send_line(self, line: str):
    if self.args.verbose:
      log.debug("%s > %s", self.cid, line)
    await self.send(line.encode("utf-8") + b"\r\n")

  async def respond(self, line: str, payload: bytes | None = None):
    if self.args.latency_ms:
      await asyncio.sleep(self.args.latency_ms / 1000)
    if payload is None:
      await self.send_line(line)
      return
    if self.args.verbose:
      log.debug("%s > %s (+%d bytes)", self.cid, line, len(payload))
    await self.send(line.encode("utf-8") + b"\r\n" + dot_stuff(payload) + b".\r\n")

  async def run(self):
    banner = "200 NZB+ test server ready (posting prohibited)"
    await self.send_line(banner)
    while True:
      try:
        raw = await self.reader.readuntil(b"\n")
      except asyncio.LimitOverrunError:
        await self.send_line("501 Line too long")
        return
      except asyncio.IncompleteReadError:
        return
      line = raw.decode("utf-8", "replace").strip()
      if not line:
        continue
      parts = line.split()
      cmd = parts[0].upper()
      if self.args.verbose:
        shown = line if not (cmd == "AUTHINFO" and len(parts) > 1 and parts[1].upper() == "PASS") else "AUTHINFO PASS ****"
        log.debug("%s < %s", self.cid, shown)
      if cmd == "QUIT":
        await self.respond("205 Bye")
        return
      handler = getattr(self, "cmd_" + cmd.lower(), None)
      if handler is None:
        await self.respond("500 Unknown command")
        continue
      if not self.authed and cmd not in ("CAPABILITIES", "AUTHINFO", "MODE", "HELP", "DATE"):
        await self.respond("480 Authentication required")
        continue
      await handler(parts[1:])

  # ---------------------------------------------------------------- commands

  async def cmd_capabilities(self, args):
    caps = ["VERSION 2", "READER", "IMPLEMENTATION NZB+ test server"]
    if self.server.auth_required and not self.authed:
      caps.insert(1, "AUTHINFO USER")
    lines = "\r\n".join(caps).encode() + b"\r\n"
    await self.respond("101 Capability list:", lines)

  async def cmd_mode(self, args):
    if args and args[0].upper() == "READER":
      await self.respond("201 Reader mode, posting prohibited")
    else:
      await self.respond("501 Unknown MODE variant")

  async def cmd_help(self, args):
    text = b"CAPABILITIES MODE AUTHINFO GROUP LIST DATE STAT HEAD BODY ARTICLE QUIT\r\n"
    await self.respond("100 Help text follows", text)

  async def cmd_date(self, args):
    await self.respond("111 " + datetime.now(timezone.utc).strftime("%Y%m%d%H%M%S"))

  async def cmd_authinfo(self, args):
    if len(args) < 2:
      await self.respond("501 Syntax: AUTHINFO USER name | AUTHINFO PASS password")
      return
    kind, value = args[0].upper(), " ".join(args[1:])
    if self.authed and self.server.auth_required:
      await self.respond("502 Already authenticated")
      return
    if kind == "USER":
      self.user = value
      if not self.server.auth_required:
        self.authed = True
        await self.respond("281 Authentication accepted")
      else:
        await self.respond("381 Password required")
    elif kind == "PASS":
      if self.user is None:
        await self.respond("482 Authentication commands issued out of sequence")
      elif not self.server.auth_required or (self.user == self.args.user and value == self.args.password):
        self.authed = True
        log.info("%s authenticated as %s", self.cid, self.user)
        await self.respond("281 Authentication accepted")
      else:
        log.info("%s authentication failed for %s", self.cid, self.user)
        self.user = None
        await self.respond("481 Authentication failed")
    else:
      await self.respond("501 Unknown AUTHINFO variant")

  async def cmd_group(self, args):
    if not args:
      await self.respond("501 Syntax: GROUP newsgroup")
      return
    self.group = args[0]
    n = self.server.article_count()
    await self.respond(f"211 {n} 1 {max(n, 1)} {self.group}" if n else f"211 0 1 0 {self.group}")

  async def cmd_list(self, args):
    if args and args[0].upper() not in ("ACTIVE",):
      await self.respond("503 Only LIST ACTIVE is supported")
      return
    n = self.server.article_count()
    await self.respond("215 List of newsgroups follows", f"{self.args.group} {n} 1 n\r\n".encode())

  async def _fetch(self, args, code: int, kind: str):
    if not args:
      await self.respond("420 No current article selected" if self.group else "412 No newsgroup selected")
      return
    m = MSGID_RE.match(args[0])
    if not m:
      if args[0].isdigit():
        await self.respond("423 No article with that number" if self.group else "412 No newsgroup selected")
      else:
        await self.respond("501 Syntax error in message-id")
      return
    msgid = m.group(1)
    art = self.server.load_article(msgid)
    if art is None:
      log.info("%s %s <%s> -> 430", self.cid, kind, msgid)
      await self.respond("430 No such article")
      return
    head, body = art
    status = f"{code} 0 <{msgid}>"
    if kind == "STAT":
      await self.respond(status)
    elif kind == "HEAD":
      await self.respond(status, head)
    elif kind == "BODY":
      await self.respond(status, body)
    else:
      await self.respond(status, head + b"\r\n" + body)

  async def cmd_article(self, args):
    await self._fetch(args, 220, "ARTICLE")

  async def cmd_head(self, args):
    await self._fetch(args, 221, "HEAD")

  async def cmd_body(self, args):
    await self._fetch(args, 222, "BODY")

  async def cmd_stat(self, args):
    await self._fetch(args, 223, "STAT")

  async def cmd_post(self, args):
    await self.respond("440 Posting not permitted")


# ---------------------------------------------------------------- TLS


def ensure_cert(cert_dir: Path) -> tuple[Path, Path]:
  cert_dir.mkdir(parents=True, exist_ok=True)
  cert, key = cert_dir / "server.crt", cert_dir / "server.key"
  if cert.exists() and key.exists():
    return cert, key
  log.info("generating self-signed certificate in %s", cert_dir)
  subprocess.run(
    [
      "openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-sha256", "-days", "3650",
      "-keyout", str(key), "-out", str(cert), "-subj", "/CN=nzbplus-test",
      "-addext", "subjectAltName=DNS:localhost,IP:127.0.0.1,IP:10.0.2.2",
    ],
    check=True,
    stdout=subprocess.DEVNULL,
    stderr=subprocess.DEVNULL,
  )
  return cert, key


# ---------------------------------------------------------------- main


async def main_async(args: argparse.Namespace):
  srv = Server(args)
  servers = []
  limit = 1024 * 1024
  if args.port:
    servers.append(await asyncio.start_server(
      lambda r, w: srv.handle(r, w, False), args.host, args.port, limit=limit))
    log.info("plain NNTP listening on %s:%d", args.host, args.port)
  if args.tls_port:
    cert, key = ensure_cert(Path(args.certs))
    ctx = ssl.create_default_context(ssl.Purpose.CLIENT_AUTH)
    ctx.load_cert_chain(cert, key)
    servers.append(await asyncio.start_server(
      lambda r, w: srv.handle(r, w, True), args.host, args.tls_port, ssl=ctx, limit=limit))
    log.info("TLS NNTP listening on %s:%d (cert %s)", args.host, args.tls_port, cert)
  log.info(
    "store=%s articles=%d auth=%s latency=%sms rate=%s B/s max-connections=%s drop=%s",
    srv.store, srv.article_count(), "on" if srv.auth_required else "off", args.latency_ms,
    args.rate_limit or "unlimited", args.max_connections or "unlimited", args.drop or "-",
  )
  await asyncio.gather(*(s.serve_forever() for s in servers))


def parse_args(argv=None) -> argparse.Namespace:
  p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
  p.add_argument("--host", default="0.0.0.0", help="bind address (default 0.0.0.0)")
  p.add_argument("--port", type=int, default=1119, help="plain port, 0 disables (default 1119)")
  p.add_argument("--tls-port", type=int, default=1563, help="TLS port, 0 disables (default 1563)")
  p.add_argument("--store", default=str(DEFAULT_STORE), help="article store directory")
  p.add_argument("--certs", default=str(DEFAULT_CERTS), help="directory for the self-signed cert")
  p.add_argument("--user", help="require AUTHINFO with this user name")
  p.add_argument("--password", default="", help="password for --user")
  p.add_argument("--latency-ms", type=int, default=0, help="delay before every response")
  p.add_argument("--rate-limit", type=int, default=0, help="max bytes/s per connection (0 = unlimited)")
  p.add_argument("--max-connections", type=int, default=0, help="max simultaneous connections (0 = unlimited)")
  p.add_argument("--drop", help="file with message-ids (one per line) that answer 430")
  p.add_argument("--group", default=DEFAULT_GROUP, help="group name reported by LIST")
  p.add_argument("-v", "--verbose", action="store_true", help="log every command and response")
  return p.parse_args(argv)


def main(argv=None):
  args = parse_args(argv)
  logging.basicConfig(
    level=logging.DEBUG if args.verbose else logging.INFO,
    format="%(asctime)s %(levelname)s %(message)s",
    stream=sys.stdout,
  )
  try:
    asyncio.run(main_async(args))
  except KeyboardInterrupt:
    pass


if __name__ == "__main__":
  main()
