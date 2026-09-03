package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The inspector row a component asks for when one of its fields is a reference to a library asset.
 *
 * <p>Same inversion as {@link PrefabAssets}: the picker (preview thumbnail, selector dialog,
 * drag-and-drop from the resource panel) is an editor affordance built on the editor's resource
 * types, and a renderer component has no business importing it just to describe its own field.
 * Without an editor installed the field degrades to a plain text box — still editable, still
 * serialized identically.
 */
public final class InspectorFields {

    /** Which library a reference field points into. */
    public enum AssetKind {
        MESH, MATERIAL, CLIP, SKELETON, BLUEPRINT, BLEND_SPACE,
        /** An input action — see {@code InputActionResource}. */
        INPUT_ACTION,
        /** A set of key bindings — see {@code InputContextResource}. */
        INPUT_CONTEXT,
        /** A prefab script graph — see {@code ScriptResource}. */
        SCRIPT,
        /** A montage (doc 24 §4.1) — see {@code MontageResource}. */
        MONTAGE
    }

    public interface Factory {
        Configurator assetRef(String name, AssetKind kind, Supplier<String> getter, Consumer<String> setter);

        /**
         * A reference to another object of the same prefab, set by dragging a Hierarchy row.
         *
         * @param root supplies the tree the reference resolves against — the object's own root
         */
        Configurator objectRef(String name, Supplier<ESObjectRef> getter,
                               Consumer<ESObject> setter, Supplier<ESObject> root);
    }

    /** No editor installed: enough to see what a reference points at, not to change it. */
    private static final Factory PLAIN = new Factory() {
        @Override
        public Configurator assetRef(String name, AssetKind kind,
                                     Supplier<String> getter, Consumer<String> setter) {
            return new StringConfigurator(name, getter, setter, "", true);
        }

        @Override
        public Configurator objectRef(String name, Supplier<ESObjectRef> getter,
                                      Consumer<ESObject> setter, Supplier<ESObject> root) {
            return new StringConfigurator(name, () -> {
                ESObject target = getter.get().resolve(root.get());
                return target == null ? "" : target.name();
            }, value -> {
            }, "", false);
        }
    };

    private static Factory factory = PLAIN;

    private InspectorFields() {
    }

    public static void install(Factory newFactory) {
        factory = newFactory == null ? PLAIN : newFactory;
    }

    public static Configurator assetRef(String name, AssetKind kind,
                                        Supplier<String> getter, Consumer<String> setter) {
        return factory.assetRef(name, kind, getter, setter);
    }

    public static Configurator objectRef(String name, Supplier<ESObjectRef> getter,
                                         Consumer<ESObject> setter, Supplier<ESObject> root) {
        return factory.objectRef(name, getter, setter, root);
    }
}
