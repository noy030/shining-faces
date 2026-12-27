#!/bin/bash
# Builds the app with the Android SDK's own tools. Usage: app/build.sh <version number> <output.apk> [debug]
set -euo pipefail
cd "$(dirname "$0")/.."
version=$1 out=$(realpath -m "$2") tools=$(ls -d "$ANDROID_HOME"/build-tools/3[4-9]* | grep -v rc | sort -V | tail -1)
platform=$ANDROID_HOME/platforms/android-34/android.jar work=$(mktemp -d)
mkdir -p "$work"/{assets/site,classes,gen}
cp -r index.html ai "$work/assets/site/"
rm -f "$work/assets/site/ai/README.md"
cp app/bridge.js "$work/assets/site/"
sed -i '0,/<title>/s//<script src="bridge.js"><\/script>\n<title>/' "$work/assets/site/index.html"
grep -q 'src="bridge.js"' "$work/assets/site/index.html"
"$tools/aapt2" compile --dir app/res -o "$work/res.zip"
"$tools/aapt2" link -I "$platform" --manifest app/AndroidManifest.xml -A "$work/assets" --java "$work/gen" --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$version" --version-name "1.$version" ${3:+--debug-mode} -o "$work/raw.apk" "$work/res.zip"
javac -Xlint:-options -encoding utf-8 --release 11 -cp "$platform" -d "$work/classes" $(find app/java "$work/gen" -name '*.java')
"$tools/d8" --min-api 26 --lib "$platform" --output "$work" $(find "$work/classes" -name '*.class')
(cd "$work" && zip -q raw.apk classes.dex)
"$tools/zipalign" -f 4 "$work/raw.apk" "$work/aligned.apk"
"$tools/apksigner" sign --ks app/debug.keystore --ks-pass pass:android --key-pass pass:android --out "$out" "$work/aligned.apk"
"$tools/apksigner" verify --print-certs "$out" | head -2
ls -la "$out"
