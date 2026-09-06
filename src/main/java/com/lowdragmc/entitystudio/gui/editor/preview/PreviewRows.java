package com.lowdragmc.entitystudio.gui.editor.preview;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The rows every animation editor's Basic Settings puts up for its {@link PreviewSubject}. */
public final class PreviewRows {

    private PreviewRows() {
    }

    /**
     * A prefab chooser: every prefab installed <b>that has a rig to pose</b>, and a blank that means
     * "not a prefab" — an author who wants the imported model back picks the Source Model row
     * instead, and either row clears the other because a subject is one thing. A prefab with no
     * pose source (a camera rig, a prop) is left out: Unreal's preview-mesh picker likewise offers
     * only meshes with a skeleton, because the alternative is an empty viewport with no explanation.
     */
    public static SelectorConfigurator<String> prefabRow(String label, Supplier<String> current, Consumer<String> choose) {
        List<String> ids = new ArrayList<>();
        ids.add("");
        for (ResourceLocation id : PrefabLoader.list()) {
            if (!PreviewRig.skeletonRefOf(PreviewSubject.prefab(id.toString())).isEmpty()) {
                ids.add(id.toString());
            }
        }
        String now = current.get();
        if (!now.isEmpty() && !ids.contains(now)) {
            ids.add(now);   // a prefab that is gone still shows what was chosen, rather than a blank
        }
        return new SelectorConfigurator<>(label, current, id -> choose.accept(id == null ? "" : id), "", false, ids,
                id -> id.isEmpty() ? I18n.get("es.preview.prefab.none") : id);
    }
}
