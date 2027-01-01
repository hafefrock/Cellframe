#include "script_v8.h"

#include <jni.h>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <functional>
#include <memory>
#include <mutex>
#include <queue>
#include <string>
#include <thread>
#include <unordered_map>

#include "libplatform/libplatform.h"
#include "v8.h"

namespace {

constexpr int32_t kStride = CF_TRANSFORM_STRIDE;

struct CompiledScript {
    std::string layer_id;
    v8::Global<v8::Function> fn;
};

struct ErrorState {
    std::string message;
    std::string layer_id;
    int32_t line = -1;
};

// Shared process-wide V8 platform (initialized once)
std::once_flag g_platform_once;
std::unique_ptr<v8::Platform> g_platform;

// Single-threaded V8 Isolate host to satisfy V8's single-thread access rule
class ScriptWorker {
public:
    ScriptWorker() : running_(true), thread_(&ScriptWorker::Loop, this) {}

    ~ScriptWorker() {
        PostSync([this]() { DestroyIsolateLocked(); });
        {
            std::lock_guard<std::mutex> lock(queue_mu_);
            running_ = false;
        }
        queue_cv_.notify_all();
        if (thread_.joinable()) {
            thread_.join();
        }
    }

    int32_t Init(int32_t width, int32_t height, int32_t fps, int32_t node_count) {
        std::call_once(g_platform_once, []() {
            g_platform = v8::platform::NewDefaultPlatform();
            v8::V8::InitializePlatform(g_platform.get());
            v8::V8::Initialize();
        });

        int32_t rc = CF_SCRIPT_OK;
        PostSync([&]() {
            scene_width_ = width > 0 ? width : 1920;
            scene_height_ = height > 0 ? height : 1080;
            fps_ = fps > 0 ? fps : 24;
            node_count_ = node_count > 0 ? node_count : 0;
            ClearError();

            if (!isolate_) {
                CreateIsolateLocked();
            } else {
                v8::Locker locker(isolate_);
                v8::Isolate::Scope iso_scope(isolate_);
                v8::HandleScope handle_scope(isolate_);
                // Drop stale layer scripts beyond new node count
                for (auto it = scripts_.begin(); it != scripts_.end();) {
                    if (it->first >= node_count_) {
                        it->second.fn.Reset();
                        it = scripts_.erase(it);
                    } else {
                        ++it;
                    }
                }
            }
        });
        return rc;
    }

