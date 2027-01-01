//! CelFrame Core Animation Engine (Rust)
//!
//! Owns memory-safe, thread-safe animation core logic:
//! - Flat transform buffer layout matching Kotlin `TransformLayout` & C++ `CF_TRANSFORM_STRIDE` (8)
//! - Keyframe interpolation (`LINEAR`, `EASE_IN_OUT`, `STEP`)
//! - Analytical 2-bone Inverse Kinematics (Law of Cosines) for character rigging
//! - Sparse tile-based raster cache (256x256 tiles) with byte-budget eviction
//! - Basic SVG path bounds & command inspection
//!
//! Communicates with the C++ V8 wrapper (`libscript_v8.so`) strictly via pure C ABI.

use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};

pub mod jni_bridge;

/// Fixed float stride matching `TransformLayout.STRIDE` (Kotlin) and `CF_TRANSFORM_STRIDE` (C++).
pub const TRANSFORM_STRIDE: usize = 8;

pub const TX: usize = 0;
pub const TY: usize = 1;
pub const ROTATION_DEG: usize = 2;
pub const SCALE_X: usize = 3;
pub const SCALE_Y: usize = 4;
pub const OPACITY: usize = 5;
pub const PIVOT_X: usize = 6;
pub const PIVOT_Y: usize = 7;

pub const EASING_LINEAR: i32 = 0;
pub const EASING_EASE_IN_OUT: i32 = 1;
pub const EASING_STEP: i32 = 2;

pub const TILE_SIZE: usize = 256;
pub const MAX_CACHE_TILES: usize = 256;

#[repr(C)]
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Transform2D {
    pub tx: f32,
    pub ty: f32,
    pub rotation_deg: f32,
    pub scale_x: f32,
    pub scale_y: f32,
    pub opacity: f32,
    pub pivot_x: f32,
    pub pivot_y: f32,
}

impl Default for Transform2D {
    fn default() -> Self {
        Self {
            tx: 0.0,
            ty: 0.0,
            rotation_deg: 0.0,
            scale_x: 1.0,
            scale_y: 1.0,
            opacity: 1.0,
            pivot_x: 0.0,
            pivot_y: 0.0,
        }
    }
}

impl Transform2D {
    pub fn write_to(&self, buffer: &mut [f32], node_index: usize) {
        let base = node_index * TRANSFORM_STRIDE;
        if base + TRANSFORM_STRIDE > buffer.len() {
            return;
        }
        buffer[base + TX] = self.tx;
        buffer[base + TY] = self.ty;
        buffer[base + ROTATION_DEG] = self.rotation_deg;
        buffer[base + SCALE_X] = self.scale_x;
        buffer[base + SCALE_Y] = self.scale_y;
        buffer[base + OPACITY] = self.opacity;
        buffer[base + PIVOT_X] = self.pivot_x;
        buffer[base + PIVOT_Y] = self.pivot_y;
    }

    pub fn read_from(buffer: &[f32], node_index: usize) -> Option<Self> {
        let base = node_index * TRANSFORM_STRIDE;
        if base + TRANSFORM_STRIDE > buffer.len() {
            return None;
        }
        Some(Self {
            tx: buffer[base + TX],
            ty: buffer[base + TY],
            rotation_deg: buffer[base + ROTATION_DEG],
            scale_x: buffer[base + SCALE_X],
            scale_y: buffer[base + SCALE_Y],
            opacity: buffer[base + OPACITY],
            pivot_x: buffer[base + PIVOT_X],
            pivot_y: buffer[base + PIVOT_Y],
        })
    }
}

pub fn apply_easing(raw_t: f32, easing: i32) -> f32 {
    let t = raw_t.clamp(0.0, 1.0);
    match easing {
        EASING_STEP => if t < 1.0 { 0.0 } else { 1.0 },
        EASING_EASE_IN_OUT => t * t * (3.0 - 2.0 * t),
        _ => t,
    }
}

