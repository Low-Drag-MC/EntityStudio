package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>What every type this mod ships declares about itself has to be true of the class behind it.</b>
 *
 * <p>⚠️ Deliberately over {@link ESCommonComponents#shipped()} and not over the whole registry. Every
 * test in this JVM shares the registry and some of them declare types that are wrong on purpose — a
 * kind that says it never ticks and records the tick it must not be given is how "never ticks" is
 * tested at all.
 *
 * <p>⚠️⚠️ <b>Nothing here may construct the whole shipped set.</b> A component is allowed to hold a
 * registry-backed default on a field — {@code ItemRendererComponent} starts at {@link
 * net.minecraft.world.item.ItemStack#EMPTY}, so that an inspector never has a null stack to crash on —
 * and naming that constant loads the item registry, which this JVM never bootstrapped. Sweeps that
 * called {@code ESComponents.create} over every shipped id died on the first such type rather than on
 * anything they were written to catch. Construct the ids a test actually needs, or filter the set
 * first, the way {@link #frameWorkThatAnswersTheKeyboardDoesNotWaitToBeDrawn()} does.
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
            assertEquals(type, ESComponents.of(type.id()), "the registry answers something else for " + type.id());
        }
    }

    /**
     * Ordering is declared where it matters and nowhere else.
     *
     * <p>Not "these are the numbers" — that would just restate the registration file. What is worth
     * pinning is the one relation the flat list exists for: whatever reads the movement runs after
     * the movement decided.
     */
    @Test
    void movementIsDecidedBeforeAnimationReadsIt() {
        int movement = ESComponents.of("character_movement").tickOrder();
        int animation = ESComponents.of("animation_blueprint").tickOrder();

        assertTrue(
                movement < animation,
                "a graph that read the mover before it ran would be a tick "
                        + "behind, which looks exactly like animation blending");
    }

    /**
     * One Animation Blueprint to an object, as Unreal's one AnimInstance to a skeletal mesh (the user's ruling,
     * 11-04): a prefab animates several objects with one each, and what a blueprint's graph means by "its own" montages
     * would otherwise be whichever of two came first.
     */
    @Test
    void anObjectCarriesOneAnimationBlueprint() {
        assertTrue(!ESComponents.of("animation_blueprint").allowsMultiple());
    }

    /**
     * The kinds with no simulation tick, named — so that giving one of them an {@code updateTick} is a
     * decision somebody makes on purpose rather than by adding a method.
     */
    @Test
    void theKindsWithNoTickHaveNone() {
        for (String id :
                List.of("mesh_renderer", "skinned_mesh_renderer", "animation", "walk_forward", "player_input")) {
            ESComponentType type = ESComponents.of(id);
            assertTrue(type.isRegistered(), id + " is not registered — has it been renamed?");
            ESComponent probe = ESComponents.create(id);
            assertNotNull(probe);
            assertTrue(!probe.participatesInTick(), id + " should not take part in the tick");
        }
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
        assertEquals(
                List.of("player_input"),
                checked,
                "the set this rule covers changed — is the new one really a control?");
        assertTrue(
                wrong.isEmpty(),
                "these do frame work for the person at the keyboard but are "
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
        Set<String> known = new HashSet<>();
        for (String resource : List.of("/assets/entitystudio/lang/en_us.json", "/assets/ldlib2/lang/en_us.json")) {
            try (var stream = ESCommonComponentsTest.class.getResourceAsStream(resource)) {
                if (stream == null) {
                    continue;
                }
                try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    known.addAll(
                            JsonParser.parseReader(reader).getAsJsonObject().keySet());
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
        assertTrue(missing.isEmpty(), "these appear in the Add Component menu as their own ids: " + missing);
    }
}
