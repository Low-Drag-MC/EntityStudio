package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * The inspector row a component asks for when one of its fields is a reference — to a library asset,
 * to another object of the prefab, to one of that object's components.
 *
 * <p>Same inversion as {@link ESAssets}: the picker (preview, selector dialog, drag-and-drop from the resource panel or
 * the Hierarchy) is built on the editor's types, and a component should not import them to describe its own field.
 * Without an editor installed the row degrades to a plain text box, serialized identically.
 *
 * <p>Which library an asset reference browses is an {@link ESAssetKind}, an open registry rather than an enum, so an
 * add-on's resource type gets the same row.
 */
public final class InspectorFields {

    public interface Factory {
        Configurator assetRef(String name, ESAssetKind<?> kind, Supplier<String> getter, Consumer<String> setter);

        /** What {@link #assetRef}'s row shows for {@code ref}: the asset's name. Without an editor, the reference. */
        default String assetName(ESAssetKind<?> kind, String ref) {
            return ref;
        }

        /**
         * A skinned renderer's cloth: a cloth reference that offers only the cloths made for the renderer's mesh
         * ({@code meshRef}, read when the picker opens), and a new one for it. Without an editor, a plain reference.
         */
        default Configurator clothRef(
                String name, Supplier<String> meshRef, Supplier<String> getter, Consumer<String> setter) {
            return assetRef(name, ESAssetKinds.CLOTH, getter, setter);
        }

        /**
         * A reference to another object of the same prefab, set by dragging a Hierarchy row.
         *
         * @param root supplies the tree the reference resolves against — the object's own root
         */
        Configurator objectRef(
                String name, Supplier<ESObjectRef> getter, Consumer<ESObject> setter, Supplier<ESObject> root);

        /** A reference to a component of an object of the same prefab, set by dragging its bar out of the Inspector. */
        Configurator componentRef(
                String name, Supplier<ESComponentRef> getter, Consumer<ESComponent> setter, Supplier<ESObject> root);

        /** The same, taking only a component of one of {@code types}: one of another class dropped on it is refused. */
        default Configurator componentRef(
                String name,
                List<Class<? extends ESComponent>> types,
                Supplier<ESComponentRef> getter,
                Consumer<ESComponent> setter,
                Supplier<ESObject> root) {
            return componentRef(
                    name,
                    getter,
                    component -> {
                        if (component == null || takes(types, component)) {
                            setter.accept(component);
                        }
                    },
                    root);
        }

        /**
         * One gameplay tag by name, the picker over the registered tags. The value is the name, which is what a pin
         * holds; a component field of type {@code GameplayTag} gets the same picker through its accessor.
         */
        default Configurator gameplayTag(String name, Supplier<String> getter, Consumer<String> setter) {
            return PLAIN.gameplayTag(name, getter, setter);
        }

        /** A set of tags in their text form — comma-separated names. */
        default Configurator tagContainer(String name, Supplier<String> getter, Consumer<String> setter) {
            return PLAIN.tagContainer(name, getter, setter);
        }

        /** A tag query in its text form, validated as it is typed. */
        default Configurator tagQuery(String name, Supplier<String> getter, Consumer<String> setter) {
            return PLAIN.tagQuery(name, getter, setter);
        }

        /**
         * A prefab picked as a class, what a spawning node spawns (Unreal's class pin): the built-ins and the library's
         * prefabs whose template {@code accepts} (Unreal's {@code TSubclassOf}).
         */
        default Configurator prefabClass(
                String name, Predicate<ESObject> accepts, Supplier<String> getter, Consumer<String> setter) {
            return assetRef(name, ESAssetKinds.PREFAB, getter, setter);
        }

        /**
         * An element of a rig, picked from the rig's own elements as they stand ({@code hierarchy}, null while there
         * is no rig to pick from) among those {@code accepts}. Without an editor, the element as text, not to be
         * changed.
         */
        default Configurator rigElement(
                String name,
                Supplier<RigElementKey> getter,
                Consumer<RigElementKey> setter,
                Supplier<@Nullable RigHierarchy> hierarchy,
                Predicate<RigElement> accepts) {
            return PLAIN.rigElement(name, getter, setter, hierarchy, accepts);
        }

        /**
         * What the effect a row names reads (es-builtin-res sheet), under the row: each parameter, what it is,
         * what it is worth
         * unset; a button putting a number under one into {@code given}; each of {@code given} the effect does not
         * read, said so. Null without an editor — the library to look the effect up in is the editor's.
         *
         * @param effectRef the effect, as the row holds it
         * @param given     the tags the row passes numbers under
         * @param add       puts a number under a tag into the row
         */
        @Nullable
        default Configurator effectParameters(
                Supplier<String> effectRef, Supplier<List<GameplayTag>> given, Consumer<GameplayTag> add) {
            return null;
        }
    }

