# Zählerheld

Android-App für Strom, Heizung und Wasser: Verbrauch und Kosten pro Tag, Woche, Monat und Jahr, mit Statistik, mehreren Wohnungen und vier Widgets.

## Anbindungen (`Providers.kt`)
| Anbieter | Anmeldung | Liefert |
|---|---|---|
| Inexogy (früher Discovergy) | E-Mail und Passwort | Strom und Gas je Stunde, aktuelle Leistung |
| Tibber | Zugangstoken | Strom je Stunde und Tag |
| Powerfox | E-Mail und Passwort | Strom und Gas je Tag, Wasser und Wärme als Zählerstand |
| Home Assistant | Adresse und Zugangstoken | alles mit Langzeitstatistik, z. B. Shelly oder Tasmota |

Ein neuer Anbieter braucht einen Eintrag in `Provider` und eine Klasse, die `Source` umsetzt.
Zähler ohne Anbindung werden abgetippt oder fotografiert, die Texterkennung läuft auf dem Handy.

Paketname `de.onemultimedia.oneenergie` stammt vom früheren Namen OneEnergie und muss bleiben, sonst bekommen installierte Apps keine Updates mehr.

## Karte „Jetzt“ (`Now.kt`, `Boerse.kt`)
Die Ampel vergleicht den Verbrauch bis zur letzten vollen Stunde mit dem eigenen Mittel der letzten 28 Tage für dieselben Stunden:
grün bis 10 % (oder 0,2 kWh) mehr, gelb bis 30 % (oder 0,5 kWh), darüber rot. Unter drei Vergleichstagen zeigt sie nichts an.
Mit dynamischem Tarif wird sie auch gelb, wenn der Strom gerade teuer ist und viel läuft.
Börsenpreise kommen von Energy-Charts (Daten: Bundesnetzagentur | SMARD.de, CC BY 4.0), ersatzweise von aWATTar. Jede Quelle hat zehn Sekunden Zeit, und die Zähler werden immer vor den Preisen abgefragt.
Solange die App offen ist, fragt sie Leistung und Zählerstand alle 15 Sekunden ab. Den Zählerstand liefern Inexogy, Powerfox und Home Assistant (dort der aktuelle Sensorwert). Tibber liefert über diesen Weg beides nicht.

## Prognose (`Stats.kt`)
Laufender Monat: gemessene Tage zählen wie gemessen, die übrigen mit dem Schnitt der letzten 28 Tage (Heizung: jüngste 14 Werte). Unter sieben Werten zeigt sie nichts an.
Zwölf Monate: mit einem ganzen Jahr an Werten wie im letzten Jahr, sonst nach den letzten zwei Monaten.

Nach einem Zählertausch setzt der einzige aktive Zähler die Reihe der ausgebauten fort.

## Seiten (`MainActivity.kt`)
`Route` nennt alle Seiten samt übergeordnetem Reiter: Übersicht, Zähler, Statistik, Zuhause (Tarife und Abschlag, Nebenkosten, Aktivitäten, Wohnung und Verträge, Räume) und Mehr (Smarte Zähler, Erinnerung, Sicherung, Konto, Aussehen, Tipps, Hilfe).

- Statistik (`StatsUi.kt`): zwölf Monate mit Vorjahr, Kosten nach Jahren, Monate als Raster nach Verbrauch am Tag, Einordnung mit Richtwerten (`Typical` in `Home.kt`: Stromspiegel von co2online ohne elektrisches Warmwasser, Wasser BDEW 2024).
- Aktivitäten (`Home.kt`): Zählerstand davor und danach, Kosten ohne Grundpreis, mit dynamischem Tarif nach den Börsenpreisen dieser Zeit.
- Erinnerung (`Reminder.kt`): nur für Zähler, die von Hand abgelesen werden, tagsüber und höchstens einmal in der Woche.
- Sicherung (`Backup` in `Home.kt`): eine JSON-Datei ohne Zugangsdaten. Einspielen ersetzt alles außer den Abrechnungen, bei einer beschädigten Datei bleibt alles unverändert. Neu verbundene Zähler finden über ihre Kennung zu den alten Werten zurück (`Db.addMeter`). Der Geräteabgleich ist nach dem Einspielen aus (`Devices.restored`).

## Tarife (`Tariffs.kt`)
Preise für Berlin zum Auswählen, mit Stichtagen: Ändert sich ein Preis, kommt ein weiterer `Step` dazu, dann bleiben alte Kosten richtig. `checked` ist der Tag der letzten Prüfung.
Quellen: GASAG-Preisblatt, BEW-Preisblatt Stadtwärme Klassik Plus, Berliner Wasserbetriebe, Berliner Stadtwerke (auch für den Grundversorger Vattenfall), Tibber, Stromnetz Berlin, Übertragungsnetzbetreiber.
Aus Vergleichsportalen und nicht vom Anbieter bestätigt: Octopus, Rabot, Ostrom, tado°. Zu prüfen: Wasserpreise 2027 (Genehmigung), Stromsteuer ab 2028.

