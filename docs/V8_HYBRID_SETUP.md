# CelFrame Arsitektur Hybrid 3-Lapis (Kotlin + Rust + C++ V8)

Proyek ini menggunakan pembagian tanggung jawab yang paling optimal untuk **arm64-v8a (64-bit)** dan **armeabi-v7a (32-bit)** sambil tetap bisa di-build mulus di **Google AI Studio Build Mode**:

1. **Kotlin / Jetpack Compose (`app/src/main/java/`)**
   - UI studio, timeline 24 fps, layer panel, gestur pan/pinch-zoom, editor ekspresi JS, Skia `Canvas`, dan export MP4 `MediaCodec`.
   - Otomatis memilih engine native via `ScriptEngineFactory` & `AnimationCoreFactory`, atau fallback Kotlin di dalam AI Studio.
2. **Rust Core (`engine_rust/` → `libanim_engine.so`)**
   - Struktur transform flat (`STRIDE = 8`), interpolasi easing, *2-bone analytical IK solver*, *sparse tile raster cache* (256×256), dan helper SVG path.
   - Di-compile lewat **`cargo-ndk`** dengan 16 KB page alignment pada `arm64-v8a`.
3. **C++ V8 Wrapper (`app/src/main/cpp/` → `libscript_v8.so`)**
   - Pembungkus tipis V8 Isolate single-threaded, `Float32Array` zero-copy, watchdog `TerminateExecution()`, dan C API murni (`script_v8.h`).

## Urutan Menjalankan di GitHub Actions
1. **Jalankan dulu:** **`Build V8 Prebuilt (arm64-v8a + armeabi-v7a)`** (membuat 1 GitHub Release `v8-...` berisi kedua arsip `.tar.gz`).
2. **Lalu jalankan:** **`Build CelFrame APK (Rust Core + C++ V8, arm64-v8a + armeabi-v7a)`** — menjalankan `cargo test`, compile `libanim_engine.so` (`cargo-ndk`), mengunduh V8, compile `libscript_v8.so`, memverifikasi alignment 16 KB kedua `.so` `arm64-v8a`, dan mengunggah artifact **`celframe-rust-v8-arm-debug-apk`**.
