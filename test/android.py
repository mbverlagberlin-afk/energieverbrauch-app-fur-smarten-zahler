"""Spielt die App auf einem Emulator durch: anmelden, Daten abholen, Zähler anlegen, Foto ablesen.
Aufruf: python3 test/android.py app-debug.apk  (braucht adb und node)"""
import os, re, subprocess, sys, time

P = 'de.onemultimedia.oneenergie'
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, 'out'); os.makedirs(OUT, exist_ok=True)

def adb(*a, **k): return subprocess.run(['adb', *a], capture_output=True, timeout=120, **k).stdout
def sh(c): return adb('shell', c).decode(errors='replace')

def nodes():
    x = sh('uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml; rm -f /sdcard/u.xml')
    out = []
    for n in re.findall(r'<node [^>]*>', x):
        at = dict(re.findall(r'([\w-]+)="([^"]*)"', n))
        out.append((at.get('text') or at.get('content-desc') or '', [int(v) for v in re.findall(r'\d+', at.get('bounds', '0'))], at))
    return out
def texts(): return [t for t, _, _ in nodes() if t]

def shot(name): open(os.path.join(OUT, name + '.png'), 'wb').write(adb('exec-out', 'screencap', '-p'))

def fail(msg):
    shot('fehler'); log = adb('logcat', '-d', '-t', '400').decode(errors='replace')
    open(os.path.join(OUT, 'logcat.txt'), 'w').write(log)
    raise SystemExit(f'FEHLER: {msg}\nSichtbar: {texts()}\n' + adb('logcat', '-d', '-b', 'crash').decode(errors='replace')[-3000:])

def wait(text, secs=60):
    end = time.time() + secs
    while time.time() < end:
        t = texts()
        if any("isn't responding" in x and 'Zählerheld' in x for x in t): fail('Die App reagiert nicht mehr')
        if 'Wait' in t:
            w = [b for x, b, _ in nodes() if x == 'Wait']
            if w: sh(f'input tap {(w[0][0] + w[0][2]) // 2} {(w[0][1] + w[0][3]) // 2}')
            time.sleep(2); continue
        if any(text in x for x in t): print('ok:', text, flush=True); return t
        time.sleep(1)
    fail(f'„{text}“ ist nicht erschienen')

def tap(text, last=False, secs=20):
    end = time.time() + secs
    while time.time() < end:
        n = nodes()
        # Hängt im Emulator eine fremde App (z. B. der Startbildschirm), auf „Warten“ tippen. Bei unserer App ist es ein Fehler.
        anr = [t for t, _, _ in n if "isn't responding" in t]
        if anr:
            if any('Zählerheld' in t for t in anr): fail('Die App reagiert nicht mehr')
            w = [b for t, b, _ in n if t == 'Wait']
            if w: sh(f'input tap {(w[0][0] + w[0][2]) // 2} {(w[0][1] + w[0][3]) // 2}'); time.sleep(2); continue
        f = [b for t, b, _ in n if len(b) == 4 and (t.strip() == text or t.startswith(text + ' '))]
        if f:
            b = f[-1 if last else 0]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(.7); return
        time.sleep(1)
    fail(f'„{text}“ ist nicht zum Antippen da')

def zu():
    if b'mInputShown=true' in adb('shell', 'dumpsys', 'input_method'): sh('input keyevent 4'); time.sleep(1)

# Erst tippen, wenn das Feld den Cursor hat, sonst gehen Tasten verloren. Danach nachsehen, ob der Text angekommen ist.
def eingeben(feld, text, vorher=''):
    for i in range(4):
        tap(feld); end = time.time() + 8
        while time.time() < end and not any(a.get('focused') == 'true' and 'EditText' in a.get('class', '') for _, _, a in nodes()): time.sleep(.5)
        f = [a for _, _, a in nodes() if a.get('focused') == 'true' and 'EditText' in a.get('class', '')]
        if not f: print('Feld noch nicht bereit:', feld, flush=True); continue
        if vorher: sh('input keyevent 123; input keyevent ' + ' '.join(['67'] * len(vorher))); time.sleep(3)
        sh('input text ' + text); time.sleep(1)
        a = next((a for _, _, a in nodes() if a.get('focused') == 'true' and 'EditText' in a.get('class', '')), {})
        if a.get('text') == text or a.get('password') == 'true': return
        fail(f'In „{feld}“ steht „{a.get("text")}“ statt der Eingabe')
    fail(f'„{feld}“ nimmt keine Eingabe an')

