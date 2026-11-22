package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The rows that put a sequence's preview into a scene (doc 69 §31): which scene, the object it is laid out from, and —
 * for each role — the object that plays it. Objects are listed from the scene's file, searched by what the scene's
 * outline calls them.
 */
final class SequencePreviewSceneRows {

    private SequencePreviewSceneRows() {}

    /** Searched as a prefab is, a scene file dropped on it from the asset browser, and cleared with its button. */
    static Configurator scene(SequenceEditorView view, SequenceDocument document) {
        Configurator row = AssetPickers.row(
                "es.sequence.preview_scene",
                ESAssetKinds.SCENE,
                () -> document.previewScene().scene(),
                value -> view.edit("es.sequence.edit.preview_scene", () -> document.setPreviewScene(value)));
        row.setId("es_sequence_preview_scene");
        row.setTips(Component.translatable("es.sequence.preview_scene.tips"));
        Button clear = new Button();
        clear.setText("es.sequence.preview_scene.clear")
                .setOnClick(e -> view.edit("es.sequence.edit.preview_scene", () -> document.setPreviewScene("")))
                .setId("es_sequence_preview_scene_clear");
        clear.layout(l -> l.flexShrink(0));
        // on the row: an inactive element is not ticked, so the button would never turn itself back on
        row.addEventListener(
                UIEvents.TICK, e -> clear.setActive(!document.previewScene().isNone()));
        clear.setActive(!document.previewScene().isNone());
        row.inlineContainer.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
        if (row instanceof SearchComponentConfigurator<?> search) {
            search.searchComponent.layout(l -> l.flexGrow(1).flexShrink(1).minWidth(0));
        }
        row.addInlineChild(clear);
        return row;
    }

    /** One of the scene's anchors; none for in front of the camera, as outside a scene. */
    static Configurator origin(SequenceEditorView view, SequenceDocument document) {
        Configurator row = objects(
                "es.sequence.preview_origin",
                "es.sequence.preview_origin.none",
                () -> document.previewScene().sceneId(),
                SequenceSceneObjects.Entry::anchor,
                () -> document.previewScene().origin(),
                object -> view.edit("es.sequence.edit.preview_origin", () -> document.setPreviewOrigin(object)));
        row.setId("es_sequence_preview_origin");
        row.setTips(Component.translatable("es.sequence.preview_origin.tips"));
        return row;
    }

    /** One of the scene's bodies, an object kept for later among them; none for the role's stand-in. */
    static Configurator role(SequenceDocument document, SequenceDocument.Slot slot, Consumer<@Nullable UUID> set) {
        Configurator row = objects(
                "es.sequence.slot.scene_object",
                "es.sequence.slot.scene_object.none",
                () -> document.previewScene().sceneId(),
                entry -> !entry.anchor(),
                () -> document.sceneObject(slot),
                set);
        row.setId("es_sequence_slot_scene_object");
        row.setTips(Component.translatable("es.sequence.slot.scene_object.tips"));
        return row;
    }

    /** A pick by the object's id as a string; the empty string for none, listed first. */
    private static SearchComponentConfigurator<String> objects(
            String name,
            String noneKey,
            Supplier<@Nullable ResourceLocation> scene,
            Predicate<SequenceSceneObjects.Entry> listed,
            Supplier<@Nullable UUID> getter,
            Consumer<@Nullable UUID> setter) {
        return new SearchComponentConfigurator<>(
                name,
                () -> {
                    UUID now = getter.get();
                    return now == null ? "" : now.toString();
                },
                picked -> {
                    UUID object = parse(picked);
                    if (!Objects.equals(object, getter.get())) {
                        setter.accept(object);
                    }
                },
                "",
                true,
                (word, found) -> {
                    String search = word.toLowerCase(Locale.ROOT);
                    if (I18n.get(noneKey).toLowerCase(Locale.ROOT).contains(search)) {
                        found.accept("");
                    }
                    for (SequenceSceneObjects.Entry entry : SequenceSceneObjects.of(scene.get())) {
                        if (Thread.currentThread().isInterrupted()) {
                            return;
                        }
                        if (listed.test(entry)
                                && labelOf(entry).toLowerCase(Locale.ROOT).contains(search)) {
                            found.accept(entry.id().toString());
                        }
                    }
                },
                id -> text(scene.get(), id, noneKey),
                UIElementProvider.text(id -> Component.literal(text(scene.get(), id, noneKey))));
    }

    private static String text(@Nullable ResourceLocation scene, @Nullable String id, String noneKey) {
        UUID object = parse(id);
        if (object == null) {
            return I18n.get(noneKey);
        }
        SequenceSceneObjects.Entry entry = SequenceSceneObjects.find(scene, object);
        return entry == null ? I18n.get("es.sequence.scene_object.missing") : labelOf(entry);
    }

    private static String labelOf(SequenceSceneObjects.Entry entry) {
        return entry.later() ? I18n.get("es.sequence.scene_object.later", entry.label()) : entry.label();
    }

    @Nullable
    private static UUID parse(@Nullable String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
