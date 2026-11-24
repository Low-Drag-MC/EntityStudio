package com.lowdragmc.entitystudio.gui.editor.cliplink;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.runtime.sequence.LinkedClipSequence;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * What a write back says it left out. The links kept in step through renames, removals and unlinking are files in the
 * library, which a plain JVM cannot address (a written path is parsed through the toolkit's registries): the editor
 * scenario {@code es_clip_link} covers those.
 */
class ClipLinksTest {

    private static final UUID BODY = SequenceBinding.idOf(LinkedClipSequence.ROLE);

    @Test
    void theTracksOfTheBodyABakeLeavesOutAreCounted() {
        Sequence sequence = Sequence.builder()
                .duration(1f)
                .role(LinkedClipSequence.ROLE, "es:x", body -> body.controlRig(rig -> rig.fk())
                        .event(0.5f, "step"))
                .build();
        assertEquals(1, ClipLinks.notWritten(sequence, BODY), "the event track; the rig over the pose is written");
        assertEquals(0, ClipLinks.notWritten(sequence, UUID.randomUUID()));
    }
}