# Über der Übersicht steht die Karte „Jetzt“, der Rest liegt darunter.
def runter(): sh('input swipe 540 1700 540 700 600'); time.sleep(1.5)
def zeile(text):
    """Tippt in der Liste „Verbrauch und Kosten“ auf die Zeile. Im Diagramm steht derselbe Name weiter links."""
    for _ in range(4):
        b = [b for t, b, _ in nodes() if t == text and b[0] > 180]
        if b: sh(f'input tap {(b[0][0] + b[0][2]) // 2} {(b[0][1] + b[0][3]) // 2}'); time.sleep(1); return
        runter()
    fail(f'Zeile „{text}“ fehlt')
def hoch(): sh('input swipe 540 700 540 1900 300'); time.sleep(1.5)

def bis(text):
    for _ in range(8):
        if any(x.strip() == text for x in texts()): return
        runter()
    fail(f'„{text}“ ist nicht zu finden')

ha = subprocess.Popen(['node', os.path.join(HERE, 'homeassistant.mjs')], stdout=sys.stdout)
try:
    adb('reverse', 'tcp:8123', 'tcp:8123')
    adb('uninstall', P)
    r = adb('install', '-r', sys.argv[1]).decode()
    if 'Success' not in r: raise SystemExit('Installation fehlgeschlagen: ' + r)
    # Der Ablauf läuft ohne Werbung: Banner und Fenster verschieben oder verdecken sonst die Knöpfe. Mit Werbung startet die App am Ende.
    sh('settings put global holdir_ohne_werbung 1')
    sh(f'am start -n {P}/.MainActivity'); wait('Womit'); shot('1_start')

    tap('Stromzähler verbinden'); wait('Smarte Zähler'); tap('Home Assistant'); wait('Adresse')
    eingeben('http://homeassistant.local:8123', 'http://127.0.0.1:8123', vorher='http://homeassistant.local:8123'); zu()
    eingeben('Zugangstoken', 'test'); shot('2_anmelden'); zu()
    tap('Verbinden'); wait('Netzbezug'); tap('Strom'); tap('Wasser'); shot('3_zaehler'); tap('Übernehmen')
    wait('Zuletzt abgeholt'); tap('Übersicht'); wait('Börsenpreis jetzt'); wait('Verbrauch jetzt')
    stand = lambda: next((x for x in texts() if re.fullmatch(r'[\d.]+,\d{3} kWh', x)), None)
    a = stand(); time.sleep(40); b = stand(); print('Zählerstand:', a, '->', b, flush=True)
    if not a or not b or a == b: fail('Zählerstand läuft nicht')
    t = wait('üblich'); print('Karte:', t[:14]); shot('4_jetzt'); tap('Monat'); wait('Mein Verbrauch'); time.sleep(3); runter(); t = texts(); shot('4_monat')
    # Der Testserver liefert Strom und Wasser, beides muss als Zahl ankommen.
    zahlen = lambda t: sum(bool(re.fullmatch(r'[\d.,]+', x)) for x in t)
    if zahlen(t) < 2: runter(); t = texts()
    if zahlen(t) < 2: fail('Verbrauchswerte fehlen')
    hoch(); tap('Jahr'); time.sleep(2); zeile('Strom'); hoch(); wait('Balken antippen'); shot('5_strom_jahr')

    # Tarif auswählen: Die Kosten müssen danach auf der Übersicht stehen.
    hoch(); hoch(); tap('Zurück'); time.sleep(1)  # Die App merkt sich sonst die Strom-Seite
    tap('Zuhause', last=True); wait('Räume'); shot('5_zuhause'); tap('Tarife und Abschlag'); wait('Deine Tarife')
    tap('Wasser'); wait('Wasser: Tarif'); tap('Kaltwasser mit Abwasser, Wohnung im Mehrfamilienhaus'); time.sleep(1); shot('5_tarif'); tap('Tarif speichern'); wait('Deine Tarife')
    tap('Übersicht'); hoch(); runter(); runter()
    if not any('€' in x for x in wait('Wasser')): fail('Kosten nach der Tarifwahl fehlen')
    shot('5_kosten')
    tap('Statistik', last=True); wait('Mit dem Vorjahr vergleichen'); shot('5_statistik'); tap('Mehr', last=True); wait('Ablese-Erinnerung'); shot('5_mehr')

    adb('push', os.path.join(HERE, 'zaehler.jpg'), '/storage/emulated/0/Pictures/zaehler.jpg')
    sh('am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///storage/emulated/0/Pictures/zaehler.jpg')
    time.sleep(3)
    # Android 10 nimmt die Datei auf diesem Weg nicht auf, dann direkt in die Medienliste eintragen.
    if 'zaehler.jpg' not in sh('content query --uri content://media/external/images/media --projection _data'):
        print(sh('content insert --uri content://media/external/images/media --bind _data:s:/storage/emulated/0/Pictures/zaehler.jpg '
                 f'--bind _display_name:s:zaehler.jpg --bind mime_type:s:image/jpeg --bind date_modified:l:{int(time.time())}'))
        print('Medienliste:', sh('content query --uri content://media/external/images/media --projection _data:mime_type:date_modified'))
    # Die Dateiauswahl merkt sich ihre Orte, nach dem neuen Foto muss sie frisch starten.
    for d in ('com.android.documentsui', 'com.google.android.documentsui', 'com.android.providers.media'): sh('am force-stop ' + d)
    time.sleep(1); tap('Zähler', last=True); wait('Meine Zähler'); tap('Neuer Zähler'); wait('Anlegen'); tap('Name'); sh('input text Kaltwasser'); sh('input keyevent 111'); time.sleep(1); shot('6_neuer_zaehler'); tap('Anlegen')
    # Eigene Kamera: öffnen, Licht, Foto. Das Bild des Emulators zeigt keinen Zähler, es zählt nur, dass alles durchläuft.
    wait('Aus Galerie'); sh(f'pm grant {P} android.permission.CAMERA'); tap('Fotografieren'); wait('Halte nur den'); time.sleep(4); tap('Licht einschalten'); time.sleep(2); shot('7_kamera')
    t = texts(); print('Licht:', [x for x in t if 'Licht' in x])
    if any('kein Licht' in x for x in t): tap('Weiter')
    elif not any('Licht ausschalten' in x for x in t): fail('Der Licht-Knopf reagiert nicht')
    tap('Ablesen'); wait('Zählerstand', 60); t = wait('Aus Galerie', 60)
    end = time.time() + 40
    while time.time() < end and not any(x.startswith(('Auf dem Foto', 'Vom Foto', 'Welche Zahl')) for x in t): time.sleep(1); t = texts()
    print('Kamera:', [x for x in t if 'Foto' in x or 'Welche' in x])
    if not any(x.startswith(('Auf dem Foto', 'Vom Foto', 'Welche Zahl')) for x in t): fail('Die Kamera hat kein Ergebnis geliefert')
    wait('Aus Galerie'); tap('Aus Galerie'); time.sleep(5); shot('7_auswahl')
    def photos(): return [b for x, b, a in nodes() if x.startswith(('Photo taken', 'zaehler')) or a.get('resource-id', '').endswith(('icon_thumbnail', 'item_root'))]
    pick = photos()
    if not pick and 'Show roots' in texts():
        # Android 10: „Zuletzt verwendet“ bleibt im Emulator leer, also über den Ordner gehen.
        tap('Show roots'); print('Orte:', texts())
        # Die Orte laden nach. Fehlt „Images“, die Leiste schließen und neu öffnen.
        for _ in range(6):
            if 'Images' in texts(): break
            time.sleep(8)
            if 'Images' not in texts(): sh('input tap 1000 1200'); time.sleep(2); tap('Show roots')
        tap('Images', last=True); tap('Pictures', last=True); time.sleep(3)
        shot('7_ordner'); pick = photos()
    if not pick: fail('Das Testfoto ist nicht in der Auswahl')
    b = pick[0]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}')
    t = wait('Vom Foto', 60); shot('8_foto')
    if '123,456' not in ' '.join(t): fail('Zählerstand 123,456 nicht erkannt')
    bis('Speichern'); tap('Speichern'); wait('Gespeichert'); bis('Bisherige Ablesungen'); wait('Bisherige Ablesungen'); shot('9_gespeichert')
    # Nebenkosten: eine Abrechnung von Hand eintragen
    tap('Zuhause', last=True); wait('Räume'); tap('Nebenkosten'); wait('Was ist teurer geworden'); tap('Abrechnung eintragen'); wait('Dein Anteil'); tap('Heizung'); sh('input text 1480,50'); time.sleep(1)
    # Bleibt die Tastatur offen, tippt das Wischen Ziffern ins Feld.
    if b'mInputShown=true' in adb('shell', 'dumpsys', 'input_method'): sh('input keyevent 4'); time.sleep(1)
    for _ in range(6):
        if 'Speichern' in texts(): break
        runter()
    tap('Speichern'); wait('1.480,50'); shot('10_nebenkosten')
    # Konto: anmelden, abgleichen, echtes PDF auswählen und auf dem Handy erkennen lassen
    adb('push', os.path.join(HERE, 'abrechnung.pdf'), '/sdcard/Download/abrechnung.pdf')
    sh('am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///storage/emulated/0/Download/abrechnung.pdf')
    bis('Zum Konto'); tap('Zum Konto'); wait('Dein Zählerheld-Konto'); tap('Anmelden'); wait('Jetzt anmelden')
    eingeben('E-Mail', 'a@example.com'); zu(); eingeben('Passwort', 'geheim'); zu(); tap('Jetzt anmelden')
    wait('Angemeldet als'); shot('11_angemeldet'); tap('Zuhause', last=True); wait('Räume'); tap('Nebenkosten'); bis('PDF oder Fotos wählen'); shot('11_konto'); tap('PDF oder Fotos wählen'); time.sleep(5); shot('12_datei')
    def pdf(): return [b for x, b, _ in nodes() if x.startswith('abrechnung')]
    if not pdf():
        tap('Show roots'); print('Orte:', texts())
        for _ in range(6):
            if 'Downloads' in texts(): break
            time.sleep(4)
        tap('Downloads', last=True); time.sleep(3)
    if not pdf(): fail('Das Test-PDF ist nicht in der Auswahl')
    b = pdf()[0]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(2)
    for x in ('Open', 'OPEN', 'Select', 'SELECT'):
        if x in texts(): tap(x); break
    t = wait('Posten erkannt', 90); shot('13_erkannt')
    if '1004,55' not in t: fail('Heizkosten 1.004,55 nicht aus dem PDF erkannt')
    bis('Speichern'); tap('Speichern'); wait('Nebenkosten'); print('Konto fertig')
    # Abgleich einschalten, Wohnung und Farben
    tap('Mehr', last=True); wait('Ablese-Erinnerung'); tap('Konto'); wait('Angemeldet als'); bis('Zählerdaten abgleichen'); tap('Zählerdaten abgleichen'); wait('Alles ist auf dem neuesten Stand'); shot('15_abgleich')
    tap('Zuhause', last=True); wait('Räume'); tap('Wohnung und Verträge'); wait('Vertrag hinzufügen'); shot('16_wohnung')
    tap('Statistik', last=True); wait('Auf einen Blick'); wait('Letzte 12 Monate'); shot('16_statistik_plus')
    tap('Mehr', last=True); wait('Aussehen'); tap('Aussehen'); wait('Beere'); tap('Dunkel'); tap('Beere'); time.sleep(1); shot('17_farben'); tap('Original'); tap('Wie das Handy')
    # Ohne Plus ist wieder gesperrt, und die Werbung erscheint.
    tap('Mehr', last=True); wait('Ablese-Erinnerung'); tap('Konto'); wait('Zählerheld Plus bis 31.12.2099'); bis('Abmelden'); tap('Abmelden'); wait('Dein Zählerheld-Konto'); tap('Statistik', last=True); wait('Mit dem Vorjahr vergleichen')
    sh(f'settings put global holdir_ohne_werbung 0; am force-stop {P}; am start -n {P}/.MainActivity'); time.sleep(20); shot('14_werbung')
    print('Mit Werbung:', texts()[:12], flush=True)
    if not sh(f'pidof {P}').strip(): fail('Mit Werbung läuft die App nicht mehr')
    if P in adb('logcat', '-d', '-b', 'crash').decode(errors='replace'): fail('Absturz im Protokoll')
    print('Google-Versand:', re.findall(r"Transport backend '[^']*' is not registered", adb('logcat', '-d').decode(errors='replace'))[:1] or 'kein Hinweis im Protokoll')
    print('ALLES BESTANDEN')
finally:
    ha.terminate()
