# CelFrame Hybrid V8 (C++ NDK: `arm64-v8a` + `armeabi-v7a`)

Proyek ini mendukung **dua ABI ARM** (`arm64-v8a` 64-bit dan `armeabi-v7a` 32-bit) sambil tetap berjalan mulus di **Google AI Studio Build Mode** (tanpa NDK/C++).

1. **Google AI Studio Build Mode**  
   Flag `enableNativeV8` bernilai `false`, sehingga Gradle melewati CMake/NDK dan `ScriptEngineFactory.create()` otomatis memakai `KotlinFallbackScriptEngine`.

2. **GitHub Actions + V8 C++ NDK (`arm64-v8a` & `armeabi-v7a`)**  
   Workflow matrix membangun kedua binary `libv8_monolith.a`, lalu workflow APK men-link `libscript_v8.so` untuk masing-masing ABI (`-PenableNativeV8=true`) dengan **16 KB page alignment** pada `arm64-v8a`.

## Langkah Setelah Download ZIP dari AI Studio

1. **Push** proyek ini ke repository GitHub (repo **publik** disarankan karena runner `ubuntu-24.04` gratis mendapat 4 vCPU / 16 GB RAM).
2. Di tab **Actions**, jalankan **`Build V8 Prebuilt (arm64-v8a + armeabi-v7a)`** untuk membuat 1 GitHub Release (`v8-...`) berisi:
   - `v8-android-arm64-v8a.tar.gz`
   - `v8-android-armeabi-v7a.tar.gz`
3. Jalankan **`Build CelFrame APK (Native V8 arm64-v8a + armeabi-v7a)`** → download artifact **`celframe-arm-v8-debug-apk`**.

## File Terkait
- `.github/workflows/build-v8-arm.yml` — matrix build `arm64-v8a` (`target_cpu = "arm64"`) & `armeabi-v7a` (`target_cpu = "arm"`, `arm_version = 7`, `arm_float_abi = "softfp"`), lalu gabung keduanya ke 1 Release.
- `.github/workflows/build-android-apk.yml` — download kedua arsip, compile kedua `.so`, verifikasi alignment 16 KB `arm64-v8a`, dan upload APK.
- `app/src/main/cpp/CMakeLists.txt` — otomatis memilih `prebuilt/v8-${ANDROID_ABI}` untuk masing-masing ABI.
- `app/src/main/cpp/script_v8.h` & `script_v8.cpp` — C API murni, single-threaded V8 Isolate, `Float32Array` zero-copy, watchdog timeout, dan JNI bindings.
- `app/src/main/java/com/example/engine/NativeV8ScriptEngine.kt` — wrapper JNI + `ScriptEngineFactory`.
