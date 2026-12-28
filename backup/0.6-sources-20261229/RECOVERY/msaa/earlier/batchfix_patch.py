#!/usr/bin/env python3
"""Fix experiment for batched cached-content blits (SkiaPainter.cpp):
  - flush_batched_blits() before any clip/transform/layer/pop/device-plane-clip change, before set_matrix,
    before push_direct_alpha, and before any direct recorded command (play_command_bytes).
  - optional A/B flag `no-batched-blits.flag`: queue_or_draw_cached_blit never queues, draws immediately.
"""
from pathlib import Path
p = Path("/root/lb-cand4/Services/Compositor/SkiaPainter.cpp")
s = p.read_text()

# 1) flush on boundaries
for sig in [
    "void SkiaPainter::push_clip(ReplayClip const& clip)\n{\n",
    "void SkiaPainter::push_clip_path(Gfx::PathData const& path, u64 path_identity, Gfx::WindingRule winding_rule)\n{\n",
    "void SkiaPainter::push_clip_path_bytes(ReadonlyBytes path_bytes, Gfx::WindingRule winding_rule, Compositing::ClipMode mode)\n{\n",
    "void SkiaPainter::push_transform(Gfx::AffineTransform const& transform)\n{\n",
    "void SkiaPainter::push_layer(ReplayLayer const& layer)\n{\n",
    "void SkiaPainter::pop()\n{\n",
    "void SkiaPainter::push_device_space_plane_clip(ReadonlySpan<Gfx::FloatVector3> polygon_vertices)\n{\n",
    "void SkiaPainter::play_command_bytes(DisplayListCommandType command_type, ReadonlyBytes payload)\n{\n",
    "void SkiaPainter::set_matrix(Gfx::FloatMatrix4x4 const& matrix)\n{\n",
    "void SkiaPainter::push_direct_alpha(float alpha)\n{\n",
]:
    assert s.count(sig) == 1, sig[:70]
    s = s.replace(sig, sig + "    // Batched cached-content blits were queued under whatever clip/transform/direct-alpha was current when\n    // they were queued; flush them before that state changes, or before a direct command draws.\n    flush_batched_blits();\n", 1)

# 2) A/B flag: never queue
sig = "void SkiaPainter::queue_or_draw_cached_blit(u64 key, Gfx::IntSize size, Gfx::IntRect rect, sk_sp<SkImage> const& image)\n{\n"
assert s.count(sig) == 1
s = s.replace(sig, sig + '''    static bool const no_batched_blits = [] {
        if (FILE* f = fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/no-batched-blits.flag", "r")) {
            fclose(f);
            return true;
        }
        return false;
    }();
    if (no_batched_blits) {
        // A/B: never defer cached-content blits; draw them right where the replay asked for them.
        draw_cached_content_image(*image, rect, 1.0f);
        return;
    }
''', 1)

p.write_text(s)
print("batched-blits flush fix applied (10 boundaries + no-batched-blits.flag A/B)")
