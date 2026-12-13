package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Lists an open sequence's material, custom data and Control Rig channels again when what they are listed from is saved
 * again elsewhere: a material given another parameter, its shader graph, a mesh imported again, the stand-in's prefab, a
 * rig or a skeleton. Read every tick as the library holds them ({@link ESAssets#getKnown}, which loads nothing): a
 * re-save hands over another object.
 */
final class SequenceAssetWatch {

    /** What an object's channels were last listed from, and its body. */
    private record Watched(String prefab, @Nullable ESObject body, List<Object> read) {}

    private final Map<Slot, Watched> watched = new IdentityHashMap<>();

    /** @return whether any channel was listed again, so the rows are to be built again */
    boolean poll(SequenceDocument document) {
        List<Slot> slots = document.slots();
        // an undo makes every object anew
        watched.keySet().removeIf(slot -> !slots.contains(slot));
        boolean changed = false;
        for (Slot slot : slots) {
            if (slot.kind.isBuiltIn() || slot.rows.stream().noneMatch(SequenceAssetWatch::listsFromAssets)) {
                watched.remove(slot);
                continue;
            }
            Watched before = watched.get(slot);
            ESObject body = bodyOf(slot, before);
            List<Object> read = read(slot, body);
            if (before != null && !read.equals(before.read())) {
                changed |= SequenceMaterialRows.syncSlot(slot) | SequenceControlRigs.syncSlot(slot);
                // what listing them loaded is known now
                body = bodyOf(slot, before);
                read = read(slot, body);
            }
            watched.put(slot, new Watched(slot.prefab, body, read));
        }
        return changed;
    }

    private static boolean listsFromAssets(Row row) {
        return SequenceMaterialRows.isTrack(row) || row.type == SequenceRowTypes.CONTROL_RIG;
    }

    /**
     * The library's prefab as it holds it now; a built-in's made once, as code makes it anew on every ask and never
     * makes it otherwise.
     */
    @Nullable
    private static ESObject bodyOf(Slot slot, @Nullable Watched before) {
        ResourceLocation id = slot.prefab.isEmpty() ? null : ResourceLocation.tryParse(slot.prefab);
        if (id == null) {
            return null;
        }
        if (Prefabs.has(id)) {
            return before != null && before.prefab().equals(slot.prefab)
                    ? before.body()
                    : SequenceProperties.bodyOf(slot);
        }
        return ESAssets.installed(true).getKnown(ESAssetKinds.PREFAB, slot.prefab);
    }

    private static List<Object> read(Slot slot, @Nullable ESObject body) {
        List<Object> read = new ArrayList<>();
        read.add(slot.prefab);
        read.add(body);
        for (Row row : slot.rows) {
            if (SequenceMaterialRows.isTrack(row)) {
                SequenceMaterialRows.readFrom(row, body, read);
            } else if (row.type == SequenceRowTypes.CONTROL_RIG) {
                SequenceControlRigs.readFrom(row, body, read);
            }
        }
        return read;
    }
}