    int32_t CompileLayer(int32_t layer_index, const std::string& layer_id, const std::string& js_source) {
        int32_t rc = CF_SCRIPT_OK;
        PostSync([&]() {
            ClearError();
            if (!isolate_) {
                SetError("V8 isolate is not initialized", layer_id, -1);
                rc = CF_SCRIPT_ERROR;
                return;
            }
            if (js_source.find_first_not_of(" \t\r\n") == std::string::npos) {
                auto it = scripts_.find(layer_index);
                if (it != scripts_.end()) {
                    it->second.fn.Reset();
                    scripts_.erase(it);
                }
                return;
            }

            v8::Locker locker(isolate_);
            v8::Isolate::Scope iso_scope(isolate_);
            v8::HandleScope handle_scope(isolate_);
            v8::Local<v8::Context> ctx = context_.Get(isolate_);
            v8::Context::Scope ctx_scope(ctx);
            v8::TryCatch try_catch(isolate_);

            // Wrap expression so authors can read/write transform channels directly
            // while writing straight into the zero-copy Float32Array backing store.
            std::string wrapped =
                "(function(__buf, __base, frame, time, fps, width, height) {\n"
                "  let tx = __buf[__base + 0];\n"
                "  let ty = __buf[__base + 1];\n"
                "  let rotationDeg = __buf[__base + 2];\n"
                "  let scaleX = __buf[__base + 3];\n"
                "  let scaleY = __buf[__base + 4];\n"
                "  let opacity = __buf[__base + 5];\n"
                "  let pivotX = __buf[__base + 6];\n"
                "  let pivotY = __buf[__base + 7];\n"
                "  const t = time;\n"
                "  const PI = Math.PI;\n"
                "  const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));\n"
                "  const wiggle = (freq, amp) => (\n"
                "    Math.sin(time * freq * 2 * Math.PI) * 0.55 +\n"
                "    Math.sin(time * freq * 4.73 + 1.3) * 0.30 +\n"
                "    Math.cos(time * freq * 8.11 + 2.6) * 0.15\n"
                "  ) * amp;\n"
                "  // --- User Expression ---\n" +
                js_source +
                "\n  // -----------------------\n"
                "  __buf[__base + 0] = Number.isFinite(tx) ? tx : __buf[__base + 0];\n"
                "  __buf[__base + 1] = Number.isFinite(ty) ? ty : __buf[__base + 1];\n"
                "  __buf[__base + 2] = Number.isFinite(rotationDeg) ? rotationDeg : __buf[__base + 2];\n"
                "  __buf[__base + 3] = Number.isFinite(scaleX) ? clamp(scaleX, 0.05, 10.0) : __buf[__base + 3];\n"
                "  __buf[__base + 4] = Number.isFinite(scaleY) ? clamp(scaleY, 0.05, 10.0) : __buf[__base + 4];\n"
                "  __buf[__base + 5] = Number.isFinite(opacity) ? clamp(opacity, 0.0, 1.0) : __buf[__base + 5];\n"
                "  __buf[__base + 6] = Number.isFinite(pivotX) ? pivotX : __buf[__base + 6];\n"
                "  __buf[__base + 7] = Number.isFinite(pivotY) ? pivotY : __buf[__base + 7];\n"
                "})";

            v8::Local<v8::String> src;
            if (!v8::String::NewFromUtf8(isolate_, wrapped.c_str()).ToLocal(&src)) {
                SetError("Failed to allocate JS source string", layer_id, -1);
                rc = CF_SCRIPT_ERROR;
                return;
            }

            v8::ScriptOrigin origin(
                v8::String::NewFromUtf8(isolate_, layer_id.c_str()).ToLocalChecked()
            );
            v8::Local<v8::Script> script;
            if (!v8::Script::Compile(ctx, src, &origin).ToLocal(&script)) {
                CaptureTryCatch(try_catch, ctx, layer_id, /*line_offset=*/18);
                rc = CF_SCRIPT_ERROR;
                return;
            }

            v8::Local<v8::Value> compiled_val;
            if (!script->Run(ctx).ToLocal(&compiled_val) || !compiled_val->IsFunction()) {
                CaptureTryCatch(try_catch, ctx, layer_id, /*line_offset=*/18);
                rc = CF_SCRIPT_ERROR;
                return;
            }

            CompiledScript entry;
            entry.layer_id = layer_id;
            entry.fn.Reset(isolate_, compiled_val.As<v8::Function>());
            scripts_[layer_index] = std::move(entry);
        });
        return rc;
    }

