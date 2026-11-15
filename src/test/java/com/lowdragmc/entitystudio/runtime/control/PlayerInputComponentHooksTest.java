package com.lowdragmc.entitystudio.runtime.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.runtime.input.ActionInstance;
import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * What a Java subclass of the player's input component can change, and what it cannot break.
 *
 * <p>Unreal's shape: an entry that is not overridden ({@code ProduceInput_Implementation}), the method that is
 * ({@code OnProduceInput}), and — ours — the orientation block of that method split out so a subclass that only faces
 * differently keeps everything else.
 *
 * <p>Driven through {@code externalIntent()}, which is what another object's script writes into: it needs neither a
 * world nor a keyboard, and it goes through the same drain a key does.
 */
class PlayerInputComponentHooksTest {

    /** Builds one tick's request from {@code input} and hands back the character slice of it. */
    private static CharacterIntentBlock produce(PlayerInputComponent input, int tick) {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(0f, 0f);
        input.produceInput(tick, out);
        return CharacterIntentBlock.of(out.build(tick));
    }

    private static float yawOf(Vector3f direction) {
        return Orientation.yawOf(direction.x, direction.z);
    }

    /** This machine's camera, as the client would install it, looking through {@code perspective}. */
    private static ActionSource lookingThrough(ViewPerspective perspective) {
        return new ActionSource() {
            @Override
            public ActionInstance state(String actionId) {
                return SILENT;
            }

            @Override
            public ViewPerspective perspective() {
                return perspective;
            }
        };
    }

    /**
     * The facing has an answer for each perspective (doc 67): stepping sideways behind the shoulder the body turns to
     * its travel, and looking out of its eyes it keeps facing the look, by default. Decided here, where the request is
     * made — the request carries the facing, so nothing about the perspective has to reach the server.
     */
    @Test
    void firstPersonHasItsOwnFacing() {
        PlayerInputComponent input = new PlayerInputComponent();
        assertTrue(input.orientRotationToMovement(), "third person faces the travel by default");
        assertFalse(input.orientRotationToMovementFirstPerson(), "first person faces the look by default");
        try {
            ActionSource.Holder.install(lookingThrough(ViewPerspective.FIRST_PERSON));
            input.externalIntent().look(90f, 0f).move(0f, 1f);
            CharacterIntentBlock inside = produce(input, 0);
            assertEquals(90f, yawOf(inside.orientationIntent), 1e-3f, "first person: the look, while stepping aside");

            ActionSource.Holder.install(lookingThrough(ViewPerspective.THIRD_PERSON_BACK));
            input.externalIntent().look(90f, 0f).move(0f, 1f);
            CharacterIntentBlock behind = produce(input, 1);
            float turned = Math.abs(((yawOf(behind.orientationIntent) - 90f) % 360f + 540f) % 360f - 180f);
            assertEquals(90f, turned, 1e-3f, "third person: the travel, a quarter turn from the look");

            input.setOrientRotationToMovementFirstPerson(true);
            ActionSource.Holder.install(lookingThrough(ViewPerspective.FIRST_PERSON));
            input.externalIntent().look(90f, 0f).move(0f, 1f);
            CharacterIntentBlock asked = produce(input, 2);
            assertEquals(
                    yawOf(behind.orientationIntent),
                    yawOf(asked.orientationIntent),
                    1e-3f,
                    "switched on for first person, it faces the travel there too");
        } finally {
            ActionSource.Holder.install(null);
        }
    }

    /**
     * Replacing the facing rule replaces the facing rule and nothing else. The push, the look and the flags are still
     * gathered by the component; only which way to face is the subclass's.
     */
    @Test
    void aSubclassReplacesOnlyTheFacing() {
        PlayerInputComponent facesSouth = new PlayerInputComponent() {
            @Override
            protected void produceOrientation(MoveIntentBuilder out) {
                out.orientToYaw(0f);
            }
        };
        facesSouth.setOrientRotationToMovement(true); // which the default would obey
        facesSouth.externalIntent().look(90f, 0f).move(0f, 1f);

        CharacterIntentBlock asked = produce(facesSouth, 0);
        assertEquals(0f, yawOf(asked.orientationIntent), 1e-3f, "the subclass's facing");
        assertEquals(1f, asked.strafe, 0f, "and the push it did not touch is still there");
        assertEquals(90f, asked.yaw, 0f, "and the look");
    }

