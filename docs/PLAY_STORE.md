# NZB+ op Google Play: stappenplan voor een particuliere ontwikkelaar in Nederland

App: **NZB+** (`nl.milzor.nzbplus`), een native Usenet/NZB-downloader voor Android-tablets. Open source (Apache-2.0, github.com/Milzor/nzbplus), met een gebundelde par2-binary (GPL-2.0-or-later) en unrar (freeware-licentie).
Verdienmodel: beperkt gratis (bijv. 1 NZB per dag) en daarnaast één automatisch verlengend abonnement van €3 per maand voor onbeperkt gebruik, met de eerste 7 dagen gratis.
Ontwikkelaar: Remco Overdevest (GitHub "Milzor"), privéproject naast een baan in loondienst.

Stand van zaken: **23 december 2026**. Elk feit heeft een bronlink. Wat ik niet in een actuele officiële bron kon bevestigen, staat gemarkeerd als **[niet geverifieerd]**. Dit document is geen fiscaal of juridisch advies.

---

## Wat moet ik zelf doen (checklist, op volgorde)

1. **Kies het accounttype.** Neem een persoonlijk account, tenzij je eerst een eenmanszaak met D-U-N-S-nummer opzet (zie §1.1 en §1.4). De keuze bepaalt de testplicht en welke gegevens openbaar worden.
2. **Check je arbeidsovereenkomst** op een nevenwerkzaamhedenbeding en een IE-clausule. Dit is eigen advies, geen bron.
3. **Maak het ontwikkelaarsaccount aan** en betaal eenmalig US$25: [Play Console-registratie](https://support.google.com/googleplay/android-developer/answer/6112435). Daarna:
   - identiteit verifiëren;
   - telefoon en e-mail verifiëren met een eenmalige code;
   - apparaatverificatie in de Play Console-app: [device verification](https://support.google.com/googleplay/android-developer/answer/14316361).
4. **Doe direct de trader-verklaring (DSA).** Voor nieuwe accounts moet dat meteen: [trader status](https://support.google.com/googleplay/android-developer/answer/17594752). Weet vooraf dat je adres en telefoonnummer dan openbaar worden (§1.3).
5. **Maak het betalingsprofiel aan** en koppel je bankrekening (§2). De verificatie duurt tot 5 dagen: [vereiste gegevens](https://support.google.com/googleplay/android-developer/answer/13628312).
6. **Zet een privacybeleid online** (HTML, geen PDF) en link het ook in de app: [User Data-beleid](https://support.google.com/googleplay/android-developer/answer/10144311).
7. **Maak de build Play-klaar** (§4.8 t/m §4.11):
   - targetSdk 36;
   - Android App Bundle (AAB);
   - Play Billing Library 8 of 9;
   - native binaries 16 KB-aligned;
   - downloads via user-initiated data transfer jobs (UIDT) of `dataSync`;
   - géén `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
8. **Bouw een demo- of reviewmodus** en schrijf instructies voor de reviewers (§4.5).
9. **Maak de app aan in Play Console.** Vul daarna alle declaraties onder *App content* in (§4): privacy, Data safety, content rating, doelgroep, advertenties, app-toegang en foreground services.
10. **Maak het abonnement aan** (§3): product-ID, base plan van €3 per maand en een offer met 7 dagen gratis proef voor nieuwe klanten.
11. **Maak de store listing in 4 talen** met icoon, feature graphic en tablet-screenshots (§7).
12. **Start een gesloten test** met minstens 12 testers die 14 dagen onafgebroken opted-in zijn: [testvereisten](https://support.google.com/googleplay/android-developer/answer/14151465). Zet de testers ook als licentietester, dan kunnen ze gratis testaankopen doen.
13. **Vraag productietoegang aan** via Dashboard, *Apply for production*. De beoordeling duurt meestal 7 dagen of minder.
14. **Dien de productierelease in.** Reken op een review van maximaal 7 dagen, of langer: [Publish your app](https://support.google.com/googleplay/android-developer/answer/9859751).
15. **Regel het fiscale deel:**
    - Inkomsten aangeven bij de Belastingdienst als winst of als resultaat uit overige werkzaamheden.
    - Btw-positie bepalen (verlegd naar Google of KOR).
    - Eventueel inschrijven bij de KVK.
    - Zie §2.4. Leg dit voor aan een adviseur.
16. **Regel het gratis abonnement voor je vader** (§9).

---

## 1. Ontwikkelaarsaccount

### 1.1 Persoonlijk of organisatie

| | Persoonlijk | Organisatie |
|---|---|---|
| Bedoeld voor | "student, hobbyist, or amateur developer" ([bron](https://support.google.com/googleplay/android-developer/answer/13634885)) | bedrijven, "commercial, industrial, professional" activiteiten ([bron](https://support.google.com/googleplay/android-developer/answer/13634885)) |
| Mag geld verdienen | Ja: "can monetize on Google Play using a payments profile" ([bron](https://support.google.com/googleplay/android-developer/answer/13634885)) | Ja |
| D-U-N-S-nummer | Niet nodig | Verplicht. Gratis bij Dun & Bradstreet, maar het kan tot 30 dagen duren ([bron](https://support.google.com/googleplay/android-developer/answer/13628312)) |
| Testplicht (12 testers, 14 dagen) | Ja, voor accounts aangemaakt na 13 november 2023 ([bron](https://support.google.com/googleplay/android-developer/answer/14151465)) | Nee. De regel geldt alleen voor persoonlijke accounts |
| Apparaatverificatie | Ja, een niet-geroot Android-toestel met Android 10 of hoger ([bron](https://support.google.com/googleplay/android-developer/answer/14316361)) | Nee |
| Openbaar op Play | Juridische naam, land en ontwikkelaars-e-mail. Bij monetisering ook het volledige adres. Als trader ook het telefoonnummer ([bron](https://support.google.com/googleplay/android-developer/answer/13628312)) | Juridische naam, D-U-N-S, adres, e-mail en telefoon ([bron](https://support.google.com/googleplay/android-developer/answer/13628312)) |

Een organisatieaccount is verplicht voor onder meer financiële apps, gezondheidsapps, VPN-apps en overheidsapps ([bron](https://support.google.com/googleplay/android-developer/answer/13634885)). NZB+ valt daar niet onder.

**Kosten:** eenmalig US$25. Betalen gaat met een creditcard of debitcard; prepaidkaarten worden niet geaccepteerd ([bron](https://support.google.com/googleplay/android-developer/answer/6112435)).

### 1.2 Identiteitsverificatie

- Je juridische naam en adres komen uit het gekoppelde Google-betalingsprofiel en moeten geverifieerd worden ([bron](https://support.google.com/googleplay/android-developer/answer/13628312)).
- Google kan om een identiteitsbewijs en een creditcard op jouw naam vragen ([bron](https://support.google.com/googleplay/android-developer/answer/6112435)).
- Contact-e-mail, contacttelefoon en ontwikkelaars-e-mail verifieer je met een eenmalige code. Ze moeten zolang het account bestaat werkend blijven ([bron](https://support.google.com/googleplay/android-developer/answer/13628312)).
- Om te monetiseren verifieer je ook een betaalmethode, met een proefstorting of met officiële bankdocumenten. Dat kan tot 5 dagen duren ([bron](https://support.google.com/googleplay/android-developer/answer/13628312)).

### 1.3 Openbare gegevens en de DSA-traderstatus (belangrijk)

- **Nu al:** accounts die geld verdienen met betaalde apps of in-app-aankopen "must show their full address on Google Play". Dat adres komt uit het Google-betalingsprofiel ([bron](https://support.google.com/googleplay/android-developer/answer/13634081)).
- **Trader-verklaring:** bestaande accounts moeten die uiterlijk **1 februari 2027** invullen. Nieuwe accounts doen dat direct bij het aanmaken ([bron](https://support.google.com/googleplay/android-developer/answer/17594752)).
- **Vanaf 1 maart 2027 geldt het wereldwijd:** traders met een persoonlijk account krijgen een telefoonnummer en adres op Play. Letterlijk: "your address will also be publicly displayed" ([bron](https://support.google.com/googleplay/android-developer/answer/17594752)). In de EER en het VK staat dan ook je trader-naam bij "Offered by", en je moet per app een link naar je Terms of Service opgeven.
- **Ben je trader?** Een winstoogmerk is een indicator, bijvoorbeeld "paid apps, in-app purchases". Een abonnement van €3 per maand wijst dus sterk richting trader ([bron](https://support.google.com/googleplay/android-developer/answer/17594752)).
- **Ten onrechte "non-trader" kiezen** kan leiden tot schorsing of beëindiging van het account ([bron](https://support.google.com/googleplay/android-developer/answer/17594752)).

**Kun je voorkomen dat je woonadres openbaar wordt?**

- Het adres op Play is het adres uit je Google-betalingsprofiel ([bron](https://support.google.com/googleplay/android-developer/answer/13634081)).
- Google zegt nergens of een zakelijk adres of postbus mag. **[niet geverifieerd]** Volgens berichten in de community moet het om het geverifieerde woonadres gaan en zijn postbussen niet toegestaan ([9to5google, 27-11-2026](https://9to5google.com/2026/11/27/android-app-developers-will-have-to-publicly-post-address-phone-number-in-2027/)). Dat is geen officiële bron.
- **Optie A: persoonlijk account accepteren.** Je woonadres staat dan nu al op Play zodra je monetiseert, en vanaf 1 maart 2027 ook je telefoonnummer. Gebruik eventueel een apart (prepaid) nummer als contacttelefoon. Dat is eigen advies.
- **Optie B: eenmanszaak met organisatieaccount.**
  - Een eenmanszaak kan bij de KVK haar bezoekadres laten afschermen. Daarvoor moet er een openbaar postadres in het Handelsregister staan dat niet gelijk is aan je woon- of bezoekadres ([KVK](https://www.kvk.nl/over-het-handelsregister/afschermen-van-je-bezoekadres-wat-is-mogelijk/)).
  - Voor een organisatieaccount op Play heb je een D-U-N-S-nummer nodig. Daarna gelden het organisatieadres en de organisatietelefoon ([bron](https://support.google.com/googleplay/android-developer/answer/13628312)).
  - **[niet geverifieerd]** of Google een eenmanszaak met een zakelijk of virtueel adres als organisatie accepteert, en of D&B een D-U-N-S toekent aan een eenmanszaak zonder eigen bezoekadres.
  - Bijkomend voordeel: geen testplicht van 12 testers en 14 dagen, en geen apparaatverificatie.
  - Nadeel: het D-U-N-S-traject duurt tot 30 dagen, en een eenmanszaak brengt fiscale en administratieve verplichtingen mee.

### 1.4 Is een KVK-inschrijving nodig?

- De KVK schrijft je in als je aan alle drie criteria voldoet ([KVK](https://www.kvk.nl/starten/moet-ik-mijn-bedrijf-inschrijven-bij-kvk/)):
  1. Je levert zelfstandig producten of diensten.
  2. Je vraagt een prijs waarmee je geld verdient.
  3. Je levert regelmatig aan anderen dan familie of vrienden.
- Een hobby die alleen geld kost telt niet ([KVK](https://www.kvk.nl/starten/moet-ik-mijn-bedrijf-inschrijven-bij-kvk/)).
- Wie af en toe wat bijverdient, hoeft zich meestal niet in te schrijven, maar geeft de inkomsten wel op bij de Belastingdienst ([KVK](https://www.kvk.nl/wetten-en-regels/werk-je-zwart-als-je-een-beetje-bijklust/)).
- Inschrijven kost eenmalig €85,15 ([KVK](https://www.kvk.nl/inschrijven/inschrijfvergoeding/)). Het bedrag wordt jaarlijks geïndexeerd, dus controleer het actuele bedrag.
- Google Play eist geen KVK-inschrijving voor een persoonlijk account. Het abonnement is een regelmatige, betaalde dienst aan onbekenden, dus criteria 1 tot en met 3 lijken van toepassing. Laat dit door de KVK of een adviseur bevestigen; het is geen juridisch oordeel.

### 1.5 Testplicht voor nieuwe persoonlijke accounts

- Je hebt een **gesloten test** nodig met **minstens 12 testers** die **14 dagen onafgebroken** opted-in zijn ([bron](https://support.google.com/googleplay/android-developer/answer/14151465)).
- Een tester die zich afmeldt en weer aanmeldt, begint opnieuw aan de 14 dagen.
- Daarna vraag je productietoegang aan via **Dashboard, Apply for production**. Je beantwoordt vragen over de test, de app en hoe klaar je bent voor productie. De beoordeling duurt "usually seven days or less".
- Bij te weinig testers of te weinig betrokkenheid kan Google vragen om langer te testen.

**Testers werven en beheren:**
- Gebruik bij voorkeur een **Google Group**. Er is geen limiet op de groepsgrootte; leden moeten eerst lid worden van de groep en daarna opt-in doen ([bron](https://support.google.com/googleplay/android-developer/answer/9845334)).
- Een e-maillijst kan ook, met maximaal 2.000 adressen per lijst.
- De opt-in-link verschijnt pas als de testtrack de status "Published" heeft.
- Werf in deze volgorde: familie, vrienden en collega's met een Android-toestel (tablet is niet verplicht), daarna Usenet-communities en tester-uitwisselgroepen. Die laatste route is community-praktijk en **[niet geverifieerd]**.
- Vraag testers om de app echt te gebruiken. Google beoordeelt "tester engagement".
- Testers betalen normaal echt voor aankopen. Zet ze daarom als **licentietester** in Play Console, dan kunnen ze gratis testaankopen doen op testtracks ([bron](https://developer.android.com/google/play/billing/test)).
- Organiseer een eigen feedbackkanaal. Testers kunnen geen openbare reviews achterlaten ([bron](https://support.google.com/googleplay/android-developer/answer/9845334)).

### 1.6 Android developer verification (relevant voor APK's buiten Play)

- Vanaf 30 september 2026 geldt verificatie in Brazilië, Indonesië, Singapore en Thailand. In 2027 volgt een wereldwijde uitrol voor alle apps op gecertificeerde toestellen ([bron](https://developer.android.com/developer-verification)).
- Play registreert "99% of apps" automatisch. Apps die je buiten Play verspreidt, zoals een APK op GitHub met een andere signing key, registreer je zelf via Play Console.
- **[niet geverifieerd]** hoe dit precies uitpakt voor GitHub-releases van NZB+ met een eigen key. Er is een aparte gids voor open-source apps ([bron](https://developer.android.com/developer-verification/guides/open-source-app-registration)).

---

## 2. Betalingsprofiel, kosten, uitbetaling en belasting

### 2.1 Betalingsprofiel

- Je koppelt een Google-betalingsprofiel met je juridische naam, adres en bankrekening. Daarna verifieer je een betaalmethode, met een proefstorting of met bankdocumenten, binnen ongeveer 5 dagen ([bron](https://support.google.com/googleplay/android-developer/answer/13628312)).
- Wijzig je naam of adres binnen hetzelfde land, dan doe je dat in het Payments Center. Wijzig je het land, dan heb je een nieuw, geverifieerd profiel nodig ([bron](https://support.google.com/googleplay/android-developer/answer/13634081)).
- Belastinginformatie vul je in het betalingsprofiel in. **[niet geverifieerd]** welke formulieren of vragen je daar als Nederlandse particulier precies krijgt.

### 2.2 Servicekosten Google (abonnementen)

- Sinds **30 juni 2026** gelden in de **EER, het VK en de VS** gescheiden kosten ([Android Developers Blog, 24-06-2026](https://android-developers.googleblog.com/2026/06/play-expanded-billing.html)):
  - een **service fee van 10%** op alle automatisch verlengende abonnementen ("This 10% service fee also applies to all auto-renewing subscriptions");
  - een **billing fee van 5%** bij gebruik van Google Play Billing ("In the United States, United Kingdom, and the European Economic Area, the billing fee is set at 5%").
- Samen is dat **15% voor abonnementen via Play Billing in de EER**. Het tarievenoverzicht noemt voor abonnementen "10% + 5% billing fee" ([bron](https://support.google.com/googleplay/android-developer/answer/112622)).
- In markten die nog niet over zijn: 15% voor abonnementen ([bron](https://support.google.com/googleplay/android-developer/answer/112622)).
- **[niet geverifieerd]** of je je in Play Console nog apart moet aanmelden (zoals vroeger voor de 15%-tier) om dit tarief te krijgen. Controleer het in Play Console.
- **Rekenvoorbeeld** (eigen berekening, NL-btw 21%): €3,00 inclusief btw is €2,48 exclusief btw. Min 15% blijft er ongeveer **€2,11 per maand per abonnee** over. Bij andere btw-tarieven in andere EU-landen wijkt dit iets af.

### 2.3 Uitbetaling

- Transacties van de 1e tot het eind van de maand worden uitbetaald "around the 15th of the following month" ([bron](https://support.google.com/googleplay/android-developer/answer/137997)).
- Het minimumbedrag is US$1 voor uitbetaling in lokale valuta.
- Je bank kan nog enkele dagen nodig hebben om het bedrag bij te schrijven.

### 2.4 Btw en inkomstenbelasting

**Btw op consumentenaankopen:**
- Voor EU-klanten die via Play Billing kopen, is Google "responsible for determining, charging, and remitting VAT". Prijzen in Nederland zijn inclusief btw ([bron](https://support.google.com/googleplay/android-developer/answer/138000)).
- Google is in de genoemde landen de "geregistreerde verkoper" (merchant of record) ([Developer Distribution Agreement, art. 3.4](https://play.google.com/about/developer-distribution-agreement.html?hl=nl)).
- Jij draagt dus geen consumenten-btw af. Uitzondering: alternatieve billing ([bron](https://support.google.com/googleplay/android-developer/answer/138000)).

**Wat je zelf nog moet regelen (feitelijk, geen advies):**

- **Inkomstenbelasting:**
  - Je inkomsten zijn óf *winst uit onderneming* óf *resultaat uit overige werkzaamheden*. De Belastingdienst toetst eerst op onderneming, met criteria als zelfstandigheid, kapitaal, tijd, meerdere klanten, zichtbaarheid en ondernemersrisico ([Belastingdienst](https://www.belastingdienst.nl/wps/wcm/connect/bldcontentnl/belastingdienst/zakelijk/winst/inkomstenbelasting/wanneer_bent_u_ondernemer_voor_de_inkomstenbelasting/wanneer_bent_u_ondernemer_voor_de_inkomstenbelasting)).
  - Bij resultaat uit overige werkzaamheden heb je geen recht op ondernemersfaciliteiten, zoals de zelfstandigenaftrek.
  - Zie ook [Inkomsten uit overig werk](https://www.belastingdienst.nl/wps/wcm/connect/fisin/fisin2025/inkomsten_uit_overig_werk).
- **Btw-positie tegenover Google:**
  - Jouw "levering" gaat naar een Google-entiteit. Het contract noemt onder meer Google Ireland Limited en Google Commerce Limited, beide in Dublin ([DDA](https://play.google.com/about/developer-distribution-agreement.html?hl=nl)).
  - **[niet geverifieerd]** welke entiteit precies jouw wederpartij is. Kijk dat na in je betalingsprofiel en de uitbetalingsdocumenten.
  - Een dienst aan een ondernemer in een ander EU-land is normaal "verlegd". Die geef je aan in rubriek 3b en op de opgaaf ICP ([Belastingdienst: btw verleggen](https://www.belastingdienst.nl/wps/wcm/connect/bldcontentnl/belastingdienst/zakelijk/btw/btw_berekenen_aan_uw_klanten/waarover_btw_berekenen/verleggingsregeling/hoe_werkt_btw_verleggen), [Opgaaf ICP](https://www.belastingdienst.nl/wps/wcm/connect/bldcontentnl/belastingdienst/zakelijk/btw/zakendoen_met_het_buitenland/goederen_en_diensten_naar_andere_eu_landen/opgaaf_icp/opgaaf_icp)).
- **KOR (kleineondernemersregeling):**
  - Je omzet mag maximaal €20.000 per kalenderjaar zijn.
  - Aanmelden moet minstens 4 weken vóór het tijdvak waarin de regeling moet ingaan.
  - Je zit er minimaal 3 jaar aan vast.
  - Bronnen: [KOR-voorwaarden](https://www.belastingdienst.nl/wps/wcm/connect/nl/btw/content/kor-voorwaarden) en [KOR-overzicht](https://www.belastingdienst.nl/wps/wcm/connect/bldcontentnl/belastingdienst/zakelijk/btw/hoe_werkt_de_btw/kleineondernemersregeling/kleineondernemersregeling).
  - **[niet geverifieerd]** of de KOR zin heeft bij diensten die naar Ierland verlegd worden. Laat dit beoordelen.
- **Advies:** leg dit één keer voor aan een belastingadviseur of de BelastingTelefoon voordat de eerste uitbetaling binnenkomt.

---

## 3. Het abonnement in Play Console

### 3.1 Opbouw

- Een **subscription** is de set voordelen ([bron](https://support.google.com/googleplay/android-developer/answer/12154973)).
- Een **base plan** legt de factuurperiode, het verlengingstype en de prijs vast.
- Een **offer** is een korting voor gebruikers die aan de voorwaarden voldoen.

| Onderdeel | Voorstel | Regels |
|---|---|---|
| Product-ID | `nzbplus_premium` | Begint met een kleine letter of cijfer. Toegestaan zijn `_` en `.`, maximaal 40 tekens. Uniek, kan niet worden gewijzigd of hergebruikt. `android.test*` is verboden ([bron](https://support.google.com/googleplay/android-developer/answer/140504)) |
| Base plan-ID | `monthly` | Kleine letters, cijfers en koppeltekens. Na activatie niet te wijzigen of te hergebruiken ([bron](https://support.google.com/googleplay/android-developer/answer/140504)) |
| Base plan | Monthly, Auto-renewing, €3 | Mogelijke periodes: weekly, every 4 weeks, monthly, every 2, 3, 4, 6 of 8 months, yearly ([bron](https://support.google.com/googleplay/android-developer/answer/140504)) |
| Offer | `trial-7d`: free trial 7 dagen | Een proefperiode kan 3 dagen tot 3 jaar duren ([bron](https://support.google.com/googleplay/android-developer/answer/12154973)) |
| Geschiktheid | *New customer acquisition*, "Never had any subscription in this app" | Gebruikers die niet in aanmerking komen, kunnen het base plan nog wel kopen ([bron](https://support.google.com/googleplay/android-developer/answer/12154973)) |

- Offers kunnen alleen op automatisch verlengende base plans ([bron](https://support.google.com/googleplay/android-developer/answer/12154973)).
- Een abonnement is pas beschikbaar als er minstens één base plan actief is ([bron](https://support.google.com/googleplay/android-developer/answer/140504)).

### 3.2 Lokale prijzen

- Play rekent je prijs om naar lokale valuta, telt in bepaalde landen belasting op en past lokale prijspatronen en de wisselkoers van die dag toe. Opnieuw berekenen doe je handmatig ([bron](https://support.google.com/googleplay/android-developer/answer/6334373)).
- In Nederland zijn prijzen inclusief btw. Controleer in het prijsscherm of de NL-prijs echt **€3,00 inclusief btw** wordt. Pas hem anders per land aan. **[niet geverifieerd]** of je bij een standaardprijs van €3 automatisch op €3,00 of op een "charmed" bedrag uitkomt.
- Prijssjablonen bestaan sinds 27 oktober 2025 niet meer. Prijzen beheer je nu per product ([bron](https://support.google.com/googleplay/android-developer/answer/6334373)).

### 3.3 Grace period en account hold

- **Grace period** staat standaard aan. De gebruiker houdt toegang terwijl Google een mislukte betaling opnieuw probeert. Je kunt de lengte aanpassen of de grace period uitzetten ([bron](https://developer.android.com/google/play/billing/lifecycle/subscriptions)).
- **Account hold** staat standaard aan, met een duur van "60 days minus any grace period duration". Tijdens account hold heeft de gebruiker geen toegang ([bron](https://support.google.com/googleplay/android-developer/answer/140504)).
- De app moet beide toestanden netjes afhandelen: toegang tijdens grace period, geen toegang tijdens hold.

### 3.4 Wat de app moet doen

- **Aankopen bevestigen binnen 3 dagen.** Anders volgt "automatically refunded and entitlement revoked". Het venster begint pas bij PURCHASED, niet bij PENDING ([bron](https://developer.android.com/google/play/billing/integrate)).
- **Play Billing Library:**
  - Versie 7 is uitgefaseerd per 31 augustus 2026, met uitstel tot 1 november 2026. Versie 8 vervalt op 31 augustus 2027 ([bron](https://developer.android.com/google/play/billing/deprecation-faq)).
  - Gebruik **9.x**. De nieuwste is 9.2.1 van 8 december 2026 ([release notes](https://developer.android.com/google/play/billing/release-notes)).
- **Server-side verificatie en RTDN zijn niet verplicht, wel aanbevolen.**
  - Google beveelt aan aankopen op een eigen backend te verifiëren ("strongly recommend passing the token to your secure backend").
  - RTDN noemt Google iets wat je "can also choose to listen to" ([bron](https://developer.android.com/google/play/billing/integrate)).
  - De library heeft zelf `acknowledgePurchase()` en `isAcknowledged()` ([bron](https://developer.android.com/google/play/billing/lifecycle/subscriptions)).
  - Voor een app zonder account en zonder backend is client-side bevestigen en controleren met `queryPurchasesAsync()` werkbaar.
  - Nadeel: client-side controles zijn te omzeilen. Bij open source is dat sowieso het geval.
  - Voordeel: geen backend betekent ook geen gegevensverzameling (§4.2).
- **Transparantie over de proefperiode** (Subscriptions-beleid). Vermeld vóór de inschrijving ([bron](https://support.google.com/googleplay/android-developer/answer/9900533)):
  - hoe lang de proef duurt;
  - dat het abonnement daarna automatisch betaald verlengt;
  - de prijs daarna;
  - hoe je opzegt;
  - dat de app ook zonder proef bruikbaar is (de gratis 1-NZB-per-dag-modus).
  - Verplicht is ook "an easy-to-use, online method to cancel" in de app, bijvoorbeeld een link naar het Play-abonnementencentrum.

### 3.5 In Play Console aanmaken

De code is klaar, maar staat uit: `BillingConfig.ENABLED = false` in
`app/src/main/kotlin/nl/milzor/nzbplus/billing/BillingConfig.kt`. Zolang dat zo is, is er geen
daglimiet, geen paywall en geen abonnementsscherm, en maakt de app geen `BillingClient` aan.

Aanmaken in Play Console (**Monetize with Play → Products → Subscriptions**). De ID's moeten exact
zo heten, want de app zoekt ze op (`PremiumProduct` in `billing/Entitlement.kt`):

| Wat | Waarde |
|---|---|
| Product-ID (subscription) | `nzbplus_premium` |
| Base plan-ID | `monthly`, auto-renewing, maandelijks, €3,00 (inclusief btw, controleer de NL-prijs) |
| Offer-ID | `trial-7d`, free trial 7 dagen, geschiktheid *New customer acquisition* |
| Package name | `nl.milzor.nzbplus` |

Daarna aanzetten:

1. Activeer base plan en offer (een abonnement zonder actief base plan is niet te koop).
2. Voeg testaccounts toe onder **Settings → License testing**; die betalen niet en krijgen versnelde verlengingen.
3. Zet `NZBPLUS_UNLOCK_HASH` als repository-secret (en `unlockHash=` lokaal) als je cadeaucodes wilt (§9.4).
4. Zet `BillingConfig.ENABLED = true`. Dat is de enige codewijziging.
5. Upload een build naar een interne of gesloten testtrack (Play Billing werkt alleen met een app die via Play is geïnstalleerd) en test: 1 gratis NZB, paywall bij de tweede, proefperiode, opzeggen, account hold, herstellen en een cadeaucode.
6. Vul het Data safety-formulier aan (aankoopgeschiedenis via Google Play) en vermeld de proefvoorwaarden in de store listing.

---

## 4. App content-declaraties en technische eisen

### 4.1 Privacybeleid

- Elke app heeft er een nodig, ook als hij geen data verzamelt. De link moet in Play Console **en** in de app staan ([bron](https://support.google.com/googleplay/android-developer/answer/10144311)).
- Vereisten:
  - een actieve, openbare, niet-geogeblokkeerde URL, "no PDFs";
  - duidelijk gelabeld als privacybeleid;
  - ontwikkelaarsgegevens en een contactpunt;
  - welke data je verwerkt, hoe je die beveiligt, en je beleid voor bewaren en verwijderen;
  - de naam van de ontwikkelaar of de app.
- Een praktische plek is GitHub Pages, bijvoorbeeld milzor.github.io/nzbplus/privacy.

### 4.2 Data safety-formulier

- **Verplicht voor elke app op een gesloten, open of productietrack**, ook als de app niets verzamelt ([bron](https://support.google.com/googleplay/android-developer/answer/10787469)).
- "Collect" betekent: data van het toestel af sturen. Verwerking alleen op het toestel telt niet ([bron](https://support.google.com/googleplay/android-developer/answer/10787469)).
- NZB+ stuurt inloggegevens en verzoeken naar de **Usenet-server die de gebruiker zelf kiest**, niet naar de ontwikkelaar. De help noemt dit geval niet expliciet. Het dichtstbijzijnde voorbeeld is uploaden naar de eigen cloudopslag van de gebruiker: geen declaratie nodig als "your app never collects or accesses the data in question".
- Waarschijnlijk juiste invulling: **"geen data verzameld, geen data gedeeld"**. **[niet geverifieerd]** voor door de gebruiker gekozen servers.
- Voeg geen crash-SDK of analytics toe, anders klopt deze declaratie niet meer.

### 4.3 Content rating (IARC)

- Verplicht: "All apps must have a content rating from the IARC". Je vult de vragenlijst eerlijk in en werkt hem bij als de inhoud verandert ([bron](https://support.google.com/googleplay/android-developer/answer/9898843)).
- Een verkeerde voorstelling kan tot verwijdering leiden.
- **[niet geverifieerd]** hoe de vragenlijst het downloaden van willekeurige bestanden van een eigen server behandelt. Beantwoord vragen over onbeperkte internettoegang of het delen van content naar waarheid.

### 4.4 Doelgroep en advertenties

- Je moet een doelgroep (leeftijdsgroep) opgeven. Daarvoor moeten de advertentieverklaring, de app-toegang en het privacybeleid al ingevuld zijn ([bron](https://support.google.com/googleplay/android-developer/answer/9867159)).
- Advies: kies **18+**. Dan valt de app niet onder het Families-beleid. Dat is eigen advies.
- Advertenties: kies **"Nee, bevat geen advertenties"**.

### 4.5 App-toegang (instructies voor reviewers)

- Als delen van de app achter inlog, lidmaatschap of een paywall zitten, moet je toegangsgegevens geven waarmee reviewers "fully and freely access and review the app behind the paywall" ([bron](https://support.google.com/googleplay/android-developer/answer/15748846)).
- Inloggegevens moeten altijd werken, herbruikbaar zijn, overal geldig zijn en in het Engels staan.
- Je kunt maximaal 5 sets instructies opgeven ([bron](https://support.google.com/googleplay/android-developer/answer/9859455)).

**Probleem:** een reviewer heeft geen Usenet-account. Mogelijke oplossingen, met de beste eerst (eigen advies, gebaseerd op de eisen hierboven):

1. **Ingebouwde demomodus** met een lokaal gesimuleerde NNTP-server en een meegeleverde voorbeeld-NZB, bijvoorbeeld een open-source testbestand. Daarmee kan de reviewer de hele flow doorlopen: downloaden, par2-reparatie en uitpakken. Hiervoor zijn geen externe inloggegevens nodig.
2. **Testaccount bij een Usenet-provider** dat je zelf betaalt. Het moet herbruikbaar zijn en zonder 2FA werken.
3. **Paywall:** beschrijf de gratis modus (1 NZB per dag) en geef een **promotiecode** voor de proef/het abonnement (§9.1). **[niet geverifieerd]** of reviewers zelf proefabonnementen afsluiten.

### 4.6 Foreground services en downloaden op de achtergrond

**Wat Google voorschrijft:**
- Targetet je app Android 14 of hoger, dan moet je elk foreground service-type declareren onder *App content*. Per type geef je op ([bron](https://support.google.com/googleplay/android-developer/answer/13392821)):
  - een beschrijving;
  - de impact voor de gebruiker als de taak wordt onderbroken;
  - een **videolink**;
  - de use case.
- Voor netwerkoverdracht op verzoek van de gebruiker: "we recommend using the user-initiated data transfer job instead of the dataSync foreground service type" ([bron](https://support.google.com/googleplay/android-developer/answer/13392821)).

**`specialUse` is niet geschikt:**
- Dit type dekt use cases "that aren't covered by the other foreground service types" ([bron](https://developer.android.com/develop/background-work/services/fgs/service-types)).
- Downloaden valt al onder `dataSync` ("Data upload or download", "Local file processing") en onder UIDT.
- `specialUse` wordt bij de review handmatig beoordeeld. Gebruik het niet.

**`dataSync`:**
- Geen runtime-permissie nodig.
- Voor apps die Android 15 of hoger targeten geldt een limiet: **samen 6 uur per 24 uur**. Daarna roept het systeem `Service.onTimeout()` aan en moet je binnen enkele seconden `stopSelf()` aanroepen, anders volgt een crash ([bron](https://developer.android.com/develop/background-work/services/fgs/timeout)).
- De teller gaat terug naar nul als de gebruiker de app weer naar de voorgrond haalt.
- Je mag `dataSync` niet starten vanuit `BOOT_COMPLETED`.

**UIDT (user-initiated data transfer job):**
- Beschikbaar vanaf Android 14 (API 34).
- Vereist de permissie `RUN_USER_INITIATED_JOBS`.
- De job moet worden ingepland terwijl de app zichtbaar is, en moet een notificatie tonen.
- Hij kan "for an extended period of time as system conditions allow" draaien ([bron](https://developer.android.com/develop/background-work/background-tasks/uidt)).
- Beleid: alleen gebruiken als de gebruiker de overdracht start, alleen voor netwerkoverdracht, en niet langer dan nodig ([Device and Network Abuse](https://support.google.com/googleplay/android-developer/answer/16273414)).

**Advies voor NZB+:**
- **Downloaden:** UIDT op API 34 en hoger; `dataSync` als fallback op oudere versies.
- **Par2-reparatie en uitpakken:** dit is geen netwerkwerk, dus niet in de UIDT. Gebruik een `dataSync`-FGS ("Local file processing"), gestart vanuit een actie van de gebruiker, en handel de timeout van 6 uur af.
- Neem in de FGS-declaratie een video op waarin de gebruiker een NZB toevoegt en de download met notificatie start.

### 4.7 REQUEST_IGNORE_BATTERY_OPTIMIZATIONS

- Google Play verbiedt het direct aanvragen van een uitzondering op Doze en App Standby, "unless the core function of the app is adversely affected" ([bron](https://developer.android.com/training/monitoring-device-state/doze-standby)).
- De tabel met toegestane gebruiksgevallen noemt chat- en VoIP-apps (zonder FCM), veiligheidsapps, taakautomatisering en bepaalde companion-apps. **Downloadmanagers staan er niet in.**
- Het beleid noemt "Apps that are not eligible for allowlisting and attempt to bypass system power management" als overtreding ([bron](https://support.google.com/googleplay/android-developer/answer/16273414)).
- **Advies:** declareer de permissie niet. Met UIDT of een FGS loopt de download al door. Wil je de gebruiker toch laten kiezen, open dan `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`. Daarvoor is geen permissie nodig ([bron](https://developer.android.com/training/monitoring-device-state/doze-standby)).

### 4.8 Gebundelde native binaries (par2, unrar)

- **Device and Network Abuse-beleid:** "an app may not download executable code (such as dex, JAR, .so files) from a source other than Google Play" ([bron](https://support.google.com/googleplay/android-developer/answer/16273414)). Binaries die **in de AAB zitten** vallen hier niet onder.
- Het beleid zegt niets expliciet over het **uitvoeren** van gebundelde executables. **[niet geverifieerd]** of Play-scans dit apart beoordelen. Vergelijkbare apps die par2 en unrar gebruiken, staan op Play (§5.2).
- **Android 10 W^X-regel:** apps die Android 10 of hoger targeten, kunnen geen `execve()` doen op bestanden in de beschrijfbare home-directory van de app. "Apps should load only the binary code that's embedded within an app's APK file" ([bron](https://developer.android.com/about/versions/10/behavior-changes-10)).
- **Praktijk (eigen technische inschatting, [niet geverifieerd] in een Google-bron):**
  - Lever de binaries mee als `lib/<abi>/libpar2.so` en `libunrar.so` in `jniLibs`.
  - Zet `packaging.jniLibs.useLegacyPackaging = true`, zodat ze worden uitgepakt naar `nativeLibraryDir`.
  - Voer ze daar uit.
- Download nooit nieuwe versies van de binaries buiten Play om.

### 4.9 16 KB-paginagrootte

- Alle apps die Android 15 of hoger targeten, moeten op Play 16 KB-pagina's ondersteunen. **Vanaf 1 februari 2027** kun je updates zonder die ondersteuning niet meer uitbrengen ([bron](https://developer.android.com/guide/practices/page-sizes)).
- Dit geldt voor alle ELF `.so`-bestanden in `lib/`, dus ook voor `libpar2.so` en `libunrar.so`.
- NDK r28 en hoger compileren standaard 16 KB-aligned. Bij oudere NDK's gebruik je `-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384`.
- Je hebt AGP 8.5.1 of hoger nodig ([bron](https://developer.android.com/guide/practices/page-sizes)).
- Controleren kan op drie manieren:
  - APK Analyzer;
  - `check_elf_alignment.sh`;
  - `zipalign -c -P 16 -v 4`.
- Test daarna in de 16 KB-emulator.

### 4.10 Target API, AAB en signing

- **Target API:** nieuwe apps en updates moeten sinds 31 augustus 2026 **Android 16 (API 36)** targeten. Uitstel kon tot 1 november 2026 ([bron](https://support.google.com/googleplay/android-developer/answer/11926878)).
- **Android App Bundle:** sinds augustus 2021 verplicht voor nieuwe apps ([bron](https://developer.android.com/guide/app-bundle)).
- **Play App Signing:**
  - Nieuwe apps worden standaard ingeschreven, met "quantum-ready, hybrid signing with Google-generated keys".
  - Jij houdt de upload key, die je kunt resetten. Google beheert de app signing key ([bron](https://support.google.com/googleplay/android-developer/answer/9842756)).
  - Gevolg voor GitHub-APK's: die zijn met een andere key ondertekend en kunnen niet over de Play-versie heen worden geïnstalleerd. Dat is eigen inschatting.

### 4.11 Samenvatting technische checklist

- [ ] `targetSdk 36`, AAB, Play App Signing
- [ ] Play Billing Library 9.x, acknowledge binnen 3 dagen, grace period en hold afgehandeld
- [ ] UIDT (API 34+) en `dataSync`-fallback; `onTimeout()` geïmplementeerd; geen `specialUse`
- [ ] Geen `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`
- [ ] par2 en unrar als 16 KB-aligned `lib*.so`, uitvoeren vanuit `nativeLibraryDir`
- [ ] Demomodus voor reviewers
- [ ] Privacybeleid-link in de app; abonnement opzeggen via een link naar het Play-abonnementencentrum
- [ ] Licentieteksten in de app (GPL-2.0, unrar, Apache-2.0)

---

## 5. Risico's: intellectueel eigendom en piraterij

### 5.1 Beleid

- Het Intellectual Property-beleid: "We don't allow apps that induce or encourage copyright infringement" ([bron](https://support.google.com/googleplay/android-developer/answer/9888072)).
- Voorbeelden van overtredingen:
  - "Streaming apps that allow users to download a local copy of copyrighted content without authorization";
  - "Apps that encourage users to stream and download copyrighted works, including music and video";
  - een listing waarvan de beschrijving aanzet tot downloaden zonder toestemming.
- Usenet, NZB, P2P en torrents worden niet genoemd. Het risico zit dus in **hoe je de app presenteert**, niet in het protocol.

### 5.2 Vergelijkbare apps op Play (opgezocht op 23-12-2026)

| App | Wat het is | Installaties | Laatst bijgewerkt |
|---|---|---|---|
| [Usenet Panda – NZB Downloader](https://play.google.com/store/apps/details?id=at.mann.usenetpanda) | Native downloader met zoekfunctie, streamen tijdens downloaden, par2, unrar/7z. Advertenties en in-app-aankopen | 10K+ | 25-10-2026 |
| [NZBOctopus](https://play.google.com/store/apps/details?id=com.markusgey.nzboctopus) | Native downloader met indexer-zoekfunctie, RAR-extractie, Pro-aankoop | 500+ | 30-11-2026 |
| [Usenet Astra](https://play.google.com/store/apps/details?id=m.mokrzycki.usenetastra) | Native client, par2-reparatie, RAR/7z uitpakken, eenmalige Pro-aankoop | 100+ | 16-12-2026 |
| [Emerald NZB](https://play.google.com/store/apps/details?id=com.emeraldnzb.app) | Native NNTP-client, PAR2, RAR5-unpack, advertenties | 50+ | 09-12-2026 |
| [nzb360](https://play.google.com/store/apps/details?id=com.kevinforeman.nzb360) | Afstandsbediening voor SABnzbd, NZBGet, Sonarr en Radarr, in-app-aankopen | 100K+ | 19-12-2026 |

**Wat dit zegt:**
- Native NZB-downloaders met par2 en unrar zijn eind 2026 op Play toegestaan en worden actief bijgewerkt.
- Zelfs een app die streamen tijdens het downloaden aanbiedt (Usenet Panda), staat er nog.
- Dat is geen garantie: handhaving gebeurt per app en vaak na meldingen van rechthebbenden.
- Dit is een waarneming. De installatieaantallen en datums zijn van de Play-pagina's met `gl=NL` gehaald.

### 5.3 De app eerlijk beschrijven zonder onnodig risico

Deze aanpak volgt de beleidsvoorbeelden en de manier waarop de concurrenten het doen:

- Zeg duidelijk: **"NZB+ is a download client only. It does not provide any content, indexer or Usenet access. You need your own Usenet provider."** Usenet Panda en Usenet Astra doen dit ook.
- Beschrijf functies, geen content:
  - NNTP over TLS;
  - meerdere servers;
  - wachtrij;
  - par2 verifiëren en repareren;
  - uitpakken;
  - tablet-UI;
  - geen account, geen tracking.
- Vermijd woorden als films, series, muziek, "gratis downloads" of "alles downloaden". Gebruik geen namen of logo's van titels.
- Gebruik in screenshots neutrale bestandsnamen, zoals Linux-ISO's of eigen testbestanden.
- Bouw geen ingebouwde lijst met indexers of standaard-indexer. Laat de gebruiker die zelf configureren, of laat zoeken helemaal weg.
- Neem in de beschrijving op dat gebruikers alleen content mogen downloaden waarvoor ze rechten hebben.
- Houd een kanaal open voor klachten van rechthebbenden. Door de DSA heb je als trader al een publiek contactpunt.

---

## 6. Licenties: par2 (GPL) en unrar in een betaalde app

### 6.1 par2cmdline (GPL-2.0-or-later)

- De licentiekop in de broncode: "either version 2 of the License, or (at your option) any later version" ([par2cmdline-bron](https://github.com/Parchive/par2cmdline/blob/master/src/par2cmdline.cpp)).
- **Verkopen mag:** "Yes, the GPL allows everyone to do this" ([GPL FAQ](https://www.gnu.org/licenses/gpl-faq.html#DoesTheGPLAllowMoney)).
- **Aggregatie:**
  - par2 draait als apart programma, aangeroepen via exec met commandoregelargumenten.
  - "pipes, sockets and command-line arguments are communication mechanisms normally used between two separate programs" ([GPL FAQ](https://www.gnu.org/licenses/gpl-faq.html#MereAggregation)).
  - De Apache-2.0-app en de GPL-binary kunnen dus naast elkaar worden verspreid. Je app hoeft niet onder de GPL.
- **Broncode beschikbaar stellen.** GPLv2 §3 biedt drie opties ([GPL-2.0](https://www.gnu.org/licenses/old-licenses/gpl-2.0.txt)):
  - (a) de broncode meeleveren;
  - (b) een schriftelijk aanbod dat "valid for at least three years" is;
  - (c) is alleen voor niet-commerciële verspreiding en geldt dus niet voor NZB+.
  - Verspreiding via een "designated place" telt ook, als je op dezelfde plek gelijkwaardige toegang tot de broncode geeft.
- **Praktisch:**
  - Zet in de app (Over/Licenties) de volledige GPL-2.0-tekst.
  - Vermeld de exacte par2cmdline-versie en commit.
  - Geef een link naar de corresponderende broncode inclusief build-scripts, bijvoorbeeld een tag in github.com/Milzor/nzbplus met de par2-submodule.
  - Neem daarnaast een schriftelijk aanbod (3 jaar) op. Play is niet dezelfde plek als GitHub, dus het aanbod onder (b) is de veilige route.
  - "Complete source code" omvat ook de scripts om te compileren ([GPL-2.0 §3](https://www.gnu.org/licenses/old-licenses/gpl-2.0.txt)).

### 6.2 unrar

- **Licentie** ([licentietekst, mirror](https://raw.githubusercontent.com/pmachapman/unrar/master/license.txt)):
  - De broncode "may be used in any software to handle RAR archives without limitations free of charge". Je mag hem niet gebruiken om een RAR-compatibele archiver te maken.
  - "The UnRAR utility may be freely distributed. It is allowed to distribute UnRAR inside of other software packages."
  - Bij gewijzigde broncode moet de licentieparagraaf in de licentie of documentatie en in het commentaar van de broncode staan.
- **[niet geverifieerd]:** ik heb de tekst gelezen in een GitHub-mirror van de officiële `unrarsrc`. Controleer hem in het `license.txt` van de `unrarsrc`-versie die je bouwt, te downloaden van rarlab.com.
- **Gevolgen:**
  - Een betaalde app met unrar lijkt toegestaan. Er is geen verbod op commercieel gebruik en verspreiding binnen andere pakketten mag uitdrukkelijk.
  - De unrar-licentie is **niet GPL-compatibel**. Link unrar dus nooit samen met par2 of andere GPL-code in één binary. Als aparte executable is het aggregatie.
  - F-Droid accepteert unrar meestal niet als vrije software. Dat speelt alleen als je F-Droid overweegt; eigen inschatting.

### 6.3 Je eigen code (Apache-2.0)

- Je mag je eigen Apache-code commercieel verspreiden. Toon de LICENSE- en NOTICE-teksten in de app.
- Omdat de code open is, kan iedereen een versie zonder paywall bouwen. Dat is een bedrijfsrisico, geen licentieprobleem.

---

## 7. Store listing en afbeeldingen

| Onderdeel | Eis | Bron |
|---|---|---|
| App-naam | max. 30 tekens | [9859152](https://support.google.com/googleplay/android-developer/answer/9859152) |
| Korte beschrijving | max. 80 tekens | [9859152](https://support.google.com/googleplay/android-developer/answer/9859152) |
| Volledige beschrijving | max. 4.000 tekens | [9859152](https://support.google.com/googleplay/android-developer/answer/9859152) |
| App-icoon | 512 × 512 px, 32-bit PNG met alpha, max. 1.024 KB | [9866151](https://support.google.com/googleplay/android-developer/answer/9866151) |
| Feature graphic | 1024 × 500 px, JPEG of 24-bit PNG zonder alpha | [9866151](https://support.google.com/googleplay/android-developer/answer/9866151) |
| Screenshots, algemeen | Minimaal 2 over verschillende apparaattypen, maximaal 8 per apparaattype | [9866151](https://support.google.com/googleplay/android-developer/answer/9866151) |
| Telefoon | 2–8 stuks, PNG of JPEG tot 8 MB, 320–3.840 px per zijde, lange zijde max. 2,3× de korte | [9866151](https://support.google.com/googleplay/android-developer/answer/9866151) |
| Tablet (7" en 10", samen "Large screens") | Minimaal 4, 1.080–7.680 px, 16:9 of 9:16 | [9866151](https://support.google.com/googleplay/android-developer/answer/9866151) |
| Aanbevolen om uitgelicht te worden | Minimaal 4 screenshots van minimaal 1080 px; landscape 1920 × 1080 | [9866151](https://support.google.com/googleplay/android-developer/answer/9866151) |

- **Talen:**
  - De standaardtaal is en-US. Voeg handmatige vertalingen toe voor `de-DE`, `nl-NL` en `fr-FR` onder *Store presence, Store listings*.
  - Zonder eigen vertaling toont Play een machinevertaling of de standaardtaal ([bron](https://support.google.com/googleplay/android-developer/answer/9859152)).
  - Je kunt per taal ook eigen screenshots toevoegen.
- **Metadata:** keyword-stuffing kan tot schorsing leiden ([bron](https://support.google.com/googleplay/android-developer/answer/9859152)).
- **De paginagegevens zeggen niet of telefoonscreenshots verplicht zijn als je alleen tablets bedient.** Lever voor de zekerheid 2 telefoon- en 4 tabletscreenshots aan. **[niet geverifieerd]**

---

## 8. Tijdlijn

| Week | Wat | Parallel |
|---|---|---|
| 0 | Account aanmaken, US$25 betalen, ID-, telefoon- en e-mailverificatie, apparaatverificatie (< 1 min), trader-verklaring, betalingsprofiel (verificatie tot 5 dagen) | Build Play-klaar maken (§4.11), privacybeleid, demomodus, afbeeldingen, vertalingen |
| 1 | App aanmaken, App content-declaraties, abonnement plus offer, eerste AAB op de gesloten testtrack. De gesloten test wordt ook gereviewd: reken op enkele dagen ([publish](https://support.google.com/googleplay/android-developer/answer/9859751)) | Testers werven (Google Group), als licentietester toevoegen |
| 1–3 | **14 dagen onafgebroken** met ≥ 12 opted-in testers | Bugs fixen, updates naar de gesloten track (testers blijven opted-in) |
| 3–4 | *Apply for production*: "usually seven days or less" ([bron](https://support.google.com/googleplay/android-developer/answer/14151465)) | Fiscale vragen uitzoeken |
| 4–5 | Productierelease, review "up to 7 days or longer in exceptional cases" ([bron](https://support.google.com/googleplay/android-developer/answer/9859751)) | |

- **Realistisch: 4 tot 6 weken** van account tot publieke app.
- Met de route eenmanszaak en organisatieaccount vervalt de testperiode. Daar komen KVK-inschrijving en D-U-N-S (tot 30 dagen) voor in de plaats, dus per saldo is het niet sneller.
- **Harde data om in de gaten te houden:**
  - 1 februari 2027: trader-verklaring, en geen updates meer zonder 16 KB-ondersteuning.
  - 1 maart 2027: adres en telefoon zichtbaar.
  - 31 augustus 2027: einde Play Billing Library 8.

---

## 9. Gratis abonnement weggeven (voor je vader)

### 9.1 Promotiecodes van Google Play

Bron: [Promo codes](https://support.google.com/googleplay/android-developer/answer/6321495).

| | One-time use codes | Custom codes |
|---|---|---|
| Wat | Automatisch gegenereerd, één keer te gebruiken | Zelf gekozen, meerdere keren te gebruiken tot een limiet |
| Aantal | 10.000 per kwartaal per abonnementsproduct | Inwisselingslimiet van 2.000 tot 99.999 per promotie |
| Inwisselen | In Play of in de app | Alleen in de app |
| Wie | "New, current, or previous subscribers" | Alleen wie nog nooit geabonneerd was |
| Wat je krijgt | **Een gratis proef van 3 tot 90 dagen** | idem |

- Een promotie kan maximaal 1 jaar lopen. De proef zelf duurt **maximaal 90 dagen**.
- Na afloop verlengt het abonnement automatisch tegen de basisprijs. Dat staat zo in de algemene offer-regels: "After the discounted offer phases complete, subscriptions auto-renew using the subscription's base plan pricing" ([bron](https://support.google.com/googleplay/android-developer/answer/12154973)).
- **[niet geverifieerd]** of je bij inwisselen een betaalmethode moet opgeven, en of een nieuwe code een lopend abonnement verlengt.
- Ongebruikte codes schuiven niet door naar het volgende kwartaal.
- Abonnementspromoties vereisen een integratie van In-app Promotions in de app.
- **Conclusie:** geschikt voor reviewers en acties, **niet voor permanent gratis**. Dan zou je elke 90 dagen handwerk hebben, met een onzeker resultaat.

### 9.2 Een "developer determined" offer met een lange gratis proef

- Een offer met geschiktheid *Developer determined* laat de app bepalen wie het aanbod ziet. Google toetst niets ([bron](https://support.google.com/googleplay/android-developer/answer/12154973)).
- Een free-trial-fase kan **3 dagen tot 3 jaar** duren ([bron](https://support.google.com/googleplay/android-developer/answer/12154973)).
- Zo'n offer is niet buiten de app te kopen.
- **Opzet:**
  1. Maak een offer `family-3y` met een free trial van 3 jaar en de tag `family`.
  2. Toon het offer alleen nadat de app een geheime familiecode heeft gecontroleerd.
- **Voordelen:** volledig via Play Billing, dus beleidstechnisch zuiver, en er gaat geen geld naar Google.
- **Nadelen:**
  - Het werkt maximaal 3 jaar. Daarna verlengt het automatisch voor €3, tenzij je vader opzegt of je opnieuw een offer aanbiedt.
  - **[niet geverifieerd]** of opnieuw een proef mogelijk is. De oude instelling "Allow one free trial per app" ([bron](https://developer.android.com/google/play/billing/subscriptions)) kan dat blokkeren.
  - **[niet geverifieerd]** of een betaalmethode verplicht is.

### 9.3 Waarom de alternatieven niet werken

- **Licentietester:**
  - Testabonnementen verlengen versneld: een maandabonnement wordt elke **5 minuten** verlengd, met "a maximum of six times". Daarna verloopt het abonnement ([bron](https://developer.android.com/google/play/billing/test/subscriptions)).
  - Een licentietester is bedoeld voor testen, niet voor echt gebruik ([bron](https://developer.android.com/google/play/billing/test)).
  - **Ongeschikt.**
- **100% korting:**
  - Introductieprijzen moeten "the same or less than the base plan price" zijn. De route naar €0 is de free-trial-fase (§9.2) ([bron](https://support.google.com/googleplay/android-developer/answer/12154973)).
  - Een kortingsfase met meerdere betalingen loopt hooguit 1 tot 52 factuurperiodes.
  - **[niet geverifieerd]** of je 100% korting kunt instellen.
- **Play Pass:**
  - Dat is een catalogusprogramma van Google waarvoor de gebruiker zelf Play Pass betaalt ([Play Pass voor ontwikkelaars](https://play.google.com/console/about/programs/googleplaypass/)).
  - Het is geen manier om één persoon toegang te geven, en de toelating is niet openbaar beschreven.
  - **Ongeschikt.**

### 9.4 Een eigen cadeaucode in de app, buiten Play Billing om

- **Wat het Payments-beleid zegt:** Play Billing is verplicht voor "Play-distributed apps requiring or accepting payment for access to in-app features or services". Als voorbeeld noemt het "subscription services" en "new features not available in the free version" ([Payments-beleid, sectie 2](https://support.google.com/googleplay/android-developer/answer/9858738)).
- Sectie 4 verbiedt gebruikers naar andere betaalmethoden te leiden, onder meer via de listing of via "In-app promotions related to purchasable content" ([bron](https://support.google.com/googleplay/android-developer/answer/9858738)).
- **Wat het beleid niet zegt:** gratis ontgrendelcodes waarvoor nergens betaald wordt, komen in de beleidstekst niet voor. Er is dan geen "payment", dus sectie 2 lijkt niet te gelden.
- **[niet geverifieerd]** hoe reviewers dit in de praktijk beoordelen.
- **Harde grens:** zodra zo'n code ergens te koop is (eigen site, Ko-fi, wederverkopers), accepteer je betaling buiten Play. Dat is een overtreding.
- **Als je het doet:**
  - Gebruik een offline te controleren, ondertekend token, bijvoorbeeld Ed25519. De publieke sleutel staat in de app; de privésleutel houd je zelf.
  - Maak per persoon een token en vermeld het nergens in de listing.
  - Zet geen invoerveld prominent in de paywall. Plaats het bijvoorbeeld onder Instellingen, Over.
  - Omdat de app open source is, is dit niet slechter dan wat iedereen met de broncode al kan.

### 9.5 Advies

1. **Voor je vader:** een eigen, ondertekende familielicentie (§9.4) die nooit verkocht wordt.
   - Dat is de enige permanente optie.
   - Hij hoeft geen betaalmethode op te geven en er is geen risico op automatische verlenging.
   - Het beleidsrisico is klein, omdat er geen betaling is. Het is wel niet uitdrukkelijk toegestaan.
2. **Wil je nul beleidsambiguïteit:** gebruik het developer-determined offer met 3 jaar gratis proef (§9.2). Zet een herinnering in je agenda om op tijd op te zeggen of te verlengen.
3. **Voor reviewers en acties:** gebruik one-time promotiecodes (§9.1).

---

## 10. Openstaande risico's en onzekerheden

| # | Risico | Impact | Mitigatie |
|---|---|---|---|
| 1 | **Woonadres en telefoonnummer openbaar.** Het adres al bij monetisering, het telefoonnummer vanaf 1 maart 2027 als trader | Privacy | Organisatieaccount met eenmanszaak onderzoeken (**[niet geverifieerd]** of een zakelijk adres wordt geaccepteerd); apart telefoonnummer |
| 2 | **Afwijzing of verwijdering op grond van het IP-beleid** (piraterij-associatie van Usenet) | Hoog | Neutrale listing en screenshots, geen ingebouwde indexers, disclaimer, demomodus. Concurrenten staan er wel |
| 3 | **Afwijzing van de FGS-declaratie** (`specialUse`, `dataSync`) | Middel | UIDT voor downloads, `dataSync` alleen voor lokale verwerking, goede video |
| 4 | **Uitvoeren van gebundelde binaries** niet expliciet geregeld in het beleid | Middel | Binaries in de AAB, nooit downloaden, 16 KB-aligned, licenties in de app |
| 5 | **Testfase haalt het niet** (testers haken af of zijn te weinig actief, 14 dagen beginnen opnieuw) | Vertraging | Google Group met meer dan 15 testers, testers actief betrekken |
| 6 | **Reviewers kunnen de kernfunctie niet testen** zonder Usenet-server | Afwijzing | Demomodus, eventueel een testaccount bij een provider en een promotiecode |
| 7 | **Data safety "geen verzameling"** terwijl data naar een door de gebruiker gekozen server gaat | Laag tot middel | Geen SDK's, geen backend; leg het uit in het privacybeleid. **[niet geverifieerd]** |
| 8 | **Fiscale kwalificatie** (onderneming of overig werk, btw verlegd, KOR, Google-entiteit) | Administratief | Eenmalig adviseur of BelastingTelefoon |
| 9 | **Arbeidsovereenkomst** (nevenwerkzaamheden, IE-clausule) | Juridisch | Contract nalezen, eventueel melden bij de werkgever |
| 10 | **Open source plus paywall:** derden kunnen een gratis build verspreiden, ook op Play | Inkomsten | Accepteren. Merknaam "NZB+" en icoon eventueel beschermen (niet onderzocht) |
| 11 | **unrar-licentietekst** alleen in een mirror gelezen | Laag | `license.txt` uit de officiële `unrarsrc` meenemen |
| 12 | **Fee-tier:** onduidelijk of aanmelding nodig is voor 10% + 5% | Laag | Controleren in Play Console, Monetization setup |
| 13 | **Prijsweergave:** of €3 precies €3,00 inclusief btw wordt | Laag | Prijs per land controleren en handmatig zetten |
| 14 | **Familielicentie buiten Play Billing** niet uitdrukkelijk toegestaan | Laag | Nooit verkopen, niet adverteren, anders §9.2 gebruiken |