    int32_t EvalFrame(
        int32_t frame_index,
        double time_sec,
        float* buffer,
        int32_t float_count,
        int64_t timeout_ms
    ) {
        int32_t rc = CF_SCRIPT_OK;
        PostSync([&]() {
            ClearError();
            if (!isolate_ || !buffer || float_count < kStride || scripts_.empty()) {
                return;
            }

            v8::Locker locker(isolate_);
            v8::Isolate::Scope iso_scope(isolate_);
            v8::HandleScope handle_scope(isolate_);
            v8::Local<v8::Context> ctx = context_.Get(isolate_);
            v8::Context::Scope ctx_scope(ctx);

            // Wrap caller-owned float memory as a zero-copy V8 Float32Array
            const size_t byte_len = static_cast<size_t>(float_count) * sizeof(float);
            auto backing = v8::ArrayBuffer::NewBackingStore(
                buffer,
                byte_len,
                [](void*, size_t, void*) {},  // no-op deleter: caller owns buffer
                nullptr
            );
            v8::Local<v8::ArrayBuffer> ab = v8::ArrayBuffer::New(isolate_, std::move(backing));
            v8::Local<v8::Float32Array> f32 = v8::Float32Array::New(ab, 0, static_cast<size_t>(float_count));

            // Watchdog thread interrupts runaway loops via TerminateExecution()
            std::atomic<bool> done{false};
            std::atomic<bool> timed_out{false};
            std::mutex wd_mu;
            std::condition_variable wd_cv;
            const int64_t safe_timeout = timeout_ms > 0 ? timeout_ms : 16;

            std::thread watchdog([&]() {
                std::unique_lock<std::mutex> lk(wd_mu);
                if (!wd_cv.wait_for(lk, std::chrono::milliseconds(safe_timeout), [&]() { return done.load(); })) {
                    timed_out.store(true);
                    isolate_->TerminateExecution();
                }
            });

            v8::Local<v8::Value> global = ctx->Global();
            for (auto& kv : scripts_) {
                const int32_t idx = kv.first;
                const int32_t base = idx * kStride;
                if (idx < 0 || base + kStride > float_count) continue;

                v8::TryCatch try_catch(isolate_);
                v8::Local<v8::Function> fn = kv.second.fn.Get(isolate_);
                v8::Local<v8::Value> args[7] = {
                    f32,
                    v8::Integer::New(isolate_, base),
                    v8::Integer::New(isolate_, frame_index),
                    v8::Number::New(isolate_, time_sec),
                    v8::Integer::New(isolate_, fps_),
                    v8::Integer::New(isolate_, scene_width_),
                    v8::Integer::New(isolate_, scene_height_)
                };

                v8::MaybeLocal<v8::Value> call_res = fn->Call(ctx, global, 7, args);
                if (call_res.IsEmpty()) {
                    if (try_catch.HasTerminated() || timed_out.load()) {
                        isolate_->CancelTerminateExecution();
                        SetError("Execution timed out", kv.second.layer_id, -1);
                        rc = CF_SCRIPT_TIMEOUT;
                    } else {
                        CaptureTryCatch(try_catch, ctx, kv.second.layer_id, /*line_offset=*/18);
                        rc = CF_SCRIPT_ERROR;
                    }
                    break;
                }
            }

            {
                std::lock_guard<std::mutex> lk(wd_mu);
                done.store(true);
            }
            wd_cv.notify_all();
            watchdog.join();
        });
        return rc;
    }

    int32_t RunMacro(const std::string& js_source, int64_t timeout_ms) {
        int32_t rc = CF_SCRIPT_OK;
        PostSync([&]() {
            ClearError();
            if (!isolate_) {
                SetError("V8 isolate is not initialized", "", -1);
                rc = CF_SCRIPT_ERROR;
                return;
            }
            v8::Locker locker(isolate_);
            v8::Isolate::Scope iso_scope(isolate_);
            v8::HandleScope handle_scope(isolate_);
            v8::Local<v8::Context> ctx = context_.Get(isolate_);
            v8::Context::Scope ctx_scope(ctx);
            v8::TryCatch try_catch(isolate_);

            v8::Local<v8::String> src;
            if (!v8::String::NewFromUtf8(isolate_, js_source.c_str()).ToLocal(&src)) {
                SetError("Failed to allocate macro source", "", -1);
                rc = CF_SCRIPT_ERROR;
                return;
            }

            std::atomic<bool> done{false};
            std::atomic<bool> timed_out{false};
            std::mutex wd_mu;
            std::condition_variable wd_cv;
            const int64_t safe_timeout = timeout_ms > 0 ? timeout_ms : 2000;

            std::thread watchdog([&]() {
                std::unique_lock<std::mutex> lk(wd_mu);
                if (!wd_cv.wait_for(lk, std::chrono::milliseconds(safe_timeout), [&]() { return done.load(); })) {
                    timed_out.store(true);
                    isolate_->TerminateExecution();
                }
            });

            v8::Local<v8::Script> script;
            if (!v8::Script::Compile(ctx, src).ToLocal(&script) || script->Run(ctx).IsEmpty()) {
                if (try_catch.HasTerminated() || timed_out.load()) {
                    isolate_->CancelTerminateExecution();
                    SetError("Macro execution timed out", "", -1);
                    rc = CF_SCRIPT_TIMEOUT;
                } else {
                    CaptureTryCatch(try_catch, ctx, "", 0);
                    rc = CF_SCRIPT_ERROR;
                }
            }

            {
                std::lock_guard<std::mutex> lk(wd_mu);
                done.store(true);
            }
            wd_cv.notify_all();
            watchdog.join();
        });
        return rc;
    }

    void Release() {
        PostSync([this]() { DestroyIsolateLocked(); });
    }

