package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The inspector row a component asks for when one of its fields is a reference — to a library asset,
 * to another object of the prefab, to one of that object's components.
 *
 * <p>Same inversion as {@link PrefabAssets}: the picker (preview thumbnail, selector dialog,
 * drag-and-drop from the resource panel or the Hierarchy) is an editor affordance built on the
 * editor's types, and a renderer component has no business importing it just to describe its own
 * field. Without an editor installed the field degrades to a plain text box — still editable, still
 * serialized identically.
 *
 * <p>Which library an asset reference browses is an {@link ESAssetKind}, an open registry rather
 * than an enum here (it used to be), so an add-on's resource type gets the same row.
 */
public final class InspectorFields {

    public interface Factory {
        Configurator assetRef(String name, ESAssetKind kind, Supplier<String> getter, Consumer<String> setter);

        /**
         * A reference to another object of the same prefab, set by dragging a Hierarchy row.
         *
         * @param root supplies the tree the reference resolves against — the object's own root
         */
        Configurator objectRef(String name, Supplier<ESObjectRef> getter,
                               Consumer<ESObject> setter, Supplier<ESObject> root);

        /** A reference to a component of an object of the same prefab, set by dragging its bar out of the Inspector. */
        Configurator componentRef(String name, Supplier<ESComponentRef> getter,
                                  Consumer<ESComponent> setter, Supplier<ESObject> root);
    }

    /** No editor installed: enough to see what a reference points at, not to change it. */
    private static final Factory PLAIN = new Factory() {
        @Override
        public Configurator assetRef(String name, ESAssetKind kind,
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

        @Override
        public Configurator componentRef(String name, Supplier<ESComponentRef> getter,
                                         Consumer<ESComponent> setter, Supplier<ESObject> root) {
            return new StringConfigurator(name, () -> {
                ESComponentRef ref = getter.get();
                ESComponent target = ref.resolve(root.get());
                return target == null ? "" : (target.owner() == null ? "?" : target.owner().name()) + "." + ref.describe();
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

    public static Configurator assetRef(String name, ESAssetKind kind,
                                        Supplier<String> getter, Consumer<String> setter) {
        return factory.assetRef(name, kind, getter, setter);
    }

    public static Configurator objectRef(String name, Supplier<ESObjectRef> getter,
                                         Consumer<ESObject> setter, Supplier<ESObject> root) {
        return factory.objectRef(name, getter, setter, root);
    }

    public static Configurator componentRef(String name, Supplier<ESComponentRef> getter,
                                            Consumer<ESComponent> setter, Supplier<ESObject> root) {
        return factory.componentRef(name, getter, setter, root);
    }
}
