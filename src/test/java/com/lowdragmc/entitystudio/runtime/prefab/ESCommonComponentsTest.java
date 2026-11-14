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
 * What every type this mod ships declares about itself has to be true of the class behind it.
 *
 * <p>Deliberately over {@link ESCommonComponents#shipped()}, not the whole registry: every test in this JVM shares the
 * registry, and some declare types that are wrong on purpose.
 *
 * <p>Nothing here may construct the whole shipped set. A component may hold a registry-backed default on a field
 * ({@code ItemRendererComponent} starts at {@link net.minecraft.world.item.ItemStack#EMPTY}, so an inspector never has
 * a null stack), and naming that constant loads the item registry, which this JVM never bootstrapped; a sweep calling
 * {@code ESComponents.create} over every shipped id dies on the first such type. Construct the ids a test needs, or
 * filter the set first, as {@link #frameWorkThatAnswersTheKeyboardDoesNotWaitToBeDrawn()} does.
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
     * Ordering is declared where it matters and nowhere else. Not the numbers, which would restate the registration
     * file, but the relation the flat list exists for: whatever reads the movement runs after the movement decided.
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
     * One Animation Blueprint to an object, as Unreal's one AnimInstance to a skeletal mesh (the user's ruling): a
     * prefab animates several objects with one each, and what a blueprint's graph means by "its own" montages would
     * otherwise be whichever of two came first.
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
     * Frame work in the CONTROL category runs whether or not anybody drew the body.
     * {@link ESComponentType.FrameVisibility#WHEN_DRAWN}, the default, asks whether something drew the owner recently:
     * right for a playhead, wrong for a control. Minecraft draws no local player in first person, nor does
     * {@code ESMountRenderer}, so nothing calls {@code noteDrawn()} for the tree of the person holding the mouse.
     * {@code player_input} once shipped that way: looking around worked in third person and silently did nothing in
     * first.
     *
     * <p>A rule over the category rather than an {@code assertEquals} on one id, because the next control component
     * to want a frame hook will be written by somebody who has not read this.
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
     * Every shipped component has a label in the Add Component menu. A type that names no label uses its id as one
     * ({@code ESComponentType.displayName} defaults to the id, since the ids are lang keys for the types that have an
     * entry), so the failure is no missing declaration a pattern could find: a correct declaration, an absent entry,
     * and a menu row reading {@code input_context}. Over {@link ESCommonComponents#shipped()} for the reason in the
     * class comment.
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