    ErrorState GetError() const {
        std::lock_guard<std::mutex> lk(err_mu_);
        return last_error_;
    }

private:
    void CreateIsolateLocked() {
        create_params_.array_buffer_allocator = v8::ArrayBuffer::Allocator::NewDefaultAllocator();
        isolate_ = v8::Isolate::New(create_params_);

        v8::Locker locker(isolate_);
        v8::Isolate::Scope iso_scope(isolate_);
        v8::HandleScope handle_scope(isolate_);
        v8::Local<v8::Context> ctx = v8::Context::New(isolate_);
        context_.Reset(isolate_, ctx);
    }

    void DestroyIsolateLocked() {
        if (!isolate_) return;
        {
            v8::Locker locker(isolate_);
            v8::Isolate::Scope iso_scope(isolate_);
            v8::HandleScope handle_scope(isolate_);
            for (auto& kv : scripts_) {
                kv.second.fn.Reset();
            }
            scripts_.clear();
            context_.Reset();
        }
        isolate_->Dispose();
        isolate_ = nullptr;
        delete create_params_.array_buffer_allocator;
        create_params_.array_buffer_allocator = nullptr;
    }

    void ClearError() {
        std::lock_guard<std::mutex> lk(err_mu_);
        last_error_ = ErrorState{};
    }

    void SetError(const std::string& msg, const std::string& layer_id, int32_t line) {
        std::lock_guard<std::mutex> lk(err_mu_);
        last_error_.message = msg;
        last_error_.layer_id = layer_id;
        last_error_.line = line;
    }

    void CaptureTryCatch(
        v8::TryCatch& try_catch,
        v8::Local<v8::Context> ctx,
        const std::string& layer_id,
        int32_t line_offset
    ) {
        std::string msg = "JavaScript error";
        int32_t line = -1;
        v8::Local<v8::Message> message = try_catch.Message();
        if (!message.IsEmpty()) {
            v8::String::Utf8Value utf8(isolate_, message->Get());
            if (*utf8) msg = *utf8;
            int raw_line = 0;
            if (message->GetLineNumber(ctx).To(&raw_line)) {
                line = raw_line > line_offset ? (raw_line - line_offset) : raw_line;
            }
        }
        SetError(msg, layer_id, line);
    }

    void PostSync(std::function<void()> task) {
        std::mutex done_mu;
        std::condition_variable done_cv;
        bool finished = false;
        {
            std::lock_guard<std::mutex> lk(queue_mu_);
            tasks_.push([&]() {
                task();
                {
                    std::lock_guard<std::mutex> dl(done_mu);
                    finished = true;
                }
                done_cv.notify_one();
            });
        }
        queue_cv_.notify_one();
        std::unique_lock<std::mutex> lk(done_mu);
        done_cv.wait(lk, [&]() { return finished; });
    }

    void Loop() {
        while (true) {
            std::function<void()> task;
            {
                std::unique_lock<std::mutex> lk(queue_mu_);
                queue_cv_.wait(lk, [&]() { return !running_ || !tasks_.empty(); });
                if (!running_ && tasks_.empty()) break;
                task = std::move(tasks_.front());
                tasks_.pop();
            }
            task();
        }
    }

    std::mutex queue_mu_;
    std::condition_variable queue_cv_;
    std::queue<std::function<void()>> tasks_;
    bool running_ = false;
    std::thread thread_;

    v8::Isolate::CreateParams create_params_{};
    v8::Isolate* isolate_ = nullptr;
    v8::Global<v8::Context> context_;
    std::unordered_map<int32_t, CompiledScript> scripts_;

    int32_t scene_width_ = 1920;
    int32_t scene_height_ = 1080;
    int32_t fps_ = 24;
    int32_t node_count_ = 0;

    mutable std::mutex err_mu_;
    ErrorState last_error_;
};

ScriptWorker& GetWorker() {
    static ScriptWorker worker;
    return worker;
}

thread_local std::string g_ret_msg;
thread_local std::string g_ret_layer;

}  // namespace