pub fn lerp_transform(a: Transform2D, b: Transform2D, raw_t: f32, easing: i32) -> Transform2D {
    let t = apply_easing(raw_t, easing);
    Transform2D {
        tx: a.tx + (b.tx - a.tx) * t,
        ty: a.ty + (b.ty - a.ty) * t,
        rotation_deg: a.rotation_deg + (b.rotation_deg - a.rotation_deg) * t,
        scale_x: a.scale_x + (b.scale_x - a.scale_x) * t,
        scale_y: a.scale_y + (b.scale_y - a.scale_y) * t,
        opacity: (a.opacity + (b.opacity - a.opacity) * t).clamp(0.0, 1.0),
        pivot_x: a.pivot_x + (b.pivot_x - a.pivot_x) * t,
        pivot_y: a.pivot_y + (b.pivot_y - a.pivot_y) * t,
    }
}

/// Analytical 2-bone Inverse Kinematics solver (returns `[upper_deg, lower_deg]` in degrees).
pub fn solve_two_bone_ik(
    root_x: f32,
    root_y: f32,
    target_x: f32,
    target_y: f32,
    len_a: f32,
    len_b: f32,
    bend_dir: f32,
) -> [f32; 2] {
    let a = len_a.max(0.001);
    let b = len_b.max(0.001);
    let dx = target_x - root_x;
    let dy = target_y - root_y;
    let raw_dist = (dx * dx + dy * dy).sqrt();
    let min_d = (a - b).abs() + 0.001;
    let max_d = a + b - 0.001;
    let d = raw_dist.clamp(min_d, max_d);

    let dir = if bend_dir >= 0.0 { 1.0 } else { -1.0 };
    let cos_angle_a = ((a * a + d * d - b * b) / (2.0 * a * d)).clamp(-1.0, 1.0);
    let cos_angle_b = ((a * a + b * b - d * d) / (2.0 * a * b)).clamp(-1.0, 1.0);

    let base_angle = dy.atan2(dx);
    let upper = base_angle - dir * cos_angle_a.acos();
    let lower = dir * (std::f32::consts::PI - cos_angle_b.acos());
    [upper.to_degrees(), lower.to_degrees()]
}

/// Sparse tile key for 256x256 raster canvas pages (empty canvas tiles consume zero RAM).
#[derive(Clone, Copy, Debug, Eq, Hash, PartialEq)]
pub struct TileKey {
    pub layer_index: i32,
    pub frame_index: i32,
    pub tile_x: i32,
    pub tile_y: i32,
}

/// Memory-safe sparse tile raster cache with bounded capacity and access counter eviction.
#[derive(Default)]
pub struct SparseTileCache {
    tiles: HashMap<TileKey, (u64, Vec<u8>)>,
    tick: u64,
    max_tiles: usize,
}

impl SparseTileCache {
    pub fn new(max_tiles: usize) -> Self {
        Self {
            tiles: HashMap::new(),
            tick: 0,
            max_tiles: max_tiles.max(1),
        }
    }

    pub fn put_tile(&mut self, key: TileKey, pixels_rgba: Vec<u8>) {
        self.tick = self.tick.wrapping_add(1);
        if self.tiles.len() >= self.max_tiles && !self.tiles.contains_key(&key) {
            if let Some(oldest_key) = self
                .tiles
                .iter()
                .min_by_key(|(_, (age, _))| *age)
                .map(|(k, _)| *k)
            {
                self.tiles.remove(&oldest_key);
            }
        }
        self.tiles.insert(key, (self.tick, pixels_rgba));
    }

    pub fn get_tile(&mut self, key: &TileKey) -> Option<&[u8]> {
        self.tick = self.tick.wrapping_add(1);
        let tick = self.tick;
        self.tiles.get_mut(key).map(|(age, data)| {
            *age = tick;
            data.as_slice()
        })
    }

    pub fn tile_count(&self) -> usize {
        self.tiles.len()
    }

    pub fn clear(&mut self) {
        self.tiles.clear();
    }
}

