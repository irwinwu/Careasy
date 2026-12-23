#!/usr/bin/env bash
# Native macOS/Linux APK build for Careasy.
# Prerequisites: JDK 21+, Android SDK platform 35 and Build Tools 35.0.0,
# plus the jars/compiler prepared by ./fetch-deps.sh.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
JDK_HOME="${JDK_HOME:-$HOME/.local/opt/jdks/amazon-corretto-21.jdk/Contents/Home}"
ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$HOME/.local/opt/android-sdk}"
BUILD_TOOLS_VERSION="${ANDROID_BUILD_TOOLS_VERSION:-35.0.0}"
BUILD_TOOLS="$ANDROID_SDK_ROOT/build-tools/$BUILD_TOOLS_VERSION"
ANDROID_JAR="$ANDROID_SDK_ROOT/platforms/android-36/android.jar"
if [ ! -f "$ANDROID_JAR" ]; then
  ANDROID_JAR="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
fi
PYTHON="${PYTHON:-python3}"

for required in "$JDK_HOME/bin/java" "$JDK_HOME/bin/javac" "$JDK_HOME/bin/jar" \
                "$JDK_HOME/bin/keytool" "$BUILD_TOOLS/aapt2" \
                "$BUILD_TOOLS/zipalign" "$BUILD_TOOLS/lib/d8.jar" \
                "$BUILD_TOOLS/lib/apksigner.jar" "$ANDROID_JAR"; do
  if [ ! -f "$required" ]; then
    echo "Missing Android build tool: $required" >&2
    exit 1
  fi
done
if [ ! -f "$ROOT/tools/kotlinc/lib/kotlin-compiler-embeddable-2.1.20.jar" ]; then
  echo "Missing Kotlin compiler; run ./fetch-deps.sh first" >&2
  exit 1
fi

KT_CP=""
for jar_file in "$ROOT"/tools/kotlinc/lib/*.jar; do
  [ -f "$jar_file" ] || continue
  KT_CP="$KT_CP${KT_CP:+:}$jar_file"
done
LIB_JARS=("$ROOT"/libs/jar/*.jar)
if [ ! -f "${LIB_JARS[0]}" ]; then
  echo "Missing app dependencies; run ./fetch-deps.sh first" >&2
  exit 1
fi
LIBS_CP=""
for jar_file in "${LIB_JARS[@]}"; do
  LIBS_CP="$LIBS_CP${LIBS_CP:+:}$jar_file"
done

VERSION_FILE="$ROOT/version.properties"
if [ ! -f "$VERSION_FILE" ]; then
  echo "Missing version file: $VERSION_FILE" >&2
  exit 1
fi
DEFAULT_VNAME="$(sed -n 's/^VERSION_NAME=//p' "$VERSION_FILE")"
DEFAULT_VCODE="$(sed -n 's/^VERSION_CODE=//p' "$VERSION_FILE")"
VNAME="${VNAME:-$DEFAULT_VNAME}"
VCODE="${VCODE:-$DEFAULT_VCODE}"
SOURCE_VERSION="$(sed -n 's/^[[:space:]]*const val VERSION = "\([^"]*\)".*/\1/p' \
  "$ROOT/app/src/main/kotlin/com/taksssss/carone/Ver.kt")"
if [ -z "$VNAME" ] || [ -z "$VCODE" ]; then
  echo "version.properties must define VERSION_NAME and VERSION_CODE" >&2
  exit 1
fi
if [ "$SOURCE_VERSION" != "$VNAME" ]; then
  echo "Version mismatch: version.properties=$VNAME, Ver.kt=$SOURCE_VERSION" >&2
  exit 1
fi
BUILD="$ROOT/build-native"
OUT="$ROOT/dist/Careasy-$VNAME.apk"
KS="$ROOT/keystore/careasy.jks"
KS_ALIAS="careasy"
if [ -z "${CAREASY_KEYSTORE_PASSWORD:-}" ]; then
  echo "Set CAREASY_KEYSTORE_PASSWORD before building (required for the signing key)." >&2
  exit 1
fi
KS_PASS="$CAREASY_KEYSTORE_PASSWORD"

rm -rf "$BUILD/classes" "$BUILD/dex"
mkdir -p "$BUILD/classes" "$BUILD/dex" "$ROOT/dist" "$ROOT/keystore"

KT_FILES=()
while IFS= read -r source_file; do KT_FILES+=("$source_file"); done \
  < <(cd "$ROOT/app/src/main/kotlin" && find . -name '*.kt' -print | sort)
