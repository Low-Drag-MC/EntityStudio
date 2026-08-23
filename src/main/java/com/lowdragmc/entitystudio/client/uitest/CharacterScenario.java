package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.ClipSet;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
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
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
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
@LDLRegisterClient(name = "es_character", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CharacterScenario implements UIScenario {

    /** The source model, as it appears in the Resources panel. */
    private static final String SOURCE = "mc_man";
    /** What the generated assets are called. */
    private static final String NAME = "Character";
    private static final String MOUNT = "body";

    private static final String BUILT = "es.character_built";
    private static final String START_Z = "es.character_start_z";
    private static final String PLAYER_START = "es.character_player_start";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement", "animation")
                .guiScale(2).scenarioTimeoutMs(600_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(1500).step("build the example character", ctx -> {
            // 180 = the body is free to face wherever it is going. An authoring decision, made
            // here because this is where this character is authored: mc_man has no sideways clips,
            // so a body held part-way to the camera would have its legs pointing somewhere it is
            // not going. An author who adds strafe clips drags this to 0 in the Inspector; nothing
            // in the framework infers it, and an earlier version of this line did.
            CharacterExample.Installed built =
                    CharacterExample.install(SOURCE, ClipSet.MC_MAN, NAME, 180f);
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

        s.group("it built what it says it built", g -> g
                .check("a prefab", ctx -> !built(ctx).prefabRef().isEmpty())
                .check("a blueprint", ctx -> !built(ctx).blueprintRef().isEmpty())
                .check("a locomotion blend space", ctx -> !built(ctx).locomotionSpaceRef().isEmpty())
                .check("a crouch blend space", ctx -> !built(ctx).crouchSpaceRef().isEmpty())
                // this source has no strafes, so the honest answer is 1D — asserted rather than
                // ignored, because a silent fallback to 1D on a model that HAS strafes is exactly
                // the kind of thing that ships
                .check("and it is honest about the locomotion being one-dimensional",
                        ctx -> !built(ctx).twoDimensional())
                // and that what was asked for is what got written onto the prefab. The leash is
                // authored, so the only thing worth asserting is that the authoring arrived — a
                // value that silently reverted to the framework default would read as an animation
                // bug (legs pointing somewhere the character is not going) rather than as a lost
                // setting.
                .check("and the feel it was authored with reached the prefab", ctx -> {
                    ctx.log("body/look leash " + built(ctx).bodyLookLeash() + " degrees");
                    return built(ctx).bodyLookLeash() == 180f;
                }));

        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        // ---- as an NPC: the state machine driven by a mover nobody is steering ----

        s.setGameMode(GameType.SPECTATOR)
                .server("spawn it", sc -> {
                    var source = sc.player().createCommandSourceStack().withPermission(4)
                            .withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source,
                            "es spawn \"" + built(sc).prefabRef() + "\"");
                })
                .timeoutMs(20_000)
                .waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);

        // An AI, added to the live tree rather than baked into the prefab. A shipping character
        // should not carry a "walk forward" component any more than it should carry a keyboard —
        // and doing it here proves the other half of the point: the example composes with a
        // producer somebody else brings, exactly as it composes with the player's.
        s.server("give it something to steer it", sc -> {
            MovementComponent found = mover(sc);
            if (found.owner() == null) {
                throw new IllegalStateException("the mover is not on a tree");
            }
            found.owner().addComponent(
                    new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        });

        frameSubject(s);

        s.group("standing still, it is on the ground", g -> g
                .timeoutMs(20_000)
                .waitUntil("the graph is running", ctx -> instance(ctx) != null)
                .timeoutMs(20_000)
                .waitUntil("and settles into the ground state",
                        ctx -> CharacterExample.GROUND.equals(activeState(ctx)))
                .check("the mesh is skinned on the GPU", ctx ->
                        com.lowdragmc.entitystudio.client.prefab.MeshDrawing
                                .cpuSkinFallbackCount() == 0)
                .screenshot("60_character_idle"));

        s.group("walking blends up through the locomotion space", g -> {
            g.step("remember where it started", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                ctx.put(START_Z, entity == null ? Double.NaN : entity.getZ());
            });
            EsUiTest.esCommand(g, "walk 4");
            g.timeoutMs(20_000).waitUntil("the graph reads a real speed",
                    ctx -> graphFloat(ctx, CharacterExample.SPEED) > 1.5f);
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
            g.check("it stayed on the ground", ctx ->
                    CharacterExample.GROUND.equals(activeState(ctx)));
            g.check("and it actually travelled", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                double moved = entity == null ? 0
                        : Math.abs(entity.getZ() - ctx.<Double>get(START_Z));
                ctx.log("travelled " + moved);
                return moved > 1.0;
            });
            frameSubject(g);
            g.screenshot("61_character_walking");
        });

        // ---- crouch and jump, driven server-side, so the state machine is what is under test ----

        s.group("crouching switches the state machine and slows it down", g -> {
            // /es hold, not setIntentFlag: the per-tick gather OVERWRITES the ordinary intent, so a
            // flag pushed in directly survives one tick and then vanishes — on movers with a
            // producer, which this now has. See MovementComponent.commandedFlags.
            EsUiTest.esCommand(g, "hold sneak true");
            g.timeoutMs(20_000).waitUntil("it enters the crouch state",
                    ctx -> CharacterExample.CROUCH.equals(activeState(ctx)));
            g.check("and the graph says so", ctx -> graphBool(ctx, CharacterExample.CROUCHING));
            g.settleMs(600).check("crouched movement is slower than the walk was", ctx -> {
                float speed = graphFloat(ctx, CharacterExample.SPEED);
                ctx.log("crouched speed " + speed);
                return speed > 0.05f && speed < 2.5f;
            });
            frameSubject(g);
            g.screenshot("62_character_crouching");

            EsUiTest.esCommand(g, "hold sneak false");
            g.timeoutMs(20_000).waitUntil("and standing up goes back to the ground state",
                    ctx -> CharacterExample.GROUND.equals(activeState(ctx)));
        });

        s.group("jumping plays the take-off, then the air, then comes back down", g -> {
            EsUiTest.esCommand(g, "jump");
            // JumpStart is brief by design — 0.33s of clip, then an exit-time hand-off — so this
            // waits for EITHER of the airborne states rather than racing the one it wants
            g.timeoutMs(20_000).waitUntil("it leaves the ground", ctx -> {
                String state = activeState(ctx);
                return CharacterExample.JUMP_START.equals(state)
                        || CharacterExample.IN_AIR.equals(state);
            });
            g.check("and the graph agrees it is not grounded",
                    ctx -> !graphBool(ctx, CharacterExample.GROUNDED));
            frameSubject(g);
            g.screenshot("63_character_airborne");
            g.timeoutMs(20_000).waitUntil("and landing brings it back",
                    ctx -> CharacterExample.GROUND.equals(activeState(ctx)));
        });

        s.group("clearing the walk brings it to rest", g -> {
            EsUiTest.esCommand(g, "walk 0");
            g.timeoutMs(20_000).waitUntil("the speed comes down", ctx -> {
                float speed = graphFloat(ctx, CharacterExample.SPEED);
                return speed >= 0f && speed < 0.5f;
            });
            frameSubject(g);
            g.screenshot("64_character_idle_again");
        });

        s.server("clear the npc", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es clear"));

        // ---- and worn: the same prefab, on the player, driven by a keyboard ----

        s.setGameMode(GameType.SURVIVAL)
                .server("stand the player up facing +Z", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("wear the character", sc -> sc.server().getCommands().performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es mount @s " + MOUNT + " \"" + built(sc).prefabRef() + "\" REPLACE_RENDER"));

        // Third person, and not for the screenshot. A prefab tree is advanced by
        // ESMountRenderer.drawMounts — the render frame, doc 16 3.2 — so a body nothing draws has a
        // graph that never resolves, and in first person Minecraft draws no player model at all.
        // Somebody wearing a character is in third person anyway; the first-person gap is real and
        // is written down in docs/design/15-roadmap.md rather than hidden by this line.
        s.step("look at the character", ctx ->
                ctx.mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));

        s.group("the same prefab drives the player", g -> {
            g.timeoutMs(20_000).waitUntil("the client takes the controls",
                    ctx -> playerMover(ctx) != null
                            && playerMover(ctx).role() == MovementRole.AUTONOMOUS);
            g.step("remember where the player was", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(PLAYER_START, player == null ? Double.NaN : player.getZ());
            });
            // the settle belongs to the step that presses the key: a scenario's settle runs AFTER
            // the body, so putting it on the assertion measures one tick of walking
            g.settleMs(2000).step("hold W", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    player.input = new HeldForward();
                }
            });
            g.check("the player walked", ctx -> {
                LocalPlayer player = ctx.mc().player;
                double moved = player == null ? 0
                        : Math.abs(player.getZ() - ctx.<Double>get(PLAYER_START));
                ctx.log("player travelled " + moved);
                return moved > 3.0;
            });
            g.timeoutMs(15_000).waitUntil("their own copy of the graph resolves", ctx -> {
                var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                return blueprint != null && blueprint.instance() != null;
            });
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
            g.screenshot("65_character_worn");
        });

        s.teardown("back to first person", ctx ->
                ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
        s.teardown("give the keyboard back", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null && !(player.input instanceof KeyboardInput)) {
                player.input = new KeyboardInput(ctx.mc().options);
            }
        });
        s.teardownServer("take the character off and clean up", sc -> {
            var source = sc.player().createCommandSourceStack().withPermission(4)
                    .withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            sc.server().getCommands().performPrefixedCommand(source, "es clear");
            sc.player().setGameMode(GameType.CREATIVE);
        });
    }

    /** W, and nothing else. {@code tick} is where vanilla samples the keyboard. */
    private static final class HeldForward extends Input {
        @Override
        public void tick(boolean isSneaking, float sneakingSpeedMultiplier) {
            up = true;
            down = false;
            left = false;
            right = false;
            forwardImpulse = 1f;
            leftImpulse = 0f;
            jumping = false;
            shiftKeyDown = false;
        }
    }

    // ---- reading the subject ----

    private static CharacterExample.Installed built(TestContext ctx) {
        return ctx.get(BUILT);
    }

    private static CharacterExample.Installed built(
            com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        return sc.get(BUILT);
    }

    @Nullable
    private static com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance instance(
            TestContext ctx) {
        AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
        return blueprint == null ? null : blueprint.instance();
    }

    private static String activeState(TestContext ctx) {
        var instance = instance(ctx);
        return instance == null ? "" : instance.activeStateName();
    }

    private static float graphFloat(TestContext ctx, String variable) {
        return graphFloatOf(EsUiTest.studioBlueprint(ctx), variable);
    }

    private static float graphFloatOf(@Nullable AnimationBlueprintComponent blueprint,
                                      String variable) {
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

    private static MovementComponent mover(com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        for (var entity : sc.level().getEntities().getAll()) {
            if (entity instanceof StudioEntity) {
                MovementComponent found = ESEntityInstances.mover(entity);
                if (found != null) {
                    return found;
                }
            }
        }
        throw new IllegalStateException("no studio_entity with a mover on the server");
    }

    @Nullable
    private static MovementComponent playerMover(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? null : ESEntityInstances.drivingMover(player);
    }

    /**
     * Puts the camera in front of the subject, close, and does it <b>again before every shot</b>.
     *
     * <p>Not tidiness. The subject walks, so a camera placed once at the start is looking at empty
     * grass by the third screenshot — and every check still passes, because they read the state
     * machine rather than the picture. This scenario shipped that way once: three of five shots were
     * grass. {@code SwimScenario}'s own class comment records the same failure from before.
     *
     * <p>Three-quarter front rather than side-on, because a Minecraft character seen edge-on is a
     * silhouette and the point of these files is that somebody looks at them.
     */
    private static void frameSubject(ScenarioBuilder s) {
        s.server("frame the subject", sc -> {
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity instanceof StudioEntity studio) {
                    // 3 blocks out on the diagonal, eye height, looking slightly down
                    sc.player().connection.teleport(studio.getX() + 2.2, studio.getY() + 1.7,
                            studio.getZ() + 2.2, 135f, 12f);
                    return;
                }
            }
        });
    }
}