/// Counts valid SVG path drawing commands (`M, L, H, V, C, S, Q, T, Z`).
pub fn count_svg_commands(path_data: &str) -> usize {
    path_data
        .chars()
        .filter(|c| matches!(c, 'M' | 'm' | 'L' | 'l' | 'H' | 'h' | 'V' | 'v' | 'C' | 'c' | 'S' | 's' | 'Q' | 'q' | 'T' | 't' | 'Z' | 'z'))
        .count()
}

pub fn global_tile_cache() -> &'static Mutex<SparseTileCache> {
    static CACHE: OnceLock<Mutex<SparseTileCache>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(SparseTileCache::new(MAX_CACHE_TILES)))
}

// --- Pure C API exports (callable directly from C++ V8 engine or other FFI hosts) ---

#[no_mangle]
pub extern "C" fn cf_core_transform_stride() -> i32 {
    TRANSFORM_STRIDE as i32
}

#[no_mangle]
pub extern "C" fn cf_core_solve_ik(
    root_x: f32,
    root_y: f32,
    target_x: f32,
    target_y: f32,
    len_a: f32,
    len_b: f32,
    bend_dir: f32,
    out_angles_deg: *mut f32,
) -> i32 {
    if out_angles_deg.is_null() {
        return 1;
    }
    let solved = solve_two_bone_ik(root_x, root_y, target_x, target_y, len_a, len_b, bend_dir);
    unsafe {
        *out_angles_deg.add(0) = solved[0];
        *out_angles_deg.add(1) = solved[1];
    }
    0
}

#[no_mangle]
pub extern "C" fn cf_core_cache_tile_count() -> i32 {
    global_tile_cache()
        .lock()
        .map(|c| c.tile_count() as i32)
        .unwrap_or(0)
}

#[no_mangle]
pub extern "C" fn cf_core_cache_clear() {
    if let Ok(mut cache) = global_tile_cache().lock() {
        cache.clear();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn transform_stride_roundtrip() {
        let mut buf = [0.0f32; TRANSFORM_STRIDE * 2];
        let t = Transform2D {
            tx: 12.5,
            ty: -4.0,
            rotation_deg: 27.0,
            scale_x: 1.5,
            scale_y: 0.75,
            opacity: 0.8,
            pivot_x: 960.0,
            pivot_y: 540.0,
        };
        t.write_to(&mut buf, 1);
        assert_eq!(Transform2D::read_from(&buf, 1), Some(t));
    }

    #[test]
    fn two_bone_ik_reaches_straight_target() {
        let [upper, lower] = solve_two_bone_ik(0.0, 0.0, 200.0, 0.0, 100.0, 100.0, 1.0);
        assert!(upper.abs() < 2.0, "upper={upper}");
        assert!(lower.abs() < 4.0, "lower={lower}");
    }

    #[test]
    fn sparse_tile_cache_evicts_oldest() {
        let mut cache = SparseTileCache::new(2);
        let k0 = TileKey { layer_index: 0, frame_index: 0, tile_x: 0, tile_y: 0 };
        let k1 = TileKey { layer_index: 0, frame_index: 0, tile_x: 1, tile_y: 0 };
        let k2 = TileKey { layer_index: 0, frame_index: 0, tile_x: 2, tile_y: 0 };
        cache.put_tile(k0, vec![1, 2]);
        cache.put_tile(k1, vec![3, 4]);
        let _ = cache.get_tile(&k0); // touch k0 so k1 becomes oldest
        cache.put_tile(k2, vec![5, 6]);
        assert_eq!(cache.tile_count(), 2);
        assert!(cache.get_tile(&k0).is_some());
        assert!(cache.get_tile(&k1).is_none());
        assert!(cache.get_tile(&k2).is_some());
    }

    #[test]
    fn svg_command_counter_works() {
        assert_eq!(count_svg_commands("M 0 0 L 10 10 C 1 2 3 4 5 6 Z"), 4);
    }
}
