# CelFrame Hybrid V8 (C++ NDK) Setup

Proyek ini sudah disiapkan agar **berjalan mulus di dua lingkungan**:

1. **Google AI Studio Build Mode (tanpa NDK/C++)**  
   Flag `enableNativeV8` bernilai `false`, sehingga Gradle melewati CMake/NDK dan `ScriptEngineFactory.create()` otomatis memakai `KotlinFallbackScriptEngine`.

2. **GitHub Actions + V8 C++ NDK (`arm64-v8a`, 16 KB aligned)**  
   Saat workflow dijalankan dengan `-PenableNativeV8=true`, CMake men-link `libv8_monolith.a` ke `libscript_v8.so`, dan `ScriptEngineFactory.create()` otomatis mengaktifkan `NativeV8ScriptEngine`.

## Langkah Setelah Download ZIP dari AI Studio

1. **Upload / Push** seluruh isi proyek ini ke repository GitHub Anda.
   *(Tip: repo **publik** mendapat runner `ubuntu-24.04` gratis 4 vCPU / 16 GB RAM yang jauh lebih aman untuk compile V8.)*
2. Buka tab **Actions** → jalankan workflow **`Build V8 Prebuilt (android-arm64)`** sekali (untuk membuat Release `v8-...` berisi `v8-android-arm64.tar.gz`).
3. Jalankan workflow **`Build CelFrame APK (with Native V8 arm64)`** → download APK **`celframe-arm64-v8-debug-apk`** dari hasil Artifacts.

## File Penting
- `app/src/main/cpp/script_v8.h` — kontrak C API murni pemisah ABI `libc++`.
- `app/src/main/cpp/script_v8.cpp` — isolate V8 single-threaded, `Float32Array` zero-copy, watchdog `TerminateExecution()`, dan JNI binding.
- `app/src/main/cpp/CMakeLists.txt` — link `libv8_monolith.a` ke `libscript_v8.so` dengan `-Wl,-z,max-page-size=16384`.
- `app/src/main/java/com/example/engine/NativeV8ScriptEngine.kt` — wrapper JNI + `ScriptEngineFactory`.
- `.github/workflows/build-v8-arm64.yml` & `.github/workflows/build-android-apk.yml`.
