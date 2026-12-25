# Zählerheld

Android-App für Strom, Heizung und Wasser: Verbrauch und Kosten pro Tag, Woche, Monat und Jahr, mit vier Widgets.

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

## Bauen
`./gradlew testDebugUnitTest assembleRelease`

`release.keystore` und `keystore.properties` gehören nicht ins Repository und müssen sicher aufbewahrt werden:
Ohne sie lassen sich installierte Apps nicht mehr aktualisieren.

## Neue Version veröffentlichen
Die App sucht unter `github.com/mbverlagberlin-afk/energieverbrauch-app-fur-smarten-zahler` nach der neuesten Veröffentlichung (alle zwölf Stunden beim Öffnen und per Knopf).
`versionCode` und `versionName` erhöhen, mit demselben Schlüssel bauen und als Release mit Tag `v1.2.0` samt APK veröffentlichen.
Das Repository muss öffentlich sein.

## Fremde Bestandteile
Symbole `i_*.xml`: Material Icons von Google, Apache-Lizenz 2.0
