name: Build ENI Oxide Overlay APK

on:
  workflow_dispatch:
  push:
    branches: [ main ]

jobs:
  build:
    runs-on: ubuntu-latest

    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'

      - name: Install Android SDK, NDK & CMake in user space
        run: |
          set -e
          SDK_ROOT="$HOME/android-sdk"
          mkdir -p "$SDK_ROOT/cmdline-tools"

          curl -fsSL "https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip" -o /tmp/cmdline-tools.zip
          unzip -q /tmp/cmdline-tools.zip -d /tmp/cmdline-tmp
          mv /tmp/cmdline-tmp/cmdline-tools "$SDK_ROOT/cmdline-tools/latest"

          SDKMANAGER_BIN="$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
          chmod +x "$SDKMANAGER_BIN"

          echo "ANDROID_HOME=$SDK_ROOT" >> "$GITHUB_ENV"
          echo "ANDROID_SDK_ROOT=$SDK_ROOT" >> "$GITHUB_ENV"
          echo "ANDROID_NDK_ROOT=$SDK_ROOT/ndk/26.3.11579264" >> "$GITHUB_ENV"
          echo "$SDK_ROOT/cmdline-tools/latest/bin" >> "$GITHUB_PATH"
          echo "$SDK_ROOT/platform-tools" >> "$GITHUB_PATH"

          yes | "$SDKMANAGER_BIN" --sdk_root="$SDK_ROOT" --licenses >/dev/null || true
          "$SDKMANAGER_BIN" --sdk_root="$SDK_ROOT" \
            "platform-tools" \
            "platforms;android-34" \
            "build-tools;34.0.0" \
            "cmake;3.22.1" \
            "ndk;26.3.11579264"

      - name: Setup Gradle Wrapper if missing
        run: |
          if [ ! -f "./gradlew" ]; then
            gradle wrapper --gradle-version 8.7 --distribution-type bin
          fi
          chmod +x ./gradlew

      - name: Write local.properties
        run: echo "sdk.dir=$ANDROID_HOME" > local.properties

      - name: Clean stale CMake cache
        run: rm -rf app/.cxx

      - name: Build Debug APK
        run: |
          set +e
          ./gradlew :app:assembleDebug --console=plain --warning-mode=none > build.log 2>&1
          EXIT_CODE=$?
          if [ $EXIT_CODE -ne 0 ]; then
            echo "::group::FIRST REAL FAILURE"
            grep -n -C 4 -E "FAILED:|fatal error:|error:|undefined reference|CMake Error|Execution failed|FAILURE:|ninja: build stopped" build.log | head -n 120
            echo "::endgroup::"
            echo "::group::LAST 80 LINES OF BUILD LOG"
            tail -n 80 build.log
            echo "::endgroup::"
            exit $EXIT_CODE
          fi

      - name: Upload build.log on failure
        if: failure()
        uses: actions/upload-artifact@v4
        with:
          name: gradle-build-log
          path: build.log

      - name: Verify arm64-v8a native library inside APK
        run: |
          APK=$(find app/build/outputs/apk/debug -name "*.apk" | head -n 1)
          echo "APK: $APK"
          unzip -l "$APK" | grep -E "lib/arm64-v8a/.*\.so"
          sha256sum "$APK"

      - name: Upload APK Artifact
        uses: actions/upload-artifact@v4
        with:
          name: eni-oxide-overlay-debug-apk
          path: app/build/outputs/apk/debug/*.apk