JAVA_SOURCE_LIST="$(cd "$ROOT/app/src/main/kotlin" && find . -name '*.java' -print | sort)"
if [ "${#KT_FILES[@]}" -eq 0 ]; then
  echo "No Kotlin source files found" >&2
  exit 1
fi

echo "==> Kotlin compile (JDK 21)"
if [ -n "$JAVA_SOURCE_LIST" ]; then
  JAVA_FILES=()
  while IFS= read -r source_file; do JAVA_FILES+=("$source_file"); done <<< "$JAVA_SOURCE_LIST"
  (cd "$ROOT/app/src/main/kotlin" && "$JDK_HOME/bin/java" -cp "$KT_CP" \
    org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -no-reflect -nowarn -jvm-target 11 \
    -classpath "$ANDROID_JAR:$LIBS_CP" \
    -d "$BUILD/classes" "${KT_FILES[@]}" "${JAVA_FILES[@]}")
  echo "==> Java compile"
  (cd "$ROOT/app/src/main/kotlin" && "$JDK_HOME/bin/javac" -encoding UTF-8 -source 11 -target 11 -nowarn \
    -cp "$ANDROID_JAR:$LIBS_CP:$BUILD/classes" -d "$BUILD/classes" "${JAVA_FILES[@]}")
else
  (cd "$ROOT/app/src/main/kotlin" && "$JDK_HOME/bin/java" -cp "$KT_CP" \
    org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -no-reflect -nowarn -jvm-target 11 \
    -classpath "$ANDROID_JAR:$LIBS_CP" \
    -d "$BUILD/classes" "${KT_FILES[@]}")
fi

echo "==> R8 dex"
(cd "$BUILD/classes" && "$JDK_HOME/bin/jar" cf "$BUILD/app.jar" .)
"$JDK_HOME/bin/java" -cp "$BUILD_TOOLS/lib/d8.jar" com.android.tools.r8.R8 \
  --min-api 32 --release \
  --lib "$ANDROID_JAR" \
  --pg-conf "$ROOT/proguard-rules.pro" \
  --pg-map-output "$BUILD/mapping.txt" \
  --output "$BUILD/dex" \
  "$BUILD/app.jar" "${LIB_JARS[@]}"

echo "==> Android resources and manifest"
"$BUILD_TOOLS/aapt2" compile --dir "$ROOT/app/src/main/res" -o "$BUILD/res.zip"
"$BUILD_TOOLS/aapt2" link \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/app/src/main/AndroidManifest.xml" \
  -R "$BUILD/res.zip" \
  -o "$BUILD/unsigned.apk" \
  --min-sdk-version 32 --target-sdk-version 36 --auto-add-overlay \
  --version-code "$VCODE" --version-name "$VNAME"
"$PYTHON" - "$BUILD/dex" "$BUILD/unsigned.apk" <<'PY'
import os
import sys
import zipfile

dex_dir, apk_path = sys.argv[1:]
with zipfile.ZipFile(apk_path, "a", zipfile.ZIP_DEFLATED) as apk:
    for name in sorted(os.listdir(dex_dir)):
        if name.endswith(".dex"):
            apk.write(os.path.join(dex_dir, name), name)
PY

if [ -d "$ROOT/libs/jni/lib" ]; then
  echo "==> Bundling native libraries"
  "$JDK_HOME/bin/jar" uf "$BUILD/unsigned.apk" -C "$ROOT/libs/jni" lib
fi

if [ ! -f "$KS" ]; then
  echo "==> Creating the local Careasy signing key at $KS"
  "$JDK_HOME/bin/keytool" -genkeypair -keystore "$KS" -alias "$KS_ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=Careasy, OU=development, O=Careasy, C=CN" >/dev/null
fi

echo "==> Aligning and signing"
"$BUILD_TOOLS/zipalign" -p -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
"$JDK_HOME/bin/java" -jar "$BUILD_TOOLS/lib/apksigner.jar" sign \
  --ks "$KS" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --min-sdk-version 32 --out "$OUT" "$BUILD/aligned.apk"
"$JDK_HOME/bin/java" -jar "$BUILD_TOOLS/lib/apksigner.jar" verify "$OUT"
"$BUILD_TOOLS/aapt2" dump badging "$OUT" | grep -E '^package|launchable-activity|application-label:' | head -4
ls -lh "$OUT"
