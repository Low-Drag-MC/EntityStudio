package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementNode;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordSet;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.prefab.FootPlacementGizmo;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Foot Placement on a real character, on a real staircase</b> — doc 36 §6 I5's gate, and the
 * one thing no JUnit or GameTest can show: the sword character ({@link SwordCharacterExample},
 * whose graph ends in a Foot Placement and a Leg IK on hf_man's shin-tail legs) is spawned as an
 * NPC, four stair blocks are built in front of it, and while it walks up them the node is read —
 * did each foot find its own step, did it stay the animation's height above it, did the pelvis
 * come down between two feet on different steps.
 *
 * <p>Before that, the editor half: the blueprint viewport's <b>Floor</b> (Persona's) is the ground
 * the preview's feet stand on, and switching it off takes the ground away.
 *
 * <p>Everything it writes stays, as the sword scenario's does.
 */
@LDLRegisterClient(name = "es_foot_placement", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FootPlacementScenario implements UIScenario {

    private static final String SOURCE = "hf_man";
    private static final String NAME = "HfManFeet";
    private static final String BUILT = "es.feet.built";
    private static final String PREVIEW_STATE = "es.feet.preview_state";
    private static final String GIZMO_WAS_ON = "es.feet.gizmo_was_on";
    private static final String FLOOR_WAS_ON = "es.feet.floor_was_on";
    private static final String START_Y = "es.feet.start_y";
    private static final String STEPS = "es.feet.steps";
    /** What the node said of the feet and the pelvis, frame by frame, all the way up. */
    private static final String STATS = "es.feet.stats";
    /** How far apart in height two feet have to be to count as standing on different steps. */
    private static final float DIFFERENT_STEPS = 0.4f;
    /** What Unreal's trace settings let a foot sink below its ground — the default MaxGroundPenetration — and a little slack. */
    private static final float SINK_ALLOWED = 0.1f + 0.05f;
    /** The blocks the staircase climbs (two half-block steps each), and the landing after them. */
    private static final int STAIR_STEPS = 4;
    private static final int LANDING = 3;

    /**
     * The climb, as the node saw it: per leg, the deepest a grounded foot ever went below its step,
     * how many frames it was planted for and, over those, how close it came to standing exactly the
     * animation's height above the step; and for the frame the two feet were furthest apart in
     * height, how far apart and what the pelvis did.
     */
    private static final class Stats {
        int frames;
        int airborneFrames;
        int airborneFlat;
        int groundedFlat;
        final float[] minOver = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
        /** The frame each foot was deepest on, spelled out — for reading a red run. */
        final String[] deepest = new String[2];
        final int[] deepFrames = new int[2];
        final int[] plantedFrames = new int[2];
        final float[] bestPlantedError = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
        float mostApart;
        float pelvisDropWhenApart;
        double climbedWhenApart;

        void sample(AnimGraphInstance instance, FootPlacementNode.Bound bound, double climbed, StudioEntity entity) {
            // ⚠️ Only frames the body stands on something. In the air the node hands the feet back to
            // the animation (Unreal: "bring the foot to the source pose"), so an airborne frame says
            // nothing about placement — and this body leaves the ground for a few frames on every
            // step up, where its falling pose sits well under it (the importer keeps a clip's
            // vertical travel in the pose): the sword example's business, not the node's.
            if (!bound.isOnGround()) {
                airborneFrames++;
                if (climbed < 0.25) {
                    airborneFlat++;
                }
                return;
            }
            if (climbed < 0.25) {
                groundedFlat++;
            }
            if (!bothOnGround(bound)) {
                return;
            }
            frames++;
            String body = " entityY " + entity.getY() + " rigOriginY " + worldY(instance, new Vector3f())
                    + " onGround " + entity.onGround() + " states " + instance.activeStateNames();
            float[] impactY = new float[2];
            for (int i = 0; i < 2; i++) {
                FootPlacementNode.Leg leg = bound.leg(i);
                impactY[i] = leg.impact(new Vector3f()).y;
                float correctedY = worldY(instance, leg.correctedFoot(new Vector3f()));
                float over = correctedY - impactY[i];
                if (over < minOver[i]) {
                    minOver[i] = over;
                    deepest[i] = "frame " + frames + " climbed " + climbed + " " + leg.plantType()
                            + " impact " + impactY[i] + " corrected " + correctedY
                            + " animated " + worldY(instance, leg.ikFootIn(new Vector3f()))
                            + " toPlant " + leg.distanceToPlant()
                            + " pelvis " + (worldY(instance, bound.pelvisOut(new Vector3f()))
                                    - worldY(instance, bound.pelvisIn(new Vector3f())))
                            + body;
                }
                if (over < -0.3f) {
                    deepFrames[i]++;
                }
                if (leg.plantType() != FootPlacementNode.PlantType.Unplanted) {
                    plantedFrames[i]++;
                    bestPlantedError[i] = Math.min(bestPlantedError[i], Math.abs(over - leg.distanceToPlant()));
                }
            }
            float apart = Math.abs(impactY[0] - impactY[1]);
            if (apart > mostApart) {
                mostApart = apart;
                pelvisDropWhenApart = worldY(instance, bound.pelvisOut(new Vector3f()))
                        - worldY(instance, bound.pelvisIn(new Vector3f()));
                climbedWhenApart = climbed;
            }
        }

        @Override
        public String toString() {
            return "frames=" + frames + " airborne=" + airborneFrames + " (flat: " + groundedFlat + " grounded, "
                    + airborneFlat + " airborne) minOver=" + java.util.Arrays.toString(minOver)
                    + " deepFrames=" + java.util.Arrays.toString(deepFrames)
                    + " deepest=" + java.util.Arrays.toString(deepest)
                    + " planted=" + java.util.Arrays.toString(plantedFrames)
                    + " bestPlantedError=" + java.util.Arrays.toString(bestPlantedError)
                    + " mostApart=" + mostApart + " (climbed " + climbedWhenApart + ", pelvis " + pelvisDropWhenApart + ")";
        }
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "animation", "ik")
                .guiScale(2).scenarioTimeoutMs(600_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the sword character, whose graph places its feet", ctx -> {
            SwordCharacterExample.Installed built = SwordCharacterExample.install(SOURCE, SwordSet.HF_MAN, NAME, 180f);
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefabRef() + ", blueprint " + built.blueprintRef() + ", missing " + built.missingClips());
        });

        // ---- the editor half: the Floor under the previewed feet ----
        s.group("the blueprint viewport's floor", g -> {
            g.step("the floor is on, as it is by default", ctx -> {
                ctx.put(FLOOR_WAS_ON, EditorPrefs.flag(EditorPrefs.SHOW_FLOOR, true));
                EditorPrefs.setFlag(EditorPrefs.SHOW_FLOOR, true);
            });
            g.settleMs(600).step("open its blueprint", ctx -> EsUiTest.openByRef(ctx,
                    AnimationBlueprintResource.INSTANCE, built(ctx).blueprintRef()));
            g.timeoutMs(30_000).waitUntil("its preview placed both feet on the floor", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.previewDriver(ctx));
                String state = describe(bound);
                if (!state.equals(ctx.get(PREVIEW_STATE))) {
                    ctx.put(PREVIEW_STATE, state);
                    ctx.log(state);
                }
                return bound != null && bothOnGround(bound);
            });
            g.step("switch the Foot Placement gizmo on", ctx -> {
                ctx.put(GIZMO_WAS_ON, ComponentGizmos.shown(FootPlacementGizmo.KIND));
                ComponentGizmos.setShown(FootPlacementGizmo.KIND, true);
            });
            g.settleMs(600).screenshot("10_feet_on_the_floor");
            g.check("the probe met the floor at the rig's origin plane under each foot", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.previewDriver(ctx));
                if (bound == null) {
                    return false;
                }
                boolean ok = true;
                for (int i = 0; i < bound.legCount(); i++) {
                    Vector3f impact = bound.leg(i).impact(new Vector3f());
                    ctx.log("leg " + i + " hit the floor at " + impact);
                    ok &= Math.abs(impact.y) < 1e-3f;
                }
                return ok;
            });
            g.check("and each IK foot keeps the height the animation gave it over the floor", ctx -> {
                AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                FootPlacementNode.Bound bound = bound(driver);
                if (bound == null || driver.instance() == null) {
                    return false;
                }
                boolean ok = true;
                for (int i = 0; i < bound.legCount(); i++) {
                    FootPlacementNode.Leg leg = bound.leg(i);
                    float footY = worldY(driver.instance(), leg.correctedFoot(new Vector3f()));
                    float expected = leg.impact(new Vector3f()).y + leg.distanceToPlant();
                    ctx.log("leg " + i + ": the foot at y " + footY + ", the ground at " + leg.impact(new Vector3f()).y
                            + " plus the animation's " + leg.distanceToPlant());
                    ok &= Math.abs(footY - expected) < 0.05f;
                }
                return ok;
            });
            g.step("switch the floor off", ctx -> EditorPrefs.setFlag(EditorPrefs.SHOW_FLOOR, false));
            g.timeoutMs(20_000).waitUntil("and the feet have no ground to find", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.previewDriver(ctx));
                return bound != null && bound.legCount() > 0 && !bound.leg(0).groundFound()
                        && !bound.leg(bound.legCount() - 1).groundFound();
            });
            g.settleMs(400).screenshot("11_floor_off");
            g.step("and back on", ctx -> EditorPrefs.setFlag(EditorPrefs.SHOW_FLOOR, true));
            g.timeoutMs(20_000).waitUntil("the floor is under them again", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.previewDriver(ctx));
                return bound != null && bothOnGround(bound);
            });
            g.step("put the gizmo and the floor back", ctx -> {
                ComponentGizmos.setShown(FootPlacementGizmo.KIND, Boolean.TRUE.equals(ctx.get(GIZMO_WAS_ON)));
                EditorPrefs.setFlag(EditorPrefs.SHOW_FLOOR, !Boolean.FALSE.equals(ctx.get(FLOOR_WAS_ON)));
            });
        });

        // ---- the world half: up a staircase ----
        s.server("walk out to open ground", sc -> {
            var player = sc.player();
            double x = player.getX() + 160, z = player.getZ() - 160;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            // ⚠️ load the chunk first, or the heightmap answers the world's floor — see the sword scenario
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(x, y, z, 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("spawn it", sc -> {
                    var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "es spawn " + built(sc).prefabRef());
                })
                .timeoutMs(20_000)
                .waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);
        // ⚠️ Four staircases, one each way: which way "forward" is for a freshly spawned body is the
        // mover's business, and a scenario that guessed it would be a scenario about the guess.
        s.server("build a staircase in front of it, whichever way it faces", sc -> {
            StudioEntity subject = null;
            for (Entity entity : sc.level().getAllEntities()) {
                if (entity instanceof StudioEntity studio) {
                    subject = studio;
                    break;
                }
            }
            if (subject == null) {
                throw new IllegalStateException("no subject on the server");
            }
            BlockPos feet = subject.blockPosition();
            int ground = feet.getY();   // the block the feet are in: the steps rise from its floor
            // ⚠️ Half a block per step, a block deep — slabs, not stair blocks. Two feet a whole
            // block apart in height ask the pelvis for more than its MaxOffset (0.5) allows, and
            // Unreal's answer is to clip the high foot into its step (the hyper-compression
            // "clip into the ground plane if necessary"); that is Unreal's own "walking upstairs"
            // TODO, not a fault of the port, and not what this scenario is about.
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                for (int i = 1; i <= STAIR_STEPS * 2; i++) {
                    BlockPos column = feet.relative(facing, 1 + i);
                    int whole = i / 2;
                    for (int y = ground; y < ground + whole; y++) {
                        sc.level().setBlock(column.atY(y), Blocks.STONE.defaultBlockState(), 3);
                    }
                    int top = ground + whole;
                    if (i % 2 == 1) {
                        sc.level().setBlock(column.atY(top), Blocks.STONE_SLAB.defaultBlockState(), 3);
                        top++;
                    }
                    for (int y = top; y <= top + 3; y++) {
                        sc.level().setBlock(column.atY(y), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
                for (int k = 0; k < LANDING; k++) {
                    BlockPos column = feet.relative(facing, 2 + STAIR_STEPS * 2 + k);
                    for (int y = ground; y < ground + STAIR_STEPS; y++) {
                        sc.level().setBlock(column.atY(y), Blocks.STONE.defaultBlockState(), 3);
                    }
                    for (int y = ground + STAIR_STEPS; y <= ground + STAIR_STEPS + 3; y++) {
                        sc.level().setBlock(column.atY(y), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            sc.put(STEPS, ground);
        });
        s.server("give it something to steer it", sc -> {
            MovementComponent found = EsUiTest.mover(sc);
            if (found.owner() == null) {
                throw new IllegalStateException("the mover is not on a tree");
            }
            found.owner().addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        });
        EsUiTest.frameSubject(s);
        s.group("walking up the stairs", g -> {
            g.timeoutMs(15_000).waitUntil("the graph resolves, feet and all", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.studioBlueprint(ctx));
                return bound != null && bound.legCount() == 2 && bound.leg(0).isValid() && bound.leg(1).isValid();
            });
            g.step("remember where it stands", ctx -> {
                ctx.put(START_Y, (double) EsUiTest.studioEntity(ctx).getY());
                ctx.put(STATS, new Stats());
            });
            EsUiTest.esCommand(g, "walk 3");
            // ⚠️ Read every frame on the way up, not once at the top: which foot is where on a
            // staircase changes with every stride, and a foot reaching for the next step up is
            // rightly short of it — MaxExtensionRatio pulls it back — until the body follows.
            g.timeoutMs(40_000).waitUntil("it climbs the four steps, the node read every frame on the way", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
                FootPlacementNode.Bound bound = bound(blueprint);
                Double start = ctx.get(START_Y);
                Stats stats = ctx.get(STATS);
                if (entity == null || bound == null || blueprint.instance() == null || start == null || stats == null) {
                    return false;
                }
                double climbed = entity.getY() - start;
                stats.sample(blueprint.instance(), bound, climbed, entity);
                return climbed > 3.2;
            });
            g.step("say what the climb looked like", ctx -> ctx.log(String.valueOf(ctx.<Stats>get(STATS))));
            g.screenshot("20_climbing");
            // ⚠️ The node asks the mover whether the body stands (Unreal's IsMovingOnGround), not
            // vanilla's onGround — which on a client's copy of a mover-driven body is false on nine
            // frames in ten of a walk, and had the node handing the feet back to the animation for
            // most of the climb.
            g.check("the node saw the body standing for most of the climb", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.frames > 3 * stats.airborneFrames;
            });
            g.check("along the way the two feet stood on different steps", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.frames > 0 && stats.mostApart >= DIFFERENT_STEPS;
            });
            g.check("a foot that planted on a step stood on it, the animation's height above it", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.plantedFrames[0] > 0 && stats.plantedFrames[1] > 0
                        && stats.bestPlantedError[0] < 0.1f && stats.bestPlantedError[1] < 0.1f;
            });
            g.check("and no foot ever sank into its step past what the trace settings allow", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.minOver[0] >= -SINK_ALLOWED && stats.minOver[1] >= -SINK_ALLOWED;
            });
            g.check("and the pelvis came down when the feet were furthest apart", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.pelvisDropWhenApart < -0.05f;
            });
            EsUiTest.esCommand(g, "walk 0");
        });
        s.server("clear the NPC", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), "es clear"));
    }

    // ---- reaching the node ----

    private static SwordCharacterExample.Installed built(TestContext ctx) {
        return ctx.get(BUILT);
    }

    private static SwordCharacterExample.Installed built(com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        return sc.get(BUILT);
    }

    @Nullable
    private static FootPlacementNode.Bound bound(@Nullable AnimationBlueprintComponent graph) {
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        if (instance == null) {
            return null;
        }
        var nodes = instance.nodesOf(FootPlacementNode.class);
        return nodes.isEmpty() ? null : nodes.getFirst().bound(instance);
    }

    private static boolean bothOnGround(FootPlacementNode.Bound bound) {
        if (bound.legCount() == 0) {
            return false;
        }
        for (int i = 0; i < bound.legCount(); i++) {
            if (!bound.leg(i).isValid() || !bound.leg(i).groundFound()) {
                return false;
            }
        }
        return true;
    }

    private static String describe(@Nullable FootPlacementNode.Bound bound) {
        if (bound == null) {
            return "no foot placement yet";
        }
        StringBuilder text = new StringBuilder("legs=" + bound.legCount());
        for (int i = 0; i < bound.legCount(); i++) {
            FootPlacementNode.Leg leg = bound.leg(i);
            text.append(" [").append(i).append(": valid=").append(leg.isValid()).append(" ground=").append(leg.groundFound())
                    .append(" plant=").append(leg.plantType()).append(']');
        }
        return text.toString();
    }

    /** A component-space point's height in the world, through the rig's matrix. */
    private static float worldY(AnimGraphInstance instance, Vector3f componentSpace) {
        return instance.rigToWorld().transformPosition(componentSpace).y;
    }

}
