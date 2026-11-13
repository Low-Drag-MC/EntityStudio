package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.ActorClassFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.AliveFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.AllegianceFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.AoeSelection;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.LineOfSightFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.SortByAngle;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.SortByDistance;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.SourceActorSelection;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.TagFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.TraceSelection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The kinds of targeting task there are — Unreal's {@code UTargetingTask} subclasses, as a registry, so Java can add
 * one and see it in the preset editor's add menu. The same shape {@code AttackActionTypes} has.
 *
 * <p>Unreal's own five are registered here: {@code AOE}, {@code Trace}, {@code Source Actor}, {@code Actor Class},
 * {@code Sort By Distance}; and ours: {@code Tag}, {@code Allegiance}, {@code Alive}, {@code Line Of Sight},
 * {@code Sort By Angle}, which Unreal leaves to a Blueprint {@code Simple} task. They are registered selections, then
 * filters, then sorts, which is the order the add menu lists them in.
 */
public final class TargetingTaskTypes {

    /** One kind: its id, how to make one, and its name in the add menu. */
    public record Type<T extends TargetingTask>(String id, Supplier<T> factory) {

        public Type {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(factory, "factory");
        }

        public T create() {
            return factory.get();
        }

        public String langKey() {
            return "es.targeting_task." + id.replace(':', '.');
        }

        public Component displayName() {
            return Component.translatableWithFallback(langKey(), id);
        }
    }

    private static final Map<String, Type<?>> BY_ID = new ConcurrentHashMap<>();
    private static final List<Type<?>> ORDERED = new CopyOnWriteArrayList<>();

    public static final Type<AoeSelection> AOE = register("es:aoe", AoeSelection::new);
    public static final Type<TraceSelection> TRACE = register("es:trace", TraceSelection::new);
    public static final Type<SourceActorSelection> SOURCE_ACTOR =
            register("es:source_actor", SourceActorSelection::new);
    public static final Type<ActorClassFilter> ACTOR_CLASS = register("es:actor_class", ActorClassFilter::new);
    public static final Type<TagFilter> TAG = register("es:tag", TagFilter::new);
    public static final Type<AllegianceFilter> ALLEGIANCE = register("es:allegiance", AllegianceFilter::new);
    public static final Type<AliveFilter> ALIVE = register("es:alive", AliveFilter::new);
    public static final Type<LineOfSightFilter> LINE_OF_SIGHT = register("es:line_of_sight", LineOfSightFilter::new);
    public static final Type<SortByDistance> SORT_BY_DISTANCE = register("es:sort_by_distance", SortByDistance::new);
    public static final Type<SortByAngle> SORT_BY_ANGLE = register("es:sort_by_angle", SortByAngle::new);

    private TargetingTaskTypes() {}

    /**
     * Registers a kind. The id is {@code namespace:path}; registering the same id twice with the same class
     * answers the first registration, and with a different one refuses — a preset saved with one would
     * load as the other.
     */
    public static <T extends TargetingTask> Type<T> register(String id, Supplier<T> factory) {
        Type<T> type = new Type<>(id, factory);
        if (id.indexOf(':') <= 0) {
            throw new IllegalArgumentException("a targeting task id is namespace:path, got '" + id + "'");
        }
        Type<?> existing = BY_ID.putIfAbsent(id, type);
        if (existing == null) {
            ORDERED.add(type);
            return type;
        }
        Class<?> theirs = existing.create().getClass();
        Class<?> ours = factory.get().getClass();
        if (theirs != ours) {
            throw new IllegalStateException("the targeting task id '" + id + "' is " + theirs.getName()
                    + "'s already, not " + ours.getName() + "'s");
        }
        @SuppressWarnings("unchecked")
        Type<T> same = (Type<T>) existing;
        return same;
    }

    @Nullable
    public static Type<?> byId(String id) {
        return BY_ID.get(id);
    }

    public static List<Type<?>> all() {
        return Collections.unmodifiableList(ORDERED);
    }

    static TargetingTask load(String id, CompoundTag data) {
        Type<?> type = BY_ID.get(id);
        TargetingTask task = type == null ? new Unknown(id) : type.create();
        task.load(data);
        return task;
    }

    /** A kind this build has not got — kept as it was saved, and said once when it is asked to run. */
    static final class Unknown extends TargetingTask {

        private final Type<Unknown> type;
        private CompoundTag data = new CompoundTag();

        Unknown(String id) {
            this.type = new Type<>(id, () -> new Unknown(id));
        }

        @Override
        public Type<?> type() {
            return type;
        }

        @Override
        public void execute(TargetingRequest request) {
            WarnOnce.warn(
                    "targeting-task-unknown-" + type.id(),
                    "[es] a targeting preset has a task of the kind '{}', which nothing registered here — "
                            + "it was skipped",
                    type.id());
        }

        @Override
        public CompoundTag save() {
            return data.copy();
        }

        @Override
        public void load(@Nullable CompoundTag tag) {
            data = tag == null ? new CompoundTag() : tag.copy();
        }
    }
}
