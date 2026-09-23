package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Every kind of {@link MovementSettings} anyone has declared.
 *
 * <p>Global and append-only, on the same terms as {@link MoveStateBlocks}: a settings type is a
 * static fact about a feature's shape. Registering twice under one id returns the first
 * registration rather than creating a second, so a class initialiser that runs twice cannot split
 * one bundle into two.
 */
public final class MovementSettingsTypes {

    private static final Map<String, MovementSettingsType<?>> BY_ID = new LinkedHashMap<>();
    private static final Map<Class<?>, MovementSettingsType<?>> BY_CLASS = new LinkedHashMap<>();
    private static final List<MovementSettingsType<?>> BY_INDEX = new ArrayList<>();
    private static final Set<String> BOOTSTRAPPED = new LinkedHashSet<>();

    private static List<MovementSettingsType<?>> sorted = List.of();

    private MovementSettingsTypes() {
    }

    /**
     * Registers a kind of settings bundle.
     *
     * <p>⭐ Its <b>parent</b> is worked out here, from the Java class hierarchy: the nearest
     * superclass of {@code javaClass} that is itself registered. That is what makes a subclass a
     * way to extend a bundle — see {@link MovementSettingsType}. It is reliable rather than
     * order-sensitive because Java initialises a superclass before any subclass: the parent's
     * {@code TYPE} field is registered before the child's static initialiser can run.
     *
     * @param javaClass the class {@code factory} makes. Checked, because a factory that made
     *                  something else would put an instance of the wrong class in a slot whose
     *                  type claims to know what is there
     */
    @SuppressWarnings("unchecked")
    public static synchronized <T extends MovementSettings> MovementSettingsType<T> register(
            String id, Class<T> javaClass, Supplier<T> factory) {
        MovementSettingsType<?> existing = BY_ID.get(id);
        if (existing != null) {
            return (MovementSettingsType<T>) existing;
        }
        T sample = factory.get();
        if (sample.getClass() != javaClass) {
            throw new IllegalStateException("movement settings type " + id + " says it makes "
                    + javaClass.getName() + " but its factory made a " + sample.getClass().getName());
        }
        MovementSettingsType<?> parent = null;
        for (Class<?> up = javaClass.getSuperclass(); up != null && parent == null;
             up = up.getSuperclass()) {
            parent = BY_CLASS.get(up);
        }
        MovementSettingsType<T> type = new MovementSettingsType<>(id, javaClass, factory,
                BY_INDEX.size(), parent);
        BY_ID.put(id, type);
        BY_CLASS.put(javaClass, type);
        BY_INDEX.add(type);
        List<MovementSettingsType<?>> resorted = new ArrayList<>(BY_INDEX);
        resorted.sort(Comparator.comparing(MovementSettingsType::id));
        sorted = List.copyOf(resorted);
        return type;
    }

    public static synchronized int count() {
        return BY_INDEX.size();
    }

    public static synchronized MovementSettingsType<?> byIndex(int index) {
        return BY_INDEX.get(index);
    }

    /**
     * The type registered for exactly this class, or null.
     *
     * <p>How a copy of a bundle is made in the bundle's <i>own</i> class: asking the slot's type
     * would make an instance of the base, and every field a subclass added would be dropped from
     * every tick's derived copy — silently, because the base fields would all still be there.
     */
    @Nullable
    public static synchronized MovementSettingsType<?> byClass(Class<?> javaClass) {
        return BY_CLASS.get(javaClass);
    }

    /**
     * Every type, ordered by id — the order anything addressing settings by position must use, for
     * the reason {@link MoveStateBlocks#sorted()} gives.
     */
    public static synchronized List<MovementSettingsType<?>> sorted() {
        return sorted;
    }

    /**
     * <b>Registers every built-in settings type before anything can need one.</b>
     *
     * <p>Unlike a state block, a missing settings type is not a wire hazard — settings do not
     * replicate. What it is instead is an Inspector that silently loses a group and a prefab that
     * silently loses its numbers: both depend on the type existing when the component is built, and
     * a type registers as a side effect of its class being loaded. Named rather than scanned, for
     * the reason {@code LayeredMoves.bootstrap} gives, and checked against the compiled classes by
     * {@code MovementSettingsBootstrapTest}.
     */
    public static synchronized void bootstrap() {
        touch(CharacterMovementSettings.TYPE);
        touch(StanceSettings.TYPE);
        touch(PlanarConstraintSettings.TYPE);
        touch(SwimmingSettings.TYPE);
        touch(FlightSettings.TYPE);
    }

    private static void touch(MovementSettingsType<?> type) {
        if (BY_ID.get(type.id()) != type) {
            throw new IllegalStateException("a movement settings type was built without "
                    + "registering: " + type.id());
        }
        BOOTSTRAPPED.add(type.id());
    }

    /** The ids {@link #bootstrap()} touched — what its test compares against the compiled classes. */
    public static synchronized Set<String> bootstrapped() {
        return Set.copyOf(BOOTSTRAPPED);
    }
}
