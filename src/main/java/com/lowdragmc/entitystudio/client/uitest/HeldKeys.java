package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * <b>A movement key, held down, for as long as it is installed.</b>
 *
 * <h2>It presses two things, and it has to</h2>
 *
 * <p>⚠️ <b>The input path moved.</b> It used to be enough to replace {@code player.input}, because
 * {@code Input#tick} was where the movement keys were sampled. It is not any more: a key now reaches
 * a body through {@code ClientKeys} → an action → a script → the request, and none of that has ever
 * heard of {@code player.input}. A version of this class that only swapped the {@code Input} would
 * leave every movement scenario asserting against a character that does not move — and it would do
 * so <i>quietly</i>, because "the body did not move" is exactly what a broken scenario and a broken
 * feature look like.
 *
 * <p>So both are pressed:
 *
 * <ul>
 *   <li><b>{@link ClientKeys#hold}</b> — what the actions read, and therefore what moves the body.
 *       The whole chain runs on it: the mapping's modifiers, the action's triggers, the
 *       accumulation, the script. That is more of the real path than the old version ever touched.
 *   </li>
 *   <li><b>{@code player.input}</b> — what <i>vanilla</i> still reads for the things we did not take
 *       over: the sprint flag, the crouch pose, the field of view. A scenario asserting on any of
 *       those would go red without it, and the fault would look like ours.</li>
 * </ul>
 *
 * <p>⚠️ Both the impulses <b>and</b> the {@code up}/{@code left} booleans have to be set on the
 * {@code Input} half. The impulses are what {@code aiStep} turns into movement; the booleans are
 * what sprint detection and the "is anything held" checks read, and a version that set only the
 * impulses walks without ever being able to sprint.
 *
 * <p>⚠️ <b>Only the keys something presses live here.</b> One of the four copies this replaced was a
 * {@code HeldJump} that no scenario ever used, and the first version of this class faithfully
 * carried it forward — extracting dead code preserves it. Add a key when a scenario holds it.
 */
public final class HeldKeys {

    /** The vanilla mappings the example's context binds. */
    private static final KeySpec FORWARD = KeySpec.vanilla("key.forward");

    private static final KeySpec BACK = KeySpec.vanilla("key.back");
    private static final KeySpec LEFT = KeySpec.vanilla("key.left");
    private static final KeySpec RIGHT = KeySpec.vanilla("key.right");
    private static final KeySpec JUMP = KeySpec.vanilla("key.jump");
    private static final KeySpec SNEAK = KeySpec.vanilla("key.sneak");
    private static final KeySpec SPRINT = KeySpec.vanilla("key.sprint");

    private HeldKeys() {}

    /**
     * <b>Any combination of the four movement keys and shift.</b> What a four-way locomotion set
     * needs and the single-key helpers below cannot say: S and D, and a direction held <i>while</i>
     * shift goes down.
     *
     * <p>⚠️ The signs are {@code Input}'s own, which are also {@code MoveInput}'s: forward positive
     * is W, and <b>strafe positive is LEFT</b> ({@code leftImpulse}, and {@code Orientation}'s "+X
     * is left"). Getting that backwards is invisible in a 1D locomotion set and swaps two clips in a
     * 2D one.
     */
    public static void hold(LocalPlayer player, float forward, float strafe, boolean sneak) {
        List<KeySpec> keys = new ArrayList<>(3);
        if (forward > 0f) {
            keys.add(FORWARD);
        } else if (forward < 0f) {
            keys.add(BACK);
        }
        if (strafe > 0f) {
            keys.add(LEFT);
        } else if (strafe < 0f) {
            keys.add(RIGHT);
        }
        if (sneak) {
            keys.add(SNEAK);
        }
        press(player, new Held(forward, strafe, false, sneak), keys.toArray(new KeySpec[0]));
    }

    /** W. */
    public static void forward(LocalPlayer player) {
        hold(player, 1f, 0f, false);
    }

    /** S. */
    public static void back(LocalPlayer player) {
        hold(player, -1f, 0f, false);
    }

    /** A — the key that makes the body angle and the look angle two different numbers. */
    public static void left(LocalPlayer player) {
        hold(player, 0f, 1f, false);
    }

    /** D. */
    public static void right(LocalPlayer player) {
        hold(player, 0f, -1f, false);
    }

    /**
     * Space, held.
     *
     * <p>Not a jump: it is the key that climbs a ladder and the one that gains height in creative
     * flight, and in both of those {@code MoveFlags.JUMP} means "keep going up" rather than "leave
     * the ground once".
     */
    public static void jump(LocalPlayer player) {
        press(player, new Held(0f, 0f, true, false), JUMP);
    }

    /**
     * Shift, held.
     *
     * <p>One key, two requests, and which one a mode reads is the mode's business: it is
     * {@code MoveFlags.SNEAK} to a body on the ground and {@code MoveFlags.DESCEND} to one that is
     * flying or swimming.
     */
    public static void descend(LocalPlayer player) {
        hold(player, 0f, 0f, true);
    }

    /**
     * Holds W and a raw key together — the example's roll is V tapped while walking. The raw key
     * is held the way {@link #raw} holds it; the walk the way {@link #forward} does.
     */
    public static void forwardAnd(LocalPlayer player, String inputConstantsName) {
        press(player, new Held(1f, 0f), FORWARD, KeySpec.raw(inputConstantsName));
    }

    /** W and space held, and a raw key with them — a move pressed walking and jumping. */
    public static void forwardJumpAnd(LocalPlayer player, String inputConstantsName) {
        press(player, new Held(1f, 0f, true, false), FORWARD, JUMP, KeySpec.raw(inputConstantsName));
    }

    /** A raw key, for an action bound outside the options screen — the example's prone, say. */
    public static void raw(String inputConstantsName) {
        ClientKeys.hold(KeySpec.raw(inputConstantsName), 1f);
    }

    /**
     * <b>Space, tapped twice</b> — the double tap that toggles creative flight, as steps.
     *
     * <p>A sequence rather than one call, because the gaps are the point: {@code es_toggle_fly} is a
     * {@code RepeatedPressTrigger} with two presses, so it needs a press, a release and a second press
     * inside its 0.3 s window, and each of those has to be a separate scenario step or they all land
     * on the same frame and read as one long hold. It fires on the second press, so the body takes
     * off with space still down and climbs for the 80 ms it stays there.
     *
     * <p>⚠️ <b>Through the keyboard on purpose.</b> Reaching into the mover and pulsing
     * {@code TOGGLE_FLY} would flip the client's copy and never reach the server:
     * {@code gatherAndApply} ORs commanded flags in <i>after</i> the request that goes upstream has
     * been built, so the two ends would disagree about whether the body is flying and the correction
     * would fight it. A key is the one path that arrives at both.
     */
    public static void doubleTapJump(ScenarioBuilder s, String label) {
        s.step(label + " :tap", ctx -> ClientKeys.hold(JUMP, 1f))
                .settleMs(80)
                .step(label + " :let go", ctx -> ClientKeys.clearOverrides())
                .settleMs(80)
                .step(label + " :tap again", ctx -> ClientKeys.hold(JUMP, 1f))
                .settleMs(80)
                .step(label + " :let go again", ctx -> ClientKeys.clearOverrides())
                .settleMs(200);
    }

    /**
     * <b>Space tapped, then pressed and held</b> — how a Minecraft player takes flight and climbs in
     * one go. Left held: the caller lets go ({@link ClientKeys#clearOverrides}).
     */
    public static void tapThenHoldJump(ScenarioBuilder s, String label) {
        s.step(label + " :tap", ctx -> ClientKeys.hold(JUMP, 1f))
                .settleMs(70)
                .step(label + " :let go", ctx -> ClientKeys.clearOverrides())
                .settleMs(70)
                .step(label + " :press again and hold", ctx -> ClientKeys.hold(JUMP, 1f));
    }

    /** The sprint key down or up, whatever else is held. */
    public static void sprint(boolean held) {
        ClientKeys.hold(SPRINT, held ? 1f : 0f);
    }

    /**
     * <b>W tapped, then pressed and held</b> — vanilla's other way into a sprint. Left held: the
     * caller lets go ({@link #release}).
     */
    public static void doubleTapForward(ScenarioBuilder s, String label) {
        s.step(label + " :tap", ctx -> forward(ctx.mc().player))
                .settleMs(70)
                .step(label + " :let go", ctx -> release(ctx.mc().player))
                .settleMs(70)
                .step(label + " :press again and hold", ctx -> forward(ctx.mc().player));
    }

    /**
     * <b>Keys that go down in one frame</b>: {@code press} runs as the next frame starts, before that frame's keys are
     * read, with no tick between. A step runs after a frame, and a tick may come before the next one reads the keys, so
     * keys pressed in a step may reach the game's walk a tick before the press is read — what a scenario about two keys
     * pressed in the same frame must not have. Waits until {@link #release}.
     */
    public static void atNextFrame(Runnable press) {
        Consumer<RenderFrameEvent.Pre> once = new Consumer<>() {
            private boolean done;

            @Override
            public void accept(RenderFrameEvent.Pre event) {
                if (!done) {
                    done = true;
                    press.run();
                }
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, RenderFrameEvent.Pre.class, once);
        AT_NEXT_FRAME.add(once);
    }

    private static final List<Consumer<RenderFrameEvent.Pre>> AT_NEXT_FRAME = new ArrayList<>();

    /** Hands the keyboard back to the person at the machine. Safe when nothing was held. */
    public static void release(LocalPlayer player) {
        for (Consumer<RenderFrameEvent.Pre> once : AT_NEXT_FRAME) {
            NeoForge.EVENT_BUS.unregister(once);
        }
        AT_NEXT_FRAME.clear();
        player.input = new KeyboardInput(Minecraft.getInstance().options);
        ClientKeys.clearOverrides();
    }

    private static void press(LocalPlayer player, Input input, KeySpec... keys) {
        player.input = input;
        for (KeySpec key : keys) {
            ClientKeys.hold(key, 1f);
        }
    }

    private static final class Held extends Input {

        private final float forward;
        private final float strafe;
        /** Named for the key rather than the field it drives — {@code Input.up} is already W. */
        private final boolean jumpHeld;

        private final boolean sneakHeld;

        private Held(float forward, float strafe) {
            this(forward, strafe, false, false);
        }

        private Held(float forward, float strafe, boolean jumpHeld, boolean sneakHeld) {
            this.forward = forward;
            this.strafe = strafe;
            this.jumpHeld = jumpHeld;
            this.sneakHeld = sneakHeld;
        }

        @Override
        public void tick(boolean isSneaking, float sneakingSpeedMultiplier) {
            up = forward > 0f;
            down = forward < 0f;
            left = strafe > 0f;
            right = strafe < 0f;
            forwardImpulse = forward;
            leftImpulse = strafe;
            jumping = jumpHeld;
            shiftKeyDown = sneakHeld;
        }
    }
}
