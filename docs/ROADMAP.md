# Roadmap PixelPlayer Mod

## Open lijst voor een grote ronde

Volgorde gekozen door Mark (2026-11-02):

1. [x] Sonos: afspelen via Navidrome, met groeperen en volume per speaker (0.7.5-mod.9, thuisadres in mod.10)
   - [x] Mark test thuis op zijn echte speakers: werkt (2026-11-02)
   - [x] Volumeknoppen buiten de app regelen de Sonos, en het volume verschijnt in het eiland van Drip (0.7.5-mod.13, `SonosSessionPlayer`)
   - [x] App gesloten terwijl de Sonos speelt: bij openen pakt hij de sessie vanzelf weer op (0.7.5-mod.13, `resumeSavedSession`)
   - [x] Volumeschuif in beeld als je in de app op de volumeknoppen drukt (0.7.5-mod.22): Marks ontwerp C, een balk boven de minispeler (`SonosVolumeBar`)
   - [x] Vanaf die volumeschuif ook het volume van de andere speakers in de groep regelen (0.7.5-mod.22): klapt naar boven uit
   - [ ] Animaties in de hele app nalopen (Material 3 Expressive, `MotionScheme.expressive()`), net als bij de Sonos-onderdelen
   - [x] **Ronde mod.11 en mod.12** (wensen van Mark, 2026-11-02 en 2026-11-04): overzetten op dezelfde plek, speakers vooraf klaar, groepsvolume zoals de Sonos-app, dempknop, drie puntjes, nieuwe indeling, soepel scrollen en krimpen, artiestfoto's, speaker-pil, Spotify overnemen, geen grijze box op de homepage
   - [x] **Ronde mod.16** (wensen van Mark, 2026-11-05): likes twee kanten op met Navidrome, Navidrome in Instellingen, genrepagina's, homepage en geschiedenis, swipe in lijsten, mediakaart, nieuw Verbinden-paneel
   - [x] Hoes in de Drip-pil: lag aan Drip (koos de mediasessie van de Sonos-app). Opgelost aan de Drip-kant; PixelPlayer hoeft niets
   - [x] Hoesjes in de Sonos-app (zie "Hoesjes in de Sonos-app" hieronder): eigen hoezen via een https-adres dat alleen thuis werkt, geen Deezer
   - [ ] Pauze in het eiland van Drip blijft soms op play staan: lag aan Drip, de kaart bleef op `expandedFallback` hangen zodra er een tweede sessie was. Met een sessie klopt het (12 van 12 op de emulator). Oplossing staat in de Drip-repo op branch `claude/pauze-icoon`, nog niet uitgebracht. PixelPlayer moet `DRIP_REMOTE_NAME` in de session extras blijven zetten zolang hij cast. Afvinken als Mark het met die Drip-versie niet meer ziet
2. [ ] Overstap naar PixelPlayerOSS (Mark, 2026-11-21: "zet de pixelplayeross over ipv de google versie"). Google-vrij. Geen gedeelde geschiedenis, dus een port; plan en volgorde in `docs/OSS-OVERSTAP.md`. Daarna duplicaten overal en de rest van deze lijst op de nieuwe basis
3. [ ] Spotify: te kopen-lijst
4. [ ] Spotify: nieuwe releases
5. [ ] Spotify: afspeellijsten importeren
6. [ ] Spotify en PixelPlayer: luisterstatistieken samenvoegen
7. [ ] Hele app in het Nederlands vertalen
8. [ ] Tweede variant van de crash na herstarten van de telefoon
9. [x] Luistergegevens bij elkaar op de server (0.7.5-mod.17, zie "Luistergegevens naar Navidrome")
   - [x] Getest op de echte server via de Sonos (2026-11-06): een heel nummer telt een keer met de begintijd, overslaan telt niet. Offline en herstart zijn alleen tegen de nepserver getest
   - [ ] Oude scrobbles op de server staan dubbel (zelfde seconde, van voor mod.17). Opruimen is een keuze van Mark
   - [ ] Oude geschiedenis eenmalig meesturen: aparte keuze van Mark, zie hieronder
10. [ ] Site en screenshots bijwerken naar het Verbinden-paneel van mod.16: `scherm-3` en de hero op de site, en de map met screenshots. Pas als Mark het zegt (Mark, 2026-11-05)
11. [x] Muziek bedienen in het Verbinden-paneel, zonder het eerst weg te drukken (0.7.5-mod.19): Mark koos variant A, de mini player boven het paneel. Een kopie van de mini ligt precies over de echte tot de rand van het paneel hem bereikt, en rijdt dan mee. Knoppen, vegen en omlaag trekken werken. De kopie staat buiten de grenzen van het paneel, dus uiautomator ziet hem niet, en een schermlezer misschien ook niet
12. [x] Volumeschuif gaat met de volumetoetsen soepel naar het nieuwe volume in plaats van in sprongen (0.7.5-mod.18, `glidingVolume`)
13. [x] Hapering bij het uitklappen van individueel volume: de schuiven worden nu vooraf gebouwd, de veer loopt korter uit, en de ring onder het paneel tikt nog maar eens per seconde (0.7.5-mod.18). Gemeten op de emulator; Mark kijkt op de telefoon of het goed voelt
14. [x] Genrepagina opnieuw (0.7.5-mod.20): Mark koos variant B, een grote hoes in een koekjesvorm met twee kleine eromheen, helemaal in beeld boven de titel. Icoontje naast de titel is weg. Your Mix gebruikt dezelfde kop
15. [x] Knoppen bewegen als in de speler (0.7.5-mod.20): Play it en Shuffle, ook de sorteerknoppen. Ze deden het eerst niet doordat een korte tik in een lijst indrukken en loslaten tegelijk meldt, en `collectIsPressedAsState` dat niet ziet. `rememberPressFraction` leest nu elke tik zelf
16. [x] Totale duur onder de naam in woorden (0.7.5-mod.20): `formatTotalDuration`, ook op de afspeellijstpagina. Engels en Nederlands; de andere talen vallen terug op Engels
17. [x] Spotify vanuit PixelPlayer op de Sonos: zoeken, een los nummer in dezelfde wachtrij, podcasts (Mark, 2026-11-07). Uitgezocht, zie "Spotify in de Sonos-wachtrij". Proef op een echte speaker gelukt (2026-11-07). Knop Zoek op Spotify onder de resultaten en bij geen resultaat, Spotify-instellingen met eigen Client ID, podcasts met een afleveringenpagina (0.7.5-mod.23). Getest op Marks telefoon en echte groep (2026-11-08): zoeken en een nummer spelen met behoud van de wachtrij. Een aflevering op een echte speaker is nog niet getest
   - [x] Spotify-zoekfout "did not answer" (0.7.5-mod.24): `market=from_token` gaf een weigering; weggehaald, en een weigering toont nu Spotify's eigen reden
18. [x] Play-knop van Your Mix groeit en krimpt als hele pil (0.7.5-mod.21): `animateContentSize` stond om de knop, dus de pil sprong en alleen het knipvlak bewoog. Het woord regelt nu zelf zijn breedte, in `PlayStateLabel`. Shuffle blijft op elke breedte een rondje: de knoppenrij is niet meer aan de kolom gebonden en loopt op een smal scherm door in het lege hoekje onder de hoezen
19. [x] Telefoon heet en batterij leeg tijdens Sonos (0.7.5-mod.23, gemeld via de Drip-sessie 2026-11-07): de stream-proxy (Ktor CIO) hield een kern bezig zolang een Navidrome-nummer stil meespeelde, omdat zijn socket-schrijver blijft schrijven als de speler een volle buffer heeft. De telefoon leest Navidrome-nummers nu rechtstreeks (`NavidromeStreamProxy.directStreamUri`), op de emulator van ongeveer 104 naar 5 procent CPU. Een bewaarde wachtrij met het oude proxy-adres wordt bij herstel terug omgezet (`originalUri`), dat gaf na elke herstart een bronfout
20. [x] **Ronde mod.24** (wensen van Mark, 2026-11-08), nog te testen op Marks telefoon:
   - [x] "Geen lokale resultaten" in plaats van "Geen resultaten" als Spotify wel iets vindt
   - [x] Filter Podcasts bij de zoekfilters, alleen met Spotify gekoppeld: zoekt alleen podcasts en afleveringen
   - [x] Recente zoekopdrachten als je op de zoekbalk tikt, zoals Spotify: zoektermen en aangetikte nummers (ook Spotify), elk met een kruisje; alles wissen vraagt eerst (`RecentSearchSongs`)
   - [x] Lokaal gaat voor: een nummer dat op de telefoon en op de server staat komt een keer in de zoekresultaten en de bibliotheek (zelfde titel, artiest en lengte binnen drie seconden). Met het filter Online zie je de servernummers wel allemaal
   - [x] Vegen in Zoeken loopt door tot de schermrand
   - [x] Volumebalk: het gevulde deel blijft ook bij een laag volume zichtbaar (stompje voor de schuif)
   - [x] Instellingen: een pagina Afspelen via met Lokale muziek, Navidrome, Sonos en Spotify, elk met een statusregel. De Spotify-pagina heeft na inloggen schakelaars voor de knop, podcasts en vanzelf zoeken, en de koppeling (Client ID, dashboard, Redirect URI)
   - [ ] Nog dubbel: albums van de server die ook lokaal staan (bibliotheek en zoekresultaten), en Liked Songs en de album- en artiestpagina's. Bij Liked Songs niet dezelfde regel gebruiken: die zou een servernummer met een ster verbergen terwijl het lokale nummer geen ster heeft
