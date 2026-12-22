#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="$ANDROID_HOME/build-tools/35.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
WORK="$PROJECT_DIR/build"
OUT_APK="$PROJECT_DIR/MuseTerm-v1.0.0.apk"
KEYSTORE="$PROJECT_DIR/museterm-local.keystore"

if [ ! -f "$ANDROID_JAR" ]; then
    echo "ERROR: android.jar not found at $ANDROID_JAR" >&2
    exit 1
fi

rm -rf "$WORK"
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/res" "$PROJECT_DIR"
cp -r "$PROJECT_DIR/res/." "$WORK/res/"

python3 "$PROJECT_DIR/gen_icon.py" "$WORK/res"

# Compile Java (source/target 8 for Android d8 compatibility)
find "$PROJECT_DIR/src" -name '*.java' > "$WORK/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -cp "$ANDROID_JAR" \
    -d "$WORK/classes" @"$WORK/sources.txt"

"$BUILD_TOOLS/d8" --release --min-api 28 --lib "$ANDROID_JAR" \
    --output "$WORK/dex" $(find "$WORK/classes" -name '*.class')

# Compile & link Android resources
"$BUILD_TOOLS/aapt2" compile --dir "$WORK/res" -o "$WORK/res.zip"
"$BUILD_TOOLS/aapt2" link -o "$WORK/unsigned.apk" -I "$ANDROID_JAR" \
    --manifest "$PROJECT_DIR/AndroidManifest.xml" \
    --min-sdk-version 28 --target-sdk-version 34 \
    --version-code 1 --version-name "1.0.0" \
    "$WORK/res.zip"

# Add classes.dex uncompressed (ZIP_STORED)
python3 - "$WORK/unsigned.apk" "$WORK/dex/classes.dex" <<'PYEOF'
import os, sys, time, zipfile
apk, dex = sys.argv[1], sys.argv[2]
info = zipfile.ZipInfo("classes.dex", time.localtime(os.path.getmtime(dex))[:6])
info.compress_type = zipfile.ZIP_STORED
info.external_attr = 0o644 << 16
with zipfile.ZipFile(apk, "a") as z:
    z.writestr(info, open(dex, "rb").read())
PYEOF

"$BUILD_TOOLS/zipalign" -f -p 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"

# Generate local keystore once if absent (keep private; gitignored)
if [ ! -f "$KEYSTORE" ]; then
    keytool -genkeypair -keystore "$KEYSTORE" -alias museterm \
        -storepass android -keypass android \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=MuseTerm, OU=App, O=MuseTerm, C=ID" >/dev/null 2>&1
    chmod 600 "$KEYSTORE"
fi

"$BUILD_TOOLS/apksigner" sign --min-sdk-version 28 \
    --ks "$KEYSTORE" --ks-key-alias museterm \
    --ks-pass pass:android --key-pass pass:android \
    --v1-signing-enabled true \
    --v2-signing-enabled true \
    --v3-signing-enabled true \
    --out "$OUT_APK" "$WORK/aligned.apk"

"$BUILD_TOOLS/apksigner" verify --print-certs "$OUT_APK"
ls -lh "$OUT_APK"
echo "SUCCESS: $OUT_APK"
