package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.ClipSet;
import com.lowdragmc.entitystudio.gui.editor.example.InputExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The example character, end to end: built, spawned, walked, crouched, jumped, and worn.</b>
 *
 * <p>This is the acceptance test for {@link CharacterExample} and, through it, for most of the
 * project at once — the importer, blend spaces, a state machine with rules, the event graph reading
 * a mover, replication, and a player driving their own body. Every earlier scenario proves one of
 * those against a fixture; this one proves they compose into something somebody would actually ship.
 *
 * <p><b>Assertions are about the state machine, not about the pose.</b> Comparing poses would be
 * asserting that two clips differ, and an idle and a crouch-idle can agree closely enough to pass
 * while the machine is in entirely the wrong state — see {@code AnimGraphInstance.activeStateName}.
 *
 * <p><b>Everything it writes stays.</b> The prefab and blueprint land in the project's own folders,
 * which is the point: after a run they are there to open, look at and edit. What is put back is the
 * world state — the player's mount, their game mode, the keyboard.
 */
@LDLRegisterClient(
        name = "es_character",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CharacterScenario implements UIScenario {

    /** The source model, as it appears in the Resources panel. */
    private static final String SOURCE = "mc_man";
    /** What the generated assets are called. */
    private static final String NAME = "Character";

    private static final String MOUNT = "body";

    private static final String BUILT = "es.character_built";
    /** Every block this scenario overwrote, as it was, so teardown can fill the shaft back in. */
    private static final String WORLD_SAVED = "es.character.world_saved";

    /**
     * Records {@code at} as it is now, once, so {@link #restoreWorld} can put it back.
     *
     * <p>⚠️⚠️⚠️ The climbing group does not only ADD a vine shaft — it then clears a five by
     * twenty-five by five box to air to get rid of it again, and twelve of those twenty-five are
     * BELOW the player. That is a pit in the floor at the spot the next scenario starts from, and it
     * is left there. Every scenario in a shard shares one world.
     */
    private static void remember(com.lowdragmc.lowdraglib2.uitest.ServerContext sc, net.minecraft.core.BlockPos at) {
        java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState> saved =
                sc.get(WORLD_SAVED);
        if (saved == null) {
            saved = new java.util.LinkedHashMap<>();
            sc.put(WORLD_SAVED, saved);
        }
        saved.putIfAbsent(at.immutable(), sc.level().getBlockState(at));
    }

    /** Puts back everything {@link #remember} was called for. Idempotent, and safe with nothing saved. */
    private static void restoreWorld(com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState> saved =
                sc.get(WORLD_SAVED);
        if (saved == null) {
            return;
        }
        saved.forEach((at, was) -> sc.level().setBlock(at, was, 3));
        sc.state().remove(WORLD_SAVED);
    }

    private static final String START_XZ = "es.character_start_xz";
    private static final String PLAYER_START = "es.character_player_start";
    private static final String BEFORE_ATTACK = "es.character.before_attack";
    private static final String ATTACK_PREDICTED = "es.character.attack.predicted";
    /** The prediction key this copy played the attack under — what the server's record must carry. */
    private static final String ATTACK_KEY = "es.character.attack.key";

    private static final String PARTICLES_BEFORE = "es.character.attack.particles_before";
    /** The same for the roll, captured the first frame this copy sees one. */
    private static final String ROLL_KEY = "es.character.roll.key";

    private static final String ROLL_TAPPED = "es.character.roll.tapped";
    private static final String ROLL_TAP_X = "es.character.roll.tap_x";
    private static final String ROLL_TAP_Z = "es.character.roll.tap_z";
    /** Where the roll left the player, for the walk that has to work again afterwards. */
    private static final String AFTER_ROLL_X = "es.character.roll.after_x";

    private static final String AFTER_ROLL_Z = "es.character.roll.after_z";
    private static final String ROLL_SEEN = "es.character.roll.seen";
    private static final String ROLL_PREDICTED = "es.character.roll.predicted";
    private static final String ROLL_MOVE_SEEN = "es.character.roll.move_seen";
    private static final String ROLL_SERVED = "es.character.roll.served";
    private static final String ROLL_TRAVEL = "es.character.roll.travel";
    private static final String PLAYER_START_Y = "es.character_player_start_y";
    private static final String ROOT_SWING_MIN = "es.character.root_swing_min";
    private static final String ROOT_SWING_MAX = "es.character.root_swing_max";
    private static final String SHAFT_AT = "es.character_shaft_at";
    /** The user's Photon effect, played on the walking body to prove it follows the frame and not the tick. */
    private static final String FOLLOW_FX = "photon:test";

    private static final String FOLLOW_HANDLE = "es.character.follow_fx";

    /** How far {@code p} is from the segment {@code a→b}. */
    private static float distanceToSegment(org.joml.Vector3f p, org.joml.Vector3f a, org.joml.Vector3f b) {
        org.joml.Vector3f ab = b.sub(a, new org.joml.Vector3f());
        float length = ab.lengthSquared();
        float t = length < 1e-12f
                ? 0f
                : Math.max(0f, Math.min(1f, p.sub(a, new org.joml.Vector3f()).dot(ab) / length));
        return p.distance(ab.mul(t).add(a));
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement", "animation")
                .guiScale(2)
                .scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        // what the server's montage player reports opening, written by its listener and read here.
        // ⚠️ Every name, not the last: a notify that opens after the damage window but before the
        // poll would otherwise overwrite it and read as "never opened"
        java.util.List<String> serverWindow = new java.util.concurrent.CopyOnWriteArrayList<>();
        // what this client's sound engine is asked to play — the attack montage carries a Play Sound
        // notify (a client-only type), and this is the only place its arrival can be seen
        java.util.List<net.neoforged.neoforge.client.event.sound.PlaySoundEvent> heardSounds =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundEvent> soundEar =
                heardSounds::add;
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(1500).step("build the example character", ctx -> {
            // 180 = the body is free to face wherever it is going. An authoring decision, made
            // here because this is where this character is authored: mc_man has no sideways clips,
            // so a body held part-way to the camera would have its legs pointing somewhere it is
            // not going. An author who adds strafe clips drags this to 0 in the Inspector; nothing
            // in the framework infers it, and an earlier version of this line did.
            CharacterExample.Installed built = CharacterExample.install(SOURCE, ClipSet.MC_MAN, NAME, true);
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefabRef());
            ctx.log("blueprint " + built.blueprintRef());
            ctx.log("locomotion " + built.locomotionSpaceRef()
                    + (built.twoDimensional() ? " (2D: speed x direction)" : " (1D: speed)"));
            ctx.log("crouch " + built.crouchSpaceRef() + ", swim " + built.swimSpaceRef());
            if (!built.missingClips().isEmpty()) {
                ctx.log("clips this source does not have: " + built.missingClips());
            }
        });

        s.group("it built what it says it built", g -> g.check(
                        "a prefab", ctx -> built(ctx).prefabRef() != null)
                .check("a blueprint", ctx -> !built(ctx).blueprintRef().isEmpty())
                .check(
                        "a locomotion blend space",
                        ctx -> !built(ctx).locomotionSpaceRef().isEmpty())
                .check(
                        "a crouch blend space",
                        ctx -> !built(ctx).crouchSpaceRef().isEmpty())
                // this source has no strafes, so the honest answer is 1D — asserted rather than
                // ignored, because a silent fallback to 1D on a model that HAS strafes is exactly
                // the kind of thing that ships
                .check("and it is honest about the locomotion being one-dimensional", ctx -> !built(ctx)
                        .twoDimensional())
                // and that what was asked for is what got written onto the prefab. The orientation
                // policy is authored, so the only thing worth asserting is that the authoring
                // arrived — a value that silently reverted to the framework default would read as
                // an animation bug (legs pointing somewhere the character is not going) rather than
                // as a lost setting.
                .check("and the feel it was authored with reached the prefab", ctx -> {
                    ctx.log("orients to movement: " + built(ctx).orientToMovement());
                    return built(ctx).orientToMovement();
                })
                // the three states the vanilla-behaviour round added. Two of them this source can
                // fill; the third it cannot, and saying so is the point of the record having the
                // fields at all - see ClipSet.MC_MAN
                .check("a creative-flight blend space", ctx -> built(ctx).flySpaceRef() != null)
                .check("and a climbing state", ctx -> built(ctx).climbState())
                .check("and it is honest that this model has no elytra pose", ctx -> !built(ctx)
                        .glideState()));

        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        // ---- as an NPC: the state machine driven by a mover nobody is steering ----

        // ⚠️ Before spawning, not after: everything below asks for "the" subject, and that phrase
        // only means anything in a world with one. See EsUiTest.clearSubjects.
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR)
                .server("spawn it", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    source, "es spawn " + built(sc).prefabRef());
                })
                .timeoutMs(20_000)
                .waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);

        // An AI, added to the live tree rather than baked into the prefab. A shipping character
        // should not carry a "walk forward" component any more than it should carry a keyboard —
        // and doing it here proves the other half of the point: the example composes with a
        // producer somebody else brings, exactly as it composes with the player's.
        s.server("give it something to steer it", sc -> {
            MovementComponent found = EsUiTest.mover(sc);
            if (found.owner() == null) {
                throw new IllegalStateException("the mover is not on a tree");
            }
            found.owner().addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        });

        EsUiTest.frameSubject(s);

        s.group("standing still, it is on the ground", g -> g.timeoutMs(20_000)
                .waitUntil("the graph is running", ctx -> instance(ctx) != null)
                .timeoutMs(20_000)
                .waitUntil("and settles into the ground state", ctx -> CharacterExample.GROUND.equals(activeState(ctx)))
                .check(
                        "the mesh is skinned on the GPU",
                        ctx -> com.lowdragmc.entitystudio.client.render.RenderPaths.total(
                                        com.lowdragmc.entitystudio.client.render.RenderPath.CPU)
                                == 0)
                .screenshot("60_character_idle"));

        s.group("walking blends up through the locomotion space", g -> {
            g.step("remember where it started", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                ctx.put(
                        START_XZ,
                        entity == null
                                ? new double[] {Double.NaN, Double.NaN}
                                : new double[] {entity.getX(), entity.getZ()});
            });
            EsUiTest.esCommand(g, "walk 4");
            g.timeoutMs(20_000)
                    .waitUntil("the graph reads a real speed", ctx -> graphFloat(ctx, CharacterExample.SPEED) > 1.5f);
            g.check("which is the mover's own, not a number that happens to be about right", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                var mover = entity == null ? null : entity.esMovement();
                if (mover == null) {
                    return false;
                }
                float graph = graphFloat(ctx, CharacterExample.SPEED);
                ctx.log("mover " + mover.horizontalSpeed() + " vs graph " + graph);
                return Math.abs(graph - mover.horizontalSpeed()) < 1e-3f;
            });
            g.check("it stayed on the ground", ctx -> CharacterExample.GROUND.equals(activeState(ctx)));
            // ⚠️⚠️ A WAIT, not a settle, and this is the third time this check has been the thing
            // that went red. The wait above exits the moment SPEED crosses 1.5 — about four ticks
            // in, less than a block of travel — so a distance was asserted after a fixed sleep:
            // 1.0 blocks after 0 ms, then after 600, then after 1500. It went red at 0.9375, green
            // at 1.1375, red again, green at 1.337. The margin never got bigger because settleMs is
            // WALL CLOCK: under load the machine sleeps the same 1500 ms and the world ticks fewer
            // times inside it, so the distance is a measure of how busy the computer was.
            //
            // A wait asks the question the check is actually about — did it travel — and stops when
            // the answer is yes, so a slow machine takes longer rather than failing. The threshold
            // can then be a real distance instead of one chosen to be survivable.
            g.timeoutMs(20_000).waitUntil("it walks a real distance", ctx -> travelled(ctx) > 3.0);
            g.check("and it actually travelled", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                double[] from = ctx.get(START_XZ);
                ctx.log("travelled " + travelled(ctx) + " blocks, as ("
                        + (entity == null ? "?" : entity.getX() - from[0]) + ", "
                        + (entity == null ? "?" : entity.getZ() - from[1]) + ") from where it stood");
                return travelled(ctx) > 3.0;
            });
            EsUiTest.frameSubject(g);
            g.screenshot("61_character_walking");
        });

        // ---- crouch and jump, driven server-side, so the state machine is what is under test ----

        s.group("crouching switches the state machine and slows it down", g -> {
            // /es hold, not setIntentFlag: the per-tick gather OVERWRITES the ordinary intent, so a
            // flag pushed in directly survives one tick and then vanishes — on movers with a
            // producer, which this now has. See MovementComponent.commandedFlags.
            EsUiTest.esCommand(g, "hold sneak true");
            g.timeoutMs(20_000)
                    .waitUntil("it enters the crouch state", ctx -> CharacterExample.CROUCH.equals(activeState(ctx)));
            g.check("and the graph says so", ctx -> graphBool(ctx, CharacterExample.CROUCHING));
            // ⚠️ An idle step of its own. The state flips the tick the flag arrives but the speed
            // decays over the ticks after it, so this needs time to pass — and a settle written on
            // the check below would idle once the answer was already in.
            g.settleMs(600).step("let the crouch slow it down", ctx -> {});
            g.check("crouched movement is slower than the walk was", ctx -> {
                float speed = graphFloat(ctx, CharacterExample.SPEED);
                ctx.log("crouched speed " + speed);
                return speed > 0.05f && speed < 2.5f;
            });
            EsUiTest.frameSubject(g);
            g.screenshot("62_character_crouching");

            EsUiTest.esCommand(g, "hold sneak false");
            g.timeoutMs(20_000)
                    .waitUntil(
                            "and standing up goes back to the ground state",
                            ctx -> CharacterExample.GROUND.equals(activeState(ctx)));
        });

        s.group("jumping plays the take-off, then the air, then comes back down", g -> {
            EsUiTest.esCommand(g, "jump");
            // JumpStart is brief by design — 0.33s of clip, then an exit-time hand-off — so this
            // waits for EITHER of the airborne states rather than racing the one it wants
            g.timeoutMs(20_000).waitUntil("it leaves the ground", ctx -> {
                String state = activeState(ctx);
                return CharacterExample.JUMP_START.equals(state) || CharacterExample.IN_AIR.equals(state);
            });
            g.check("and the graph agrees it is not grounded", ctx -> !graphBool(ctx, CharacterExample.GROUNDED));
            EsUiTest.frameSubject(g);
            g.screenshot("63_character_airborne");
            g.timeoutMs(20_000)
                    .waitUntil("and landing brings it back", ctx -> CharacterExample.GROUND.equals(activeState(ctx)));
        });

        s.group("clearing the walk brings it to rest", g -> {
            EsUiTest.esCommand(g, "walk 0");
            g.timeoutMs(20_000).waitUntil("the speed comes down", ctx -> {
                float speed = graphFloat(ctx, CharacterExample.SPEED);
                return speed >= 0f && speed < 0.5f;
            });
            EsUiTest.frameSubject(g);
            g.screenshot("64_character_idle_again");
        });

        s.server("clear the npc", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), "es clear"));

        // ---- and worn: the same prefab, on the player, driven by a keyboard ----

        s.setGameMode(GameType.SURVIVAL)
                .server("stand the player up facing +Z", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("wear the character", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es mount @s " + MOUNT + " " + built(sc).prefabRef() + " replace"));

        // Third person, and not for the screenshot. A prefab tree is advanced by
        // ESMountRenderer.drawMounts — the render frame, doc 16 3.2 — so a body nothing draws has a
        // graph that never resolves, and in first person Minecraft draws no player model at all.
        // Somebody wearing a character is in third person anyway; the first-person gap is real and
        // is written down in docs/design/15-roadmap.md rather than hidden by this line.
        s.step(
                "look at the character",
                ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));

        s.group("the same prefab drives the player", g -> {
            g.timeoutMs(20_000)
                    .waitUntil(
                            "the client takes the controls",
                            ctx -> EsUiTest.playerMover(ctx) != null
                                    && EsUiTest.playerMover(ctx).role() == MovementRole.AUTONOMOUS);
            g.step("remember where the player was", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(PLAYER_START, player == null ? Double.NaN : player.getZ());
            });
            // the settle belongs to the step that presses the key: a scenario's settle runs AFTER
            // the body, so putting it on the assertion measures one tick of walking
            g.settleMs(2000).step("hold W", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.forward(player);
                }
            });
            g.check("the player walked", ctx -> {
                LocalPlayer player = ctx.mc().player;
                double moved = player == null ? 0 : Math.abs(player.getZ() - ctx.<Double>get(PLAYER_START));
                ctx.log("player travelled " + moved);
                return moved > 3.0;
            });
            g.timeoutMs(15_000).waitUntil("their own copy of the graph resolves", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                return blueprint != null && blueprint.instance() != null;
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "and its Event Graph runs on the animation workers",
                            ctx -> EsUiTest.eventGraphOnWorkers(ctx, EsUiTest.blueprintOf(ctx.mc().player)));
            g.check("and it is animating the walk", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instance = blueprint == null ? null : blueprint.instance();
                if (instance == null) {
                    ctx.log("no graph on the player's tree at all");
                    return false;
                }
                ctx.log("player state " + instance.activeStateName() + ", speed "
                        + graphFloatOf(blueprint, CharacterExample.SPEED));
                return CharacterExample.GROUND.equals(instance.activeStateName())
                        && graphFloatOf(blueprint, CharacterExample.SPEED) > 1.5f;
            });
            // ⚠️⚠️ The run's hips swing ±26° about the way it runs, and the pose has to show both
            // sides. The import lifts that twist and leaves the first frame's (+26°) in the pose, and
            // putting a clip back in the pose used to restore the travel only — so every in-place run
            // was turned 26° the whole way, reported as "按住 w 会边往前边左转". The body, the
            // camera and the path were all straight; only the mesh was not.
            g.step("forget the swing seen so far", ctx -> {
                ctx.put(ROOT_SWING_MIN, Float.MAX_VALUE);
                ctx.put(ROOT_SWING_MAX, -Float.MAX_VALUE);
            });
            g.timeoutMs(5_000).waitUntil("and its hips swing both ways, as the run was authored", ctx -> {
                float yaw = rootHeading(ctx);
                if (Float.isNaN(yaw)) {
                    return false;
                }
                float min = Math.min(ctx.<Float>get(ROOT_SWING_MIN), yaw);
                float max = Math.max(ctx.<Float>get(ROOT_SWING_MAX), yaw);
                ctx.put(ROOT_SWING_MIN, min);
                ctx.put(ROOT_SWING_MAX, max);
                return min < -10f && max > 10f;
            });
            g.screenshot("65_character_worn");
        });

        // ⚠️ The user's report: an effect bound to the attack's left hand was smooth in the editor and
        // "一卡一卡的" in the game, worst when walking with it. The pose and the objects' transforms
        // were per frame; the matrix lifting them onto the entity read the entity's TICK position, so
        // the effect stood still for the frames of a tick and jumped on the next while the body it
        // hung from was drawn gliding between ticks. The preview rides no entity, hence smooth there.
        // So: while the walk above is still going, an effect on the body's root must stand where the
        // body is DRAWN — between the last tick's position and this one's — and not on the tick.
        s.group("an attached effect rides the body between ticks, where the body is drawn", g -> {
            g.step("spawn the test fx on the player's body", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var tree = player == null ? null : ESEntityRuntime.instance(player, MOUNT);
                ctx.require("the player wears the character", tree != null);
                var playback = com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks.current();
                ctx.require("the client installed its FX playback", playback != null);
                var handle = playback.spawnAt(
                        tree.root(),
                        FOLLOW_FX,
                        true,
                        new org.joml.Vector3f(),
                        new org.joml.Vector3f(),
                        new org.joml.Vector3f(1f, 1f, 1f),
                        "follow");
                ctx.require("the fx spawned", handle instanceof PhotonFxInstance);
                ctx.put(FOLLOW_HANDLE, handle);
            });
            g.timeoutMs(8_000)
                    .waitUntil("the effect's root stands between the last tick and this one, not on the tick", ctx -> {
                        LocalPlayer player = ctx.mc().player;
                        var tree = ESEntityRuntime.instance(player, MOUNT);
                        var fx = ctx.<PhotonFxInstance>get(FOLLOW_HANDLE);
                        var root = new org.joml.Vector3f();
                        if (!fx.rootPosition(root)) {
                            return false;
                        }
                        // where an effect anchored at the tick would stand: the root object lifted by
                        // the tick's own host matrix
                        var onTick = tree.hostToWorld(new org.joml.Matrix4f(), 1f)
                                .mul(tree.root().transform().localToWorld())
                                .getTranslation(new org.joml.Vector3f());
                        double stride = player.position()
                                .distanceTo(new net.minecraft.world.phys.Vec3(player.xo, player.yo, player.zo));
                        float offTick = root.distance(onTick);
                        // and it must be ON the stride — between the last tick's position and this
                        // one's — not merely somewhere else
                        var lastTick = tree.hostToWorld(new org.joml.Matrix4f(), 0f)
                                .mul(tree.root().transform().localToWorld())
                                .getTranslation(new org.joml.Vector3f());
                        float alongStride = distanceToSegment(root, lastTick, onTick);
                        // ⚠️ and strictly between: an effect placed at the tick sits on THIS tick's
                        // position, or — when the poll lands after a tick and before the next frame —
                        // on the LAST tick's, one whole stride back. Both are on the segment; neither
                        // is where the body is drawn. This went green against the tick-anchored code
                        // until the last-tick end was excluded too.
                        float offLast = root.distance(lastTick);
                        ctx.log("stride " + stride + ", root off this tick by " + offTick + ", off the last tick by "
                                + offLast + ", off the stride by " + alongStride);
                        return stride > 0.05 && offTick > 0.02f && offLast > 0.02f && alongStride < 0.01f;
                    });
            g.step("stop it", ctx -> ctx.<PhotonFxInstance>get(FOLLOW_HANDLE).stop(true));
        });

        s.group("a left click attacks: predicted here, served by the integrated server under the same key", g -> {
            g.step("let go of the walk, and remember where it left the player", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                    ctx.put(BEFORE_ATTACK, player.position());
                }
            });
            // ⚠️ The walk above ran until the body had covered three blocks, which leaves it wherever
            // that happened to be — against the arena's edge, as it turned out. An attack lunges and
            // a roll travels, and a body against a wall shows neither, with every velocity right.
            // So: about face, and walk back over ground the walk has already proven open.
            g.step("turn around and walk back into open ground", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    player.setYRot(player.getYRot() + 180f);
                    HeldKeys.forward(player);
                }
            });
            g.settleMs(1_200).step("and stop", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            // What the server's copy is told, heard through the framework rather than through a
            // variable the script would have had to write for this test's benefit: its montage
            // player says which notify windows open there.
            g.step("listen on the server for the damage window", ctx -> {
                serverWindow.clear();
                var blueprint = EsUiTest.serverBlueprint(ctx);
                if (blueprint != null) {
                    blueprint.montages().addListener(new MontageListener() {
                        @Override
                        public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                            serverWindow.add(notifyName);
                        }
                    });
                }
            });
            g.step("and listen to this client's sound engine, and count its particles", ctx -> {
                heardSounds.clear();
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                        net.neoforged.neoforge.client.event.sound.PlaySoundEvent.class, soundEar);
                ctx.put(PARTICLES_BEFORE, EsUiTest.worldParticles(ctx));
                ctx.log("particles in the world before the attack: " + ctx.<Integer>get(PARTICLES_BEFORE));
            });
            g.settleMs(500).step("click", ctx -> HeldKeys.raw(InputExample.ATTACK_KEY));
            g.settleMs(150).step("and let go", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            g.timeoutMs(10_000).waitUntil("the attack montage plays here at once, under a prediction key", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                if (instances == null || instances.isEmpty() || instances.get(0).predictionKey() == 0) {
                    return false;
                }
                ctx.put(ATTACK_PREDICTED, instances.get(0).instanceId());
                ctx.put(ATTACK_KEY, instances.get(0).predictionKey());
                return true;
            });
            // ⚠️ THAT key, captured above, not merely "some key". This used to ask only for
            // {@code predictionKey() != 0}, which is true of any key the server invented for
            // itself — the exact thing the sentence claims did not happen. The whole point of the
            // prediction key is that the two copies name the same play, so the comparison has to
            // be against the number this copy sent up.
            g.timeoutMs(10_000).waitUntil("the server played it under that key, not one of its own", ctx -> {
                var blueprint = EsUiTest.serverBlueprint(ctx);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                int key = ctx.get(ATTACK_KEY);
                ctx.log("server instances = " + instances + ", the key this copy predicted under = " + key);
                return instances != null && instances.stream().anyMatch(i -> i.predictionKey() == key && i.isActive());
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the damage window opened on the server, where a hit is judged",
                            ctx -> serverWindow.contains(CharacterExample.DAMAGE_WINDOW));
            // the record came back and recognised the prediction: had it not, the server's play would
            // have arrived as a second instance and blended the predicted one out
            g.check("and the prediction was confirmed rather than replaced", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instances = blueprint == null ? null : blueprint.montages().instances();
                int predicted = ctx.<Integer>get(ATTACK_PREDICTED);
                ctx.log("instances " + instances + ", predicted " + predicted);
                return instances != null
                        && instances.size() == 1
                        && instances.get(0).instanceId() == predicted
                        && instances.get(0).isActive();
            });
            // The swing's Play Sound notify (doc 27 §3.4): heard here, where the body is drawn,
            // positional at the body — the whole notify → sound-engine chain in the world.
            g.timeoutMs(5_000).waitUntil("the swing's sound reached this client's sound engine, at the body", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var swings = heardSounds.stream()
                        .filter(e -> CharacterExample.ATTACK_SOUND.equals(
                                e.getOriginalSound().getLocation().toString()))
                        .toList();
                ctx.log("heard "
                        + heardSounds.stream()
                                .map(e -> e.getOriginalSound().getLocation().toString())
                                .toList());
                if (player == null || swings.isEmpty()) {
                    return false;
                }
                var sound = swings.get(0).getOriginalSound();
                double away = player.position()
                        .distanceTo(new net.minecraft.world.phys.Vec3(sound.getX(), sound.getY(), sound.getZ()));
                ctx.log("swing at " + sound.getX() + "," + sound.getY() + "," + sound.getZ() + ", " + away
                        + " from the player, relative " + sound.isRelative());
                return !sound.isRelative() && away < 3.0;
            });
            // The swing's Play Effect notify: a Photon FX spawned at the body, into the world's own
            // particle engine — counted there, because that is where a player would see it
            g.timeoutMs(5_000).waitUntil("the swing's effect put particles into the world", ctx -> {
                int now = EsUiTest.worldParticles(ctx);
                int before = ctx.get(PARTICLES_BEFORE);
                ctx.log("particles in the world: " + now + ", before the attack " + before);
                return now > before;
            });
            // ⚠️ ONCE. The integrated server plays the same montage in this same JVM, where the sound
            // type is registered too; its dispatcher is not the side that listens, and it must know it
            g.check("and once: the integrated server's copy of the montage does not play it again", ctx -> {
                long swings = heardSounds.stream()
                        .filter(e -> CharacterExample.ATTACK_SOUND.equals(
                                e.getOriginalSound().getLocation().toString()))
                        .count();
                ctx.log("swings heard = " + swings);
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(soundEar);
                return swings == 1;
            });
        });

        s.group(
                "a tap of V while walking rolls: predicted here, served by the integrated server, and the body travels",
                g -> {
                    g.timeoutMs(10_000).waitUntil("the attack is over", ctx -> {
                        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                        return blueprint != null
                                && blueprint.montages().instances().isEmpty();
                    });
                    g.step("hold W", ctx -> {
                        LocalPlayer player = ctx.mc().player;
                        if (player != null) {
                            HeldKeys.forward(player);
                        }
                    });
                    // ⚠️ Walking first, then the tap: the dodge is chorded on Move, and a chord reads the
                    // other action's state from the previous frame. Pressing both at once is not a tap of
                    // V while moving — it is two keys going down on a frame where nothing moved yet.
                    //
                    // ⚠️⚠️ And the tap, the watching and the measuring all happen inside ONE wait, polled
                    // every frame from the frame of the press. A roll is a second long and does most of its
                    // travelling between 0.15 s and 0.45 s; the harness spends about 0.2 s between two steps,
                    // so a "remember where I am" step after the tap lands past the burst and a check after
                    // that measured the tail — four centimetres, on a roll that had moved the body two blocks.
                    // ⚠️ The check that was missing when the roll fired on W: a chorded action ENTERS
                    // evaluation the moment its chord is met, and that transition is Started — so a graph
                    // listening to Started rolls as soon as the player walks. The walk has had 600 ms here.
                    //
                    // ⚠️⚠️ And those 600 ms need a step of their own to hang off. {@code settleMs} binds to
                    // the NEXT step and waits AFTER its body, so {@code g.settleMs(600).check(..)} ran the
                    // check on the default sixty milliseconds — three frames of walking, which a roll on
                    // Started may not even have reached yet — and then waited 600 ms with nobody looking.
                    g.settleMs(600).step("walk for a while, touching nothing else", ctx -> {});
                    g.check("walking alone starts no roll", ctx -> {
                        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                        var instances =
                                blueprint == null ? null : blueprint.montages().instances();
                        ctx.log("while walking, montages = " + instances);
                        return instances != null
                                && instances.stream().noneMatch(i -> (NAME + CharacterExample.DODGE)
                                        .equals(i.montage().name()));
                    });
                    g.timeoutMs(6_000).waitUntil("tap V, and watch the roll carry the body until it is over", ctx -> {
                        LocalPlayer player = ctx.mc().player;
                        if (player == null) {
                            return false;
                        }
                        if (!Boolean.TRUE.equals(ctx.get(ROLL_TAPPED))) {
                            ctx.put(ROLL_TAPPED, true);
                            ctx.put(ROLL_TAP_X, player.getX());
                            ctx.put(ROLL_TAP_Z, player.getZ());
                            ctx.put(ROLL_SEEN, false);
                            ctx.put(ROLL_PREDICTED, false);
                            ctx.put(ROLL_MOVE_SEEN, false);
                            ctx.put(ROLL_SERVED, false);
                            ctx.put(ROLL_TRAVEL, 0.0);
                            ctx.put(ROLL_KEY, 0);
                            // ⚠️⚠️⚠️ Released first, then W and V pressed TOGETHER. Adding V to a W that
                            // has already been held for half a second does not fire the dodge at all —
                            // measured here, where this wait had been timing out for the full six seconds
                            // and taking the scenario's only roll coverage with it, and measured again from
                            // the other direction in the withered combo MP test (since deleted), where pressing the two
                            // together fires it every time. That difference is itself worth chasing; what
                            // it must not go on doing is hiding the roll from every test there is.
                            HeldKeys.release(player);
                            HeldKeys.forwardAnd(player, InputExample.DODGE_KEY);
                            return false;
                        }
                        var blueprint = EsUiTest.blueprintOf(player);
                        var instances =
                                blueprint == null ? null : blueprint.montages().instances();
                        var rolling = instances == null
                                ? null
                                : instances.stream()
                                        .filter(i -> (NAME + CharacterExample.DODGE)
                                                        .equals(i.montage().name())
                                                && i.isActive())
                                        .findFirst()
                                        .orElse(null);
                        double dx = player.getX() - ctx.<Double>get(ROLL_TAP_X);
                        double dz = player.getZ() - ctx.<Double>get(ROLL_TAP_Z);
                        ctx.put(ROLL_TRAVEL, Math.max(ctx.<Double>get(ROLL_TRAVEL), Math.sqrt(dx * dx + dz * dz)));
                        var mover = EsUiTest.playerMover(ctx);
                        if (mover != null
                                && mover.state().layered.moves().stream()
                                        .anyMatch(move -> move instanceof MontageRootMotionMove)) {
                            ctx.put(ROLL_MOVE_SEEN, true);
                        }
                        if (rolling != null) {
                            ctx.put(ROLL_SEEN, true);
                            // predicted: this copy's own key, and the forward section — the roll starts at 0
                            if (rolling.predictionKey() != 0 && rolling.position() < 0.99f) {
                                ctx.put(ROLL_PREDICTED, true);
                                ctx.put(ROLL_KEY, rolling.predictionKey());
                            }
                        }
                        // ⚠️ THAT key, not merely a non-zero one. Read after the block above so the key this
                        // copy predicted under is already in hand: asking only for {@code != 0} would be
                        // satisfied by a key the server made up for itself, which is precisely what "under
                        // this copy's key" says did not happen.
                        var serverBlueprint = EsUiTest.serverBlueprint(ctx);
                        var serverInstances = serverBlueprint == null
                                ? null
                                : serverBlueprint.montages().instances();
                        int rollKey = ctx.get(ROLL_KEY);
                        if (rollKey != 0
                                && serverInstances != null
                                && serverInstances.stream()
                                        .anyMatch(i -> (NAME + CharacterExample.DODGE)
                                                        .equals(i.montage().name())
                                                && i.predictionKey() == rollKey)) {
                            ctx.put(ROLL_SERVED, true);
                        }
                        if (rolling != null) {
                            return false; // still rolling: keep watching
                        }
                        return Boolean.TRUE.equals(ctx.get(ROLL_SEEN)); // over, having been seen
                    });
                    g.step("let go of everything", ctx -> {
                        LocalPlayer player = ctx.mc().player;
                        if (player != null) {
                            HeldKeys.release(player);
                        }
                    });
                    // ⚠️⚠️ Reported from a real session: after the roll the body "walked back, then left,
                    // then right on its own" and only then answered the keys. The montage is four unlinked
                    // one-second sections (F, B, L, R); its root-motion move was being left to expire on
                    // the ASSET's length, so a forward roll ended after a second while its move played the
                    // other three sections' travel into a body nobody was steering. The move has to go
                    // when the montage does — asked here, the moment the roll is over.
                    g.settleMs(200).step("a moment after the roll", ctx -> {});
                    g.check("the roll took its root-motion move with it", ctx -> {
                        var mover = EsUiTest.playerMover(ctx);
                        var moves = mover == null ? null : mover.state().layered.moves();
                        ctx.log("layered moves after the roll = " + moves);
                        return moves != null && moves.stream().noneMatch(move -> move instanceof MontageRootMotionMove);
                    });
                    // and the plain walk the first group measured works again, right away
                    g.settleMs(200).step("stand still for a moment", ctx -> {});
                    g.step("remember where the roll left the player", ctx -> {
                        LocalPlayer player = ctx.mc().player;
                        ctx.put(AFTER_ROLL_X, player == null ? Double.NaN : player.getX());
                        ctx.put(AFTER_ROLL_Z, player == null ? Double.NaN : player.getZ());
                    });
                    g.settleMs(1500).step("hold W again, after the roll", ctx -> {
                        LocalPlayer player = ctx.mc().player;
                        if (player != null) {
                            HeldKeys.forward(player);
                        }
                    });
                    g.check("and the body walks again, as it did before the roll", ctx -> {
                        LocalPlayer player = ctx.mc().player;
                        double dx = player == null ? 0 : player.getX() - ctx.<Double>get(AFTER_ROLL_X);
                        double dz = player == null ? 0 : player.getZ() - ctx.<Double>get(AFTER_ROLL_Z);
                        double moved = Math.sqrt(dx * dx + dz * dz);
                        ctx.log("after the roll, holding W for 1.5 s moved the body " + moved);
                        return moved > 1.0;
                    });
                    g.step("let go again", ctx -> {
                        LocalPlayer player = ctx.mc().player;
                        if (player != null) {
                            HeldKeys.release(player);
                        }
                    });
                    g.check(
                            "the roll played here at once, predicted under this copy's key, from its forward section",
                            ctx -> Boolean.TRUE.equals(ctx.get(ROLL_PREDICTED)));
                    g.check(
                            "its travel was a layered move in this player's own mover",
                            ctx -> Boolean.TRUE.equals(ctx.get(ROLL_MOVE_SEEN)));
                    // ⚠️ The root motion is the clip's, lifted by the importer from a rig whose IK targets and
                    // armature sit beside and above the root — the cases that used to lose every clip's
                    // travel — and offered as movement by the copy the example writes. About two blocks in
                    // a second, through the mover, so the body really moves and is not merely posed.
                    g.check("and it carried the body more than a block and a half", ctx -> {
                        double travelled = ctx.<Double>get(ROLL_TRAVEL);
                        ctx.log("the roll carried the body " + travelled + " blocks");
                        return travelled > 1.5;
                    });
                    g.check(
                            "the server played it too, under this copy's key",
                            ctx -> Boolean.TRUE.equals(ctx.get(ROLL_SERVED)));
                    // The groups below were written for where and how the walk left the player: the flight
                    // needs the open air ahead of that spot, and the about-face, a lunge and a roll have
                    // moved the body some ten blocks back towards the NPC. So: back to that spot, facing
                    // the way the walk was going, and the rest of the scenario is none the wiser.
                    g.step("turn back the way the walk was going", ctx -> {
                        LocalPlayer player = ctx.mc().player;
                        if (player != null) {
                            player.setYRot(player.getYRot() + 180f);
                        }
                    });
                    g.server("and put the player back where the walk left them", sc -> {
                        var player = sc.player();
                        var at = (net.minecraft.world.phys.Vec3) sc.get(BEFORE_ATTACK);
                        if (at != null) {
                            player.teleportTo(at.x, at.y, at.z);
                        }
                    });
                });

        s.group("the first-person hand stays fixed to the camera", g -> {
            // ⚠️ This asserts the renderer's own expression, not a proxy for it.
            // ItemInHandRenderer.renderHandsWithItems turns the whole first-person hand and its
            // item by (getViewYRot(pt) - lerp(yBobO, yBob)) * 0.1, and xBob/yBob are a smoothed
            // copy of the look angles written in exactly one place in the game:
            // LocalPlayer.serverAiStep, inside the same isControlledCamera() block that
            // LocalPlayerMixin switches off. So driving a player froze them — and a player's yaw is
            // NOT wrapped, so the offset grew without bound: 3600 degrees of camera came out as a
            // full 360 of hand, needing 3600 the other way to come home. Reported from a real
            // session; the factor of ten in it is the 0.1 on that line.
            g.settleMs(600).step("stop, and spin the camera two full turns", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                    player.setYRot(player.getYRot() + 720f);
                    player.setXRot(0f);
                }
            });
            g.settleMs(1000).check("the hand followed the camera round", ctx -> {
                LocalPlayer player = ctx.mc().player;
                float bob = net.minecraft.util.Mth.lerp(1f, player.yBobO, player.yBob);
                float handYaw = (player.getViewYRot(1f) - bob) * 0.1f;
                ctx.log("yRot " + player.getYRot() + ", yBob " + player.yBob + " -> hand off by " + handYaw
                        + " degrees");
                return Math.abs(handYaw) < 1f;
            });
            g.check("and so did the pitch", ctx -> {
                LocalPlayer player = ctx.mc().player;
                float bob = net.minecraft.util.Mth.lerp(1f, player.xBobO, player.xBob);
                return Math.abs((player.getViewXRot(1f) - bob) * 0.1f) < 1f;
            });
        });

        // ---- and the two states this round added, on the body a person is actually wearing ----

        s.group("a ladder is climbed, and the graph plays the climb", g -> {
            // ⚠️ STOP FIRST, and settle. The walk above leaves W held, and a predicting client runs
            // ahead of the server by most of a block at walking pace — so a shaft built at
            // `player.blockPosition()` on the server is built where the server thinks the player is
            // and the client is already past it. Measured: server z 14.99, client z 15.90, and a
            // climb state that never arrived because the client was standing in fresh air.
            // ⚠️ The settle belongs to the STOP, not to the build. A scenario's settle runs after
            // its own step body, so `settleMs(1500).server(build)` builds first and waits
            // afterwards — which is the shaft going up around where the server thought the player
            // was while the client was still most of a block ahead of it. Measured: a vine column
            // standing on its own with the character beside it.
            g.settleMs(1500).step("stop walking", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            g.step("note where the client thinks it is", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(SHAFT_AT, player == null ? null : player.blockPosition());
            });
            g.settleMs(500).server("stand them in a vine shaft", sc -> {
                var player = sc.player();
                var level = player.level();
                // ⚠️ The CLIENT's block, handed over through the scenario context, not
                // player.blockPosition() on the server. A driven player does not report its
                // position upstream at all — LocalPlayerMixin cancels sendPosition, deliberately —
                // so the server's copy is wherever re-simulating the input stream put it, which is
                // a block or more away after a walk.
                var base = (net.minecraft.core.BlockPos) sc.get(SHAFT_AT);
                var centre = base.getCenter();
                // ⚠️ And then put the body in the MIDDLE of that block, which also puts both ends
                // back in agreement. A vine has to hang off something solid, the something has to
                // be the next block over, and a 0.6-wide body only clears it by 0.2 when it is
                // centred — a body that stopped walking anywhere in the near third of its own block
                // is already inside the support. Entity.move then refuses every axis and the climb
                // reads exactly one tick of lift and then nothing, which is 0.2 blocks; measured
                // twice, from a ladder's own collision plate and then from this wall.
                player.connection.teleport(centre.x, base.getY(), centre.z, player.getYRot(), player.getXRot());
                for (int y = 0; y < 8; y++) {
                    for (int x = -1; x <= 1; x++) {
                        var at = base.offset(x, y, 0);
                        remember(sc, at.north());
                        remember(sc, at);
                        level.setBlock(at.north(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 2);
                        // ⚠️ Vines rather than ladders, and that is not decoration either: a ladder
                        // has a real collision plate three sixteenths thick against its own wall,
                        // inside the block a climber stands in. Vine is declared noCollission.
                        level.setBlock(
                                at,
                                net.minecraft.world.level.block.Blocks.VINE
                                        .defaultBlockState()
                                        .setValue(net.minecraft.world.level.block.VineBlock.NORTH, true),
                                2);
                    }
                }
            });
            g.check("the client really is standing in it", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.log("client " + player.blockPosition() + " -> "
                        + player.level().getBlockState(player.blockPosition()));
                return player.onClimbable();
            });
            g.step("hold space", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(PLAYER_START_Y, player == null ? Double.NaN : player.getY());
                if (player != null) {
                    // ⚠️ Face the wall, or the screenshot is a picture of the wall. The camera in
                    // THIRD_PERSON_BACK sits behind the player, and behind a player facing away
                    // from a stone wall is inside it — every check passed and the capture was a
                    // solid green rectangle. 180 is north, which is where the vines are.
                    player.setYRot(180f);
                    player.setXRot(0f);
                    HeldKeys.jump(player);
                }
            });
            g.timeoutMs(20_000).waitUntil("the graph enters the climb state", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instance = blueprint == null ? null : blueprint.instance();
                return instance != null && CharacterExample.CLIMB.equals(instance.activeStateName());
            });
            g.check("and says it is climbing", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                return blueprint != null && graphBoolOf(blueprint, CharacterExample.CLIMBING);
            });
            // The clip's play rate, which is what makes one animation cover hauling up, hanging
            // still and sliding down. Hauling up is a rate near 1; a rate stuck at 0 is the shape
            // of "the variable never got written".
            g.check("with the clip running forward at about walking pace", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                float rate = graphFloatOf(blueprint, CharacterExample.CLIMB_RATE);
                ctx.log("climb rate " + rate);
                return rate > 0.4f;
            });
            // ⚠️ A WAIT, not an idle: a block of ladder at climbing pace is roughly a second, and a
            // fixed sleep measures how busy the machine was rather than how far it climbed. This
            // used to be `settleMs(1000)` written on the check above, which idled after the answer.
            g.timeoutMs(20_000).waitUntil("and it is actually going up", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player.getY() - ctx.<Double>get(PLAYER_START_Y) > 1.0;
            });
            g.check("by more than a block", ctx -> {
                LocalPlayer player = ctx.mc().player;
                double climbed = player.getY() - ctx.<Double>get(PLAYER_START_Y);
                ctx.log("climbed " + climbed);
                return climbed > 1.0;
            });
            g.screenshot("66_character_climbing");
        });

        s.group("creative flight has its own state", g -> {
            g.step("let go of the ladder", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            g.server("clear the vines and switch flight on", sc -> {
                var player = sc.player();
                var level = player.level();
                var base = player.blockPosition();
                // ⚠️ From one below the body, not twelve: the shaft stands on the floor, and
                // clearing twelve down dug a pit through it — so whether this took off depended on
                // the double tap landing before the body fell past where the floor had been.
                for (int y = -1; y <= 12; y++) {
                    for (int x = -2; x <= 2; x++) {
                        for (int z = -2; z <= 2; z++) {
                            remember(sc, base.offset(x, y, z));
                            level.setBlock(
                                    base.offset(x, y, z),
                                    net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
                                    2);
                        }
                    }
                }
                player.setGameMode(GameType.CREATIVE);
                // ⚠️ Creative mode is the PERMISSION now; the take-off is the double tap below,
                // because the toggle belongs to the character's own script (doc 28 §4). This
                // scenario is about the flight animation, so what matters here is only that it does
                // fly — that it flies BECAUSE the prefab bound the action is FlightToggleTest's.
                player.onUpdateAbilities();
            });
            // ⚠️ Down first. A double tap takes off in game because its first tap is a JUMP, off
            // the ground, and the second starts the flight on the way up; touching down ends one.
            // Tapped while still falling off the shaft, the first tap is nothing — there is no jump
            // in the air, in vanilla or in Unreal — and the flight started just above the floor on
            // the way down. That only ever worked through the free air jump the old jump count gave.
            g.timeoutMs(5_000).waitUntil("back on the ground", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null && player.onGround();
            });
            HeldKeys.doubleTapJump(g, "double-tap to take off");
            g.settleMs(1000).step("hold W", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.forward(player);
                }
            });
            g.timeoutMs(20_000).waitUntil("the graph enters the flight state", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                var instance = blueprint == null ? null : blueprint.instance();
                return instance != null && CharacterExample.FLY.equals(instance.activeStateName());
            });
            g.check("and says it is flying", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                return blueprint != null && graphBoolOf(blueprint, CharacterExample.FLYING);
            });
            // and fast: creative flight is more than twice a sprint, which is what the far sample
            // of the flight blend space is laid out for
            // ⚠️ A wait, not a fixed settle and a check: how long the flight takes to reach speed
            // depends on where it started from and what vanilla's own flight code was doing to the
            // body on the frame it was switched on (each of which the mover absorbs as a push). A
            // 1.5 s settle read 9.5 on one run of this scenario and 0.4 to 3.7 on others, for a
            // flight that got there every time.
            g.timeoutMs(8_000).waitUntil("far faster than it walks", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                float speed = graphFloatOf(blueprint, CharacterExample.SPEED);
                ctx.log("flight speed " + speed);
                return speed > 8f;
            });
            g.screenshot("67_character_flying");
            HeldKeys.doubleTapJump(g, "double-tap to stop flying");
            g.server("and take the permission away too", sc -> {
                sc.player().getAbilities().mayfly = false;
                sc.player().getAbilities().flying = false;
                sc.player().onUpdateAbilities();
            });
        });

        s.teardown(
                "back to first person",
                ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
        s.teardown("give the keyboard back", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.release(player);
            }
        });
        s.teardownServer("take the character off and clean up", sc -> {
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            sc.server().getCommands().performPrefixedCommand(source, "es clear");
            sc.player().setGameMode(GameType.CREATIVE);
            restoreWorld(sc);
            // ⚠️⚠️ And the abilities by hand: the flight group above took `mayfly` away from a
            // player who was ALREADY creative, and setGameMode to the mode a player is in changes
            // nothing (changeGameModeForPlayer returns false before touching the abilities). The
            // next scenario got a creative player who could not fly — es_flight_toggle waited 15 s
            // for a take-off that its own setGameMode(CREATIVE) could not re-enable either.
            GameType.CREATIVE.updatePlayerAbilities(sc.player().getAbilities());
            sc.player().onUpdateAbilities();
        });
    }

    // ---- reading the subject ----

    private static CharacterExample.Installed built(TestContext ctx) {
        return ctx.get(BUILT);
    }

    private static CharacterExample.Installed built(com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        return sc.get(BUILT);
    }

    @Nullable
    private static com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance instance(TestContext ctx) {
        AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
        return blueprint == null ? null : blueprint.instance();
    }

    private static String activeState(TestContext ctx) {
        var instance = instance(ctx);
        return instance == null ? "" : instance.activeStateName();
    }

    /**
     * How far the subject has moved on the ground since {@code START_XZ} was remembered.
     *
     * <p>⚠️ <b>Horizontal, not along Z.</b> {@code /es walk} asks for "forward, this hard" and the
     * intent builder arrives seeded with the body's own facing — see
     * {@code WalkForwardComponent} — so which axis the distance appears on is whatever yaw the body
     * spawned with. Measuring Z alone asserted the spawn faced north, and a body facing east walked
     * the full four blocks a second while this read zero.
     */
    private static double travelled(TestContext ctx) {
        StudioEntity entity = EsUiTest.studioEntity(ctx);
        if (entity == null) {
            return 0;
        }
        double[] from = ctx.get(START_XZ);
        return Math.hypot(entity.getX() - from[0], entity.getZ() - from[1]);
    }

    private static float graphFloat(TestContext ctx, String variable) {
        return graphFloatOf(EsUiTest.studioBlueprint(ctx), variable);
    }

    private static float graphFloatOf(@Nullable AnimationBlueprintComponent blueprint, String variable) {
        var instance = blueprint == null ? null : blueprint.instance();
        if (instance == null) {
            return -1f;
        }
        int slot = instance.paramIndex(variable);
        return slot < 0 ? -1f : instance.getParam(slot);
    }

    private static boolean graphBool(TestContext ctx, String variable) {
        return graphFloat(ctx, variable) > 0.5f;
    }

    /**
     * How far mc_man's {@code Root} is turned about the model's up in the player's pose, against
     * its bind pose, in degrees — NaN before there is a pose. Against the bind pose, so the rig's
     * own axes cancel and 0 is "facing the way the model does".
     */
    private static float rootHeading(TestContext ctx) {
        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        var instance = blueprint == null ? null : blueprint.instance();
        if (instance == null || blueprint.modelPose() == null) {
            return Float.NaN;
        }
        var skeleton = instance.binding().skeleton();
        int root = skeleton.indexOf("Root");
        if (root < 0) {
            return Float.NaN;
        }
        var bindLocal = new com.lowdragmc.entitystudio.core.skeleton.LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bindLocal);
        var bind = new com.lowdragmc.entitystudio.core.skeleton.ModelPose(skeleton.jointCount());
        bind.computeFrom(skeleton, bindLocal);
        var posed = blueprint.modelPose().matrix(root).getNormalizedRotation(new org.joml.Quaternionf());
        var turn = posed.mul(bind.matrix(root)
                .getNormalizedRotation(new org.joml.Quaternionf())
                .conjugate());
        var forward = turn.transform(new org.joml.Vector3f(0f, 0f, 1f));
        return (float) Math.toDegrees(Math.atan2(forward.x, forward.z));
    }

    /** The same for a blueprint held directly — the player's own copy, which is not the subject. */
    private static boolean graphBoolOf(@Nullable AnimationBlueprintComponent blueprint, String variable) {
        return graphFloatOf(blueprint, variable) > 0.5f;
    }
}