extern "C" {

int32_t cf_v8_init(int32_t scene_width, int32_t scene_height, int32_t fps, int32_t node_count) {
    return GetWorker().Init(scene_width, scene_height, fps, node_count);
}

int32_t cf_v8_compile_layer(int32_t layer_index, const char* layer_id, const char* js_source) {
    return GetWorker().CompileLayer(layer_index, layer_id ? layer_id : "", js_source ? js_source : "");
}

int32_t cf_v8_eval_frame(
    int32_t frame_index,
    double time_sec,
    float* transform_buffer,
    int32_t float_count,
    int64_t timeout_ms
) {
    return GetWorker().EvalFrame(frame_index, time_sec, transform_buffer, float_count, timeout_ms);
}

int32_t cf_v8_run_macro(const char* js_source, int64_t timeout_ms) {
    return GetWorker().RunMacro(js_source ? js_source : "", timeout_ms);
}

void cf_v8_release(void) {
    GetWorker().Release();
}

const char* cf_v8_last_error_message(void) {
    g_ret_msg = GetWorker().GetError().message;
    return g_ret_msg.c_str();
}

const char* cf_v8_last_error_layer_id(void) {
    g_ret_layer = GetWorker().GetError().layer_id;
    return g_ret_layer.c_str();
}

int32_t cf_v8_last_error_line(void) {
    return GetWorker().GetError().line;
}

/* JNI bindings for com.example.engine.NativeV8ScriptEngine */

JNIEXPORT jint JNICALL
Java_com_example_engine_NativeV8ScriptEngine_nativeInit(
    JNIEnv*, jobject, jint width, jint height, jint fps, jint node_count
) {
    return cf_v8_init(width, height, fps, node_count);
}

JNIEXPORT jint JNICALL
Java_com_example_engine_NativeV8ScriptEngine_nativeCompileLayer(
    JNIEnv* env, jobject, jint layer_index, jstring layer_id, jstring js_source
) {
    const char* id_c = layer_id ? env->GetStringUTFChars(layer_id, nullptr) : "";
    const char* src_c = js_source ? env->GetStringUTFChars(js_source, nullptr) : "";
    const int32_t rc = cf_v8_compile_layer(layer_index, id_c, src_c);
    if (layer_id) env->ReleaseStringUTFChars(layer_id, id_c);
    if (js_source) env->ReleaseStringUTFChars(js_source, src_c);
    return rc;
}

JNIEXPORT jint JNICALL
Java_com_example_engine_NativeV8ScriptEngine_nativeEvaluateFrame(
    JNIEnv* env, jobject, jint frame_index, jdouble time_sec, jfloatArray transform_buffer, jlong timeout_ms
) {
    if (!transform_buffer) return CF_SCRIPT_OK;
    const jsize count = env->GetArrayLength(transform_buffer);
    jfloat* ptr = env->GetFloatArrayElements(transform_buffer, nullptr);
    if (!ptr) return CF_SCRIPT_ERROR;

    const int32_t rc = cf_v8_eval_frame(frame_index, time_sec, ptr, count, timeout_ms);
    // Commit mutated floats back to Kotlin FloatArray
    env->ReleaseFloatArrayElements(transform_buffer, ptr, 0);
    return rc;
}

JNIEXPORT jint JNICALL
Java_com_example_engine_NativeV8ScriptEngine_nativeRunMacro(
    JNIEnv* env, jobject, jstring js_source, jlong timeout_ms
) {
    const char* src_c = js_source ? env->GetStringUTFChars(js_source, nullptr) : "";
    const int32_t rc = cf_v8_run_macro(src_c, timeout_ms);
    if (js_source) env->ReleaseStringUTFChars(js_source, src_c);
    return rc;
}

JNIEXPORT void JNICALL
Java_com_example_engine_NativeV8ScriptEngine_nativeRelease(JNIEnv*, jobject) {
    cf_v8_release();
}

JNIEXPORT jstring JNICALL
Java_com_example_engine_NativeV8ScriptEngine_nativeLastErrorMessage(JNIEnv* env, jobject) {
    return env->NewStringUTF(cf_v8_last_error_message());
}

JNIEXPORT jstring JNICALL
Java_com_example_engine_NativeV8ScriptEngine_nativeLastErrorLayerId(JNIEnv* env, jobject) {
    return env->NewStringUTF(cf_v8_last_error_layer_id());
}

JNIEXPORT jint JNICALL
Java_com_example_engine_NativeV8ScriptEngine_nativeLastErrorLine(JNIEnv*, jobject) {
    return cf_v8_last_error_line();
}

}  // extern "C"