22. [x] **Ronde mod.25** (wensen van Mark, 2026-11-08 ochtend):
   - [x] Verbinden-paneel sluiten: de echte minispeler scheen door de kier boven de paneelrand (twee spelers), en het terug-gebaar van Material liet de kopie mee krimpen en daarna terugspringen. Nu verbergt de echte speler zich zolang de kopie omhoog staat (`MiniPlayerLift`), en het terug-gebaar is van ons: alleen het paneel krimpt, zoals bij Material
   - [x] Paneel geopend vanuit de grote speler: de kopie vervaagt en krimpt met het laatste stuk paneel in plaats van in een keer te verdwijnen
   - [x] Volumebalk: een tik ernaast sluit alleen de balk en tikt niet door op de hoes eronder
   - [x] Wachtrij-pil boven het toetsenbord
   - [x] Sonos speelt niets omdat Navidrome weg is: na 12 seconden stilstand pauzeert de app, met een melding of de server bereikbaar is. Nep-Sonos kan dit nabootsen met `FAKE_SONOS_STALL`
   - [x] Groepen uit de Sonos-app: tijdens het spelen elke 4,5 seconde gelezen (was 17), met het paneel open elke 3 seconden
   - [x] Favoriete kamers en groepen: ster in het menu, bovenaan in de lijst; een favoriete groep die uit elkaar is blijft als rij en een tik groepeert hem en speelt daar
   - [x] Recente zoekopdrachten: een aangetikt nummer staat met hoes in de plaats van zijn zoekopdracht, zoals bij Spotify. Oudere zoekopdrachten krijgen eenmalig het nummer dat binnen een paar seconden daarna begon, uit de luistergeschiedenis
   - [x] Vanzelf op Spotify zoeken staat standaard aan
   - [x] Animaties gemeten op de emulator met de GPU van de Mac: speler, wachtrij en tabs blijven onder 5 ms werk per frame. Uitschieters bij het openen van het Verbinden-paneel (Bluetooth- en wifi-vragen in de animatie, nu na het openen) en de eerste keer Zoeken (Spotify-opslag, nu bij het starten op de achtergrond). Na de reparatie: sluiten van het paneel van 12 naar 7 ms, eerste keer Zoeken van 18 naar 8 ms
   - [ ] Nog over: het Verbinden-paneel openen heeft 1 tot 4 frames van 10 tot 20 ms (de eerste opbouw van het paneel), en de eerste keer Bibliotheek een paar frames van 10 tot 20 ms. Op de telefoon (120 Hz, budget 8 ms) meten
23. [x] **Ronde mod.26** (Mark, 2026-11-08): volumebalk opnieuw ingedeeld (naam links en getal rechts boven de schuif, demp- en uitklapknop midden op de schuif, alle schuiven beginnen en eindigen gelijk, evenveel ruimte boven als onder); getal in het Verbinden-paneel tegen de schuif aan. Statistieken: topalbums en topartiesten openen hun pagina, nummers spelen af
24. [x] **mod.27** (Mark, 2026-11-10): mixen speelden soms de servercopie terwijl het nummer ook lokaal staat. Een mix kiest uit de hele bibliotheek en kon alleen de servercopie pakken; `preferLocalCopies` ruilt die nu voor de lokale tweeling (zelfde titel, artiest, lengte binnen 3 s), ook in een bewaarde mix, Rediscover en de genre-mixen
25. [x] **Sonos in het castmenu van Android** (Mark, 2026-11-12, Oppo met ColorOS 16): de castknop in de mediakaart en het eiland toonde alleen het apparaat dat speelt. `SonosRouteProvider` bood alleen de spelende groep aan (om de mediakaart de groep te laten noemen). Nu is elke kamer en groep een route, ook als de muziek op de telefoon speelt; kiezen start de muziek in die kamer, Telefoon kiezen haalt hem terug. Op de Oppo staan alle 7 kamers bij het systeem, met de spelende groep als gekozen route (0.7.5-mod.28)
   - [ ] Losse speakers uit een groep in het menu (bij Android: kiesbare routes om toe te voegen of weg te halen), zodat je vanuit het eiland kunt groeperen
26. [x] **mod.29** (Mark, 2026-11-15): Shuffle all speelde soms de servercopie terwijl het nummer lokaal staat. De willekeurige query (`getRandomSongs`) had als enige geen `HIDE_SERVER_COPIES_OF_LOCAL_SONGS`; die gaat ook achter de Your Mix-knop op Home, Play random en de snelle-instellingentegel. Vangnet in `playSongsShuffled`: `withLocalCopiesFrom` ruilt een servernummer voor het lokale bestand (titel zonder hoofdletters, artiest, lengte binnen 3 s) bij het shufflen van favorieten, artiesten, genres en afspeellijsten
   - [x] Bestandsinfo-label onder de tijdbalk (Mark, 2026-11-15): verdween bij elk ander nummer een paar frames en kwam klein terug (eerst de bibliotheektags, dan de echte bestandsinfo). Houdt nu het oude label tot de bestandsinfo van het nieuwe nummer er is (hooguit 0,7 s) en verandert dan in een keer, met een vloeiende breedte. In mod.29 telde de lege bestandsinfo die de speler bij elke wissel eerst meldt al als "er", dus met onvolledige bibliotheektags (zoals op Marks telefoon) kwam het korte label toch even. Sinds mod.30 wacht het label tot mime, bitrate en samplefrequentie van het spelende bestand zelf komen; op de emulator nagebootst door die tags in de database leeg te maken
   - [x] Hoezen in de speler met een peek (Mark, 2026-11-15): de derde hoes bleef onzichtbaar tot de veeg halverwege was en verscheen dan in 0,2 s. Hij komt nu mee met de vinger in beeld, en de pager tekent een hoes extra vooruit. In mod.29 stond die doorzichtigheid op een laag om het item heen; zolang die laag half doorzichtig is, knipt Android hem af op de plek van het item in de pager voordat de carousel het verschuift, dus de hoes kwam pas laat en met een te grote tussenruimte. Sinds mod.30 zit de doorzichtigheid binnen de laag van het item (`ModulateAlpha`) en blijft de tussenruimte 8 dp
   - [x] Verbinden-paneel (Mark, 2026-11-15): met Sonos aan eerst Deze telefoon, dan Sonos, dan Apparaten in de buurt
   - [ ] Nog niet: een nummer aantikken in een lijst met servernummers (afspeellijst van de server, album- of artiestpagina) speelt de servercopie. Daar verschuift de ruil het startnummer en de plek in de wachtrij, dus apart bouwen
27. [x] **mod.31** (Mark, 2026-11-18 en 2026-11-19): titel in Now Playing opent het album (zoals de artiest de artiestpagina). Sonos met Tailscale: werkt gewoon, Tailscale op de telefoon stuurt alleen 100.x-adressen door (geen subnetroutes of exitnode in het tailnet, en de VPN van Tailscale laat geen omweg toe). Op de telefoon stond wifi uit; zonder wifi zegt het Verbinden-paneel nu "Alleen via je wifi thuis" en een tik op een kamer legt het uit in plaats van na 3 s een socketfout. De wifi-stand in `ConnectivityStateHolder` bleef na wifi uit op aan staan, dus Sonos volgt wifi zelf (`SonosController.onHomeNetwork`). Spotify-pagina: grote knop naar het dashboard, uitleg wat de Redirect URI doet
   - Ook in mod.31: de hoeken van de minispeler volgden `isNavBarEffectivelyHidden`, dat pas aan het eind van de schuifanimatie omslaat; nu volgen ze `navBarVisibilityProgress` (zelfde 220 ms). Your Mix-onderschrift "made for you" (was afgekapt). Recently Played: maandnamen boven de datumstrook als plakkende kop (de volgende maand duwt de vorige weg), lichtere knopjes met grotere weekdag
   - [ ] Sonos met wifi en Tailscale tegelijk nog op de telefoon nalopen
   - [ ] Spotify-pagina ingelogd (grote knop boven Client ID, uitleg onder de Redirect URI) nog op de telefoon bekijken
