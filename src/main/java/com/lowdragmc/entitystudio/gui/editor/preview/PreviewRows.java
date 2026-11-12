package com.lowdragmc.entitystudio.gui.editor.preview;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The row every animation editor's Basic Settings puts up for its {@link PreviewSubject}.
 *
 * <p>⚠️ <b>One row, because it is one value.</b> This used to be two — "Preview Model" (an asset
 * picker) and "Preview Prefab" (a dropdown) — each clearing the other, which is one tagged union
 * drawn as two controls. The constraint behind that is real: a Source Model is a browsable resource
 * and has an asset picker, while a prefab is not (design doc 17 §3.1 deleted {@code PrefabResource}
 * and made a prefab a {@code ResourceLocation}). Now the kind is picked first and the control under
 * it follows.
 *
 * <p>⚠️ <b>The default is None</b>, not "guess a Source Model". A preview that falls back to whatever
 * it can find looks like it is working while showing something nobody chose; empty says what it is.
 */
public final class PreviewRows {

    private PreviewRows() {}

    /**
     * <b>What this asset is previewed on</b>: a kind, and the reference that kind needs.
     *
     * @param label the group's own label — the editors all pass {@code es.preview.subject}
     */
    public static Configurator subjectRow(
            String label, Supplier<PreviewSubject> current, Consumer<PreviewSubject> choose) {
        // ⚠️⚠️⚠️ The kind lives on the SELECTOR, not in the value. PreviewSubject's constructor
        // collapses a kind with no reference to NONE, so a control that re-reads the kind from the
        // value can never show a half-made choice: picking "Source Model" writes NONE straight back
        // and the sub-picker never appears. ConfiguratorSelectorConfigurator keeps the choice in the
        // control — and ⚠️ forceUpdate = false is part of that: with it on, the selector re-reads the
        // supplier every tick and snaps back to NONE the instant a kind is picked.
        return new ConfiguratorSelectorConfigurator<>(
                label,
                () -> current.get().kind(),
                // ⚠️ Switching the kind CLEARS the subject rather than carrying the old reference
                // across: a Source Model reference is not a prefab id, and a row still showing the old
                // model while saying "Prefab" would be the row and the viewport disagreeing.
                kind -> choose.accept(PreviewSubject.NONE),
                PreviewSubject.Kind.NONE,
                false,
                List.of(PreviewSubject.Kind.values()),
                PreviewRows::kindName,
                (kind, container) -> {
                    switch (kind) {
                        case SOURCE_MODEL ->
                            container.addConfigurator(new AssetRefConfigurator<>(
                                    "es.preview.subject.source",
                                    () -> current.get().sourceRef(),
                                    ref -> choose.accept(PreviewSubject.source(ref)),
                                    SourceModelResource.INSTANCE,
                                    SourceModel.class,
                                    // ⚠️ Asked of the resource rather than written here, so it is the icon
                                    // the Resources panel gives it. It was Icons.MESH, and a Source Model
                                    // is not a mesh — it is the imported file, which on a character is a
                                    // dozen meshes, a skeleton and a material manifest.
                                    name -> SourceModelResource.INSTANCE.getIcon()));
                        case PREFAB ->
                            container.addConfigurator(prefabRow(
                                    "es.preview.subject.prefab",
                                    () -> current.get().prefabId(),
                                    id -> choose.accept(PreviewSubject.prefab(id))));
                        default -> {
                            // nothing to reference
                        }
                    }
                });
    }

    private static String kindName(PreviewSubject.Kind kind) {
        return I18n.get("es.preview.subject.kind." + kind.name().toLowerCase(Locale.ROOT));
    }

    /**
     * The skeleton an asset is authored for, which is a <b>separate question</b> from what stands in
     * the viewport and stays one — Unreal's {@code UAnimBlueprint::TargetSkeleton}.
     *
     * <p>⚠️ Not a duplicate of the subject row. A Source Model's own rig lives in {@code cache/} and
     * cannot be written, so per-bone tables (blend profiles, masks) are authored on a <b>copy</b> of
     * it — and without this row there is no way to tell an asset about the copy: masks added to it
     * are invisible in the preview and missing from every blend profile dropdown. Blank means the
     * subject's own rig.
     */
    public static Configurator skeletonRow(String label, Supplier<String> current, Consumer<String> choose) {
        var row = new AssetRefConfigurator<>(
                label,
                current,
                choose,
                SkeletonResource.INSTANCE,
                Skeleton.class,
                name -> SkeletonResource.INSTANCE.getIcon());
        row.setTips(label + ".tip");
        return row;
    }

    /**
     * A prefab chooser: every prefab installed <b>that has a rig to pose</b>. One with no pose source
     * (a camera rig, a collider fixture) is left out — Unreal's preview-mesh picker likewise offers
     * only meshes with a skeleton, because the alternative is an empty viewport with no explanation.
     * On this project that is 15 of 39.
     *
     * <p>⚠️⚠️⚠️ <b>The list is built once, here, on the UI thread; the search only filters strings.</b>
     * Deciding whether a prefab qualifies parses the file ({@code PrefabLoader.Cache}, which at least
     * caches per file version) and walks its tree, and {@code SearchComponent} runs its query
     * <b>off-thread</b> — so doing it there would put a worker into a shared {@code ESObject}
     * template on every keystroke, for an answer that only changes when a file does. The price is
     * that a prefab saved while this panel is open shows up when the row is next built.
     */
    public static Configurator prefabRow(String label, Supplier<String> current, Consumer<String> choose) {
        List<String> candidates = new ArrayList<>();
        for (ResourceLocation id : PrefabLoader.list()) {
            if (!PreviewRig.skeletonRefOf(PreviewSubject.prefab(id.toString())).isEmpty()) {
                candidates.add(id.toString());
            }
        }
        String now = current.get();
        if (!now.isEmpty() && !candidates.contains(now)) {
            candidates.add(now); // a prefab that is gone still shows what was chosen, not a blank
        }
        return new SearchComponentConfigurator<>(
                label,
                current,
                id -> choose.accept(id == null ? "" : id),
                "",
                true,
                (word, handler) -> {
                    String search = word.toLowerCase(Locale.ROOT);
                    for (String id : candidates) {
                        if (Thread.currentThread().isInterrupted()) {
                            return; // the search runs off-thread and is cancelled when the query moves on
                        }
                        if (id.toLowerCase(Locale.ROOT).contains(search)) {
                            handler.accept(id);
                        }
                    }
                },
                id -> id,
                UIElementProvider.text(
                        id -> Component.literal(id == null || id.isEmpty() ? I18n.get("es.preview.prefab.none") : id)));
    }
}
