# NZB+ bouwplan

NZB+ is een Android-app (Samsung Galaxy Tab A9+, Android 16) die NZB-bestanden downloadt van Usenet,
zoals [SABnzbd](https://github.com/sabnzbd/sabnzbd): wachtrij, NNTP-downloads over meerdere verbindingen,
yEnc-decodering, par2-controle en -reparatie, uitpakken van RAR/7z/zip en een geschiedenis.

## Architectuur

```
:core  (pure Kotlin/JVM, snel te testen op de Mac)
  core/api/Contracts.kt     gedeelde interfaces en datamodellen  <- het contract tussen alle onderdelen
  core/model/Nzb.kt         NzbDocument / NzbFile / NzbSegment
  core/nzb                  NzbParser-implementatie                       (fase 2: protocol)
  core/yenc                 YencDecoder-implementatie (+ CRC32)           (fase 2: protocol)
  core/nntp                 NNTP-client met TLS, AUTHINFO, pool           (fase 2: protocol)
  core/engine               DownloadEngine : DownloadManager              (fase 2: engine)
  core/postproc             Par2Processor / ArchiveExtractor via externe binaries (fase 2: postproc)

:app   (Android, Jetpack Compose, minSdk 29, target 37)
  ui/**                     tablet-UI in SABnzbd-stijl                    (fase 2: ui)
  data/**, service/**,      DataStore-instellingen, foreground service,   (fase 2: android)
  NzbPlusApplication,       AppContainer, notificaties, verplaatsen naar
  MainActivity, Manifest    Download/NZB+ of SAF-map, .nzb openen/delen
  src/main/jniLibs/**       par2 en unrar als native executables          (fase 2: postproc)
  res/mipmap*, drawable/ic_launcher*  app-icoon                           (fase 2: icon)

tools/                      NNTP-testserver, fixture-generator, emulator-scripts (fase 2: testinfra)
```

Postprocessing werkt net als SABnzbd met externe programma's: `par2` (par2cmdline-turbo) en `unrar`
worden met de NDK gecompileerd voor `arm64-v8a` en `x86_64`, als `libpar2.so` / `libunrar.so` in
`jniLibs` gezet en vanuit `applicationInfo.nativeLibraryDir` gestart. In `:core` zit alleen de
Kotlin-code die zo'n binary aanroept en de uitvoer leest, met het pad naar de binary als parameter.
Daardoor is die code op de Mac te testen met de Mac-versies van dezelfde programma's.

## Fases

1. **Basis** (klaar): project, welkomstscherm, CI-workflow, `:core` met contracten.
2. **Parallel bouwen** met subagents, elk in een eigen git-worktree en branch:
   `protocol`, `engine`, `postproc`, `ui`, `android`, `testinfra`, `icon`.
3. **Integratie**: branches samenvoegen, `AppContainer` koppelt de echte implementaties,
   end-to-end test op de emulator tegen de lokale NNTP-testserver.
4. **Tablet**: installeren op de Galaxy Tab via ADB, end-to-end test, bugs oplossen.
5. **Afronden**: README, CI groen, release met APK.

## Afspraken voor alle subagents

- Werk alleen in je eigen worktree en alleen in de bestanden die bij jouw onderdeel horen (zie
  hierboven). Moet je iets buiten je eigen bestanden aanpassen, houd het dan minimaal en noem het in je eindrapport.
- `core/api/Contracts.kt` en `core/model/Nzb.kt` zijn het contract. Wijzig ze niet; heb je een
  aanvulling nodig, voeg dan een eigen interface toe in je eigen package en meld het.
- Dependencies staan in `gradle/libs.versions.toml`. Voeg alleen toe wat echt nodig is.
- Bouwen: `export JAVA_HOME=$(/usr/libexec/java_home -v 17)` en dan `./gradlew :core:test` of
  `./gradlew :app:assembleDebug`. De Android SDK staat in `/opt/homebrew/share/android-commandlinetools`
  (`local.properties` maak je aan met `sdk.dir=...`; die staat in `.gitignore`).
- Gebruik `--console=plain` en houd Gradle-uitvoer kort (`-q`, `tail`).
- Android-skills van Google staan in `~/.claude/plugins/marketplaces/android-skills/` (lees de
  `SKILL.md` die bij je taak past). De `android` CLI staat in `~/.local/bin/android`.
- Commit in je eigen branch met duidelijke berichten. Niet pushen en niet naar `main` mergen; dat
  doet de coördinator.
- Kotlin-stijl: 2 spaties inspringen, zoals de bestaande code. Commentaar alleen waar het iets uitlegt.

## Huisstijl

Donker navy `#0F1B2D` als achtergrond, amber `#FFB300` als accent (knipoog naar het geel van
SABnzbd), wit `#FFFFFF` voor tekst en lijnen. Icoon en UI-thema gebruiken dezelfde kleuren.
De UI is meertalig: Engels is de standaard (`values/`), met vertalingen in het Nederlands,
Duits en Frans (`values-nl/`, `values-de/`, `values-fr/`), in de woorden die SABnzbd en NZBGet
gebruiken (Wachtrij/Queue/Warteschlange/File d'attente).

## Talen

- Alle tekst voor de gebruiker staat in string-resources, ook meldingen, notificaties, de status
  van de bewaakte map en opmaak (eenheden, duur, "vandaag"/"gisteren"). Getallen en datums volgen
  de taal (`ui/format/Formatters.kt`, klasse `Formats`).
- `:core` heeft geen Android-resources en geeft meldingen door als `UserMessage`
  (`MessageKey` + argumenten, `core/api/UserMessage.kt`); de app zet ze om in
  `ui/text/Messages.kt`. Een sleutel wordt opgeslagen in history.json: nooit hernoemen of
  verwijderen, alleen achteraan toevoegen. Oude geschiedenis zonder sleutel toont de opgeslagen
  (Nederlandse) tekst.
- Taal per app: `res/xml/locales_config.xml` en `androidResources.localeFilters` (en, nl, de, fr),
  en een keuze in Instellingen › Taal (`app/AppLanguage.kt`: LocaleManager vanaf Android 13,
  daaronder een eigen voorkeur die in `attachBaseContext` wordt toegepast).
- Nieuwe tekst: voeg hem toe aan alle vier de mappen. `MessagesTest` en lint (`MissingTranslation`)
  vangen ontbrekende vertalingen af.
