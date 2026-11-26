package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.AnimDynamicsOutlines;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsChain;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSettings;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSim;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.example.RibbonExample;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewWind;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * <b>Does the body's own movement drive a physics chain?</b> — the question a chain on an animated
 * tail cannot answer.
 *
 * <h2>⚠️ Why the fox cannot be the subject</h2>
 *
 * <p>The fox's tail is on a rig whose walk clip <b>animates the tail</b>. Every reading taken while it
 * walks is the clip plus the solver, and doc 29 is explicit that the clip normally wins. So "the tail
 * moved while the fox walked" is true of a build where the movement injection has been deleted
 * entirely — which is the hole the ride scenario's own notes admit to ({@code tree.hostToWorld} can be
 * removed from the game-thread half and that suite stays green).
 *
 * <p>{@link RibbonExample} is built to close it: <b>no animation at all</b> (the blueprint's pose pin is
 * unwired, so the compiler substitutes the bind pose), a chain hanging straight <b>down</b> so gravity
 * runs along it and bends nothing, and a rig authored in blocks so a threshold can be written in
 * blocks. Whatever leans is the injection, and nothing else can be.
 *
 * <h2>⚠️⚠️ Worn, not spawned — and that is not a preference</h2>
 *
 * <p>The first version spawned the ribbon as its own body and sent it walking with {@code /es walk 4}.
 * It ran for forty seconds, so the body travelled a hundred and seventy blocks, left the camera's
 * frustum, and was culled — and a culled owner stops the tree's <b>frame</b> pass, so every reading
 * froze at its last value and the scenario sat watching a constant. Worn on the player, the camera
 * travels with the subject by construction and cannot lose it. (The fox scenario carries the same
 * warning about a subject behind the camera; this is the same failure by a different route.)
 *
 * <h2>What is asserted</h2>
 *
 * <ol>
 *   <li>The chain is the six segments, by name, on a code-built rig — no import in sight.</li>
 *   <li>Standing still it hangs straight down: the horizontal offset from anchor to tip is
 *       <b>nothing</b>. Without that baseline "the ribbon is bent" would be a statement about the bind
 *       pose.</li>
 *   <li>At a <b>steady</b> speed the tip trails by what the drag predicts <i>for the speed actually
 *       measured</i> — {@link #predictedTrail}. Steady matters: during the acceleration ramp the other
 *       channel is injecting too, and a reading there cannot tell the two apart. An earlier version of
 *       this file passed at 1.65 blocks/s while the body was still speeding up, which proved only that
 *       something was pushing.</li>
 *   <li>⚠️⚠️ <b>The control</b>: with {@code componentLinearVelScale} put back to Unreal's zero, the
 *       same body at the same speed hangs straight down again. This is what makes the reading above
 *       mean something — a chain leaning for any other reason (a drifting solver, a rig matrix applied
 *       twice, a spring pulling somewhere) would go on leaning.</li>
 *   <li>Letting go throws it <b>forward</b> — the deceleration, which is the other channel and the only
 *       one the fox has — and then it settles back down.</li>
 * </ol>
 */
@LDLRegisterClient(
        name = "es_anim_dynamics_ribbon",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RibbonPhysicsScenario implements UIScenario {

    private static final String PREFAB = "es.ribbon.prefab";
    private static final String HANGING = "es.ribbon.hanging";
    private static final String WALKING = "es.ribbon.walking";
    private static final String LAST_SPEED = "es.ribbon.last_speed";
    private static final String TRAVEL_FROM = "es.ribbon.travel_from";
    private static final String BUILDS = "es.ribbon.builds";
    private static final String CHAIN_OFF = "es.ribbon.chain_off";
    private static final String CHAIN_ON = "es.ribbon.chain_on";
    /** {@code AnimDynamicsOutlines.CHAIN} without its alpha — what the screen is searched for. */
    private static final int CHAIN_COLOUR = AnimDynamicsOutlines.CHAIN & 0xFFFFFF;

    private static final String SAMPLES = "es.ribbon.samples";
    private static final String LEAN_SUM = "es.ribbon.lean_sum";
    private static final String LAG_SUM = "es.ribbon.lag_sum";
    private static final String LEAN_MIN = "es.ribbon.lean_min";
    private static final String LEAN_MAX = "es.ribbon.lean_max";
    private static final String TRAVEL_X = "es.ribbon.travel_x";
    private static final String TRAVEL_Z = "es.ribbon.travel_z";
    private static final String GAME_MODE = "es.ribbon.game_mode";

    /** The mount the ribbon is worn on. */
    private static final String MOUNT = "body";
    /** {@code AnimationBlueprintComponent.gravityOf} — Minecraft's 0.08 per tick squared. */
    private static final float GRAVITY = 32f;
    /** The chain, in blocks: six segments. */
    private static final float LENGTH = RibbonExample.SEGMENTS * RibbonExample.SEGMENT_LENGTH;

    private static final String PREVIEW_STILL = "es.ribbon.preview_still";
    private static final String PREVIEW_SETTINGS = "es.ribbon.preview_settings";
    private static final String PREVIEW_WIND_WAS = "es.ribbon.preview_wind_was";
    private static final String PREVIEW_CALM = "es.ribbon.preview_calm";
    private static final String PREVIEW_SAMPLES = "es.ribbon.preview_samples";
    private static final String PREVIEW_PUSH = "es.ribbon.preview_push";
    private static final String PREVIEW_PUSHED = "es.ribbon.preview_pushed";
    private static final String PREVIEW_AGAINST = "es.ribbon.preview_against";

    /**
     * The blueprint editor's preview has a wind of its own (doc 72 §4.8), there being no level's: in its Preview
     * Values, Wind Speed typed in blows the chain once it feels the wind — every body pushed one way, the tip blown off
     * where it hung that way, further than it wanders in still air (the control, the chain feeling the wind and none
     * blowing) — and 0 is still air again.
     *
     * <p>The way is the push the chain is given, in its own space: which way that is in the preview's depends on how the
     * preview places the body, and that the level's wind turns into a chain's space right is the GameTests'.
     */
    private static void previewWind(ScenarioBuilder s) {
        s.teardown("the preview chain's Enable Wind as the blueprint had it", ctx -> {
            AnimDynamicsSettings settings = ctx.get(PREVIEW_SETTINGS);
            Boolean was = ctx.get(PREVIEW_WIND_WAS);
            if (settings != null && was != null) {
                settings.enableWind = was;
            }
        });
        s.group("the blueprint editor's preview has a wind of its own", g -> {
            g.step(
                    "open the ribbon's blueprint",
                    // RibbonExample names its blueprint after the example, and "Ribbon" again
                    ctx -> EsUiTest.openByRef(ctx, AnimationBlueprintResource.INSTANCE, "RibbonRibbon"));
            // its Basic Settings' Preview Subject: the example names none, so the preview starts empty
            g.step("preview it on the ribbon prefab", ctx -> EsUiTest.blueprintView(ctx)
                    .blueprint()
                    .setPreviewSubject(PreviewSubject.prefab(
                            ctx.<ResourceLocation>get(PREFAB).toString())));
            g.timeoutMs(30_000).waitUntil("its preview built the chain", ctx -> {
                AnimDynamicsChain chain = previewChain(ctx);
                return chain != null && chain.isBuilt() && chain.bodyCount() == RibbonExample.SEGMENTS;
            });
            g.step("the chain feels the wind: its Enable Wind on", ctx -> {
                AnimDynamicsSettings settings = previewNode(ctx).settings();
                ctx.put(PREVIEW_SETTINGS, settings);
                ctx.put(PREVIEW_WIND_WAS, settings.enableWind);
                settings.enableWind = true;
            });
            g.waitMs(1500);
            g.step("where its tip hangs in still air", ctx -> {
                AnimDynamicsChain chain = previewChain(ctx);
                ctx.require(
                        "still air in the preview to start with",
                        previewWindOf(ctx).speed() == 0);
                ctx.put(PREVIEW_STILL, new Vector3f(chain.body(chain.bodyCount() - 1).position));
                ctx.put(PREVIEW_CALM, 0f);
                ctx.put(PREVIEW_SAMPLES, 0);
            });
            // the control: the chain feeling the wind, none blowing — no push, and how far it wanders by itself
            g.timeoutMs(10_000).waitUntil("still air for a moment, frame by frame: nothing pushes it", ctx -> {
                AnimDynamicsChain chain = previewChain(ctx);
                for (int i = 0; i < chain.bodyCount(); i++) {
                    ctx.require(
                            "body " + i + " is not pushed in still air",
                            chain.body(i).wind.lengthSquared() == 0);
                }
                Vector3f tip = chain.body(chain.bodyCount() - 1).position, still = ctx.get(PREVIEW_STILL);
                float wander = (float) Math.hypot(tip.x - still.x, tip.z - still.z);
                ctx.put(PREVIEW_CALM, Math.max(ctx.<Float>get(PREVIEW_CALM), wander));
                int count = ctx.<Integer>get(PREVIEW_SAMPLES) + 1;
                ctx.put(PREVIEW_SAMPLES, count);
                return count >= 60;
            });
        });
        s.click(EsUiTest.row("preview_values"))
                .timeoutMs(5_000)
                .waitUntil(
                        "the Preview Values start with the preview's wind",
                        ctx -> ctx.query("#es_abp_preview_wind_speed").count() > 0)
                .click("#es_abp_preview_wind_speed")
                .key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL)
                .type("8")
                .key(GLFW.GLFW_KEY_ENTER)
                .timeoutMs(5_000)
                .waitUntil("the preview's wind is 8", ctx -> previewWindOf(ctx).speed() == 8f)
                .waitMs(1500);
        s.group("the preview's wind blows the chain", g -> {
            g.step("watch the push on each body", ctx -> {
                ctx.put(PREVIEW_PUSH, new Vector3f());
                ctx.put(PREVIEW_PUSHED, new boolean[RibbonExample.SEGMENTS]);
                ctx.put(PREVIEW_AGAINST, new boolean[1]);
                ctx.put(PREVIEW_SAMPLES, 0);
            });
            // a body's push is the wind times a random share from 0 to 2 each frame: watched for a while, every one is
            // pushed some frame, and all of them the one way
            g.timeoutMs(10_000).waitUntil("for a moment, frame by frame", ctx -> {
                AnimDynamicsChain chain = previewChain(ctx);
                Vector3f push = ctx.get(PREVIEW_PUSH);
                boolean[] pushed = ctx.get(PREVIEW_PUSHED), against = ctx.get(PREVIEW_AGAINST);
                for (int i = 0; i < chain.bodyCount() && i < pushed.length; i++) {
                    Vector3f wind = chain.body(i).wind;
                    if (wind.lengthSquared() == 0) {
                        continue;
                    }
                    pushed[i] = true;
                    if (push.lengthSquared() > 0 && wind.dot(push) <= 0) {
                        against[0] = true;
                    }
                    push.add(wind);
                }
                int count = ctx.<Integer>get(PREVIEW_SAMPLES) + 1;
                ctx.put(PREVIEW_SAMPLES, count);
                return count >= 60;
            });
            g.check("⭐ every body of the chain is pushed, all of them the one way", ctx -> {
                boolean[] pushed = ctx.get(PREVIEW_PUSHED);
                for (int i = 0; i < pushed.length; i++) {
                    if (!pushed[i]) {
                        ctx.log("body " + i + " was never pushed");
                        return false;
                    }
                }
                ctx.log("pushed along " + ctx.<Vector3f>get(PREVIEW_PUSH));
                return !ctx.<boolean[]>get(PREVIEW_AGAINST)[0];
            });
            g.check("⭐ and its tip blown that way off where it hung, further than it wandered in still air", ctx -> {
                AnimDynamicsChain chain = previewChain(ctx);
                Vector3f tip = chain.body(chain.bodyCount() - 1).position, still = ctx.get(PREVIEW_STILL);
                Vector3f along = new Vector3f(ctx.<Vector3f>get(PREVIEW_PUSH)).setComponent(1, 0);
                float calm = ctx.get(PREVIEW_CALM);
                if (along.lengthSquared() == 0) {
                    return false;
                }
                along.normalize();
                float dx = tip.x - still.x, dz = tip.z - still.z;
                float downwind = dx * along.x + dz * along.z;
                float across = (float) Math.hypot(dx, dz);
                ctx.log("the tip at " + tip + ", in still air " + still + ": " + downwind + " downwind of " + across
                        + " across; in still air it wandered " + calm);
                return downwind > 0.1f && downwind > 3 * calm && downwind > 0.5f * across;
            });
            g.screenshot("05_abp_preview_wind");
            g.step("still air again; the chain's Enable Wind as the blueprint had it", ctx -> {
                previewWindOf(ctx).setSpeed(0);
                AnimDynamicsSettings settings = ctx.get(PREVIEW_SETTINGS);
                settings.enableWind = ctx.<Boolean>get(PREVIEW_WIND_WAS);
            });
        });
    }

    @Nullable
    private static AnimDynamicsNode previewNode(TestContext ctx) {
        AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
        AnimGraphInstance instance = driver == null ? null : driver.instance();
        return instance == null || instance.animDynamicsNodes().isEmpty()
                ? null
                : instance.animDynamicsNodes().get(0);
    }

    @Nullable
    private static AnimDynamicsChain previewChain(TestContext ctx) {
        AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
        AnimDynamicsNode node = previewNode(ctx);
        return node == null ? null : node.sim(driver.instance()).chain();
    }

    private static PreviewWind previewWindOf(TestContext ctx) {
        return EsUiTest.blueprintView(ctx).previewPanel().previewWind();
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "animation")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        // ⚠️ No reimportSources, and that is not an oversight: this subject has no source model. Its rig,
        // its mesh and its material are built from code, so this scenario also covers "a prefab whose
        // assets never went through the importer" — which nothing else does.
        s.settleMs(800)
                .step(
                        "author the ribbon: a skeleton, a mesh, a material, a blueprint, a prefab",
                        ctx -> ctx.log("prefab " + ctx.put(PREFAB, RibbonExample.install("Ribbon"))));
        previewWind(s);
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);
        // it walks the player a good way off: put back where it found them, for the scenarios after
        EsUiTest.restorePlayerOnTeardown(s);
        s.server(
                "remember the game mode",
                sc -> sc.put(GAME_MODE, sc.player().gameMode.getGameModeForPlayer()));
        s.teardownServer("the game mode as this scenario found it", sc -> {
            GameType mode = sc.get(GAME_MODE);
            if (mode != null) {
                sc.player().setGameMode(mode);
            }
        });
        s.setGameMode(GameType.SURVIVAL)
                .server("stand the player up facing +Z", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                // ⚠️⚠️ `additive`, which is "a pair of wings on a pig: drawn on top, nothing about the
                // host changes" — and getting this wrong froze the test for two runs. Mounted
                // `replace` (= CONTROL | HIDE_HOST_RENDER) the prefab DRIVES the player, so the player's
                // own keys stop moving them and the body follows this prefab's input producer instead —
                // which is a Walk Forward at zero. The player then stood still for thirty seconds while
                // W was held, and the scenario timed out waiting for a speed that was never coming.
                .server("wear the ribbon", sc -> {
                    ResourceLocation prefab = sc.get(PREFAB);
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    sc.player()
                                            .createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "es mount @s " + MOUNT + " " + prefab + " additive");
                });
        s.step("look at it from behind", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));

        s.group("worn, the chain is the six segments of a rig nothing imported", g -> {
            g.timeoutMs(20_000).waitUntil("the player's own copy of the blueprint resolves", ctx -> {
                AnimationBlueprintComponent blueprint = abp(ctx);
                return blueprint != null && blueprint.instance() != null && chain(ctx) != null;
            });
            g.timeoutMs(20_000).waitUntil("six bodies, named as the recipe named them", ctx -> {
                AnimDynamicsChain chain = chain(ctx);
                Skeleton skeleton = skeleton(ctx);
                if (chain == null || skeleton == null || !chain.isBuilt()) {
                    ctx.log("no chain yet: sim=" + sim(ctx) + " built=" + (chain != null && chain.isBuilt()));
                    return false;
                }
                List<String> names = new ArrayList<>();
                for (int i = 0; i < chain.bodyCount(); i++) {
                    names.add(skeleton.joint(chain.jointOf(i)).name());
                }
                ctx.log("chain = " + names);
                return chain.bodyCount() == RibbonExample.SEGMENTS
                        && names.get(0).equals(RibbonExample.segment(1))
                        && names.get(RibbonExample.SEGMENTS - 1).equals(RibbonExample.segment(RibbonExample.SEGMENTS));
            });
            // ⚠️ One model unit is one block here, by construction — so every threshold below is in
            // blocks and means it. On the fox this factor is the difference between a tail simulated at
            // its own size and one simulated forty times too fat, and it went unnoticed once.
            g.check("and its space is blocks, so the numbers below mean blocks", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                float scale = sim == null ? 0f : sim.modelUnitsPerBlock();
                ctx.log("model units per block = " + scale);
                return sim != null && Math.abs(scale - 1f) < 0.01f;
            });
            // and the recipe's own number arrived: the one knob this whole scenario is about
            g.check("and the velocity scale the recipe authored reached the solver", ctx -> {
                AnimDynamicsNode node = node(ctx);
                if (node == null) {
                    return false;
                }
                float authored = node.settings().componentLinearVelScale;
                ctx.log("componentLinearVelScale = " + authored);
                return Math.abs(authored - RibbonExample.VEL_SCALE) < 0.01f;
            });
        });

        s.group("standing still, it hangs straight down", g -> {
            g.settleMs(1500).check("the tip is under the anchor, a chain's length down", ctx -> {
                Vector3f offset = trail(ctx);
                if (offset == null) {
                    return false;
                }
                float sideways = horizontal(offset);
                ctx.put(HANGING, sideways);
                ctx.log("anchor → tip = " + offset + ", sideways " + sideways);
                return sideways < 0.03f && offset.y < -LENGTH * 0.95f;
            });
            g.screenshot("10_ribbon_hanging");
        });

        s.group("walking at a steady speed, it trails behind", g -> {
            // ⚠️ <b>A, not W</b>, and it is the screenshots that ask for it. The third-person camera sits
            // behind the player and looks the way they face, so a ribbon trailing a body that walks
            // forwards points straight at the lens and is foreshortened to nothing — the picture shows a
            // vertical strip whatever the solver did. Strafing makes the body travel across its own
            // facing, so the trail is seen in profile. The physics does not care: the injection is a
            // direction in the level, and every measurement here is taken against the direction the body
            // is actually going.
            g.step("hold A, so the trail is side-on to the camera", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.left(player);
                }
            });
            // ⚠️⚠️ Waits for a STEADY speed, and that is the whole isolation — see the class note. The
            // local player's own velocity is read, not a tracked copy's: a remote entity's delta only
            // changes when a packet arrives, so two polls in a row can read the same stale number and
            // "steady" would be satisfied in the middle of the ramp. That is exactly how the first
            // version of this check fooled itself.
            // ⚠️ Separately from the speed, because "did the key reach the body at all" and "has the
            // ramp finished" are two different failures and one timeout cannot say which
            g.timeoutMs(20_000).waitUntil("the key reaches the body and it travels", ctx -> {
                LocalPlayer player = ctx.mc().player;
                Double start = ctx.get(TRAVEL_FROM);
                if (player == null) {
                    return false;
                }
                if (start == null) {
                    ctx.put(TRAVEL_FROM, player.getX());
                    return false;
                }
                ctx.log("travelled " + Math.abs(player.getX() - start) + " at " + player.position());
                return Math.abs(player.getX() - start) > 1.0;
            });
            g.timeoutMs(30_000).waitUntil("the player reaches a steady speed", ctx -> {
                float speed = speed(ctx);
                Float previous = ctx.get(LAST_SPEED);
                ctx.put(LAST_SPEED, speed);
                LocalPlayer player = ctx.mc().player;
                ctx.log("speed " + speed + " b/s (was " + previous + "), at "
                        + (player == null ? "nowhere" : player.position()));
                return previous != null && speed > 1f && Math.abs(speed - previous) < speed * 0.02f;
            });
            // ⚠️⚠️⚠️ <b>Averaged over a window, because it never settles</b> — and that is the finding, not
            // a workaround. A constant walking speed does not put this chain at a fixed angle: the
            // acceleration ramp sets it swinging and it goes on swinging, 0 to 0.63 blocks and back, with
            // a period of about {@code 2π√(L/g)} ≈ 1.2 s. Unreal's chains ring the same way, and for a
            // ribbon it is the whole point — one that snapped to a fixed lean would look dead.
            //
            // So every single-instant reading here is a phase, not a value. Two consecutive checks read
            // 0.57 and 0.13 blocks of the same "steady" lean before this window existed, and a poll
            // waiting for "the lean stops changing" simply caught a turning point. What the arithmetic
            // predicts is the equilibrium this swings about, so the mean is what may be compared to it.
            g.step("open a sampling window", ctx -> {
                ctx.put(SAMPLES, 0);
                ctx.put(LEAN_SUM, 0f);
                ctx.put(LAG_SUM, 0f);
                ctx.put(LEAN_MIN, Float.MAX_VALUE);
                ctx.put(LEAN_MAX, 0f);
            });
            // ~118 polls a second in this harness, so 400 samples is between two and three full periods
            g.timeoutMs(30_000).waitUntil("watch it flutter for a couple of periods", ctx -> {
                Vector3f offset = trail(ctx);
                if (offset == null) {
                    return false;
                }
                float lean = horizontal(offset);
                int count = ctx.<Integer>get(SAMPLES) + 1;
                ctx.put(SAMPLES, count);
                ctx.put(LEAN_SUM, ctx.<Float>get(LEAN_SUM) + lean);
                ctx.put(LAG_SUM, ctx.<Float>get(LAG_SUM) + lag(ctx));
                ctx.put(LEAN_MIN, Math.min(ctx.<Float>get(LEAN_MIN), lean));
                ctx.put(LEAN_MAX, Math.max(ctx.<Float>get(LEAN_MAX), lean));
                return count >= 400;
            });
            g.check("the average lean is what the drag predicts for that speed", ctx -> {
                int count = ctx.get(SAMPLES);
                float mean = ctx.<Float>get(LEAN_SUM) / Math.max(1, count);
                float speed = speed(ctx);
                float predicted = predictedTrail(speed);
                ctx.put(WALKING, mean);
                ctx.log("at " + speed + " b/s the tip averages " + mean + " blocks out over " + count
                        + " samples (swinging between " + ctx.get(LEAN_MIN) + " and " + ctx.get(LEAN_MAX)
                        + "); the drag predicts " + predicted + ", standing still it was "
                        + ctx.get(HANGING));
                // ⚠️ A band, not a floor. It is tight on purpose: both of the wrong ways of measuring the
                // body's speed that this file went through landed outside it, which is what the band is
                // for — a build injecting a third of what it should would fail here, and "it moved" would
                // not have noticed.
                return mean > predicted * 0.5f && mean < predicted * 1.5f;
            });
            // ⚠️⚠️ And the direction, in the LEVEL's axes — the half a magnitude cannot check. A drag with
            // its sign flipped would throw the ribbon out in FRONT of a walking body by exactly as much,
            // and every magnitude assertion in this file would still pass. Averaged for the same reason:
            // a chain swinging through vertical really is ahead of the body for part of every period.
            g.check("and on average it is behind the body, not in front of it", ctx -> {
                int count = ctx.get(SAMPLES);
                float meanLag = ctx.<Float>get(LAG_SUM) / Math.max(1, count);
                float mean = ctx.<Float>get(LEAN_SUM) / Math.max(1, count);
                ctx.log("mean lag " + meanLag + " of a mean lean of " + mean + ", along travel "
                        + travelDirection(ctx));
                return meanLag > mean * 0.7f;
            });
            g.screenshot("11_ribbon_walking");
        });

        // ⚠️⚠️⚠️ The reported bug, end to end. From a real session, wearing this ribbon: <i>"我原地转相机
        // 朝向…这个东西一点都不贴身会有闪烁瞬移感"</i>, <i>"前几秒还会感觉要被牵着移动了一点，马上又重置回垂直
        // 状态（注意我全程鼠标都没旋转哦，如果像 1 一样旋转就直接开始不停的闪烁瞬移了）"</i>, and <i>"如果我
        // 全程只用方向键的话（且不切换方向），就感觉还好"</i>.
        //
        // All of it was one line: the rebuild was gated on an EXACT float comparison of the rig's scale,
        // which is 1.0 ± an ULP for anything that is being turned rather than resized. A rebuild puts
        // every body back where the animation has it, so a turning body threw its own chain away about
        // one frame in seven. The unit test that pins the cause is
        // {@code AnimDynamicsSimTest.turningTheBodyDoesNotRebuildTheChain}; this is the same thing with
        // a real player, a real mouse turn and a real rig matrix behind it.
        s.group("turning the body while it is swung out does not throw the chain away", g -> {
            g.step("note how many times the chain has been built so far", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                ctx.put(BUILDS, sim == null ? -1 : sim.builds());
                ctx.put(SAMPLES, 0);
                ctx.put(LEAN_SUM, 0f);
                // no LAG_SUM here: while the body is being turned there is no fixed direction to
                // measure a lag along, so this group asks about the lean's size and nothing else
                ctx.put(LEAN_MIN, Float.MAX_VALUE);
                ctx.put(LEAN_MAX, 0f);
            });
            g.timeoutMs(30_000).waitUntil("keep strafing, and turn the mouse the whole time", ctx -> {
                LocalPlayer player = ctx.mc().player;
                Vector3f offset = trail(ctx);
                if (player == null || offset == null) {
                    return false;
                }
                // about seventy degrees a second, which is an ordinary look-around
                player.setYRot(player.getYRot() + 0.6f);
                float lean = horizontal(offset);
                int count = ctx.<Integer>get(SAMPLES) + 1;
                ctx.put(SAMPLES, count);
                ctx.put(LEAN_SUM, ctx.<Float>get(LEAN_SUM) + lean);
                ctx.put(LEAN_MIN, Math.min(ctx.<Float>get(LEAN_MIN), lean));
                ctx.put(LEAN_MAX, Math.max(ctx.<Float>get(LEAN_MAX), lean));
                return count >= 400;
            });
            g.check("the chain was never rebuilt, so it never snapped back to the pose", ctx -> {
                AnimDynamicsSim sim = sim(ctx);
                int now = sim == null ? -1 : sim.builds();
                ctx.log("built " + now + " times, was " + ctx.get(BUILDS) + " before the turn");
                return now >= 0 && now == ctx.<Integer>get(BUILDS);
            });
            g.check("and it stayed swung out the whole way round", ctx -> {
                int count = ctx.get(SAMPLES);
                float mean = ctx.<Float>get(LEAN_SUM) / Math.max(1, count);
                ctx.log("while turning the lean averaged " + mean + " (walking straight it was "
                        + ctx.get(WALKING) + "), between " + ctx.get(LEAN_MIN) + " and "
                        + ctx.get(LEAN_MAX));
                // ⚠️ Against the straight-line average, not against zero. A chain being rebuilt sits at
                // the animated pose — which is straight down — so this is the assertion that fails on
                // the old code, and it fails by a factor of several rather than by a hair.
                return mean > ctx.<Float>get(WALKING) * 0.5f;
            });
            g.screenshot("15_ribbon_turning");
        });

        // ⚠️⚠️ THE control, and the reason this file is worth its runtime. Everything above would also
        // pass on a build whose chain leans for some other reason entirely. Zero is Unreal's own default
        // for this field — so this group is also a measurement of what the fox is configured like, and of
        // what "the tail does nothing while walking" actually is.
        s.group("and the velocity scale is the whole of what did it", g -> {
            g.step("put the scale back to Unreal's zero, with the key still held", ctx -> {
                AnimDynamicsNode node = node(ctx);
                if (node != null) {
                    node.settings().componentLinearVelScale = 0f;
                }
            });
            // at a steady speed there is no acceleration to inject either, so this must go essentially
            // all the way back to hanging — not merely "less"
            g.timeoutMs(30_000).waitUntil("the same body at the same speed hangs straight down again", ctx -> {
                Vector3f offset = trail(ctx);
                if (offset == null) {
                    return false;
                }
                float sideways = horizontal(offset);
                ctx.log("sideways " + sideways + " with the scale at 0 at " + speed(ctx)
                        + " b/s (it was " + ctx.get(WALKING) + " with the scale at "
                        + RibbonExample.VEL_SCALE + ")");
                return sideways < Math.max(0.05f, ctx.<Float>get(WALKING) * 0.25f);
            });
            g.screenshot("12_ribbon_without_the_scale");
            g.step("and give it back", ctx -> {
                AnimDynamicsNode node = node(ctx);
                if (node != null) {
                    node.settings().componentLinearVelScale = RibbonExample.VEL_SCALE;
                }
            });
        });

        // and the OTHER channel, the one that is on by default and the only one the fox has: letting go
        // is a deceleration, and a deceleration throws the chain forward rather than letting it fall back
        s.group("letting go throws it forward, then it settles", g -> {
            // ⚠️ The lean has to be BACK first. The control group left the ribbon hanging nearly straight
            // down, and letting go from there has nothing to throw: the first attempt at this group
            // measured a chain that was still rebuilding its lean and never saw the kick at all.
            // ⚠️⚠️ `lag(ctx)` is called for its SIDE EFFECT as well as its value: it records which way
            // the body is going right now, and {@link #lastLag} — the only thing the check below can
            // use, because a stopped body has no direction at all — reads that record. Without this the
            // record was the one the WALKING group left, and the turning group has since spun the body
            // 240°; projecting onto a direction two thirds of a turn out made "thrown ahead" come out
            // positive for a tip that was still trailing, so the check could not fail.
            g.timeoutMs(30_000).waitUntil("the lean has rebuilt now the scale is back", ctx -> {
                Vector3f offset = trail(ctx);
                if (offset == null) {
                    return false;
                }
                float sideways = horizontal(offset);
                float lag = lag(ctx);
                ctx.log("rebuilding: lean " + sideways + " of " + ctx.get(WALKING) + ", lagging " + lag + " along "
                        + travelDirection(ctx));
                // and it has to be TRAILING when we let go, or there is nothing to be thrown forward
                return sideways > ctx.<Float>get(WALKING) * 0.8f && lag > sideways * 0.7f;
            });
            g.step("let go of A", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            // ⚠️⚠️ Measured as a SIGN CHANGE in the level's axes, not as a magnitude: the deceleration
            // throws the tip past vertical to the far side, and "it got bigger" would also be true of a
            // chain that merely swung further back. The direction it ends up on is the whole claim.
            g.timeoutMs(30_000)
                    .waitUntil("the tip is thrown past vertical, ahead of where the body was" + " going", ctx -> {
                        Vector3f offset = trail(ctx);
                        if (offset == null) {
                            return false;
                        }
                        float ahead = -lastLag(ctx);
                        ctx.log("ahead by " + ahead + " blocks (sideways " + horizontal(offset)
                                + ", steady walking lag was " + ctx.get(WALKING) + ")");
                        return ahead > 0.04f;
                    });
            g.screenshot("13_ribbon_braking");
            g.timeoutMs(30_000).waitUntil("and then the tip comes back under the anchor", ctx -> {
                Vector3f offset = trail(ctx);
                if (offset == null) {
                    return false;
                }
                float sideways = horizontal(offset);
                ctx.log("sideways " + sideways + " settling");
                return sideways < 0.06f;
            });
            g.screenshot("14_ribbon_settled");
        });

        // ⚠️ The same switch the collider outlines are on, and the same shape of assertion: a baseline
        // with the drawing OFF, then the count with it on, then off again. "There are blue pixels" is
        // not a measurement of anything on a screen that has a sky in it.
        s.group("F3+B draws the chain that is under the skin", g -> {
            g.step(
                    "hitboxes off to start",
                    ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false));
            g.settleMs(400)
                    .step(
                            "count the chain's colour with nothing drawn",
                            ctx -> ctx.log("baseline = "
                                    + ctx.put(CHAIN_OFF, EsUiTest.countPixelsOnScreen(CHAIN_COLOUR, 12))));
            g.step(
                    "turn hitboxes on, as F3+B does",
                    ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(true));
            g.settleMs(600).check("the bodies and their arms appear", ctx -> {
                int on = EsUiTest.countPixelsOnScreen(CHAIN_COLOUR, 12);
                int before = ctx.get(CHAIN_OFF);
                ctx.put(CHAIN_ON, on);
                ctx.log("chain pixels: " + before + " -> " + on);
                return on > before + 40;
            });
            g.screenshot("16_chain_under_f3b");
            g.step("and off again", ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false));
            // ⚠️ Both ways, which is what stops "the ribbon happens to be bluish" from passing the check
            // above — the same trap es_collider_outline was written around
            g.settleMs(600).check("and go away with the switch", ctx -> {
                int off = EsUiTest.countPixelsOnScreen(CHAIN_COLOUR, 12);
                ctx.log("chain pixels back to " + off + " (was " + ctx.get(CHAIN_ON) + ")");
                return off < ctx.<Integer>get(CHAIN_ON) - 40;
            });
        });

        // ⚠️⚠️ The ribbon comes off, and from a teardown. `es mount @s` is a change to the PLAYER, who
        // outlives this scenario — every later one that spawns a subject and waits for it to reach the
        // client is then waiting in a world where the player is already wearing somebody. The hit-box
        // switch goes back for the same reason: it is a client-wide render setting, and the next
        // scenario to count pixels would be counting this one's boxes.
        s.teardown(
                "put the hit boxes back",
                ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false));
        s.teardownServer("take the ribbon off again", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s " + MOUNT));
    }

    /**
     * What the drag predicts for a body travelling at {@code speed}, in blocks of horizontal offset
     * between anchor and tip.
     *
     * <p>The injected acceleration is {@code speed × componentLinearVelScale}
     * ({@code AnimDynamicsSim.sampleMotion}), sideways, against gravity downwards — so a chain hanging
     * in that field leans by {@code atan(injected / g)} and its tip goes {@code length × sin} of that
     * way. ⚠️ Computed from the speed the body <b>actually reached</b> rather than the one it was asked
     * for: vanilla's walk has its own top speed and its own ramp, so a prediction from the command would
     * be a prediction about a moment that never happened.
     */
    private static float predictedTrail(float speed) {
        return (float) (LENGTH * Math.sin(Math.atan(speed * RibbonExample.VEL_SCALE / GRAVITY)));
    }

    /**
     * The body's speed in blocks per second, measured <b>the way the injection measures it</b>: how far
     * the host actually moved between the last two ticks.
     *
     * <p>⚠️⚠️ Neither of the two obvious readings works here, and both were tried:
     * <ul>
     *   <li>{@code getDeltaMovement()} reads a flat <b>zero</b> while a mover-driven body walks — its
     *       velocity lives in {@code MoveState}, which is the same fact behind "a mounted body cannot be
     *       knocked back" and behind a firework's push being overwritten a tick later.</li>
     *   <li>{@code MovementComponent.horizontalSpeed()} on a mount with no CONTROL reads <b>2.35</b>
     *       while the host is really travelling <b>4.3</b>: that mover is <i>observing</i> a body vanilla
     *       is moving, not driving it. Predicting a lean from it said 0.26 blocks where the ribbon leaned
     *       0.43, and the 1.7× looked exactly like the solver injecting too much.</li>
     * </ul>
     *
     * <p>{@code AnimDynamicsSim.sampleMotion} differentiates {@code tree.hostToWorld} across whole ticks
     * ({@code AnimationBlueprintComponent}: {@code elapsed × TICK_SECONDS}), so the honest instrument is
     * the same difference — and {@code xOld}/{@code zOld} are vanilla's own record of it.
     */
    private static float speed(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player == null) {
            return 0f;
        }
        double dx = player.getX() - player.xOld;
        double dz = player.getZ() - player.zOld;
        return (float) Math.sqrt(dx * dx + dz * dz) * 20f;
    }

    /** Which way the body is going, as a unit vector in the level's own axes, or null when it is still. */
    @Nullable
    private static Vector3f travelDirection(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player == null) {
            return null;
        }
        Vector3f direction =
                new Vector3f((float) (player.getX() - player.xOld), 0f, (float) (player.getZ() - player.zOld));
        return direction.length() < 1.0E-4f ? null : direction.normalize();
    }

    /**
     * The anchor-to-tip offset turned into the <b>level's</b> axes, so it can be compared with the
     * direction the body is travelling.
     *
     * <p>⚠️ The reason this exists beside {@link #trail}: a lean measured in the rig's own space cannot
     * tell "trailing behind" from "thrown in front". Model {@code +Z} is not the level's {@code +Z} — an
     * import bakes a 180° turn into the root and a prefab may be turned by anything — so a scenario that
     * read the model-space sign would be asserting a convention rather than a physical fact, and would
     * pass just as happily on a drag with the wrong sign.
     *
     * <p>The host matrix alone, not composed with the rig's own offset inside the prefab: this recipe
     * makes the model root the prefab root, so there is nothing between them but identity.
     */
    @Nullable
    private static Vector3f worldTrail(TestContext ctx) {
        Vector3f local = trail(ctx);
        PrefabInstance tree = tree(ctx);
        if (local == null || tree == null) {
            return null;
        }
        return tree.hostToWorld(new Matrix4f(), 1f).transformDirection(local);
    }

    /** How far the tip lags the direction of travel, in blocks — negative means it is being thrown ahead. */
    private static float lag(TestContext ctx) {
        Vector3f world = worldTrail(ctx);
        Vector3f direction = travelDirection(ctx);
        if (world == null || direction == null) {
            return 0f;
        }
        ctx.put(TRAVEL_X, direction.x);
        ctx.put(TRAVEL_Z, direction.z);
        return -(world.x * direction.x + world.z * direction.z);
    }

    /**
     * The same quantity against the direction the body was <b>last seen</b> going.
     *
     * <p>⚠️ Needed for the braking group and nowhere else: once the body has stopped there is no
     * direction of travel to compare against, and the question being asked is precisely about which side
     * of vertical the tip ended up on relative to where it <i>was</i> going.
     */
    private static float lastLag(TestContext ctx) {
        Vector3f world = worldTrail(ctx);
        Float x = ctx.get(TRAVEL_X);
        Float z = ctx.get(TRAVEL_Z);
        if (world == null || x == null || z == null) {
            return 0f;
        }
        return -(world.x * x + world.z * z);
    }

    /**
     * Anchor to tip, in the rig's own space — which is the honest space for this question.
     *
     * <p>⚠️ Model space and not the world's: the prefab's own frame turns with the body, so a vector
     * measured in it carries no yaw at all and "backwards" is the same direction whichever way the
     * subject happens to be facing. Measured in world space this would need the body's heading and a
     * convention about which way its model faces, and a wrong guess there looks exactly like a
     * simulation that leans the wrong way.
     */
    @Nullable
    private static Vector3f trail(TestContext ctx) {
        ModelPose pose = pose(ctx);
        Skeleton skeleton = skeleton(ctx);
        if (pose == null || skeleton == null) {
            return null;
        }
        int anchor = skeleton.indexOf(RibbonExample.ANCHOR);
        int tip = skeleton.indexOf(RibbonExample.TIP);
        if (anchor < 0 || tip < 0) {
            return null;
        }
        Vector3f from = pose.matrix(anchor).getTranslation(new Vector3f());
        Vector3f to = pose.matrix(tip).getTranslation(new Vector3f());
        return to.sub(from);
    }

    /** How far sideways the tip has gone — the whole measurement, in blocks. */
    private static float horizontal(Vector3f offset) {
        return (float) Math.sqrt(offset.x * offset.x + offset.z * offset.z);
    }

    // ---- reading the copy the player is wearing ----

    @Nullable
    private static AnimationBlueprintComponent abp(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    /** The tree the player is wearing — what {@link #worldTrail} needs the host matrix off. */
    @Nullable
    private static PrefabInstance tree(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        ESEntityRuntime runtime = player == null ? null : ESEntityRuntime.of(player);
        if (runtime == null) {
            return null;
        }
        List<AnimationBlueprintComponent> found = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            found.clear();
            tree.root().getComponentsInChildren(AnimationBlueprintComponent.class, found);
            if (!found.isEmpty()) {
                return tree;
            }
        }
        return null;
    }

    @Nullable
    private static AnimDynamicsNode node(TestContext ctx) {
        AnimationBlueprintComponent graph = abp(ctx);
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        return instance == null || instance.animDynamicsNodes().isEmpty()
                ? null
                : instance.animDynamicsNodes().get(0);
    }

    @Nullable
    private static AnimDynamicsSim sim(TestContext ctx) {
        AnimationBlueprintComponent graph = abp(ctx);
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        AnimDynamicsNode node = node(ctx);
        return node == null || instance == null ? null : node.sim(instance);
    }

    @Nullable
    private static AnimDynamicsChain chain(TestContext ctx) {
        AnimDynamicsSim sim = sim(ctx);
        return sim == null ? null : sim.chain();
    }

    @Nullable
    private static ModelPose pose(TestContext ctx) {
        AnimationBlueprintComponent graph = abp(ctx);
        return graph == null ? null : graph.modelPose();
    }

    @Nullable
    private static Skeleton skeleton(TestContext ctx) {
        AnimationBlueprintComponent graph = abp(ctx);
        return graph == null ? null : graph.poseSkeleton();
    }
}
