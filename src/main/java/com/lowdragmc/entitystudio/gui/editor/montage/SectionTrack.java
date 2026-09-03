package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackEditor;
import net.minecraft.network.chat.Component;

/** The section row under the Montage root — Persona's {@code SMontageSections} strip. */
public record SectionTrack() implements ClipTrack {

    @Override
    public String key() {
        return "sections:0";
    }

    @Override
    public Component displayName() {
        return Component.translatable("es.montage.timeline.sections");
    }

    @Override
    public ClipTrackEditor editor() {
        return SectionTrackEditor.INSTANCE;
    }

    @Override
    public int depth() {
        return 1;
    }
}