    /**
     * A push this body's own handlers wrote is a person's keys ({@code MoveFlags.TAPPED}), and a quick release and
     * press of them is vanilla's double tap to sprint. A push another object's script wrote through the outside
     * channel is not, and neither is a tick that only states the look. A component of its own for each, since a JUnit
     * tick begins no frame and the handlers' last push would be gathered again.
     */
    @Test
    void onlyThisBodysOwnPushIsAPersonsKeys() {
        PlayerInputComponent keys = new PlayerInputComponent();
        keys.intent().move(1f, 0f);
        // with no script listening, a write from outside is what has it gather at all
        keys.externalIntent().look(0f, 0f);
        assertTrue(produce(keys, 0).has(MoveFlags.TAPPED), "the body's own push");

        PlayerInputComponent reachedInto = new PlayerInputComponent();
        reachedInto.externalIntent().look(0f, 0f).move(1f, 0f);
        assertFalse(produce(reachedInto, 0).has(MoveFlags.TAPPED), "another script's push is not a person's keys");

        PlayerInputComponent looking = new PlayerInputComponent();
        looking.externalIntent().look(0f, 0f);
        assertFalse(produce(looking, 0).has(MoveFlags.TAPPED), "nor a tick that only looks");
    }

    /** And without an override, the flags decide — the control for the one above. */
    @Test
    void theDefaultRuleIsTheFlags() {
        PlayerInputComponent plain = new PlayerInputComponent();
        plain.setOrientRotationToMovement(true);
        plain.externalIntent().look(90f, 0f).move(0f, 1f); // left of a look at 90 is 0
        assertEquals(0f, yawOf(produce(plain, 0).orientationIntent), 1e-3f);

        plain.setOrientRotationToMovement(false);
        plain.externalIntent().look(90f, 0f).move(0f, 1f);
        assertEquals(90f, yawOf(produce(plain, 1).orientationIntent), 1e-3f, "or the camera");
    }

    /**
     * Unreal's own route: override the whole method, call super, change what it gathered. The
     * facing is last-writer-wins, so a later write replaces the default's.
     */
    @Test
    void aSubclassAdjustsWhatTheDefaultGathered() {
        PlayerInputComponent holdsStill = new PlayerInputComponent() {
            @Override
            protected void onProduceInput(int simTick, MoveIntentBuilder out) {
                super.onProduceInput(simTick, out);
                out.orientToNothing();
            }
        };
        holdsStill.externalIntent().look(0f, 0f).move(1f, 0f);

        CharacterIntentBlock asked = produce(holdsStill, 0);
        assertEquals(0f, asked.orientationIntent.lengthSquared(), 0f, "no turn asked for");
        assertEquals(1f, asked.forward, 0f, "while it still walks");
    }

    /**
     * What a script writes into the component reaches the request whole — a velocity and a
     * suggested mode included, not only the stick and the facing it had before them.
     */
    @Test
    void aScriptsVelocityAndSuggestionReachTheRequest() {
        PlayerInputComponent plain = new PlayerInputComponent();
        plain.externalIntent().moveVelocity(1f, 0f, -2f).suggestMode("es:flying");
        CharacterIntentBlock asked = produce(plain, 0);
        assertEquals(MoveInputType.VELOCITY, asked.moveInputType);
        assertEquals(-2f, asked.velocity.z, 0f);
        assertEquals("es:flying", asked.suggestedMovementMode);
    }

    // ---- registering a subclass ----

    /** A subclass that did what the javadoc says: its own id, from type(). */
    private static final class LockOnInput extends PlayerInputComponent {
        static final String TYPE = "test:lock_on_input";

        @Override
        public String type() {
            return TYPE;
        }
    }

