#!/bin/bash
# Baut die signierte APK und stellt sie im Zweig „updates“ für die Update-Funktion der App bereit.
set -euo pipefail
cd "$(dirname "$0")/.."
REPO=mbverlagberlin-afk/energieverbrauch-app-fur-smarten-zahler
[ -z "$(git status --porcelain)" ] || { echo "Es gibt nicht eingecheckte Änderungen."; exit 1; }
[ -f release.keystore ] && [ -f keystore.properties ] || { echo "Der Signaturschlüssel fehlt."; exit 1; }
${GRADLE:-./gradlew} -q assembleRelease
META=app/build/outputs/apk/release/output-metadata.json
V=$(python3 -c "import json;print(json.load(open('$META'))['elements'][0]['versionName'])")
D=$(mktemp -d); trap 'rm -rf "$D" "$D.index"' EXIT
APK="Zaehlerheld-$V.apk"
cp app/build/outputs/apk/release/app-release.apk "$D/$APK"
SHA=$(sha256sum "$D/$APK" | cut -d' ' -f1)
cat > "$D/latest.json" <<J
{"tag_name":"v$V","assets":[{"name":"$APK","browser_download_url":"https://raw.githubusercontent.com/$REPO/updates/$APK","digest":"sha256:$SHA"}]}
J
printf '# Zählerheld %s\n\nHier liegt die aktuelle Version der App, dieser Bereich wird automatisch gefüllt.\n\n[APK herunterladen](https://raw.githubusercontent.com/%s/updates/%s)\n' "$V" "$REPO" "$APK" > "$D/README.md"
# Die vorige APK bleibt liegen: GitHub liefert die alte latest.json noch einige Minuten aus, und deren Verweis soll nicht ins Leere führen.
if git fetch -q origin updates; then
  PREV=$(git show FETCH_HEAD:latest.json | python3 -c "import json,sys;print(json.load(sys.stdin)['assets'][0]['name'])")
  case "$PREV" in "$APK") ;; Zaehlerheld-*.apk) git show "FETCH_HEAD:$PREV" > "$D/$PREV" ;; esac
fi
# Eigener Zweig ohne Vorgeschichte: alte APKs blähen das Repository nicht auf.
export GIT_INDEX_FILE="$D.index"
git --work-tree="$D" add .
C=$(git commit-tree "$(git write-tree)" -m "Zählerheld $V")
git push --force origin "$C:refs/heads/updates"
echo "Zählerheld $V veröffentlicht, SHA-256 $SHA"
