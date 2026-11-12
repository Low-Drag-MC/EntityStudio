package com.lowdragmc.entitystudio.runtime.event;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where a script finds what it listens to</b> — the {@link ESEvent.Locator}s the events share.
 *
 * <p>A script is a component on one object of one tree, so "the capsule of this actor" is one of three
 * questions here: a component on the script's own object (or on the object of that name), every one in its
 * tree, or the entity the tree rides.
 */
public final class ESEventLocators {

    /** What most answers depend on: the tree's shape, the entity it rides and that entity's other mounts. */
    public record TreeMemo(int treeShape, @Nullable Entity host, int hostShape) {}

    private ESEventLocators() {}

    public static TreeMemo treeMemo(ESObject listener) {
        PrefabInstance tree = listener.tree();
        Entity host = tree == null ? null : tree.host();
        ESEntityRuntime runtime = host == null ? null : ESEntityRuntime.of(host);
        return new TreeMemo(listener.root().structureEpoch(), host, runtime == null ? 0 : runtime.shapeEpoch());
    }

    /**
     * Components of {@code type} on the listener's own object — or, named, on every object of its tree that
     * has that name. Unreal's component-bound event names one component of its own actor.
     */
    public static <C> ESEvent.Locator<C> onObject(Class<C> type) {
        return new ESEvent.Locator<>() {
            @Override
            public void locate(ESObject listener, String objectName, List<C> into) {
                if (objectName == null || objectName.isEmpty()) {
                    collect(listener, type, into);
                    return;
                }
                listener.root().forEachInSubtree(object -> {
                    if (objectName.equals(object.name())) {
                        collect(object, type, into);
                    }
                });
            }

            @Override
            public Object memo(ESObject listener) {
                return treeMemo(listener);
            }

            @Override
            public boolean takesObjectName() {
                return true;
            }

            @Override
            public Component describe() {
                return Component.translatable("es.event.locator.on_object");
            }
        };
    }

    /**
     * Every component of {@code type} in the listener's tree — or only those on objects of that name.
     * What "any volume of this prefab" is.
     */
    public static <C> ESEvent.Locator<C> inTree(Class<C> type) {
        return new ESEvent.Locator<>() {
            @Override
            public void locate(ESObject listener, String objectName, List<C> into) {
                boolean named = objectName != null && !objectName.isEmpty();
                listener.root().forEachInSubtree(object -> {
                    if (!named || objectName.equals(object.name())) {
                        collect(object, type, into);
                    }
                });
            }

            @Override
            public Object memo(ESObject listener) {
                return treeMemo(listener);
            }

            @Override
            public boolean takesObjectName() {
                return true;
            }

            @Override
            public Component describe() {
                return Component.translatable("es.event.locator.in_tree");
            }
        };
    }

    /**
     * The entity the listener's tree rides — Unreal's actor events are the actor's, whichever of its
     * components or mounts it came through.
     */
    public static ESEvent.Locator<Entity> hostEntity() {
        return single(
                listener -> {
                    PrefabInstance tree = listener.tree();
                    return tree == null ? null : tree.host();
                },
                "es.event.locator.host_entity");
    }

    /**
     * One source, found by {@code find} — null for none — and looked for again when the tree or its entity
     * changes.
     *
     * @param describeKey where it looks, for the event's documentation — a translation key
     */
    public static <S> ESEvent.Locator<S> single(Function<ESObject, S> find, String describeKey) {
        return new ESEvent.Locator<>() {
            @Override
            public void locate(ESObject listener, String objectName, List<S> into) {
                S found = find.apply(listener);
                if (found != null) {
                    into.add(found);
                }
            }

            @Override
            public Object memo(ESObject listener) {
                return treeMemo(listener);
            }

            @Override
            public Component describe() {
                return Component.translatable(describeKey);
            }
        };
    }

    private static <C> void collect(ESObject object, Class<C> type, List<C> into) {
        for (var component : object.components()) {
            if (type.isInstance(component)) {
                into.add(type.cast(component));
            }
        }
    }
}
