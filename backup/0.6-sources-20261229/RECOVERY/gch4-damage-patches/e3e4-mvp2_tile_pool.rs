// MVP-2 tile-pool skeleton (standalone, NOT yet wired into the presenter).
//
// Design from DIRTY-RASTER-PLAN.md / lead's notes:
//   * grid of 512x256 device-px tiles; key = (x, y, scale, generation) — the tile *kind* (GPU / CPU text) is a
//     property of the entry, NOT part of the key (a tile whose content changed re-rasterizes with a new kind and
//     the same key; the generation invalidates everything on viewport/scale/theme changes).
//   * LRU pool with a byte budget + a max tile count; eviction returns the keys that left the pool so the caller can
//     release the textures.
//   * dirty selection: a damage rect picks the tiles it intersects; the draw list is drawImageRect(tile texture,
//     src 512x256, dst = tile rect clipped to the viewport), z-order = the order the caller passes (list order).
//   * cache stats: hits/misses/evictions/invalidations for the HYBRID/TILE logs.
//
// This file is only the data structure + unit tests; it does not depend on the compositor and is not called yet.
// Next steps (after E3/E4): wire into presenting (LayerTiles/quad-plan), real SkImage handles instead of `u32`,
// damage → dirty tiles (E3 showed damage is full viewport today, so the win is gated on partial damage).

use std::collections::HashMap;

