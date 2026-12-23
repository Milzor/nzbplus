# tools/ — testinfrastructuur voor NZB+

We hebben geen echt Usenet-account, dus de end-to-end tests draaien tegen een lokale NNTP-server
met zelfgemaakte posts. Alles in Python 3 (alleen stdlib); voor de fixtures zijn `rar` en `par2` nodig.

| Pad | Wat |
|---|---|
| `nntp-server/server.py` | NNTP-server (asyncio), plain + TLS, AUTHINFO, 430/480, vertraging, snelheidslimiet |
| `nntp-server/start.sh`, `stop.sh` | server los (nohup) starten/stoppen met de standaard-inlog |
| `nntp-server/selftest.py` | haalt alle artikelen op (plain en TLS), decodeert, controleert CRC/sha256, par2 + uitpakken |
| `fixtures/make_fixture.py` | maakt één testjob: inhoud → rar5/zip/los → par2 → yEnc-artikelen + .nzb |
| `fixtures/make_all.sh` | maakt de standaardset in `fixtures/out/` en de artikelstore `fixtures/out/store/` |
| `fixtures/yenc.py` | yEnc-encoder/decoder (gedeeld door generator en selftest) |
| `verify_download.py` | vergelijkt gedownloade/uitgepakte bestanden met de sha256-lijst van een fixture |
| `emulator/setup.sh`, `start.sh`, `stop.sh` | AVD `nzbplus_tablet` aanmaken, headless starten, stoppen |

`fixtures/out/`, `nntp-server/certs/`, `*.log` en `server.pid` staan in `.gitignore`.

## Benodigdheden

```sh
brew install par2          # par2cmdline
# rar: de Homebrew-cask is uitgeschakeld, dus direct van rarlab:
mkdir -p ~/.local/share/rar-dl && cd ~/.local/share/rar-dl
curl -LO https://www.rarlab.com/rar/rarmacos-arm64-730.tar.gz && tar xzf rarmacos-arm64-730.tar.gz
ln -sf ~/.local/share/rar-dl/rar/rar ~/.local/bin/rar && ln -sf ~/.local/share/rar-dl/rar/unrar ~/.local/bin/unrar
```

(`rar` is shareware; de trialversie is genoeg voor testarchieven. `unrar` gebruikt de selftest.)

## Inlog en poorten

| | |
|---|---|
| Gebruiker / wachtwoord | `nzbplus` / `test123` |
| Plain | poort `1119` |
| TLS | poort `1563`, self-signed certificaat (in de app: *certificaat altijd vertrouwen* aan) |
| Groep | `alt.binaries.nzbplus` |

Het certificaat wordt bij de eerste start met `openssl` gemaakt in `nntp-server/certs/`
(CN `nzbplus-test`, SAN `localhost`, `127.0.0.1`, `10.0.2.2`).

## Fixtures maken

```sh
tools/fixtures/make_all.sh
```

Dit maakt (seed = naam, dus reproduceerbaar) en print een tabel met nzb-paden:

| Fixture | Inhoud | Verwacht resultaat |
|---|---|---|
| `plain-small` | 3 losse bestanden, 5 MB, par2 10% | ok: par2 verify ok, bestanden kloppen |
| `rar5-multi` | 60 MB → RAR5-volumes van 10 MB, par2 10% | ok: uitpakken, bestanden kloppen |
| `rar5-damaged` | als `rar5-multi`, 3 artikelen ontbreken (430) | ok: par2 repair, daarna uitpakken |
| `rar5-password` | 30 MB RAR5 met `-hp`, wachtwoord `geheim` (ook als `<meta type="password">`) | ok met wachtwoord |
| `zip-single` | één zip (2 bestanden, 8 MB), par2 10% | ok: uitpakken |
| `unrepairable` | 20 MB RAR5, 6 artikelen ontbreken, par2 zonder herstelblokken | **fail**: repair onmogelijk |

Per fixture staat in `tools/fixtures/out/<naam>/`:

- `<naam>.nzb` — de nzb voor de app
- `<naam>.sha256` — sha256 van de originele bestanden (`sha256sum`-formaat)
- `<naam>.expected.json` — verwacht resultaat, wachtwoord, geposte bestanden (grootte, crc32, sha256),
  ontbrekende message-ids
- `<naam>.missing` — alleen bij beschadigde fixtures

Een losse job maken, bijvoorbeeld 200 MB in volumes van 50 MB met 5 ontbrekende artikelen:

```sh
tools/fixtures/make_fixture.py --name groot --files 4 --size 200M --archive rar5 \
  --volume-size 50m --par2 10 --damage 5
tools/fixtures/make_fixture.py --help   # alle opties (--password, --article-size, --seed, ...)
```

