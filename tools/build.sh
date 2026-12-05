#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -z "${JAVA_HOME:-}" ] && [ -x .tooling/jdk/Contents/Home/bin/java ]; then
  export JAVA_HOME="$PWD/.tooling/jdk/Contents/Home"
fi
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$PWD/.tooling/android-sdk}}"
signer="$sdk/build-tools/35.0.0/apksigner"
test -x "$signer" || { echo "请用 ANDROID_HOME 指定含 Build Tools 35.0.0 的 Android SDK。" >&2; exit 1; }
test -f .signing/keystore.properties || { echo "正式构建需要本机的 .signing/keystore.properties。" >&2; exit 1; }
gradle=./gradlew
if [ -x .tooling/gradle-8.11.1/bin/gradle ]; then
  gradle=.tooling/gradle-8.11.1/bin/gradle
  export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$PWD/.tooling/gradle-home}"
fi
"$gradle" :app:testDebugUnitTest :app:lintRelease :app:assembleRelease --console=plain
output=app/build/outputs/apk/release
"$signer" verify "$output/app-release.apk"
version=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["elements"][0]["versionName"])' "$output/output-metadata.json")
name="轻滑助手-${version}-arm64.apk"
mkdir -p deliverables
cp "$output/app-release.apk" "deliverables/$name"
shasum -a 256 "deliverables/$name" > deliverables/SHA256SUMS.txt