    /** No editor installed: text rows; an object or component reference can be seen but not changed. */
    private static final Factory PLAIN = new Factory() {
        @Override
        public Configurator assetRef(
                String name, ESAssetKind<?> kind, Supplier<String> getter, Consumer<String> setter) {
            return new StringConfigurator(name, getter, setter, "", true);
        }

        @Override
        public Configurator objectRef(
                String name, Supplier<ESObjectRef> getter, Consumer<ESObject> setter, Supplier<ESObject> root) {
            return new StringConfigurator(
                    name,
                    () -> {
                        ESObject target = getter.get().resolve(root.get());
                        return target == null ? "" : target.name();
                    },
                    value -> {},
                    "",
                    false);
        }

        @Override
        public Configurator componentRef(
                String name, Supplier<ESComponentRef> getter, Consumer<ESComponent> setter, Supplier<ESObject> root) {
            return new StringConfigurator(
                    name,
                    () -> {
                        ESComponentRef ref = getter.get();
                        ESComponent target = ref.resolve(root.get());
                        return target == null
                                ? ""
                                : (target.owner() == null ? "?" : target.owner().name()) + "."
                                        + ESComponentRef.describe(target);
                    },
                    value -> {},
                    "",
                    false);
        }

        // the tag rows without an editor: text, kept well-formed so a malformed one cannot be written into the field
        @Override
        public Configurator gameplayTag(String name, Supplier<String> getter, Consumer<String> setter) {
            StringConfigurator row = new StringConfigurator(name, getter, setter, "", false);
            row.setTextValidator(GameplayTag::isWellFormed);
            return row;
        }

        @Override
        public Configurator tagContainer(String name, Supplier<String> getter, Consumer<String> setter) {
            return new StringConfigurator(
                    name,
                    getter,
                    text -> setter.accept(GameplayTagContainer.parse(text).write()),
                    "",
                    false);
        }

        @Override
        public Configurator tagQuery(String name, Supplier<String> getter, Consumer<String> setter) {
            StringConfigurator row = new StringConfigurator(name, getter, setter, "", false);
            row.setTextValidator(text -> GameplayTagQuery.problemWith(text) == null);
            return row;
        }

        @Override
        public Configurator rigElement(
                String name,
                Supplier<RigElementKey> getter,
                Consumer<RigElementKey> setter,
                Supplier<@Nullable RigHierarchy> hierarchy,
                Predicate<RigElement> accepts) {
            return new StringConfigurator(
                    name,
                    () -> {
                        RigElementKey key = getter.get();
                        return key == null || !key.isValid() ? "" : key.toString();
                    },
                    value -> {},
                    "",
                    false);
        }
    };

    private static Factory factory = PLAIN;

    private InspectorFields() {}

    public static void install(Factory newFactory) {
        factory = newFactory == null ? PLAIN : newFactory;
    }

    public static Configurator assetRef(
            String name, ESAssetKind<?> kind, Supplier<String> getter, Consumer<String> setter) {
        return factory.assetRef(name, kind, getter, setter);
    }

    /** See {@link Factory#assetName}. */
    public static String assetName(ESAssetKind<?> kind, String ref) {
        return factory.assetName(kind, ref);
    }

    /** A skinned renderer's cloth: see {@link Factory#clothRef}. */
    public static Configurator clothRef(
            String name, Supplier<String> meshRef, Supplier<String> getter, Consumer<String> setter) {
        return factory.clothRef(name, meshRef, getter, setter);
    }

    public static Configurator objectRef(
            String name, Supplier<ESObjectRef> getter, Consumer<ESObject> setter, Supplier<ESObject> root) {
        return factory.objectRef(name, getter, setter, root);
    }

    public static Configurator componentRef(
            String name, Supplier<ESComponentRef> getter, Consumer<ESComponent> setter, Supplier<ESObject> root) {
        return factory.componentRef(name, getter, setter, root);
    }

    public static Configurator componentRef(
            String name,
            List<Class<? extends ESComponent>> types,
            Supplier<ESComponentRef> getter,
            Consumer<ESComponent> setter,
            Supplier<ESObject> root) {
        return factory.componentRef(name, types, getter, setter, root);
    }

    /** Whether {@code component} is of one of {@code types}. */
    public static boolean takes(List<Class<? extends ESComponent>> types, ESComponent component) {
        for (Class<? extends ESComponent> type : types) {
            if (type.isInstance(component)) {
                return true;
            }
        }
        return false;
    }

    public static Configurator gameplayTag(String name, Supplier<String> getter, Consumer<String> setter) {
        return factory.gameplayTag(name, getter, setter);
    }

    public static Configurator tagContainer(String name, Supplier<String> getter, Consumer<String> setter) {
        return factory.tagContainer(name, getter, setter);
    }

    public static Configurator tagQuery(String name, Supplier<String> getter, Consumer<String> setter) {
        return factory.tagQuery(name, getter, setter);
    }

    public static Configurator prefabClass(
            String name, Predicate<ESObject> accepts, Supplier<String> getter, Consumer<String> setter) {
        return factory.prefabClass(name, accepts, getter, setter);
    }

    public static Configurator rigElement(
            String name,
            Supplier<RigElementKey> getter,
            Consumer<RigElementKey> setter,
            Supplier<@Nullable RigHierarchy> hierarchy,
            Predicate<RigElement> accepts) {
        return factory.rigElement(name, getter, setter, hierarchy, accepts);
    }

    /** See {@link Factory#effectParameters}; null without an editor. */
    @Nullable
    public static Configurator effectParameters(
            Supplier<String> effectRef, Supplier<List<GameplayTag>> given, Consumer<GameplayTag> add) {
        return factory.effectParameters(effectRef, given, add);
    }
}
