package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;

import java.util.List;
import java.util.function.Supplier;

/**
 * <b>A list of effects, each picked from the library</b> — an effect's overflow effects (Unreal's
 * {@code OverflowEffects}, a {@code TArray<TSubclassOf<UGameplayEffect>>}, each entry a class picker), and the ones an
 * Additional Effects component brings on application and on removal. ⚠️ Those two are plain lists here, where Unreal
 * 5.8's are richer — on application a {@code FConditionalGameplayEffect} each, with its own required source tags, and
 * on removal three lists by how the effect ended ({@code AdditionalEffectsGameplayEffectComponent.h:47-64}): the
 * runtime's record has not got them yet (doc 33 §32, the third batch).
 *
 * <p>⚠️ They were one text box of {@code ;}-separated references, which an author had to spell right with nothing to
 * pick from and nothing to say when they had not — the same defect doc 33 §24.1 took out of every other reference row.
 */
final class EffectRefList {

    private EffectRefList() {
    }

    /**
     * @param refs    the list being edited — read each time, as an array row hands over the live owner
     * @param changed told after every edit, so the owner writes itself back
     * @param addId   what the + button is called, for whoever has to find it
     */
    static ArrayConfiguratorGroup<String> of(String nameKey, String tipKey, Supplier<List<String>> refs,
                                             Runnable changed, String addId) {
        // open, as the ability's additional costs are: it is drawn only where it means something (under a stacking type,
        // under the Additional Effects kind), so folding it as well is a second click for nothing
        ArrayConfiguratorGroup<String> list = new ArrayConfiguratorGroup<>(nameKey, false, refs,
                (getter, setter) -> AssetPickers.row("", ESAssetKinds.EFFECT, getter, setter), true);
        list.setTips(tipKey);
        list.setAddDefault(() -> "");
        list.setCanAdd(true);
        list.setCanRemove(true);
        list.setCanReorder(true);
        // ⚠️ Written back: the list re-reads its source, so a row it added or a pick in one that never reached the
        // owner's list was gone the frame after
        list.setOnUpdate(edited -> {
            List<String> held = refs.get();
            held.clear();
            held.addAll(edited);
            changed.run();
        });
        list.addButton.setId(addId);
        return list;
    }

    /** The references worth saving — a row added and never filled is not an effect. The rest go out as they are. */
    static List<String> filled(List<String> refs) {
        return refs.stream().filter(ref -> ref != null && !ref.isBlank()).toList();
    }
}
