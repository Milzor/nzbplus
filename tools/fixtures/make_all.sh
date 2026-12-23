#!/usr/bin/env bash
# Builds the standard NZB+ fixture set in tools/fixtures/out/ and the shared article store
# tools/fixtures/out/store/ (served by tools/nntp-server/server.py).
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="${OUT:-$HERE/out}"
STORE="${STORE:-$OUT/store}"
MK=(python3 "$HERE/make_fixture.py" --out "$OUT" --store "$STORE")

for tool in rar par2; do
  command -v "$tool" >/dev/null || { echo "missing '$tool' (see tools/README.md)" >&2; exit 1; }
done

# Remove previous output but keep the store directory itself, so a running server keeps working.
mkdir -p "$OUT" "$STORE"
find "$OUT" -mindepth 1 -maxdepth 1 ! -name store -exec rm -rf {} +
find "$STORE" -mindepth 1 -delete

"${MK[@]}" --name plain-small --files 3 --size 5M --archive none --par2 10 \
  --expect ok --description "3 losse bestanden, geen archief, par2 verify ok"

"${MK[@]}" --name rar5-multi --files 3 --size 60M --archive rar5 --volume-size 10m --par2 10 \
  --expect ok --description "RAR5 in volumes van 10 MB, par2 ok, uitpakken"

"${MK[@]}" --name rar5-damaged --files 3 --size 60M --archive rar5 --volume-size 10m --par2 10 \
  --damage 3 --expect ok --description "3 artikelen ontbreken (430), par2 repair, uitpakken"

"${MK[@]}" --name rar5-password --files 2 --size 30M --archive rar5 --volume-size 10m --par2 10 \
  --password geheim --expect ok --description "RAR5 met wachtwoord 'geheim' (ook in nzb meta)"

"${MK[@]}" --name zip-single --files 2 --size 8M --archive zip --par2 10 \
  --expect ok --description "een zip, par2 ok, uitpakken"

"${MK[@]}" --name unrepairable --files 2 --size 20M --archive rar5 --volume-size 5m --par2 0 \
  --damage 6 --expect fail --description "6 artikelen ontbreken, 0% par2: repair moet falen"

python3 - "$OUT" <<'EOF'
import json, sys
from pathlib import Path
out = Path(sys.argv[1])
rows = [json.loads(p.read_text()) for p in sorted(out.glob("*/*.expected.json"))]
print()
print(f"{'fixture':<14} {'expect':<6} {'art.':>5} {'miss':>4}  nzb / description")
print("-" * 100)
for r in rows:
  print(f"{r['name']:<14} {r['expect']:<6} {r['articles']:>5} {len(r['missing']):>4}  {r['nzb']}")
  print(f"{'':<33}{r['description']}" + (f" [wachtwoord: {r['password']}]" if r['password'] else ""))
print()
print(f"store: {out / 'store'} ({sum(1 for _ in (out / 'store').iterdir())} artikelen)")
print("sha256 van de originele bestanden: <fixture>/<fixture>.sha256 (tools/verify_download.py)")
EOF
