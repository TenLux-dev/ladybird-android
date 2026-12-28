#!/usr/bin/env python3
"""inline-clip fix flags:
  inline-clip-local.flag : inline clip bounds are device-space; map them to the painter's local space via
                           inverse(current matrix) before giving them to ReplayCanvas::push_clip/push_clip_path_bytes
                           (clip_to then projects the local rect back to device; Skia clips local rect under matrix).
  no-inline-clip.flag    : skip inline clips entirely in replay_records (control / workaround).
"""
from pathlib import Path
p = Path("/root/lb-cand4/Libraries/LibCompositing/Rust/src/display_list/replay.rs")
s = p.read_text()

anchor = "/// Plays the drawing commands of a run or nested stream inside their inline clips and transforms.\npub fn replay_records<'t, Painter: ReplayPainter + ?Sized>("
assert s.count(anchor) == 1
helper = '''fn replay_clip_experiment(which: u8) -> bool {
    use std::sync::OnceLock;
    static FLAGS: OnceLock<(bool, bool)> = OnceLock::new();
    let flags = FLAGS.get_or_init(|| {
        let no_inline = std::fs::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/no-inline-clip.flag").unwrap_or(false);
        let local = std::fs::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/inline-clip-local.flag").unwrap_or(false);
        (no_inline, local)
    });
    if which == 0 { flags.0 } else { flags.1 }
}

/// Experiment `inline-clip-local.flag`: recorded inline clip bounds are device-space; the painter expects local-space
/// clip rectangles (Skia applies the current matrix to them). Map the device rect back through the inverse matrix.
fn inline_clip_local_bounds<Painter: ReplayPainter + ?Sized>(canvas: &ReplayCanvas<'_, Painter>, device_bounds: FloatRect) -> FloatRect {
    if !replay_clip_experiment(1)
        || device_bounds.x.is_nan()
        || device_bounds.y.is_nan()
    {
        return device_bounds;
    }
    let matrix = canvas.matrix();
    let Some(inverse) = matrix.extract_2d_affine().inverse() else {
        return device_bounds;
    };
    let local = inverse.map_rect(device_bounds);
    if local.x.is_finite() && local.y.is_finite() && local.width.is_finite() && local.height.is_finite() {
        local
    } else {
        device_bounds
    }
}

'''
s = s.replace(anchor, helper + anchor, 1)

old = '''        for clip in inline_clips_of(header, payload) {
            match clip.kind {
                InlineClipKind::Path => {
                    canvas.push_clip_path_bytes(
                        span_bytes(payload, clip.path_data),
                        clip.path_winding_rule,
                        clip.mode,
                        clip.clip_rect_or_path_device_bounds,
                    );
                }
                InlineClipKind::Rect | InlineClipKind::RoundedRect => canvas.push_clip(&ReplayClip {
                    rect: clip.clip_rect_or_path_device_bounds,
                    corner_radii: clip.corner_radii,
                    mode: clip.mode,
                    anti_aliased: true,
                }),
            }
        }
'''
new = '''        if !replay_clip_experiment(0) {
            for clip in inline_clips_of(header, payload) {
                match clip.kind {
                    InlineClipKind::Path => {
                        canvas.push_clip_path_bytes(
                            span_bytes(payload, clip.path_data),
                            clip.path_winding_rule,
                            clip.mode,
                            inline_clip_local_bounds(canvas, clip.clip_rect_or_path_device_bounds),
                        );
                    }
                    InlineClipKind::Rect | InlineClipKind::RoundedRect => canvas.push_clip(&ReplayClip {
                        rect: inline_clip_local_bounds(canvas, clip.clip_rect_or_path_device_bounds),
                        corner_radii: clip.corner_radii,
                        mode: clip.mode,
                        anti_aliased: true,
                    }),
                }
            }
        }
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)

old_pop = '''        for _ in 0..header.inline_clip_count {
            canvas.pop();
        }
    });
}
'''
new_pop = '''        if !replay_clip_experiment(0) {
            for _ in 0..header.inline_clip_count {
                canvas.pop();
            }
        }
    });
}
'''
assert s.count(old_pop) == 1
s = s.replace(old_pop, new_pop, 1)
p.write_text(s)
print("inline-clip flags patch applied")