    /**
     * Declared through the base, a subclass keeps what makes the base work — above all
     * {@code FrameVisibility.ALWAYS}, without which nothing runs its scripts in first person, and the companions that
     * make a freshly added one bind a key.
     */
    @Test
    void aSubclassDeclaredThroughTheBaseKeepsWhatTheBaseNeeds() {
        ESComponentType type = PlayerInputComponent.declare(LockOnInput.TYPE, LockOnInput::new);
        assertEquals(LockOnInput.TYPE, type.id());
        assertEquals(ESComponentType.FrameVisibility.ALWAYS, type.frameVisibility());
        assertEquals(ESComponentType.CONTROL, type.category());
        assertEquals(List.of(InputContextComponent.TYPE, ControllerComponent.TYPE), type.companions());
    }

    /**
     * And one that forgot to override {@code type()} is refused on the spot: it would save as
     * {@code player_input} and load back as the base class, every override gone, silently.
     */
    @Test
    void aSubclassThatAnswersTheBasesIdIsRefused() {
        assertThrows(
                IllegalStateException.class,
                () -> PlayerInputComponent.declare("test:forgot_its_type", () -> new PlayerInputComponent() {}));
    }

    /**
     * A subclass that produces from Java alone is still counted as steering, and a tick it says nothing for is still
     * an interruption. The entry measures that on the builder rather than asking the subclass, so an override that
     * never heard of the bookkeeping cannot break it.
     */
    @Test
    void interruptionsAreCountedHoweverTheSubclassProduces() {
        List<Integer> interruptedBefore = new ArrayList<>();
        int[] tick = {0};
        boolean[] speaking = {true};
        PlayerInputComponent fromJava = new PlayerInputComponent() {
            @Override
            protected void onProduceInput(int simTick, MoveIntentBuilder out) {
                if (speaking[0]) {
                    out.move(1f, 0f); // no script, no super: all of it from Java
                }
            }

            @Override
            protected void onSteeringInterrupted() {
                interruptedBefore.add(tick[0]);
            }
        };

        for (; tick[0] < 3; tick[0]++) {
            produce(fromJava, tick[0]);
        }
        assertEquals(List.of(0), interruptedBefore, "only the first tick starts steering");

        speaking[0] = false;
        produce(fromJava, tick[0]++); // tick 3: nothing said, which is the gap
        speaking[0] = true;
        for (; tick[0] < 6; tick[0]++) {
            produce(fromJava, tick[0]);
        }
        assertEquals(
                List.of(0, 4), interruptedBefore, "the first tick after the gap starts it again, and only that one");

        // and a long gap is still one interruption: the hook hears "steering stopped", not
        // "nothing this tick" twenty times a second
        speaking[0] = false;
        for (; tick[0] < 10; tick[0]++) {
            produce(fromJava, tick[0]);
        }
        speaking[0] = true;
        produce(fromJava, tick[0]++);
        assertEquals(
                List.of(0, 4, 7),
                interruptedBefore,
                "four silent ticks, reported once — on the first tick that did not follow a spoken"
                        + " one, which is 7: 6 still followed 5");
    }

    /**
     * Another producer's writes are not this one's. Producers share one builder, so an earlier one has already
     * written by the time this component is asked; "the builder was touched" is true either way, and only a count
     * taken before and after tells whether it was this component that spoke.
     */
    @Test
    void anEarlierProducersWritesAreNotMistakenForThisOnes() {
        List<Integer> interruptedBefore = new ArrayList<>();
        int[] tick = {0};
        boolean[] speaking = {true};
        PlayerInputComponent fromJava = new PlayerInputComponent() {
            @Override
            protected void onProduceInput(int simTick, MoveIntentBuilder out) {
                if (speaking[0]) {
                    out.move(1f, 0f);
                }
            }

            @Override
            protected void onSteeringInterrupted() {
                interruptedBefore.add(tick[0]);
            }
        };
        for (; tick[0] < 7; tick[0]++) {
            speaking[0] = tick[0] != 4; // silent on tick 4 only
            MoveIntentBuilder out = new MoveIntentBuilder();
            out.reset(0f, 0f);
            out.flag(0, true); // somebody earlier in the tree said something first, every tick
            fromJava.produceInput(tick[0], out);
        }
        // The gap has to be seen, not merely the start: a builder that only knew "touched"
        // would count this component as never having spoken, report the start once and then
        // nothing — which a test that stopped after the first four ticks could not tell apart.
        assertEquals(
                List.of(0, 5),
                interruptedBefore,
                "started once, and the one silent tick among the earlier producer's is a gap");
    }
}
