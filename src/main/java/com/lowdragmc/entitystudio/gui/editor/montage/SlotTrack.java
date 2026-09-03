package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackEditor;
import net.minecraft.network.chat.Component;

/**
 * One slot's row under the Montage root — Persona's {@code SAnimSegmentsPanel}. Keyed by the
 * slot's name, so renaming one is a structural change and the row is rebuilt under its new name.
 */
public record SlotTrack(String slotName) implements ClipTrack {

    @Override
    public String key() {
        return "slot:" + slotName;
    }

    @Override
    public Component displayName() {
        return Component.literal(slotName);
    }

    @Override
    public ClipTrackEditor editor() {
        return SlotTrackEditor.INSTANCE;
    }

    @Override
    public int depth() {
        return 1;
    }
}