21. [ ] YouTube als bron (Mark, 2026-11-08, "misschien"): uitgezocht, zie "YouTube als bron". Keuze van Mark
28. [ ] **Mac-app** (Mark, 2026-11-22): PixelPlayer ook op de Mac, met dezelfde functies, om vanaf de Mac muziek af te spelen. Muziek op de Mac zelf en Navidrome, likes en luistergegevens gelijk met de telefoon, Sonos (verbinden, groeperen, volume) en Spotify. Nog niets uitgezocht
   - De speler op afstand (punt 29) spreekt een eenvoudig protocol (JSON per regel, `data/remote/RemoteProtocol.kt`) dat ook over TCP werkt (`remote_listen_port.txt`, `remote_hosts.txt`). Een Mac-app kan daarmee later de telefoon bedienen of door de telefoon bediend worden
29. [ ] **Speler op afstand** (Mark, 2026-11-24): onderweg heeft de Oppo geen aux, dus de oude Xperia hangt aan de speaker en de Oppo bedient hem als een mp3-speler. Via Bluetooth (RFCOMM), zonder internet. Xperia: Instellingen › Play from › Remote player › "Use as remote player" (voorgronddienst, wacht met scherm uit). Oppo: de Xperia staat onder Nearby devices in Connect device; daarna bedienen speler, minispeler, wachtrij en volumeknoppen de Xperia, zoals bij Sonos (de Oppo speelt stil mee en volgt de Xperia). Beide hebben dezelfde Syncthing-map: de Xperia zoekt elk nummer op aan de laatste drie padstukken, anders aan titel, artiest en duur. Valt de verbinding weg, dan speelt de Xperia door en verbindt de Oppo vanzelf opnieuw
   - [x] Op twee emulators met echte Bluetooth (netsim) getest: vinden, verbinden, skippen, pauze, spoelen, nummer kiezen, shuffle, Play next, volume, Bluetooth uit en aan, scherm uit, proces gedood aan beide kanten
   - [ ] Op de echte telefoons: koppelen, volume boven de veilige grens op de Xperia met kabel (EU-waarschuwing), bereik
30. [ ] **Jam** (Mark, 2026-11-25): samen luisteren zoals Spotify Jam, op de telefoons en de Mac. Eén toestel speelt (telefoon, Mac, Sonos of de speler op afstand), de anderen zien wat er speelt en zetten nummers in de gedeelde wachtrij. Uitgewerkt op 2026-11-25, nog niets gebouwd: het toestel dat speelt houdt de wachtrij en nummert elke wijziging, gasten vinden de Jam via de wifi of hotspot (mDNS) of een QR-code, Bluetooth als terugval zonder wifi, nummers via eigen bestand, Navidrome of overzetten van de gast. Fase 1 samen op één speaker, later meeluisteren op ieders eigen toestel
   - Keuze van Mark (2026-11-25): fase 1 en 2, werkt zoals Spotify Jam. Nog niet bouwen. Gasten hebben niet dezelfde bibliotheek als de host, dus vanaf het begin moet een nummer van een gast kunnen spelen: overzetten van de gast naar de host, of via Navidrome. Ook in fase 2: Bluetooth als terugval en een webpagina voor gasten zonder de app
31. [ ] **Mixen naar Navidrome** (Mark, 2026-11-26): Daily Mix en Your Mix als playlists op Navidrome, dezelfde in PixelPlayer, SpotCopy en de Mac-app. Afspraken met die twee sessies in `MIXEN-NAVIDROME.md` (side-session-notes van de Mac-sessie): merkje `[mix:daily::datum]` en `[mix:your::datum]` in het commentaar, de playlist op de server is de waarheid, de eerste app van de dag schrijft, alleen nummers met een serverkopie, genre- en artiestmixen niet
   - [x] Uitgebracht in 0.8.0-mod.42: `data/navidrome/NavidromeMixSync.kt` en `NavidromeMixRules.kt`, overnemen en schrijven in `DailyMixStateHolder`, schakelaar bij Afspelen via › Navidrome, vraag na het inloggen (`NavidromeMixQuestion`), rij "Mixes on Navidrome" bij de ontwikkelaarsopties. Mixen staan niet meer tussen de playlists; een oude kopie verdwijnt bij de volgende sync. De Your Mix van de Mac (oud commentaar `PixelPlayer daily mix`) wordt hergebruikt
   - [x] Op de emulator getest tegen de nep-Navidrome (`tools/sonos-test/navidrome_stub.py` kent nu playlists): Mac-mix overnemen, schrijven, Smart Mix terugschrijven, wijziging van een andere app overnemen, dubbele opruimen, uit = niets schrijven, update vanaf mod.41
   - [ ] Op de telefoon met de echte server: alleen na Marks akkoord, want schrijven raakt zijn Navidrome
32. [ ] **Akkoorden bij de songtekst** (Mark, 2026-11-29, via de SpotCopy-sessie): dezelfde akkoorden als in SpotCopy op Android en Mac, uit dezelfde Syncthing-map, zodat wat je in de ene app toevoegt ook in de andere staat. Stand en keuzes in `AKKOORDEN-STAND.md` (side-session-notes van de Mac-sessie).
   - Keuze van Mark (2026-11-29): pas beginnen als de Android-kant in SpotCopy af is, en die dan overnemen
   - Over te nemen uit SpotCopy: `Chords.kt`, `ChordTiming.kt`, `ChordLibrary.kt`, `ChordShapes.kt`, `ChordFolder.kt`; formaat, mapindeling, bestandsnamen en koppelregels staan in `AKKOORDEN-STAND.md` onder "Afspraken voor andere apps"
   - SpotCopy Android heeft het sinds v0.6.0 op main (commit fdd72ad). Ook overnemen: versies in `.versies/<naam>/<datum tijd>.cho` (hooguit 100 per nummer) en gedeelde capo en transponeren in `.spotcopy/speelstand-<apparaat>-<id>.json` (per nummer wint de hoogste `changed`); mappen met een punt overslaan bij het lezen. De UI van SpotCopy zit in `ChordsUi.kt`
   - Menu zoals SpotCopy nu: akkoorden alleen in het menu van de songtekst; zonder akkoorden "Add chords", met akkoorden "Edit chords", "Chord history" en "Remove chords" (vervangt Add chords achter de drie puntjes hierboven)
   - [x] Uitgebracht in 0.8.0-mod.43 (2026-12-01): logica overgenomen in `data/chords/` met 32 unit-tests, `ChordRepository` (map, aan/uit, capo en transponeren gedeeld via `.spotcopy/`, versies), akkoorden boven de eigen regels van de songtekst (`LyricsChords.kt`, ook bij woordtiming en afgebroken regels), knop naast de drie puntjes, rij Transpose/Capo, diagram bij tikken met grepen, los blad bij Static of zonder passende songtekst, menu Add/Edit chords, Chord history, Remove chords (`LyricsChordsPages.kt`), Instellingen › Appearance › Chords folder en All chords green. Een nummer zonder songtekst maar met akkoorden opent de songtekstpagina met het blad (geen zoekvraag); de onderbalk staat daar ook. Testnummers: `tools/chords-test/make_songs.sh`
   - [x] Zoals SpotCopy 0.6.6 (`AKKOORDEN-WEERGAVE.md` in de notities van deze sessie): intro, akkoordregels en tab lichten op als ze aan de beurt zijn, tab als notenbalk (`TabStaff.kt`, `LyricsTabStaff.kt`), de map wordt opnieuw gelezen bij terugkomen in de app, LRC-tijden met komma
   - [x] Songtekstpagina opnieuw ingedeeld (Mark, 2026-12-01): terug linksboven, titel en artiest in het midden, drie puntjes rechtsboven; in dat menu bovenaan Synced/Static en de schakelaar Chords; Transpose en Capo als twee pillen onder de titel (min en plus los in de pil); onderin alleen afspelen en de tijdbalk; muzieknootje als akkoordicoon
   - [x] Simplify (Mark, 2026-12-01, zoals Ultimate Guitar en SpotCopy 0.6.7): `Chord.simplify` met 25 geteste gevallen, regel "Simplify chords • On/Off" in het menu van de songtekst (alleen als akkoorden te zien zijn), per apparaat onthouden; akkoordnamen vervloeien bij Simplify, Transpose en Capo (240 ms). Uitgebracht in 0.8.0-mod.44
   - [ ] Nog open: lijst "Songs with chords" (in PixelPlayer is Liked een bibliotheek-tabblad, dus vorm nog kiezen); importeren van een map; terug naar de map in de app; op de Oppo kan de mappenkiezer leeg blijven (SpotCopy heeft een eigen paneel met toegang tot alle bestanden, alleen met Marks akkoord)
   - Keuzes van Mark: akkoorden standaard in de tekstkleur en groen op de regel die speelt, met een instelling om te wisselen; een .cho per nummer in een eigen Syncthing-map, de koppeling overleeft kleine wijzigingen in tags of bestandsnaam; knop Chords alleen bij nummers met akkoorden, Add chords achter de drie puntjes; tik op een akkoord toont het diagram met pijltjes door de varianten, de gekozen variant wordt onthouden
   - Om op voort te bouwen: `Chords.kt` en `ChordTiming.kt` van SpotCopy (ChordPro, transponeren en capo, Ultimate Guitar omzetten, regels koppelen aan LRC, met unit-tests). In PixelPlayer zit de songtekst in `presentation/components/LyricsSheet.kt`

