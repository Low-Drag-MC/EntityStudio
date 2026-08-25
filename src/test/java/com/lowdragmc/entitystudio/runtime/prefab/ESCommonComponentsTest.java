package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>What every type this mod ships declares about itself has to be true of the class behind it.</b>
 *
 * <p>The one declaration that can be wrong in silence is the tick.
 * {@link ESComponentType#neverTicks()} keeps a kind out of every {@link ESTickList}, so a class that
 * overrides {@link ESComponent#updateTick} and whose type says it never ticks compiles, loads, runs,
 * and does nothing — for ever, with no log line and no failing assertion anywhere. The reverse is
 * cheap rather than dangerous, but it is the same disagreement and there is no reason to allow it:
 * a type that ticks and has nothing to do is a slot in every entity's list and a virtual call into an
 * empty method every tick, which is precisely what this round removed.
 *
 * <p>So the declaration is checked against the class, by reflection, for the shipped set — the same
 * shape as {@code PrefabInstanceTreeTest} checking a cached pointer against the walk it replaced, and
 * for the same reason: Unreal has {@code checkSlow} in a debug build, and this project has tests.
 *
 * <p>⚠️ Deliberately over {@link ESCommonComponents#shipped()} and not over the whole registry. Every
 * test in this JVM shares the registry and some of them declare types that are wrong on purpose — a
 * kind that says it never ticks and records the tick it must not be given is how "never ticks" is
 * tested at all.
 */
class ESCommonComponentsTest {

    @BeforeAll
    static void registerEverything() {
        HeadlessAccessors.registerAll();
        ESCommonComponents.register();
    }

    @Test
    void everyShippedTypeIsActuallyRegistered() {
        List<ESComponentType> shipped = ESCommonComponents.shipped();

        assertTrue(shipped.size() >= 8, "the shipped set is " + shipped.size() + " types");
        for (ESComponentType type : shipped) {
            assertTrue(type.isRegistered(), type.id() + " never got an index");
            assertEquals(type, ESComponents.of(type.id()),
                    "the registry answers something else for " + type.id());
        }
    }

    /**
     * <b>The declaration and the override agree, both ways round.</b>
     *
     * <p>Reported as one list rather than one assertion each, because when this breaks it is usually
     * because somebody added a component and the useful message is "here is what disagrees", not "the
     * first thing alphabetically disagrees".
     */
    @Test
    void whatTicksIsWhatOverridesUpdateTick() {
        List<String> wrong = new ArrayList<>();
        for (ESComponentType type : ESCommonComponents.shipped()) {
            ESComponent probe = ESComponents.create(type.id());
            assertNotNull(probe, type.id() + " could not be constructed");
            boolean overrides = overridesUpdateTick(probe.getClass());
            if (type.ticks() && !overrides) {
                wrong.add(type.id() + ": ticks, but " + probe.getClass().getSimpleName()
                        + " does not override updateTick — declare neverTicks()");
            }
            if (!type.ticks() && overrides) {
                wrong.add(type.id() + ": declares neverTicks(), but "
                        + probe.getClass().getSimpleName() + " overrides updateTick — which will "
                        + "therefore NEVER be called, and nothing else would tell you");
            }
        }
        assertTrue(wrong.isEmpty(), "tick declarations disagree with their classes:\n"
                + String.join("\n", wrong));
    }

    /**
     * Whether anything between {@code type} and {@link ESComponent} declares {@code updateTick}.
     *
     * <p>Walked rather than asked with {@code getMethod}, which would find the base class's own and
     * answer yes for everybody. Abstract intermediates count: {@code MovementComponent} declares it
     * and {@code CharacterMovementComponent} is what gets registered.
     */
    private static boolean overridesUpdateTick(Class<?> type) {
        for (Class<?> c = type; c != null && c != ESComponent.class; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (method.getName().equals("updateTick")
                        && method.getParameterCount() == 1
                        && method.getParameterTypes()[0] == float.class) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Ordering is declared where it matters and nowhere else.
     *
     * <p>Not "these are the four numbers" — that would just restate the registration file. What is
     * worth pinning is the one relation the flat list exists for: whatever reads the movement runs
     * after the movement decided, and the structure that puts objects in the tree runs before either.
     */
    @Test
    void movementIsDecidedBeforeAnimationReadsIt() {
        int structure = ESComponents.of("prefab_instance").tickOrder();
        int movement = ESComponents.of("character_movement").tickOrder();
        int animation = ESComponents.of("animation_blueprint").tickOrder();

        assertTrue(structure < movement, "expanding a nested prefab comes first");
        assertTrue(movement < animation, "a graph that read the mover before it ran would be a tick "
                + "behind, which looks exactly like animation blending");
    }

    /** The five that were being virtual-called into an empty method every tick, named. */
    @Test
    void theKindsWithNoTickSayNothingAtAll() {
        for (String id : List.of("mesh_renderer", "skinned_mesh_renderer", "animation",
                "walk_forward", "player_input")) {
            ESComponentType type = ESComponents.of(id);
            assertTrue(type.isRegistered(), id + " is not registered — has it been renamed?");
            assertTrue(!type.ticks(), id + " should declare neverTicks()");
        }
    }
}
