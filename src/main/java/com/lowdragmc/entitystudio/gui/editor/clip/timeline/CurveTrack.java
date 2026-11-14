package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import net.minecraft.network.chat.Component;

/**
 * One named float curve's row — under Unreal's second timeline root, Curves.
 *
 * <p>Keyed by name ({@link ClipTrack#key()} says why not by object), so renaming a curve resets its
 * row state, which is right: it is a different curve to everything that addresses curves by name.
 */
public record CurveTrack(ClipDocument.Curve curve) implements ClipTrack {

    @Override
    public String key() {
        return "curve:" + curve.name();
    }

    @Override
    public Component displayName() {
        // the author's own text, never a translation key — see ClipTrack#displayName
        return Component.literal(curve.name());
    }

    @Override
    public ClipTrackEditor editor() {
        return CurveTrackEditor.INSTANCE;
    }

    @Override
    public int depth() {
        return 1;
    }
}