## Bauen
`./gradlew testDebugUnitTest assembleRelease`

`release.keystore` und `keystore.properties` gehören nicht ins Repository und müssen sicher aufbewahrt werden:
Ohne sie lassen sich installierte Apps nicht mehr aktualisieren.

## Neue Version veröffentlichen
Die App liest `latest.json` im Zweig `updates` dieses Repositorys (alle zwölf Stunden beim Öffnen und per Knopf). Dort liegt auch die APK.
`versionCode` und `versionName` in `app/build.gradle.kts` erhöhen, auf `main` bringen, die Tests abwarten und dann `tools/veroeffentlichen.sh` ausführen.
Das Skript baut mit dem Signaturschlüssel und ersetzt den Inhalt des Zweigs. Das Repository muss öffentlich bleiben.

## Google Play
`./gradlew bundleRelease -Pplay` baut die Fassung für den Play Store. Sie kann dasselbe wie die Fassung von der Webseite, nur Updates lädt und installiert dort Google (`app/src/play`).
Zum Hochladen gehört der Schlüssel aus `play-key.properties`, der nie ins Repository kommt. Texte, Bilder und Antworten für die Play Console: [`store/play/ANLEITUNG.md`](store/play/ANLEITUNG.md).

## Fremde Bestandteile
Symbole `i_*.xml`: Material Icons von Google, Apache-Lizenz 2.0


## Statistik, Zählerarten und Wohnungen

- `Trend.kt`, `StatsUi.kt`: zwölf volle Monate gegen das Jahr davor, bei Heizung mit der Außentemperatur (`Weather.kt`, Monatsmittel je Bundesland vom Deutschen Wetterdienst), dazu Kosten nach Jahren. Halb gemessene Monate zählen nicht, Jahre werden nur Tag gegen gleichen Tag verglichen.
- `Type` in `Model.kt`: elf Zählerarten, jede gehört zu Strom, Heizung oder Wasser. `counts = false` (Solar, Gartenwasser) zählt nicht zur Summe, `level = true` (Öl, Pellets) liest einen Vorrat ab, der sinkt.
- `PlaceUi.kt`, `Contracts.kt`: Zähler, Räume, Preise, Verträge, Aktivitäten und Nebenkosten gehören zu einer Wohnung. App und Widgets zeigen die gewählte.
- `Colors` und `Mode` in `Theme.kt`: vier Farbreihen, hell und dunkel auf Kontrast und Farbfehlsichtigkeit geprüft.
- `Devices.kt`: Abgleich zwischen Geräten über das Konto, erst nach Einschalten unter „Mehr“, „Konto“. Zugangsdaten der Anbieter, Stundenwerte und Aktivitäten bleiben auf dem Gerät. Der Server (`zhk_data_sync`) prüft nur Form und Größe.

## Nebenkosten und Konto (`Bills.kt`, `Account.kt`)
Betriebskostenabrechnungen werden von Hand eingetragen oder ausgelesen und Jahr für Jahr verglichen: Verbrauch und Preis getrennt, verschiedene Zeiträume umgerechnet. Kennt die App den eigenen Verbrauch, prüft sie die abgerechnete Menge.

Das Konto ist freiwillig. Es liegt auf oneberlinmedia.de/zaehlerheld/ im eigenen WordPress-Plugin `webseite/zaehlerheld-konto`:
- Abgleich: `POST /bills` schickt alle Abrechnungen mit `uid` und `updated`, die jüngere Fassung gewinnt. Gelöschtes bleibt als Vermerk ohne Inhalt.
- Auslesen: Die App erkennt PDF und Fotos auf dem Handy, die Webseite liest nur PDFs mit Text. Zum Server geht nur der Text, er wird nicht gespeichert (`auslesen.php`).
- Zählerheld Plus (`plus.php`): zwei Produkte im Shop, 31 oder 366 Tage, endet von selbst. Es schaltet Vorjahresvergleich, weitere Wohnungen, Verträge, Auslesen (20-mal in zwölf Monaten) und den Abgleich zwischen Geräten frei und nimmt die Werbung aus der App. Die App erfährt das Ende über `plus` in `GET /bills`. Den Preis bestimmt das Produkt im Shop.
- Die kostenlose Fassung trägt Werbung im Konto, auf der Webseite und in der App (`werbung.php`): eigene Banner aus OneAds und die gebuchten der Firmen aus OneStream. Aus gestalteten Bannern macht die Webseite selbst ein Bild. Dieselben Banner laufen in Rundumheld und in den HolDir-Apps, die Seiten der Webseite zeigen. Werbenetzwerke gibt es nicht.

`-PaccountApi=http://…` setzt für Tests eine andere Adresse.
