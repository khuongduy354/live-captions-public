#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077
export PATH="$JAVA_HOME/bin:${BUILD_TOOLS:-$ANDROID_HOME/build-tools/35.0.0}:$PATH"
jar=${ANDROID_JAR:-$ANDROID_HOME/platforms/android-35/android.jar}
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT
mkdir "$work/classes"
javac --release 8 -classpath "$jar" -d "$work/classes" *.java
d8 --min-api 29 --lib "$jar" --output "$work" "$work"/classes/local/fedora/captions/*.class
aapt2 link -I "$jar" --manifest AndroidManifest.xml -o "$work/raw.apk"
zip -qj "$work/raw.apk" "$work/classes.dex"
zipalign -f 4 "$work/raw.apk" "$work/aligned.apk"
ks=${SIGNING_KEY:-sign.p12}
pass=${SIGNING_PASSWORD_FILE:-pass}
if [[ ! -f "$ks" && "$ks" == sign.p12 && ! -f "$pass" ]]; then
 openssl rand -hex 32 > "$pass"
 keytool -genkeypair -keystore "$ks" -storepass:file "$pass" -alias live -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Local Captions"
fi
apksigner sign --ks "$ks" --ks-pass "file:$pass" --out ../LiveCaptions.apk "$work/aligned.apk"
apksigner verify --verbose ../LiveCaptions.apk