pub const TILE_WIDTH: i32 = 512;
pub const TILE_HEIGHT: i32 = 256;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub struct TileKey {
    pub x: i32,
    pub y: i32,
    /// Raster scale, fixed point (256 = 1.0). A scale change is a different tile.
    pub scale_q8: u16,
    /// Bumped on viewport resize / rotation / theme change: old tiles can no longer be reused.
    pub generation: u64,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum TileKind {
    Gpu,
    CpuText,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Rect {
    pub x: i32,
    pub y: i32,
    pub width: i32,
    pub height: i32,
}

impl Rect {
    pub const fn new(x: i32, y: i32, width: i32, height: i32) -> Self {
        Self { x, y, width, height }
    }
    pub fn is_empty(&self) -> bool {
        self.width <= 0 || self.height <= 0
    }
    pub fn intersects(&self, other: &Rect) -> bool {
        !self.is_empty() && !other.is_empty() && self.x < other.x + other.width && other.x < self.x + self.width && self.y < other.y + other.height && other.y < self.y + self.height
    }
    pub fn intersected(&self, other: &Rect) -> Rect {
        let x = self.x.max(other.x);
        let y = self.y.max(other.y);
        let right = (self.x + self.width).min(other.x + other.width);
        let bottom = (self.y + self.height).min(other.y + other.height);
        Rect::new(x, y, (right - x).max(0), (bottom - y).max(0))
    }
    pub fn united(&self, other: &Rect) -> Rect {
        if self.is_empty() {
            return *other;
        }
        if other.is_empty() {
            return *self;
        }
        let x = self.x.min(other.x);
        let y = self.y.min(other.y);
        let right = (self.x + self.width).max(other.x + other.width);
        let bottom = (self.y + self.height).max(other.y + other.height);
        Rect::new(x, y, right - x, bottom - y)
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct TileEntry {
    pub key: TileKey,
    pub kind: TileKind,
    /// Opaque handle of the texture the tile's pixels live in (a real SkImage/Rc handle later).
    pub texture: u32,
    pub bytes: u64,
    last_used: u64,
}

/// One drawImageRect for the frame's draw list: the tile's texture sampled 1:1 into `dst` (already clipped to the
/// viewport). The caller emits these in list order; there is no per-tile scaling here (scale is in the key).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct TileDraw {
    pub key: TileKey,
    pub texture: u32,
    pub dst: Rect,
    pub kind: TileKind,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct TilePoolStats {
    pub hits: u64,
    pub misses: u64,
    pub inserts: u64,
    pub evictions: u64,
    pub invalidations: u64,
    pub tiles: usize,
    pub bytes: u64,
}

pub struct TilePool {
    entries: HashMap<TileKey, TileEntry>,
    tick: u64,
    byte_budget: u64,
    max_tiles: usize,
    bytes_used: u64,
    stats: TilePoolStats,
}

impl TilePool {
    pub fn new(byte_budget: u64, max_tiles: usize) -> Self {
        Self { entries: HashMap::new(), tick: 0, byte_budget, max_tiles, bytes_used: 0, stats: TilePoolStats::default() }
    }

    fn next_tick(&mut self) -> u64 {
        self.tick += 1;
        self.tick
    }

    pub fn stats(&self) -> TilePoolStats {
        TilePoolStats {
            tiles: self.entries.len(),
            bytes: self.bytes_used,
            ..self.stats
        }
    }

    /// A tile the caller may draw as-is. A hit refreshes the entry's LRU position.
    pub fn touch(&mut self, key: TileKey) -> Option<&TileEntry> {
        let tick = self.next_tick();
        match self.entries.get_mut(&key) {
            Some(entry) => {
                entry.last_used = tick;
                self.stats.hits += 1;
                Some(entry)
            }
            None => {
                self.stats.misses += 1;
                None
            }
        }
    }

    /// A key that is not in the pool counts as a miss (for the cases where only a lookup was needed).
    pub fn note_miss(&mut self) {
        self.stats.misses += 1;
    }

    /// Adds/replaces a tile. Before inserting, evicts least-recently-used tiles (never `protect`, the tiles this
    /// frame draws) until the byte budget and the tile cap allow the new entry. Returns the keys evicted, so the
    /// caller can release their textures. A tile larger than the whole budget is refused (returns (None, [])).
    pub fn insert(&mut self, key: TileKey, kind: TileKind, texture: u32, bytes: u64, protect: &[TileKey]) -> (Option<TileKey>, Vec<TileKey>) {
        if let Some(old) = self.entries.remove(&key) {
            self.bytes_used -= old.bytes;
        }
        let mut evicted = Vec::new();
        let would_be = self.bytes_used + bytes;
        let would_be_tiles = self.entries.len() + 1;
        if bytes > self.byte_budget || self.max_tiles == 0 {
            self.stats.misses += 1;
            return (None, evicted);
        }
        while (would_be > self.byte_budget || would_be_tiles > self.max_tiles) && !self.entries.is_empty() {
            // Least recently used entry that this frame does not draw.
            let victim = self
                .entries
                .iter()
                .filter(|(candidate, _)| !protect.contains(candidate))
                .min_by_key(|(_, entry)| entry.last_used)
                .map(|(candidate, _)| *candidate);
            let Some(victim) = victim else { break };
            if let Some(entry) = self.entries.remove(&victim) {
                self.bytes_used -= entry.bytes;
                evicted.push(victim);
                self.stats.evictions += 1;
            }
        }
        if self.bytes_used + bytes > self.byte_budget || self.entries.len() + 1 > self.max_tiles {
            // Everything left is protected: do not cache this tile (the caller may still draw it once).
            self.stats.misses += 1;
            return (None, evicted);
        }
        let tick = self.next_tick();
        self.entries.insert(key, TileEntry { key, kind, texture, bytes, last_used: tick });
        self.bytes_used += bytes;
        self.stats.inserts += 1;
        (Some(key), evicted)
    }

    /// Drops every tile whose generation differs from `generation` (viewport/scale/theme change).
    pub fn retain_generation(&mut self, generation: u64) -> Vec<TileKey> {
        let mut dropped = Vec::new();
        let keys: Vec<TileKey> = self.entries.keys().copied().filter(|key| key.generation != generation).collect();
        for key in keys {
            if let Some(entry) = self.entries.remove(&key) {
                self.bytes_used -= entry.bytes;
                dropped.push(key);
                self.stats.invalidations += 1;
            }
        }
        dropped
    }

    /// Drops every tile intersecting `rect` (content changed / full repaint request), returns the keys.
    pub fn invalidate_rect(&mut self, rect: Rect) -> Vec<TileKey> {
        let mut dropped = Vec::new();
        let keys: Vec<TileKey> = self
            .entries
            .keys()
            .copied()
            .filter(|key| tile_rect(*key).intersects(&rect))
            .collect();
        for key in keys {
            if let Some(entry) = self.entries.remove(&key) {
                self.bytes_used -= entry.bytes;
                dropped.push(key);
                self.stats.invalidations += 1;
            }
        }
        dropped
    }

    pub fn clear(&mut self) -> Vec<TileKey> {
        let keys: Vec<TileKey> = self.entries.keys().copied().collect();
        self.entries.clear();
        self.bytes_used = 0;
        self.stats.tiles = 0;
        keys
    }

    /// The tiles that cover `damage` (viewport `viewport`): the dirty set to re-rasterize. Sorted row-major.
    pub fn tiles_for_damage(&self, damage: Rect, viewport: Rect, scale_q8: u16, generation: u64) -> Vec<TileKey> {
        let damage = damage.intersected(&viewport);
        if damage.is_empty() {
            return Vec::new();
        }
        let first_col = damage.x.div_euclid(TILE_WIDTH);
        let last_col = (damage.x + damage.width - 1).div_euclid(TILE_WIDTH);
        let first_row = damage.y.div_euclid(TILE_HEIGHT);
        let last_row = (damage.y + damage.height - 1).div_euclid(TILE_HEIGHT);
        let mut keys = Vec::new();
        for row in first_row..=last_row {
            for col in first_col..=last_col {
                keys.push(TileKey { x: col * TILE_WIDTH, y: row * TILE_HEIGHT, scale_q8, generation });
            }
        }
        keys
    }

    /// The draw list for `damage`: for every intersecting tile, the cached texture if the tile is in the pool (a hit),
    /// else `None` for the caller to rasterize the tile, insert it with `insert`, and then draw it. `dst` is clipped to
    /// the viewport so edge tiles never draw past the frame.
    pub fn draw_list_for_damage(&mut self, damage: Rect, viewport: Rect, scale_q8: u16, generation: u64) -> Vec<(TileKey, Option<TileDraw>)> {
        let keys = self.tiles_for_damage(damage, viewport, scale_q8, generation);
        let mut out = Vec::with_capacity(keys.len());
        for key in keys {
            let draw = match self.touch(key) {
                Some(entry) => {
                    let dst = tile_rect(key).intersected(&viewport);
                    Some(TileDraw { key, texture: entry.texture, dst, kind: entry.kind })
                }
                None => None,
            };
            out.push((key, draw));
        }
        out
    }
}

/// The device-pixel rect a 512x256 tile covers (x/y are the tile's device-pixel origin).
pub fn tile_rect(key: TileKey) -> Rect {
    Rect::new(key.x, key.y, TILE_WIDTH, TILE_HEIGHT)
}

/// The full viewport rect that tiles are clipped to.
pub fn viewport_rect(width: i32, height: i32) -> Rect {
    Rect::new(0, 0, width, height)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn key(x: i32, y: i32) -> TileKey {
        TileKey { x, y, scale_q8: 256, generation: 1 }
    }

    #[test]
    fn damage_picks_only_the_intersecting_tiles() {
        let pool = TilePool::new(16 * 1024 * 1024, 64);
        let vp = viewport_rect(1080, 2285);
        // A 40x2285 scrollbar gutter on the right (the only partial damage E3 observed): just the two right tiles.
        let gutter = pool.tiles_for_damage(Rect::new(1040, 0, 40, 2285), vp, 256, 1);
        assert_eq!(gutter.len(), 9); // only the third column (x = 1024..1080 visible), rows 0..=8 (9 rows for 2285 px)
        let mut cols: Vec<i32> = gutter.iter().map(|k| k.x).collect();
        cols.dedup();
        assert_eq!(cols, vec![1024]);
        // Full-viewport damage: 3 columns x 9 rows = 27 tiles (1080x2285 → cols 0,512,1024; rows 0..2048 → 0..=8).
        let full = pool.tiles_for_damage(vp, vp, 256, 1);
        assert_eq!(full.len(), 27);
        // A small 100x50 DOM change in one tile.
        let small = pool.tiles_for_damage(Rect::new(600, 700, 100, 50), vp, 256, 1);
        assert_eq!(small.len(), 1);
        assert_eq!(small[0], key(512, 512));
    }

    #[test]
    fn lru_evicts_the_least_recently_used_and_never_protected_tiles() {
        let mut pool = TilePool::new(1024, 64); // room for four 256-byte tiles
        for i in 0..4 {
            let (_, ev) = pool.insert(key(i * 512, 0), TileKind::Gpu, i as u32, 256, &[]);
            assert!(ev.is_empty());
        }
        assert!(pool.touch(key(0, 0)).is_some());
        // New tile evicts key(512,0) (least recently used, not the touched key(0,0)).
        let (inserted, evicted) = pool.insert(key(2048, 0), TileKind::Gpu, 4, 256, &[]);
        assert!(inserted.is_some());
        assert_eq!(evicted, vec![key(512, 0)]);
        // Protected tiles are skipped: with two tiles left and only protected ones unrecent, insertion may be refused.
        let protected = [key(0, 0), key(1024, 0), key(1536, 0)];
        let (inserted, _) = pool.insert(key(2560, 0), TileKind::Gpu, 5, 512, &protected);
        assert!(inserted.is_none());
        assert_eq!(pool.stats().tiles, 3);
    }

    #[test]
    fn hit_miss_and_generation_invalidation() {
        let mut pool = TilePool::new(16 * 1024 * 1024, 64);
        let k = key(0, 0);
        assert!(pool.touch(k).is_none());
        let (inserted, _) = pool.insert(k, TileKind::CpuText, 7, 1024, &[]);
        assert_eq!(inserted, Some(k));
        assert_eq!(pool.touch(k).unwrap().kind, TileKind::CpuText);
        assert_eq!(pool.stats().hits, 1);
        assert_eq!(pool.stats().misses, 1);
        // New generation: everything old goes.
        let dropped = pool.retain_generation(2);
        assert_eq!(dropped, vec![k]);
        assert!(pool.touch(k).is_none());
        // And a tile of the new generation is a fresh key.
        let k2 = TileKey { generation: 2, ..k };
        assert!(pool.insert(k2, TileKind::Gpu, 8, 1024, &[]).0.is_some());
    }

    #[test]
    fn invalidate_rect_drops_only_intersecting_tiles() {
        let mut pool = TilePool::new(16 * 1024 * 1024, 64);
        for y in [0, 256, 512] {
            for x in [0, 512] {
                pool.insert(key(x, y), TileKind::Gpu, (x + y) as u32, 1024, &[]);
            }
        }
        let dropped = pool.invalidate_rect(Rect::new(600, 300, 100, 100));
        assert_eq!(dropped, vec![key(512, 256)]);
        assert_eq!(pool.stats().tiles, 5);
    }

    #[test]
    fn draw_list_clips_edge_tiles_to_the_viewport() {
        let mut pool = TilePool::new(16 * 1024 * 1024, 64);
        let vp = viewport_rect(1080, 2285);
        let k = key(1024, 2048); // last column (56 px wide visible) and last row (237 px tall visible)
        pool.insert(k, TileKind::Gpu, 42, 1024, &[]);
        let list = pool.draw_list_for_damage(vp, vp, 256, 1);
        let (_, draw) = list.iter().find(|(candidate, _)| *candidate == k).unwrap();
        let draw = draw.unwrap();
        assert_eq!(draw.dst, Rect::new(1024, 2048, 56, 237));
        assert_eq!(draw.texture, 42);
    }
}