## Luistergegevens naar Navidrome

Wens: alles wat Mark luistert op een plek, dus ook offline op de telefoon, op de server samen met wat via Navidrome op de Sonos speelt. Eisen van Mark (2026-11-05): niets dubbel geteld, niets kwijt bij geen verbinding of een herstart, en het echte tijdstip op de server.

Hoe het werkt sinds mod.17 (`NavidromeScrobbles`):

- **Een plek telt:** `ListeningStatsTracker` meldt elke luisterbeurt, ook van lokale bestanden en de Sonos, want de telefoon speelt dan stil mee. De losse `scrobble`-aanroepen in `MusicService` zijn weg en `reportPlayback` gaat mee met `ignoreScrobble=true`, anders telt een nieuwe Navidrome alles dubbel.
- **Wat telt:** de helft van een nummer, of 4 minuten bij een lang nummer. Zonder bekende lengte 30 seconden. Korte nummers tellen dus ook, anders dan bij Last.fm.
- **Wachtrij:** de luisterbeurt staat meteen in `navidrome_scrobbles` (SharedPreferences), met de tijd waarop hij begon. `NavidromeScrobbleWorker` verstuurt zodra er verbinding is, oudste eerst, en haalt elke beurt weg na zijn eigen antwoord. Een extra ronde bij het openen van de app en elke 6 uur. Hooguit 5000 op de wachtrij.
- **Koppelen:** lokale bestanden via `FavoriteSongIndex`, dezelfde koppeling als de likes. Geen kopie op de server: 14 dagen bewaren, want Syncthing en de scan kunnen achterlopen, daarna weg.
- **Fouten:** geen verbinding of een inlogfout: bewaren en later opnieuw. Een andere weigering van de server: alleen die beurt weg, zodat hij de rest niet ophoudt.
- De telefoon houdt daarnaast zijn eigen geschiedenis in `files/playback_history.json` (tot ongeveer 730 dagen). Daar telt alles vanaf 5 seconden, de server is strenger.

Nog open:

- De oude geschiedenis eenmalig meesturen is een aparte keuze: de play counts lopen dan in een keer op, en Navidrome-nummers die al een scrobble kregen tellen dubbel als dat niet wordt uitgesloten.

Grenzen:

- Alleen wat op de server staat, want `scrobble` vraagt een song-id. Een nummer dat alleen op de telefoon staat blijft lokaal, tenzij het rechtstreeks naar ListenBrainz of Last.fm gaat (die werken op titel en artiest).
- Een antwoord dat onderweg verloren gaat kan die ene beurt dubbel sturen; de server heeft geen manier om dat te herkennen. Een nummer dat stopt doordat Android de app hard afsluit telt niet mee.
- Navidrome bewaart een volledige geschiedenis met tijdstippen pas sinds 0.59.0, daarvoor alleen play count en laatst gespeeld.
- De documentatie noemt nog geen manier om die geschiedenis terug te lezen ("future features"). De app blijft dus zijn eigen geschiedenis tonen en de server krijgt een kopie. Navidrome kan per gebruiker doorsturen naar Last.fm of ListenBrainz; of een late scrobble daar met het oude tijdstip aankomt moet nog getest worden.
- Raakt punt 6 hierboven: Last.fm of ListenBrainz kan de gezamenlijke plek worden, ook voor Spotify.

## Hele app in het Nederlands vertalen

Nu is alleen de homepage vertaald (`values-nl/strings_home_redesign.xml`). De rest van de app heeft geen `values-nl`, dus op een Nederlandse telefoon is alleen de homepage Nederlands en de rest Engels. Voor een volledige vertaling moeten alle `strings*.xml` uit `values/` een Nederlandse versie krijgen. Daarnaast moet Nederlands in de taalkeuze van de app staan (Instellingen > Appearance > App Language).

## Tweede variant van de crash na herstarten

Zat al in de juli-versie en in upstream. Na een herstart start Android de app via media-hervatting. Media3 zet de melding dan asynchroon op de voorgrond (`MediaNotificationManager`, na het laden van de hoes). Op dat moment verbiedt Android dat nog (`ForegroundServiceStartNotAllowedException ... from BOOT_COMPLETED`). De eerste variant, in `MusicService.onStartCommand`, is opgelost in 0.7.5-mod.1. Deze tweede variant gebeurt niet bij elke herstart (op de emulator 1 van de 2 keer). Een vlag in `onUpdateNotification` helpt niet, omdat Media3 in de callback zelf opnieuw berekent of de voorgrond nodig is. Een oplossing moet voorkomen dat er bij het opstarten iets gaat spelen, of de vangst in Media3 zelf regelen.

## Spotify-koppeling

Doel: Spotify gebruiken om te ontdekken, en zoveel mogelijk zelf als FLAC kopen. Dit kan via de Spotify Web API, met inloggen via PKCE (geen geheime sleutel in de app). Mark moet daarvoor één keer een gratis app aanmaken op developer.spotify.com, en daarna op zijn telefoon inloggen om te testen. Alles komt in de grote ronde (keuze van Mark, 2026-11-02).

### 1. Te kopen-lijst (komt als eerste)

- Spotify-nummers vergelijken met de eigen bibliotheek (op ISRC als dat in de tags staat, anders op artiest en titel). Wat ontbreekt, komt op de lijst.
- **Bronnen:** beslist Mark later. Opties zijn Liked Songs, eigen afspeellijsten, gevolgde afspeellijsten en opgeslagen albums.
- **Winkels:** Qobuz, Bandcamp, 7digital en HDtracks. Mark wil per nummer zien waar het het goedkoopst is. Let op: deze winkels hebben geen open prijs-API (Qobuz en 7digital alleen voor partners, Bandcamp en HDtracks helemaal niet). Prijzen ophalen betekent hun zoekpagina's uitlezen, en dat kan breken als ze hun site wijzigen. Terugval: knoppen die direct de zoekpagina per winkel openen.
- **Plek:** allebei. Een kleine sectie "Nog te kopen" op de homepage, plus het volledige scherm in de bibliotheek.

### 2. Nieuwe releases

Albums van artiesten uit de bibliotheek, of die Mark op Spotify volgt, die hij nog niet heeft. Als lijst of melding, gekoppeld aan de te kopen-lijst. Kan ook via MusicBrainz of ListenBrainz, zonder account.

### 3. Afspeellijsten importeren

Een Spotify-afspeellijst wordt een PixelPlayer-afspeellijst met de nummers die Mark heeft; de rest gaat naar de te kopen-lijst.

### 4. Luisterstatistieken samenvoegen

Wens: Spotify- en PixelPlayer-luistergedrag samen, zodat de Wrapped bij stats.fm klopt.

