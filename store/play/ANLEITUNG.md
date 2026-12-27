# Zählerheld in die Google Play Console bringen

Alles zum Ausfüllen, Schritt für Schritt. Diese Seite kann auch ein Helfer im Browser abarbeiten.
An der App wird nichts geändert: Alle Funktionen und Zugriffe bleiben. Die Zustimmung zu Googles Verträgen und Erklärungen gibt der Besitzer des Kontos selbst.

| | |
|---|---|
| App-Name | Zählerheld: Strom, Gas, Wasser |
| Paketname | `de.onemultimedia.oneenergie` |
| Version | 1.3.0 (Versionscode 10300) |
| Datei | [Zaehlerheld-1.3.0-play.aab](https://raw.githubusercontent.com/mbverlagberlin-afk/eigener-app-store-auf-webseite/app-dateien/Zaehlerheld-1.3.0-play.aab) |
| Sprache | Deutsch – de-DE |
| Art | App, kostenlos |
| Kategorie | Tools |
| E-Mail | kontakt@oneberlinmedia.de |
| Website | https://oneberlinmedia.de/app-store/ |
| Datenschutzerklärung | https://oneberlinmedia.de/app-store/zaehlerheld-datenschutz-2/ |

## Store-Eintrag

**Kurze Beschreibung**

```
Verbrauch und Kosten für Strom, Heizung und Wasser sehen. Mit vier Widgets.
```

**Vollständige Beschreibung**

```
Zählerheld zeigt, was du an Strom, Heizung und Wasser verbrauchst und was es kostet. Pro Tag, Woche, Monat und Jahr, mit Vergleich zum Zeitraum davor.

MIT SMARTEM ZÄHLER
• Verbrauch automatisch abholen von Inexogy, Tibber oder Powerfox
• Eigenes Home Assistant verbinden, zum Beispiel für Shelly oder Tasmota
• Zählerstand und Leistung live, wenn dein Zähler sie liefert

MIT NORMALEM ZÄHLER
• Zählerstand eintippen oder abfotografieren
• Die Texterkennung läuft auf dem Handy
• Aus deinen Ablesungen berechnet die App den Verbrauch

BÖRSENPREIS UND AMPEL
• Aktueller Börsenstrompreis direkt neben deinem Verbrauch
• Die Ampel zeigt, ob du heute mehr verbraucht hast als sonst um diese Zeit
• Dynamischen Tarif eintragen und Kosten Stunde für Stunde sehen

KOSTEN IM BLICK
• Tarife für Berlin auswählen: Strom, Gas, Fernwärme und Wasser
• Oder eigenen Preis und Grundpreis eintragen
• Kosten je Zeitraum und zusammen
• Mehr oder weniger als davor? Steht direkt dabei

VIER WIDGETS
• Übersicht mit allen drei Bereichen
• Strom, Heizung und Wasser einzeln

DEINE DATEN
• Zählerstände, Verbrauch und Preise werden auf deinem Handy gespeichert
• Zugangsdaten werden verschlüsselt gespeichert und nur an deinen Anbieter geschickt
• Kostenlos und ohne Konto bei uns, mit einem Werbebanner
• Tageswerte als Tabelle speichern

Für den automatischen Abruf brauchst du ein eigenes Konto beim jeweiligen Anbieter. Die Kosten sind aus deinen Preisen berechnet und ersetzen keine Abrechnung. Zählerheld ist unabhängig und keine App von Inexogy, Tibber, Powerfox oder Home Assistant.

Eine App von OneBerlinMedia aus Berlin.
```

**Bilder** (in diesem Ordner)

- App-Symbol: [symbol.png](https://raw.githubusercontent.com/mbverlagberlin-afk/energieverbrauch-app-fur-smarten-zahler/main/store/play/symbol.png)
- Vorstellungsgrafik: [titelbild.png](https://raw.githubusercontent.com/mbverlagberlin-afk/energieverbrauch-app-fur-smarten-zahler/main/store/play/titelbild.png)
- Screenshots in dieser Reihenfolge: [1-uebersicht](https://raw.githubusercontent.com/mbverlagberlin-afk/energieverbrauch-app-fur-smarten-zahler/main/store/play/1-uebersicht.png), [2-strom](https://raw.githubusercontent.com/mbverlagberlin-afk/energieverbrauch-app-fur-smarten-zahler/main/store/play/2-strom.png), [3-ablesen](https://raw.githubusercontent.com/mbverlagberlin-afk/energieverbrauch-app-fur-smarten-zahler/main/store/play/3-ablesen.png), [4-widgets](https://raw.githubusercontent.com/mbverlagberlin-afk/energieverbrauch-app-fur-smarten-zahler/main/store/play/4-widgets.png), [5-dunkel](https://raw.githubusercontent.com/mbverlagberlin-afk/energieverbrauch-app-fur-smarten-zahler/main/store/play/5-dunkel.png)

## App-Inhalte

| Frage | Antwort |
|---|---|
| Werbung | Ja, ein eigenes Banner ohne Werbenetzwerk |
| App-Zugriff | Alle Funktionen sind ohne besonderen Zugang nutzbar |
| Zielgruppe | „16 bis 17“ und „18 Jahre und älter“ |
| Werbe-ID | Nein |
| Nachrichten-App, Behörden-App | Nein |
| Finanzfunktionen | Keine. Kosten werden nur berechnet. |
| Gesundheit | Keine Gesundheitsfunktionen |

**Altersfreigabe:** Kategorie „Alle anderen App-Typen“. Alle Fragen Nein.

**Datensicherheit:**

- Daten erhoben oder weitergegeben: **Ja** (nur wenn man einen Anbieter verbindet)
- Verschlüsselt übertragen: **Nein**. Die Anbieter laufen immer verschlüsselt, aber ein eigenes Home Assistant im Heimnetz darf auch ohne https verbunden werden.
- Konto: Die App bietet keine eigenen Konten an
- Löschung anfordern: Nein, bei uns liegen keine Daten
- Datentyp: **E-Mail-Adresse**, erhoben und an den gewählten Anbieter weitergegeben (Inexogy oder Powerfox), freiwillig, Zweck App-Funktionen

## Test und Veröffentlichung

1. „Testen“ → „Geschlossener Test“ → Länder Deutschland, Österreich, Schweiz.
2. Tester: E-Mail-Liste „AppVorkoster Zählerheld“ mit der CSV aus AppVorkoster (WordPress). Rückmeldungen an kontakt@oneberlinmedia.de.
3. Release erstellen, bei der App-Signatur Googles Vorschlag annehmen und die AAB hochladen.
4. Versionshinweise eintragen und zur Überprüfung senden:

```
<de-DE>
Erste Fassung im Play Store. Danke fürs Ausprobieren!
</de-DE>
```

Bei einem privaten Entwicklerkonto, das nach dem 13. November 2023 erstellt wurde, verlangt Google 12 Tester über 14 Tage. Danach lässt sich der Zugriff auf die Produktion beantragen.

## Gut zu wissen

- **Updates:** Die App sucht selbst nach neuen Fassungen. In der Play-Fassung lädt und installiert Google, in der Fassung von der Webseite macht es die App selbst.
- Nur die AAB hochladen, nie die APK von der Webseite.
- Wer die App schon von der Webseite hat, muss sie vor der Play-Fassung entfernen, weil Google anders signiert. Daten in der App gehen dabei verloren, wenn es keine eigene Sicherung gibt.