`make_all.sh` leegt eerst `out/` (de store-map blijft bestaan). De server leest artikelen per
verzoek van schijf, dus herstarten na het opnieuw maken van fixtures is niet nodig.

Artikelen: yEnc multipart (`=ybegin part/total/line=128/size/name`, `=ypart begin/end`,
`=yend size/part/pcrc32/crc32`), ~700 KB per artikel, subject
`[1/8] - "naam.part1.rar" yEnc (1/15)`. Een `.` aan het begin van een regel wordt bewust niet
door yEnc ge-escaped; de server doet dot-stuffing, dus de client moet goed un-stuffen.

## Server starten

```sh
tools/nntp-server/start.sh                 # los, nohup, log in tools/nntp-server/server.log
tools/nntp-server/stop.sh
python3 tools/nntp-server/server.py --user nzbplus --password test123 -v   # op de voorgrond
```

Opties van `server.py` (ook via `start.sh` door te geven):

| Optie | Betekenis |
|---|---|
| `--port 1119` / `--tls-port 1563` | poorten, `0` zet er een uit |
| `--host 0.0.0.0` | luisteradres (standaard alle interfaces, nodig voor emulator en tablet) |
| `--user`, `--password` | AUTHINFO verplicht; zonder `--user` is inloggen optioneel |
| `--latency-ms N` | vertraging vóór elk antwoord |
| `--rate-limit N` | max. bytes/s per verbinding |
| `--max-connections N` | meer verbindingen krijgen `502 Too many connections` |
| `--drop bestand` | message-ids (één per regel) die `430` geven; wordt bij wijziging opnieuw ingelezen |
| `--store map` | artikelstore (standaard `tools/fixtures/out/store`) |
| `-v` | elk commando en antwoord loggen |

Bijvoorbeeld een trage provider met maximaal 4 verbindingen:

```sh
tools/nntp-server/stop.sh
tools/nntp-server/start.sh --latency-ms 100 --rate-limit 1000000 --max-connections 4
```

Controle dat server en fixtures kloppen:

```sh
python3 tools/nntp-server/selftest.py          # alle fixtures, plain en TLS, met par2/unrar
```

### Vanaf de emulator

In de emulator is de Mac bereikbaar als **`10.0.2.2`**. Serverinstellingen in de app:
host `10.0.2.2`, poort `1119` (geen SSL) of `1563` (SSL, certificaat vertrouwen), gebruiker `nzbplus`,
wachtwoord `test123`.

```sh
adb -s emulator-5554 shell 'echo QUIT | nc 10.0.2.2 1119'   # verwacht: 200 ... en 205 Bye
```

### Vanaf de echte tablet

De tablet moet op hetzelfde netwerk zitten. Gebruik het LAN-adres van de Mac:

```sh
ipconfig getifaddr en0       # bijvoorbeeld 192.168.1.180
```

Host in de app = dat adres, verder dezelfde poorten en inlog. De macOS-firewall moet inkomende
verbindingen voor `python3` toestaan (melding bij de eerste start, of Systeeminstellingen → Netwerk →
Firewall).

## Een nzb op een apparaat zetten

```sh
adb -s emulator-5554 push tools/fixtures/out/rar5-multi/rar5-multi.nzb /sdcard/Download/
adb devices                                       # serial van de tablet opzoeken
adb -s <serial> push tools/fixtures/out/plain-small/plain-small.nzb /sdcard/Download/
```

Daarna in NZB+ de nzb openen vanuit Downloads.

## Resultaat controleren

```sh
adb -s emulator-5554 pull /sdcard/Download/NZB+/rar5-multi /tmp/rar5-multi
python3 tools/verify_download.py tools/fixtures/out/rar5-multi/rar5-multi.nzb /tmp/rar5-multi
```

`verify_download.py` accepteert de `.sha256`, de `.nzb` of de `.expected.json` van een fixture en
zoekt de bestanden op naam in de map (ook in submappen). Exitcode 0 = alles klopt.

## Emulator

```sh
tools/emulator/setup.sh      # eenmalig: emulator + system-images;android-36;google_apis;arm64-v8a, AVD nzbplus_tablet
tools/emulator/start.sh      # headless (-no-window -no-audio -no-snapshot-save), wacht op sys.boot_completed
tools/emulator/start.sh --window   # met venster
tools/emulator/stop.sh
```

- AVD: `nzbplus_tablet` (device `pixel_tablet`, 2560×1600, Android 16 / API 36, arm64)
- Serial: `emulator-5554`
- Log: `tools/emulator/emulator.log`
- Instelbaar via omgevingsvariabelen: `AVD`, `EMU_PORT`, `EMU_GPU` (standaard `auto`),
  `BOOT_TIMEOUT`, `SYSTEM_IMAGE`, `DEVICE`, `ANDROID_SDK_ROOT`