- **stats.fm:** importeert volgens de eigen documentatie alleen luistergeschiedenis van Spotify en Apple Music (met stats.fm Plus), niet van Last.fm of andere spelers. PixelPlayer-luisterbeurten kunnen er dus niet officieel in, en ook niet in Spotify Wrapped zelf: Spotify heeft geen API om luisterbeurten toe te voegen.
- **Wat wel kan, in PixelPlayer:** Spotify's "uitgebreide streaminggeschiedenis" (JSON-export uit de Spotify-privacy-instellingen) importeren, plus via de API de recent gespeelde nummers bijhouden. PixelPlayer toont dan gecombineerde statistieken en een eigen jaaroverzicht in Wrapped-stijl.
- **Alternatief:** Last.fm als gezamenlijke plek. Spotify scrobbelt van zichzelf naar Last.fm, en PixelPlayer kan dat met upstream-PR #2563. Last.fm heeft eigen jaaroverzichten.
- **Experiment, onzeker:** PixelPlayer-luisterbeurten omzetten naar het Spotify-exportformaat en die in stats.fm importeren. Dat wordt niet ondersteund, kan geweigerd worden en kan tegen de voorwaarden van stats.fm ingaan; eerst navragen voordat dit gebouwd wordt.

### Later

- Likes synchroniseren tussen PixelPlayer en Spotify.
- Afspeellijst exporteren naar Spotify, om te delen.

Beperkingen: afspelen van Spotify-audio in PixelPlayer kan niet, alleen de Spotify-app bedienen. Aanbevelingen en "gerelateerde artiesten" zijn sinds eind 2024 dicht voor nieuwe apps.

Regels sinds februari 2026 voor een app in Development Mode: de eigenaar moet Premium hebben, maximaal 5 gebruikers, zoeken geeft maximaal 10 resultaten per keer, en nummers kunnen alleen nog een voor een worden opgehaald (geen batch). De nieuwe releases-lijst en artiest-toptracks zijn weg, dus "Nieuwe releases" hierboven gaat via MusicBrainz of ListenBrainz. `external_ids` (ISRC) blijft wel bestaan.

### Spotify in de Sonos-wachtrij (uitgezocht 2026-11-07, proef op een echte speaker gelukt)

Gebouwd (2026-11-07, uitgebracht in 0.7.5-mod.23):

- **Inloggen:** PKCE met de Client ID van een app die Mark zelf maakt, redirect `pixelplaymod://spotify-callback` (`SpotifyAuth`, `SpotifyLoginActivity`). Tokens versleuteld en buiten elke back-up. De instellingen tonen per veld het pad in Spotify in vet, zoals bij MarkMySteps.
- **Zoeken:** alleen op een tik, max 10 resultaten, `market=from_token`. Knop onder de resultaten en bij geen resultaat. Zelfde rijen als gewone nummers, eigen klein menu met Afspelen, Speel hierna, Aan wachtrij toevoegen.
- **Wachtrij:** een Spotify-nummer is een gewone `Song` met een eigen negatief id (boven alle andere bronnen) en adres `spotify://track/<id>?ms=<duur>`. De telefoon speelt stilte van die lengte (`SpotifyStandInDataSource`), de Sonos krijgt het item van de proef (`SonosTrackResolver.spotifyTrack`).
- **Zonder Sonos:** afspelen en toevoegen zeggen dat het alleen op de Sonos kan. Na een Sonos-sessie gaan Spotify-nummers uit de wachtrij van de telefoon.
- **Weigert de speaker** (geen Premium, 804): het nummer blijft buiten de Sonos-wachtrij en wordt bij aankomst overgeslagen met een melding die zegt waarom.
- Niet naar Navidrome gescrobbeld en niet in de lokale luisterstatistiek. Op de emulator getest met een nep-Spotify (`spotify_test_base.txt`) en de nep-Sonos.
- In de speler staat naast de tijd het Spotify-logo met Spotify in plaats van de kwaliteit van de stille vervanger. Uitloggen is een ronde knop zoals Ontkoppelen, met een bevestiging.
- Zoekfilters: de gewone chips in een rij die scrollt en tot de schermrand loopt (Mark, 2026-11-07), niet meer op twee regels.
- **Gedrag zoals lokale nummers:** een tik speelt direct af en houdt de wachtrij (`playSongKeepingQueue`), vegen gebruikt de ingestelde veegacties, het menu heeft Afspelen, Speel hierna en Aan wachtrij. Alles alleen op de Sonos.
- **Podcasts:** zoeken geeft ook shows en losse afleveringen. Een show opent een pagina over de volle hoogte met beschrijving en kaarten per aflevering (datum, duur, beschrijving die uitklapt). Afleveringen gaan als `spotify%3aepisode%3a<id>` naar de Sonos; dat is op de nep-Sonos getest, nog niet op Marks speakers. Weigert de speaker, dan wordt overgeslagen met een melding.

Proef op Marks groep (2026-11-07): `AddURIToQueue` met `spotify%3atrack%3a<id>`, item-id `00032020` plus dat adres en service 2311 werkte meteen. Het nummer kwam achteraan de wachtrij met 48 Navidrome-nummers, speelde na `Seek` en `Play`, de tijd liep door, de bron bleef `x-rincon-queue` en de titel kwam van Spotify. Er was geen Spotify-app voor nodig, alleen het account dat in de Sonos-app gekoppeld is. Een podcastaflevering (`spotify%3aepisode%3a<id>`) is nog niet geprobeerd. Let op bij terugzetten: `SetAVTransportURI` laat de speaker op STOPPED staan, niet op gepauzeerd.

Wens: zoeken op Spotify in PixelPlayer en een los nummer of een podcast in dezelfde wachtrij zetten, zonder naar de Spotify- of Sonos-app te gaan.

- **Afspelen op de Sonos:** kan zonder dat de audio door de app gaat. De speaker haalt het nummer zelf op met het Spotify-account dat in de Sonos-app gekoppeld is. Het is dezelfde `AddURIToQueue` die `SonosController.addToQueue` al gebruikt, met als URI `spotify%3atrack%3a<id>` en in de DIDL `SA_RINCON2311_X_#Svc2311-0-Token` (VS: 3079). Bron: `ShareLinkPlugin` van SoCo. Geen Spotify-inlog nodig voor deze aanroep. Bekende fouten: 804 bij een gratis account, en een melding van 800 op een Roam.
- **Zoeken:** Web API met PKCE, `GET /search` voor nummers, shows en afleveringen. Mark maakt zelf de app aan op developer.spotify.com; de Client ID komt via `local.properties` of een CI-secret.
- **Het echte werk:** de telefoon speelt elk nummer stil mee, maar heeft van een Spotify-nummer geen audio. Er moet dus een stille vervanger met de juiste duur in de speler (`SilenceMediaSource` van Media3), met hoes en titel uit de Web API, en `SonosTrackResolver` moet zulke items herkennen. Ook kiezen: niet naar Navidrome scrobbelen, en wat er gebeurt als de Sonos-sessie stopt terwijl er zo'n nummer in de wachtrij staat.
- **Zonder Sonos:** het kan niet op de telefoon zelf spelen, alleen doorgeven aan de Spotify-app. Wat niet kan is grijs en zegt waarom.
- **`POST /me/player/queue` is niet de weg:** die zet het nummer in de wachtrij van een Spotify-sessie, en die neemt de speaker over van onze wachtrij (zie Sonos, `x-sonos-vli:`).
- **Podcasts:** tonen is makkelijk, de endpoints voor shows, afleveringen en `resume_point` zijn er nog. Afspelen op de Sonos: SoCo bouwt een aflevering op dezelfde manier (`spotify%3aepisode%3a<id>`), maar of dat goed speelt en of de plek in de aflevering bewaard blijft, moet de proef uitwijzen. Terugval: de open RSS-feed, die werkt ook op de telefoon en zonder Spotify, behalve voor exclusieve podcasts.
- **Jam:** kan niet. Er is geen API om een Jam te starten, te volgen of eraan mee te doen. Een Jam loopt via Spotify Connect, en dan staat de speaker niet meer op de wachtrij van PixelPlayer. Idee voor later, los van Spotify: een eigen gastpagina met QR-code waarop vrienden nummers aan de wachtrij toevoegen.
- **Voorwaarden:** de Developer Policy verbiedt een product dat Spotify integreert met streams van een andere dienst (III.5). Een eigen wachtrij met Navidrome en Spotify valt daar waarschijnlijk onder. Het gevolg zou zijn dat Spotify de Client ID blokkeert; de aanroep naar de Sonos gaat niet via Spotify's API. Keuze van Mark.
- **Volgorde als de proef lukt:** eerst zoeken plus los nummer in de wachtrij, daarna podcasts.

## Sonos

Gebouwd in 0.7.5-mod.9. Hoe het werkt:

