package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import net.minecraft.network.chat.Component;

/**
 * One named float curve's row — Unreal's second timeline column.
 *
 * <p>Keyed by name rather than by object: a rebuild makes new track records out of the document, so
 * a map keyed on the object would lose the row's expansion state on the first edit. Renaming a curve
 * therefore does reset its row state, which is right — it is a different curve as far as everything
 * that addresses curves by name is concerned.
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
