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
 * <p>⚠️ <b>The declaration that could be wrong in silence is gone.</b> Taking part in a pass used to
 * be {@code neverTicks()} on the type, so a class that overrode {@link ESComponent#updateTick} under a
 * type saying it never ticks compiled, loaded, ran and did nothing — for ever, with no log line and no
 * failing assertion anywhere. It is read off the class now ({@link ESComponent#participatesInTick()}),
 * which is why the guard below checks the derivation rather than an author's declaration.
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
     * <b>Taking part is read off the class, so the two cannot disagree.</b>
     *
     * <p>⚠️ There used to be a reflection guard here, both ways round, because taking part was
     * <i>declared</i> ({@code neverTicks()}) and a declaration that disagreed with the class was
     * silent in both directions: a class that overrode {@code updateTick} under a type that said it
     * never ticks was simply never called, for ever. It could only ever cover the types this mod
     * ships — an add-on got no guard at all.
     *
     * <p>The declaration is gone. What is left to check is the thing that replaced it: that the
     * derivation actually says what the classes say, for the shipped set, so a change to how it is
     * derived cannot quietly answer "no" for everybody.
     */
    @Test
    void whatTakesPartIsWhatTheClassOverrides() {
        List<String> wrong = new ArrayList<>();
        for (ESComponentType type : ESCommonComponents.shipped()) {
            ESComponent probe = ESComponents.create(type.id());
            assertNotNull(probe, type.id() + " could not be constructed");
            if (overridesHook(probe.getClass(), "updateTick") != probe.participatesInTick()) {
                wrong.add(type.id() + ": participatesInTick() is " + probe.participatesInTick()
                        + " but the class says otherwise");
            }
            if (overridesHook(probe.getClass(), "updateFrame") != probe.participatesInFrame()) {
                wrong.add(type.id() + ": participatesInFrame() is " + probe.participatesInFrame()
                        + " but the class says otherwise");
            }
        }
        assertTrue(wrong.isEmpty(), "derived participation disagrees with the classes:" + System.lineSeparator()
                + String.join(System.lineSeparator(), wrong));
    }

    /**
     * Whether anything between {@code type} and {@link ESComponent} declares {@code name(float)}.
     *
     * <p>⚠️ Written out again here rather than calling the production one, on purpose: a test that
     * asked the code under test how it computes the answer would agree with it however wrong it was.
     */
    private static boolean overridesHook(Class<?> type, String name) {
        for (Class<?> c = type; c != null && c != ESComponent.class; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (method.getName().equals(name)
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

    /**
     * The kinds with no simulation tick, named — so that giving one of them an {@code updateTick} is a
     * decision somebody makes on purpose rather than by adding a method.
     */
    @Test
    void theKindsWithNoTickHaveNone() {
        for (String id : List.of("mesh_renderer", "skinned_mesh_renderer", "animation",
                "walk_forward", "player_input")) {
            ESComponentType type = ESComponents.of(id);
            assertTrue(type.isRegistered(), id + " is not registered — has it been renamed?");
            ESComponent probe = ESComponents.create(id);
            assertNotNull(probe);
            assertTrue(!probe.participatesInTick(), id + " should not take part in the tick");
        }
    }

    /**
     * <b>What is in the frame pass is named here, because the frame pass is the expensive one.</b>
     *
     * <p>It runs three to twenty times as often as the tick, so a component joining it is a decision
     * rather than a side effect of adding a method — {@code participatesInFrame()} is derived from
     * the class overriding {@code updateFrame}, which is exactly the kind of thing that happens by
     * accident. A renderer that grew one would be doing per-frame work inside entity data rather
     * than in its drawer.
     *
     * <ul>
     *   <li>{@code animation} advances a playhead.</li>
     *   <li>{@code animation_blueprint} evaluates a graph.</li>
     *   <li>{@code player_input} runs the handlers an author put on the frame clock — the camera and
     *       anything else whose rate is the display's. ⚠️ Added deliberately when the input clocks
     *       were separated; a script with no frame entries costs one {@code isEmpty()}.</li>
     *   <li>{@code collider} moves its query volume to where the body is being <b>drawn</b>. ⚠️ An
     *       addition, not a move: the tick placement is still the authoritative one and is what every
     *       query and the whole server use. This is so that between two ticks the volume follows the
     *       pose the client is evaluating (which it does per frame) — a debug wireframe on the model
     *       instead of three frames behind it. The default {@code WHEN_DRAWN} visibility is the right
     *       one here for once: a body nobody drew needs no draw-accurate volume, and it falls back to
     *       the tick placement, which is correct rather than degraded.</li>
     *   <li>{@code physics_bone} measures what the rig is doing in the world — how fast it is
     *       travelling and turning — so that the solver, which runs in the rig's own space on a
     *       worker, has something to be thrown about by. ⚠️ Frame and not tick because that
     *       measurement has to be against the same clock the simulation steps on; a tick sample would
     *       give a chain a turn rate that jumps three times a frame. The <i>simulation</i> is not
     *       here at all — it is a pose post-pass inside the animation's own evaluation, which is
     *       what keeps it off this list twice over.</li>
     * </ul>
     */
    @Test
    void theKindsWithFrameWorkAreNamed() {
        List<String> framing = new ArrayList<>();
        for (ESComponentType type : ESCommonComponents.shipped()) {
            ESComponent probe = ESComponents.create(type.id());
            assertNotNull(probe);
            if (probe.participatesInFrame()) {
                framing.add(type.id());
            }
        }
        assertEquals(List.of("animation", "animation_blueprint", "collider", "physics_bone",
                        "player_input"),
                framing.stream().sorted().toList());
    }

    /**
     * ⚠️⚠️ <b>Frame work in the CONTROL category runs whether or not anybody drew the body.</b>
     *
     * <p>{@link ESComponentType.FrameVisibility#WHEN_DRAWN} is the default and it asks whether
     * something has <i>drawn the owner</i> recently — which is the right question for a playhead and
     * the wrong one for a control. <b>Minecraft draws no local player in first person</b>, and
     * neither does {@code ESMountRenderer}, so nothing ever calls {@code noteDrawn()} for the tree of
     * the person holding the mouse.
     *
     * <p>That is exactly how this shipped for a round: {@code player_input} grew an
     * {@code updateFrame} to run the camera handlers and inherited the default, so looking around
     * worked in third person and did nothing whatsoever in first. Nothing threw and nothing logged —
     * the camera simply did not move, in the one view where the feature is the point.
     *
     * <p>Written as a rule over the category rather than as {@code assertEquals} on one id, because
     * the next control component to want a frame hook will be written by somebody who has not read
     * this.
     */
    @Test
    void frameWorkThatAnswersTheKeyboardDoesNotWaitToBeDrawn() {
        List<String> checked = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        for (ESComponentType type : ESCommonComponents.shipped()) {
            if (!ESComponentType.CONTROL.equals(type.category())) {
                continue;
            }
            ESComponent probe = ESComponents.create(type.id());
            assertNotNull(probe);
            if (!probe.participatesInFrame()) {
                continue;
            }
            checked.add(type.id());
            if (type.frameVisibility() != ESComponentType.FrameVisibility.ALWAYS) {
                wrong.add(type.id() + " is " + type.frameVisibility());
            }
        }
        assertEquals(List.of("player_input"), checked,
                "the set this rule covers changed — is the new one really a control?");
        assertTrue(wrong.isEmpty(), "these do frame work for the person at the keyboard but are "
                + "skipped while nothing has drawn the body, which is every first-person frame: "
                + wrong);
    }

    /**
     * <b>Every shipped component has a label in the Add Component menu.</b>
     *
     * <p>⚠️ <b>A type that names no label uses its id as one.</b> {@code ESComponentType.displayName}
     * defaults to the id, because the ids already are lang keys for the types that have an entry —
     * so the failure is not a missing declaration any pattern could find. It is a declaration that is
     * <i>correct</i>, an entry that is absent, and a row in the menu that reads {@code input_context}.
     * Which is what it read, for as long as that component was something only fixtures added.
     *
     * <p>Over {@link ESCommonComponents#shipped()} rather than the registry, for the reason in the
     * class comment: half the types in this JVM were declared by a test.
     */
    @Test
    void everyShippedTypeHasALabelSomebodyCanRead() throws Exception {
        java.util.Set<String> known = new java.util.HashSet<>();
        for (String resource : List.of("/assets/entitystudio/lang/en_us.json",
                "/assets/ldlib2/lang/en_us.json")) {
            try (var stream = ESCommonComponentsTest.class.getResourceAsStream(resource)) {
                if (stream == null) {
                    continue;
                }
                try (var reader = new java.io.InputStreamReader(stream,
                        java.nio.charset.StandardCharsets.UTF_8)) {
                    known.addAll(com.google.gson.JsonParser.parseReader(reader)
                            .getAsJsonObject().keySet());
                }
            }
        }
        assertTrue(!known.isEmpty(), "no lang file was readable, so this would assert nothing");

        List<String> missing = new ArrayList<>();
        for (ESComponentType type : ESCommonComponents.shipped()) {
            if (!known.contains(type.displayName())) {
                missing.add(type.id() + " -> " + type.displayName());
            }
        }
        assertTrue(missing.isEmpty(),
                "these appear in the Add Component menu as their own ids: " + missing);
    }
}