- De telefoon blijft de baas over de wachtrij en speelt stil mee: het geluid wordt in de audio-sink op 0 gezet (`SonosAudioGate`, `MutingAudioSink`), zonder audiofocus en zonder crossfade. Daardoor werken melding, vergrendelscherm, swipes en luisterstatistieken gewoon.
- `SonosController` stuurt elke actie van de telefoon door (afspelen, pauze, volgende, spoelen, wachtrij) en zet de komende 100 nummers op de Sonos-wachtrij. De Sonos is leidend voor de positie; wat in de Sonos-app gebeurt, volgt de telefoon.
- `SonosTrackResolver` koppelt nummers aan de Navidrome-cache (titel, artiest, album, duur). Hi-res (boven 48 kHz) en Opus of DSD vraagt hij als MP3 320 op, omdat Sonos die niet afspeelt.
- Thuisadres (0.7.5-mod.10): de app gebruikt het Navidrome-inlogadres (bij Mark via Tailscale), de speakers krijgen het thuisadres van de server uit Instellingen > Sonos. `SonosTrackResolver.rebase` zet het begin van de stream- en hoes-URL om.
- Getest op de emulator tegen een echte Navidrome en een nep-Sonos met drie speakers, en door Mark thuis op zijn echte speakers: werkt (2026-11-02).
- Terugverbinden (0.7.5-mod.13): het coördinator-id en de wachtrij staan in SharedPreferences. Bij het starten dempt de app eerst, vraagt de speaker wat hij speelt, en pakt de sessie op als die nog op onze wachtrij staat (spelend, of gepauzeerd en minder dan 12 uur oud). De speaker krijgt daarbij geen commando's; de telefoon volgt hem. Wegvegen uit Recent stopt de service niet zolang Sonos actief is.
- Volume buiten de app (0.7.5-mod.13): `SonosSessionPlayer` om de sessiespeler meldt een remote device (0 tot 100) en stuurt de knoppen door naar het groepsvolume. Uit te zetten met dezelfde instelling als de volumeknoppen in de app.
- Spotify (0.7.5-mod.12): gemeten op de speakers. Staat Spotify Connect op de speaker (`x-sonos-vli:`) en zet je de wachtrij erop, dan pakt Spotify hem binnen 0,6 seconde terug, ook als Spotify al op pauze stond. Een Pause-commando vooraf plus 300 ms wachten lost dat op. `holdSpeaker` kijkt daarna nog even of Spotify echt weg is, want een Play of Seek die op Spotify belandt, zet Spotify weer aan of blijft hangen. Daarna kost overzetten ongeveer 0,6 seconde (Seek terwijl gestopt werkt meteen, Play tot geluid 0,5 tot 0,6 seconde).

