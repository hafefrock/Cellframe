//! JNI bindings connecting `com.example.engine.NativeRustCoreEngine` to the Rust core.

use jni::objects::{JClass, JFloatArray, JString};
use jni::sys::{jfloat, jint};
use jni::JNIEnv;

use crate::{
    count_svg_commands, global_tile_cache, lerp_transform, solve_two_bone_ik, Transform2D,
    TRANSFORM_STRIDE,
};

#[no_mangle]
pub extern "system" fn Java_com_example_engine_NativeRustCoreEngine_nativeTransformStride(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    TRANSFORM_STRIDE as jint
}

#[no_mangle]
pub extern "system" fn Java_com_example_engine_NativeRustCoreEngine_nativeSolveTwoBoneIk(
    mut env: JNIEnv,
    _class: JClass,
    root_x: jfloat,
    root_y: jfloat,
    target_x: jfloat,
    target_y: jfloat,
    len_a: jfloat,
    len_b: jfloat,
    bend_dir: jfloat,
    out_angles_deg: JFloatArray,
) -> jint {
    let angles = solve_two_bone_ik(root_x, root_y, target_x, target_y, len_a, len_b, bend_dir);
    if env.set_float_array_region(&out_angles_deg, 0, &angles).is_ok() {
        0
    } else {
        1
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_engine_NativeRustCoreEngine_nativeLerpTransform(
    mut env: JNIEnv,
    _class: JClass,
    a_buf: JFloatArray,
    b_buf: JFloatArray,
    raw_t: jfloat,
    easing: jint,
    out_buf: JFloatArray,
) -> jint {
    let mut a_arr = [0.0f32; TRANSFORM_STRIDE];
    let mut b_arr = [0.0f32; TRANSFORM_STRIDE];
    if env.get_float_array_region(&a_buf, 0, &mut a_arr).is_err()
        || env.get_float_array_region(&b_buf, 0, &mut b_arr).is_err()
    {
        return 1;
    }
    let a = Transform2D::read_from(&a_arr, 0).unwrap_or_default();
    let b = Transform2D::read_from(&b_arr, 0).unwrap_or_default();
    let res = lerp_transform(a, b, raw_t, easing);
    let mut out_arr = [0.0f32; TRANSFORM_STRIDE];
    res.write_to(&mut out_arr, 0);
    if env.set_float_array_region(&out_buf, 0, &out_arr).is_ok() {
        0
    } else {
        1
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_engine_NativeRustCoreEngine_nativeCountSvgCommands(
    mut env: JNIEnv,
    _class: JClass,
    path_data: JString,
) -> jint {
    match env.get_string(&path_data) {
        Ok(s) => count_svg_commands(&s.to_string_lossy()) as jint,
        Err(_) => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_engine_NativeRustCoreEngine_nativeTileCacheCount(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    global_tile_cache()
        .lock()
        .map(|c| c.tile_count() as jint)
        .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_example_engine_NativeRustCoreEngine_nativeTileCacheClear(
    _env: JNIEnv,
    _class: JClass,
) {
    if let Ok(mut cache) = global_tile_cache().lock() {
        cache.clear();
    }
}
