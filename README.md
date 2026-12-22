cat << 'EOF' > ~/Airloom/README.md
# Airloom — Cross-Platform Off-Grid Mesh Intercom

## Architecture Overview
- **`AirloomCore/` (Swift 6.4.4):** The core multi-hop mesh routing engine, binary packet framing (`AirloomPacket`), and C-ABI exports (`AirloomBridge.swift`).
- **`AndroidApp/src/main/cpp/airloom_jni.c`:** C JNI bridge connecting Kotlin to `libAirloomCore.so`.
- **`AndroidApp/src/main/kotlin/com/airloom/wrapper/`:**
  - `AirloomNative.kt`: Loads Swift runtime `.so` libraries and wraps JNI calls.
  - `AirloomTransport.kt`: Handles Wi-Fi Aware and Bluetooth LE mesh discovery and packet transport.
- **`AndroidApp/app/src/main/jniLibs/arm64-v8a/`:** Precompiled `libAirloomCore.so`, `libairloom_jni.so`, and Swift Android runtime libraries.

## Build Rules for AI Agents
1. **Do NOT rewrite `AirloomCore` into Kotlin.** Keep all packet framing and multi-hop routing logic in Swift.
2. **To rebuild the Swift Android binary:**
   ```bash
   cd AirloomCore && swift build --swift-sdk swift-6.4.4-RELEASE_android --triple aarch64-unknown-linux-android28 -c release
   ```
   Then copy `.build/.../libAirloomCore.so` to `AndroidApp/app/src/main/jniLibs/arm64-v8a/`.
3. **To rebuild the C JNI bridge:**
   ```bash
   \$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android28-clang -shared -fPIC AndroidApp/src/main/cpp/airloom_jni.c -L"\$HOME/Airloom/AndroidApp/app/src/main/jniLibs/arm64-v8a" -lAirloomCore -llog -o AndroidApp/app/src/main/jniLibs/arm64-v8a/libairloom_jni.so
   ```
4. **Next Steps Needed:** Add `AirloomAudioEngine.kt` (`AudioRecord`/`AudioTrack`), set up the Gradle Android application wrapper (`build.gradle.kts` + `AndroidManifest.xml`), and build a Push-to-Talk UI (`MainActivity.kt`).
EOF
