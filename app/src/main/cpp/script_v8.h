#pragma once

/**
 * Pure C API boundary between the Android Kotlin/JNI layer (or a future C++ animation engine)
 * and the embedded V8 runtime (`libscript_v8.so`).
 *
 * Intentionally avoids all C++ STL types (`std::string`, `std::vector`, etc.) so V8's custom
 * Chromium `libc++` (`std::__1`) never collides with Android NDK `libc++` (`std::__ndk1`).
 */

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define CF_TRANSFORM_STRIDE 8

/* Status codes mirroring com.example.engine.ScriptResult */
#define CF_SCRIPT_OK      0
#define CF_SCRIPT_ERROR   1
#define CF_SCRIPT_TIMEOUT 2

/**
 * Initializes the V8 platform (once per process) and configures the dedicated script isolate
 * for a scene with the given dimensions, frame rate, and node count.
 */
int32_t cf_v8_init(
    int32_t scene_width,
    int32_t scene_height,
    int32_t fps,
    int32_t node_count
);

/**
 * Compiles and caches a JS expression snippet for one layer/bone node.
 * Returns CF_SCRIPT_OK, CF_SCRIPT_ERROR, or CF_SCRIPT_TIMEOUT.
 */
int32_t cf_v8_compile_layer(
    int32_t layer_index,
    const char* layer_id,
    const char* js_source
);

/**
 * Evaluates all compiled layer expressions at `frame_index` / `time_sec`.
 * Writes results directly into `transform_buffer` (zero-copy V8 Float32Array view)
 * with layout stride CF_TRANSFORM_STRIDE (8):
 *   [0] tx, [1] ty, [2] rotationDeg, [3] scaleX, [4] scaleY, [5] opacity, [6] pivotX, [7] pivotY.
 */
int32_t cf_v8_eval_frame(
    int32_t frame_index,
    double time_sec,
    float* transform_buffer,
    int32_t float_count,
    int64_t timeout_ms
);

/**
 * Executes a one-shot JS macro/plugin script with watchdog timeout protection.
 */
int32_t cf_v8_run_macro(
    const char* js_source,
    int64_t timeout_ms
);

/**
 * Releases the scene's compiled scripts and isolate context.
 * Safe to call multiple times (e.g. from ViewModel.onCleared()).
 */
void cf_v8_release(void);

/* Diagnostic getters valid after CF_SCRIPT_ERROR or CF_SCRIPT_TIMEOUT */
const char* cf_v8_last_error_message(void);
const char* cf_v8_last_error_layer_id(void);
int32_t cf_v8_last_error_line(void);

#ifdef __cplusplus
}
#endif