- Snel skippen en pauze (0.7.5-mod.15): gemeten op een echte speaker. Calls duren 12 tot 90 ms, na Play of een track-Seek tijdens het spelen staat hij eerst op `TRANSITIONING`, en een Pause werkt dan ook meteen. Reeksen skips houden de speaker stil tot 800 ms na de laatste (`SKIP_RUN_DEBOUNCE_MS`). Een pauze gaat altijd meteen door en de speakerstand wordt op het laatste moment van de telefoon gelezen. De oude tijdvenster-beveiliging bij het volgen van de speaker is weg, want die negeerde knoppen. `tools/sonos-test` is de stresstest hiervoor: de oude code haalde 15 van de 27 rondes, de nieuwe alles.
- Pauzeknop (0.7.5-mod.15): de knoppen keken naar `Player.isPlaying`, en dat is false zolang het volgende nummer laadt. Een tik op pauze net na een skip stuurde dus play. Nu kijken ze of de speler wil spelen (`wantsToPlay`). Mediaknoppen sturen altijd een expliciete pauze, dus deze fout vind je alleen met echte tikken: `tools/sonos-test/real_skiptest.py`. Op Marks echte speaker: voor de fix 5 van de 8 goed, erna alles.
- Naam in de Android-mediakaart (0.7.5-mod.15): SysUI haalt de naam uit een routing session die hoort bij `volumeControlId`, en `MediaStyle.setRemotePlaybackInfo` vraagt een systeemrecht. Daarom biedt de app de Sonos-groep aan als eigen route (`SonosOutputRoute`, `SonosRouteProvider`), gaat er zelf op staan via `MediaRouter2.transferTo`, en geeft de id door met `DeviceInfo.setRoutingControllerId`. De schuif in Androids uitvoermenu leest de route, dus die krijgt ook elk nieuw volume. Kiezen voor deze telefoon in dat menu hoort de Sonos-sessie te beëindigen (`onReleaseSession`); de emulator biedt die keuze niet aan, dus dat is nog niet gezien.
- Sessiespeler (0.7.5-mod.15): een nieuwe `SonosSessionPlayer` na een spelerwissel had nog niets gemeld. Na een disconnect bleef de sessie dan op remote staan, dus `announceDevice` na elke wissel.
- Korte veeg in Connect device (0.7.5-mod.15): `ModalBottomSheet` in Material3 1.5.0-alpha22 negeert de drempels van `SheetState`. Hij sluit pas voorbij de helft van het paneel of als de vinger bij het loslaten nog snel gaat, dus een korte veeg die afremt veert terug. `closesOnShortPull` telt de vinger vanaf het neerzetten en sluit vanaf 24 dp omlaag, als de sheet echt meebewoog (een lijst of schuif telt dus niet). Testen: met een sessie opent het paneel op Controls en is het korter, dus een veeg op de plek van de Devices-tab raakt dan de scrim, en daar sluit een tik ook.
- Mediakaart bij volgend nummer (0.7.5-mod.16): `DefaultMediaNotificationProvider` levert de hoes later via de callback, onder zijn eigen id 1001. `startForeground` met een ander id laat Android de melding 101 weghalen, en SysUI zet de kaart dan even op zijn resume-stand (`Converting ... to resume` in de log). `LocalOnlyMediaNotificationProvider` zet nu ook op de callback id 101. Testen: `notification_canceled` en `notification_enqueue ...,1001` in `logcat -b events`, met een nummer dat echt een hoes in de sessie heeft. Navidrome-nummers op de emulator hebben die niet (`navidrome_cover://` staat niet in de artwork-schema's), dus daar zie je de fout niet.
- Likes met Navidrome (0.7.5-mod.16): `NavidromeFavoritesSync` en `NavidromeFavoritesMerge`. Drierichtingsmerge met een base per account, dus een eerste sync voegt alleen toe. Een unlike in de app is een eigen gebeurtenis in `pending` en wordt nooit afgeleid uit een verschil, want een nummer dat uit de bibliotheek verdwijnt is geen unlike. Verdwijnt in een keer 20 of meer en meer dan de helft van de base, dan blijven de likes staan en gaan de sterren terug (Navidrome leidt id's af van bestandspaden). Koppelen via de cache `navidrome_songs`: naar de server mag een remaster nog matchen, terug alleen dezelfde titel. App naar server duurt ongeveer 2 s, server naar app gebeurt bij openen van de app (60 s pauze ertussen) en op het interval.
- Navidrome in Instellingen (0.7.5-mod.16): eigen categorie, de cloudknop op de homepage is weg. Accounts staat onderaan Instellingen.
- Hoesadres-suggestie (0.7.5-mod.16): `SonosTrackResolver.suggestCoverAddress`, alleen bij een https-login die niet via Tailscale loopt en alleen in een leeg veld. Bij inloggen via Tailscale http is er niets af te leiden.
- Drip (0.7.5-mod.16): Boolean `nl.markmaaktmedia.drip.HIDE_ISLAND` in de session extras zolang Connect device open staat (`DripIslandSignal`), naast `nl.markmaaktmedia.drip.REMOTE_NAME`.
- Dubbele nummers (0.7.5-mod.16): `withoutDuplicateTracks`, zelfde titel, zelfde artiest en hooguit 3 s verschil is hetzelfde nummer, het lokale bestand wint. Live-versies met een andere lengte blijven. Geldt voor genre-pagina's, Daily Mix, Your Mix en Herontdekken.
- Homepage en geschiedenis (0.7.5-mod.16): volgorde Your Mix, Listened this week, Made for you, artiesten, Rediscover, Recently Played als lijst met See all. Het scherm toont alle dagen uit `playback_history.json` met dagstrip en kalender. Genre-mixen slaan "Unknown Genre" over: die naam komt uit de statistieken en bestaat niet als genre, dus de kaart opende een lege pagina.
- Swipe in lijsten (0.7.5-mod.16): `modifier` van `EnhancedSongListItem` zit nu buiten de swipe (`SongSwipeContainer`), en het paneel loopt door tot onder de rij. Geldt voor alle lijsten.
- Standaardinstellingen (0.7.5-mod.16): palet Vibrant (`AlbumArtPaletteStyle.default`), kwaliteitslabels uit. Wie zelf al iets koos, houdt dat.
- Luistertijd op de homepage (0.7.5-mod.16): `BasicText` met `TextAutoSize`. Een gewone `Text` met `maxLines = 1` liet het laatste woord stil wegvallen ("1 h 58" zonder m).
- Apparaatpaneel (0.7.5-mod.16): `DeviceCardHeader`, `DeviceVolumeSlider` en `DeviceCardShape` (vier gelijke hoeken) in `SonosConnectSection.kt`, gedeeld door de Sonos-kaart en `ActiveDeviceHero`, zodat telefoon, Cast en Sonos dezelfde opbouw hebben. De schuiven zijn de oude; het getal staat er los naast. Bij een groep staat onder de kaart een tweede kaart met de knop Individueel volume. De speakers openen boven de knop, omdat het vel omhoog groeit; zo blijft de knop onder de vinger en raakt een tweede tik nooit een schuif. Geen dempknop in de kaart en geen schaduw: de kaart ligt in het vel en zweeft niet, en een schaduw zou in het gat tussen de twee kaarten vallen. Verbreken is het kruisje (`Icons.Rounded.Close`). Groeperen is een speaker met een plusje over de hoek (`ic_output_speaker_add`), omdat de schakel op een paperclip leek. Rond het plusje loopt een smalle uitsparing in dezelfde vorm, gemaakt met een `clip-path`. De iconen in de ronde knoppen zijn 24 dp; in het menu met drie puntjes staan nog de schakels (`Link`, `AddLink`, `LinkOff`). `closesOnShortPull` sluit alleen als de vinger meer omlaag dan opzij ging, anders sloot een trage veeg van Devices naar Controls het paneel. Lang indrukken toont het label, zoals in `LibraryActionRow`.

### Connect: zien wat elke speaker speelt (Mark, 5 dec 2026; gebouwd, nog niet uitgebracht)
- Gebouwd: `data/sonos/SonosNow.kt` (uit SpotCopy, met tests), `SonosController` (others, follow, letGo, followSetPlaying/Seek/Skip; de stand `speakerLed` stuurt nooit iets van de telefoon naar de speaker), `SonosSessionPlayer` (melding en vergrendelscherm tonen en bedienen de speaker), `PlayerViewModel` (`CombinedState`: de player toont het speakernummer, like en menu uitgegrijsd, niets opslaan of scrobbelen), Connect-regel met groene balkjes, keuze als menu over de rijen (Mark). Een speaker op pauze krijgt geen regel en speelt bij een tik meteen je muziek (Mark).
- Testen: `FAKE_SONOS_OTHERS=1 FAKE_SONOS_HOST=10.0.2.2 python3 tools/sonos-test/fake_sonos.py`, op de emulator `iptables -I OUTPUT 1 -d 10.0.2.2 -j ACCEPT` (alleen de Mac, het LAN blijft dicht), `10.0.2.2:1400` in `sonos_hosts.txt` en dat bestand met `chown` aan de app geven (via /data/media/0/...). adb reverse werkte niet.
- Zoals SpotCopy (Android 8e62e2d en vervolg, Mac 159eb65, 3035b38, 2120168): een speaker die iets anders speelt krijgt in Connect een tweede regel met groene balkjes en het nummer of de bron (Spotify, radio, tv), elke 3 s gelezen zolang Connect open is.
- Tik: Keep playing this (de speler volgt de speaker en bedient hem, eigen wachtrij wacht) of Play my music here. Een gepauzeerde speaker verbindt meteen.
- PixelPlayer leest de speaker al met GetMediaInfo, GetPositionInfo en GetTransportInfo; `SonosNow.kt` van SpotCopy is gewoon Kotlin met tests. Testen met een nep-Sonos, nooit op de echte speakers zonder Marks ja.

### Akkoorden: wat SpotCopy al heeft (5 dec 2026)
- Herhalingen ("x2", "(x3)", "2x"), maatstrepen en N.C. houden een regel een akkoordregel, met "×2" klein en grijs achter het laatste akkoord (SpotCopy 991577b, Mac f869414). Nu wordt zo'n regel een tekstregel.
- Capo in Edit chords (991577b, Mac 6fb0573).
- De zingende regel hoger met akkoorden aan (f43aaca): 230 dp zonder, 150 dp met, glijdend met het openklappen.
- Nog nakijken: of de tekst even verdwijnt bij het sluiten van de songtekst met akkoorden aan (SpotCopy 3a2ae32).
- Groter, eerst ontwerp: akkoorden in het voorbeeld bewerken door te tikken en te slepen (Mac cc3fe96).

### Hoesjes in de Sonos-app

Instelling "Adres voor hoesjes" (Instellingen > Sonos): `SonosTrackResolver.coverForSonos` zet de hoes-URL op dat https-adres, de muziek blijft op het thuisadres. Geldt voor de eerstvolgende wachtrij, dus opnieuw verbinden na het invullen.

Het adres staat standaard ingevuld en is te wijzigen in de app. De standaardwaarde zit niet in de code: `SONOS_COVER_ADDRESS` in `local.properties` of, op GitHub, de secret met dezelfde naam. Leeg opslaan zet het uit.

Bij Mark loopt dat via een eigen domeinnaam die naar het thuisadres van de server wijst (DNS only), Nginx Proxy Manager (bestaand wildcard-certificaat) naar Navidrome, en alleen GET en HEAD op exact `/rest/getCoverArt.view`. Niets staat open naar buiten. De link bevat wel het Subsonic-token, dus dat komt in het toegangslog van die proxy host.

Gemeten op Marks echte speakers en de Sonos-app (Android) op 2026-11-04:

- **https thuis, geldig certificaat:** hoes zichtbaar. Volgens het log haalde alleen de telefoon hem op (`okhttp/5.3.2`; PixelPlayer gebruikt 5.5.0, dus vrijwel zeker de Sonos-app). Van de speakers kwam geen enkel verzoek. Andere Sonos-apps in huis zijn niet getest; zij halen de hoes vermoedelijk ook zelf op.
- **http (Navidrome thuis):** geen hoes en geen verzoek, ook niet van de speaker.
- **Openbare https (Deezer-link):** werkt ook, maar Mark wil dat niet.
- **https via Tailscale (`tailscale serve`, geldig certificaat):** geen hoes en geen verzoek, ook niet met "Use Tailscale DNS" aan. Waarom niet is onbekend.
- **`/getaa?s=1&u=<stream-URL>` op de speaker:** 404 voor http-streams. Gebouwd in mod.11 en in mod.12 weer weggehaald.
- **Hoes in de metadata (`data:image/jpeg;base64`):** de speaker weigert dat (UPnP 804).

Let op bij een nieuwe naam: de router bewaart een "bestaat niet"-antwoord tot 30 minuten (SOA-minimum 1800 s). Dat was bij deze test de oorzaak van NXDOMAIN, geen rebind-bescherming: een `nip.io`-naam die naar hetzelfde privé-adres wijst, lost via de router gewoon op.

### Sonos-volume (punt 1 gebouwd in 0.7.5-mod.13, punt 2 en 3 in 0.7.5-mod.22)

Nu regelen de volumeknoppen de Sonos alleen zolang de app open is (`MainActivity.dispatchKeyEvent` en het verbinden-scherm), en je ziet dan weinig.

Eerst proberen: de Sonos-app meldt zich zelf al als afstandsbediening (mediasessie van `com.sonos.acr2`, type REMOTE). Misschien regelen de volumeknoppen buiten PixelPlayer daardoor al de Sonos, en Drip toont dat volume vanaf zijn volgende release met het label "Sonos". Als dat werkt, is punt 1 hieronder kleiner.

1. **Buiten de app, zichtbaar in Drip.** Volumeknoppen moeten ook met de app op de achtergrond of het scherm uit de Sonos regelen.
   - Kan door de media-sessie op "remote" te zetten. Media3 laat dat via `DeviceInfo` met `PLAYBACK_TYPE_REMOTE` en een volume van 0 tot 100, met `setDeviceVolume` en `increaseDeviceVolume` en `decreaseDeviceVolume` doorgestuurd naar `SonosController`.
   - Let op: de sessiespeler wisselt bij crossfade (`publishMediaSessionPlayer`), maar crossfade staat uit zolang Sonos speelt. Een `ForwardingPlayer` om de sessiespeler heen moet dus alleen tijdens Sonos de afstandsbediening tonen.
   - Android stuurt de volumeknoppen dan naar de sessie en toont zijn eigen volumebalk voor afstandsbediening.
   - **Drip** (eigen dynamic island, repo `Marukiee/Drip`) toont dit vanaf Drip v0.1.17 (gebouwd op 2026-11-02). Afspraken met de Drip-sessie, die PixelPlayer moet nakomen:
     - Media-sessie op REMOTE met een `VolumeProvider` van type ABSOLUTE, maximum 100, huidige waarde het groepsvolume.
     - Bij elke volumewijziging (op de Sonos, in de app of via Drip) `setCurrentVolume` aanroepen; dan krijgt Drip `onAudioInfoChanged`.
     - `onSetVolumeTo` en `onAdjustVolume` van de VolumeProvider gaan naar `SonosController` (groepsvolume) en roepen daarna `setCurrentVolume` aan. Drip stuurt zo de volumebalk op zijn muziek- en volumekaart en de volumeknoppen door terwijl een kaart open is.
     - Groepsnaam in de extras van de media-sessie onder de sleutel `nl.markmaaktmedia.drip.REMOTE_NAME` (Drip leest ook `remote_name`), bijvoorbeeld "Living room + Kitchen". Bij een wijziging opnieuw zetten; Drip luistert naar `onExtrasChanged`. Zonder naam toont Drip de app-naam. Terugval: Drip leest op Android 11 en hoger ook `PlaybackInfo.getVolumeControlId()` als daar een naam met een spatie in staat.
     - Na de Sonos-sessie de extras en het remote-type weer weghalen, zodat Drip het gewone mediavolume toont.
2. **In de app een volumeschuif.** Bij de volumeknoppen in de app verschijnt een Material 3 Expressive volumeschuif met de groepsnaam, die vanzelf weer verdwijnt.
   - Gebouwd als Marks ontwerp C (2026-11-07): `SonosVolumeBar` boven de minispeler, even breed, met dempknop. Zonder minispeler (volle speler, toetsenbord) staat hij onderin het scherm.
   - Alleen bij een volumeknop in de app (`SonosController.onInAppVolumeKey` vanuit `MainActivity`), niet bij de knoppen buiten de app of in het Verbinden-paneel. Niet zolang het paneel open is of de Sonos verbindt.
   - Weg na 3 seconden zonder aanraken; een vinger op de balk houdt hem. Elke stap glijdt (`glidingVolume`) en het getal telt mee, ook in het Verbinden-paneel.
   - Verdwijnen met de trage fade van het schema: de snelle had hem in minder dan een tiende seconde weg, dat leek een plop.
3. **Ook de andere speakers.** Vanaf die schuif uitklappen naar een schuif per speaker in de groep, zoals op de Sonos-kaart in het verbinden-scherm.

Oorspronkelijke wens van Mark (2026-11-02): vanuit PixelPlayer naar zijn Sonos-speakers spelen, met groeperen, waarbij de Sonos de muziek van zijn Navidrome-server haalt.

- **Kan, zonder cloud:** Sonos-speakers zijn lokaal te bedienen via UPnP.
  - Vinden via SSDP.
  - Groepen uitlezen via ZoneGroupTopology.
  - Groeperen door een speaker aan de coördinator te koppelen (`x-rincon:<id>`), losmaken met BecomeCoordinatorOfStandaloneGroup.
  - Groepsvolume via GroupRenderingControl, volume per speaker via RenderingControl.
- **Afspelen via Navidrome:** lokaal nummer koppelen aan het Navidrome-ID (`NavidromeSongMatcher` bestaat al), en de stream-URL op de Sonos-wachtrij zetten met AddURIToQueue. Dan speelt de Sonos de hele wachtrij zelf af, ook als de telefoon of app uit is. In juli speelde de eerste versie per nummer en schoof de app door; dat stopt als de app dicht is.
- **Bediening:** de speakers komen in het bestaande verbinden-scherm (de cast-knop), met kaarten per speaker, groepchips, volumeschuifjes en een balkje "Speelt op Woonkamer + Keuken" in de speler. Afspelen, pauzeren, volgende en spoelen gaan naar de Sonos zolang je verbonden bent. Positie en status komen via polling of UPnP-events (GENA). Animaties met springs zoals elders in de mod.
- **Geschiedenis:** in juli is er al een eerste versie gebouwd (vinden, afspelen, volume) en daarna op verzoek weggehaald. Die stond niet in git; het ontwerp staat in `notities/pixelplayer-project.md`.
- **Testen:** alleen op Marks telefoon in zijn thuisnetwerk. De emulator ziet geen speakers op het netwerk.
- **Omvang:** groot, meerdere sessies.

## PixelPlayerOSS

`PixelPlayerHQ/PixelPlayerOSS` is de officiële Google-vrije versie, onderhouden door @lostf1sh.

Let op bij het overnemen: mod.17 haalde ongebruikte code van upstream weg in een eigen commit, "Remove unused code and resources": 15 Kotlin-bestanden, ongeveer 40 drawables en layouts, en ongeveer 1700 vertalingen in `values-ar` zonder Engelse versie. Botst dat, draai die commit dan terug.

- Zonder Telegram, NetEase, QQ Music, Google Drive, Gemini, Cast, Wear OS, Play-billing, Firebase, Crashlytics en Google Play-diensten. Wel Navidrome/Jellyfin en de rest van de speler.
- Veel actiever dan de gewone versie (die staat sinds juni stil): op 2026-11-01 nog fixes, zoals stil afspelen na shuffle en prestaties van Daily Mix, statistieken en Jellyfin. Release v0.4.0 op 2026-10-17, ook op F-Droid.
- Andere pakketnaam (`com.lostf1sh.pixelplayeross`): een overstap betekent een aparte app, je likes overzetten via een back-up, en alle mod-wijzigingen opnieuw inbouwen op die code. Chromecast valt dan weg; Sonos werkt niet via Cast, dus dat raakt de Sonos-plannen niet.
- Twee wegen:
  1. Bij de huidige basis blijven en losse fixes uit OSS overnemen.
  2. Overstappen op OSS als nieuwe basis. Groot werk, maar daarna profiteer je van hun updates.

## Technisch, om later uit te zoeken

Security-check bij mod.17 (2026-11-05). Bewust zo gelaten:

- Onversleuteld verkeer blijft toegestaan: de Sonos-speakers praten alleen http op het thuisnet, en een Navidrome thuis kan ook http zijn.
- De speakers krijgen een stream-adres met het Navidrome-token. Dat kan niet anders en werkt alleen op het thuisnet.
- De Cast-server luistert op het hele netwerk, maar alleen tijdens casten en met een token en een lijst toegestane nummers.
- `sonos_hosts.txt` in `Android/data` is de testingang voor speakers. Andere apps kunnen daar sinds Android 11 niet bij, en de app vereist minstens Android 11.

Vijf unit-tests lopen achter op de code, ook op mod.16 al, los van de mod.17-wijzigingen: `BackupSectionTest`, `LoadControlBufferProfileTest`, `LyricsStateHolderTest`, `AudioMetaUtilsTest`, `LocalArtworkUriTest`.

Deze bibliotheken staan bewust op een oudere versie (zie `gradle/libs.versions.toml`):

- **Media3 1.10.1:** met 1.11.1 werken volgende en vorige nergens meer (de mediasessie meldt `actions=128`).
- **Material3 1.5.0-alpha22:** alpha28 verandert de Slider-API in zeven schermen.
- **Navigation 2.9.8:** 2.10 vervangt de terug-animatie (de kaart schuift niet meer mee met de vinger).

## YouTube als bron

Uitgezocht op 2026-11-08, nog niets gebouwd.

- Afspelen op de telefoon: de regels van YouTube API Services verbieden afspelen op de achtergrond en het losmaken van het geluid uit de video. Een officiele weg voor een muziekspeler is er dus niet.
- YouTube Music heeft geen officiele API. Zoeken kan via de YouTube Data API v3, maar `search.list` kost 100 eenheden en het standaardquotum is 10.000 per dag, dus ongeveer 100 zoekopdrachten per dag.
- Op de Sonos: Sonos heeft YouTube Music als dienst, net als Spotify. Het formaat om een nummer in de wachtrij te zetten is niet gedocumenteerd; SoCo en node-sonos-http-api ondersteunen Spotify, TIDAL, Deezer en Apple Music, geen YouTube Music.
- Mogelijke proef, alleen lezen: Mark zet via de Sonos-app een YouTube Music-nummer in de wachtrij, daarna lees ik met Browse Q:0 het adres en de DIDL uit. Lijkt het op Spotify, dan kan zoeken via de Data API en afspelen via de Sonos, net als bij Spotify.
