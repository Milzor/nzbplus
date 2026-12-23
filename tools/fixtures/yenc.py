"""yEnc encoder/decoder (stdlib only), shared by make_fixture.py and the selftest."""

from __future__ import annotations

import re
import zlib

ENC_TABLE = bytes((i + 42) & 0xFF for i in range(256))
DEC_TABLE = bytes((i - 42) & 0xFF for i in range(256))
_CRITICAL = re.compile(rb"[\x00\n\r=]")
_ESCAPED = re.compile(rb"=(.)", re.DOTALL)


def _escape(m: re.Match) -> bytes:
  return b"=" + bytes(((m.group(0)[0] + 64) & 0xFF,))


def encode_lines(data: bytes, line_len: int = 128) -> list[bytes]:
  """Encodes raw bytes into yEnc lines (without line terminators).

  NUL, LF, CR and '=' are always escaped; TAB and SPACE are escaped at the start and end of
  a line. A leading '.' is deliberately *not* escaped: NNTP dot-stuffing takes care of it,
  which exercises the server and the client's unstuffing.
  """
  enc = _CRITICAL.sub(_escape, data.translate(ENC_TABLE))
  lines = []
  i, n = 0, len(enc)
  while i < n:
    j = min(i + line_len, n)
    # '=' always starts an escape sequence (escaped chars are never '='), never split it.
    if enc[j - 1] == 0x3D and j < n:
      j += 1
    line = enc[i:j]
    if line[0] in (0x09, 0x20):
      line = b"=" + bytes((line[0] + 64,)) + line[1:]
    if line[-1] in (0x09, 0x20) and not (len(line) >= 2 and line[-2] == 0x3D):
      line = line[:-1] + b"=" + bytes((line[-1] + 64,))
    lines.append(line)
    i = j
  return lines


def encode_part(
  data: bytes, *, name: str, part: int, total: int, file_size: int, begin: int, file_crc: int,
  line_len: int = 128,
) -> bytes:
  """Builds a complete yEnc multi-part article body with CRLF line endings.

  [begin] is the 0-based offset of [data] in the file; the header uses 1-based offsets.
  """
  out = [
    f"=ybegin part={part} total={total} line={line_len} size={file_size} name={name}".encode(),
    f"=ypart begin={begin + 1} end={begin + len(data)}".encode(),
  ]
  out.extend(encode_lines(data, line_len))
  out.append(
    f"=yend size={len(data)} part={part} pcrc32={zlib.crc32(data):08x} crc32={file_crc:08x}".encode()
  )
  return b"\r\n".join(out) + b"\r\n"


def _kv(line: bytes) -> dict[str, str]:
  text = line.decode("latin-1")
  out = {}
  # name= is always last and may contain spaces.
  if " name=" in text:
    text, name = text.split(" name=", 1)
    out["name"] = name.strip()
  for tok in text.split()[1:]:
    if "=" in tok:
      k, v = tok.split("=", 1)
      out[k] = v
  return out


def decode_body(body: bytes) -> dict:
  """Decodes an (already dot-unstuffed) article body. Returns header fields and data."""
  lines = body.split(b"\r\n")
  begin = part = end = None
  data_lines = []
  for line in lines:
    if line.startswith(b"=ybegin "):
      begin = _kv(line)
    elif line.startswith(b"=ypart "):
      part = _kv(line)
    elif line.startswith(b"=yend"):
      end = _kv(line)
      break
    elif begin is not None:
      data_lines.append(line)
  if begin is None or end is None:
    raise ValueError("no =ybegin/=yend found")
  joined = b"".join(data_lines)
  joined = _ESCAPED.sub(lambda m: bytes(((m.group(1)[0] - 64) & 0xFF,)), joined)
  data = joined.translate(DEC_TABLE)
  pcrc = end.get("pcrc32")
  return {
    "name": begin.get("name"),
    "part": int(begin.get("part", 1)),
    "total": int(begin.get("total", 1)),
    "file_size": int(begin["size"]),
    "begin": int(part["begin"]) - 1 if part else 0,
    "end": int(part["end"]) if part else len(data),
    "data": data,
    "size_ok": int(end["size"]) == len(data),
    "pcrc_ok": pcrc is None or int(pcrc, 16) == zlib.crc32(data),
    "crc32": int(end["crc32"], 16) if "crc32" in end else None,
  }
