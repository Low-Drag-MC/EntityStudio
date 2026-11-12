package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordInputExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordSet;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * <b>The sword character, end to end</b>: built from {@code hf_man.glb} by
 * {@link SwordCharacterExample}, spawned as an NPC, then worn — and every key of
 * {@link SwordInputExample} pressed, with the server's copy watched alongside.
 *
 * <p>What this proves that {@code es_character} does not:
 * <ul>
 *   <li>the body draws with the wearer's <b>skin</b> and the blade with its own texture — asked of
 *       the drawer ({@link MeshDrawing#recordedTextures()}), not of a screenshot;</li>
 *   <li>a state the script decides ({@code Armed}) reaches the pose graph here and on the server,
 *       and the two locomotion sets switch on it;</li>
 *   <li>a combo <b>continues</b> inside its window as a jump within one montage instance, on both
 *       copies, and does not outside it;</li>
 *   <li>the heavy, the standing and the moving dodge, and the sheathe, each predicted here and
 *       served under this copy's key;</li>
 *   <li>a combat key on a sheathed body draws first.</li>
 * </ul>
 *
 * <p>Everything it writes stays, as {@code es_character}'s does: the assets are the point.
 */
@LDLRegisterClient(
        name = "es_sword",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SwordCharacterScenario implements UIScenario {

    private static final String SOURCE = "hf_man";
    private static final String NAME = "HfMan";
    private static final String MOUNT = "body";

    private static final String BUILT = "es.sword.built";
    private static final String START_Z = "es.sword.start_z";
    private static final String PLAYER_START = "es.sword.player_start";
    private static final String DRAW_KEY = "es.sword.draw.key";
    private static final String DRAW_FROM = "es.sword.draw.from";
    private static final String SHEATHE_FROM = "es.sword.sheathe.from";
    /** Bones the scenario reads: one under the upper-body layer, one the walk keeps. */
    private static final String ARM = "Arm_R";

    private static final String THIGH = "Thigh_L";
    /** The hit group's pig: how far in front of the player it stands, and what it reports. */
    private static final float TARGET_AHEAD = 1.5f;

    private static final String TARGET_ID = "es.sword.target.id";
    private static final String TARGET_HEALTH = "es.sword.target.health";
    private static final String TARGET_LOST = "es.sword.target.lost";
    private static final String TARGET_BLAMED = "es.sword.target.blamed";
    private static final String TARGET_MESSAGE = "es.sword.target.message";
    private static final String TARGET_PUSHED = "es.sword.target.pushed";
    private static final String TARGET_LENT = "es.sword.target.lent";
    /** The finisher's victim: the one window in this example whose launch height is not zero. */
    private static final String LAUNCH_PIG = "es.sword.launch.pig";

    private static final String LAUNCH_PIG_Y = "es.sword.launch.pig_y";
    private static final String LAUNCH_PIG_LENT = "es.sword.launch.lent";
    /**
     * The lunge group's pig: ahead and off to the right, past what one stage's animation travels —
     * so "closed on it" can only be the warp, and "turned to it" cannot be the animation's own line.
     */
    private static final float WARP_PIG_AHEAD = 2.5f;

    private static final float WARP_PIG_ASIDE = 1.2f;
    private static final String WARP_PIG = "es.sword.warp.pig";
    private static final String WARP_BEFORE = "es.sword.warp.before";
    private static final String WARP_NEAREST = "es.sword.warp.nearest";
    private static final String WARP_BEST_OFF = "es.sword.warp.best_off";
    private static final String WARP_CLIENT_SAW = "es.sword.warp.client_saw";
    private static final String WARP_SERVER_SAW = "es.sword.warp.server_saw";
    private static final String WARP_PLAYED = "es.sword.warp.played";
    private static final String WARP_SERVER_AT = "es.sword.warp.server_at";
    private static final String WARP_MARKED = "es.sword.warp.marked";
    private static final String WARP_PRESSED_AT = "es.sword.warp.pressed_at";
    /**
     * What a light stage's window carries as its {@code damage} Set By Caller — the same number
     * {@code SwordCharacterExample} writes onto the notify. Spelled here rather than imported,
     * deliberately: if somebody retunes the example the assertion should fail and be re-read, not
     * follow along silently.
     */
    private static final float LIGHT_DAMAGE_EXPECTED = 3f;

    private static final String LIGHT_KEY = "es.sword.light.key";
    private static final String LIGHT_ID = "es.sword.light.id";
    private static final String LIGHT_FROM = "es.sword.light.from";
    private static final String HEAVY_KEY = "es.sword.heavy.key";
    private static final String HEAVY_ID = "es.sword.heavy.id";
    private static final String BUFFER_ID = "es.sword.buffer.id";
    private static final String BUFFER_AT = "es.sword.buffer.at";
    private static final String BUFFER_CLICKED = "es.sword.buffer.clicked";
    private static final String BUFFER_AFTER = "es.sword.buffer.after";
    private static final String BUFFER_LEFT = "es.sword.buffer.left";
    /**
     * How far ahead of the window the buffered press is aimed, as a share of the buffer — taken
     * from the buffer itself so tuning one cannot silently invalidate the other. It is squeezed
     * from both sides: early enough that a poll still fits between the press and the window (that
     * poll is what judges "the press alone did nothing"), late enough that the remainder a build
     * which forgot to spend the press would keep is still there to be read.
     */
    private static final float CLICK_LEAD = SwordInputExample.ATTACK_BUFFER_SECONDS * 0.6f;

    private static final String DODGE_TAPPED = "es.sword.dodge.tapped";
    private static final String DODGE_X = "es.sword.dodge.x";
    private static final String DODGE_Z = "es.sword.dodge.z";
    private static final String DODGE_TRAVEL = "es.sword.dodge.travel";
    private static final String DODGE_SEEN = "es.sword.dodge.seen";
    private static final String DODGE_SECTION = "es.sword.dodge.section";
    private static final String DODGE_MOVE_SEEN = "es.sword.dodge.move_seen";
    private static final String DODGE_SERVED = "es.sword.dodge.served";
    private static final String DODGE_KEY = "es.sword.dodge.key";
    private static final String DODGE_PATH = "es.sword.dodge.path";
    private static final String DODGE_SERVER_PATH = "es.sword.dodge.server_path";
    private static final String DODGE_ENDED_AT = "es.sword.dodge.ended_at";
    private static final String DODGE_TRACE = "es.sword.dodge.trace";
    private static final String SHEATHE_KEY = "es.sword.sheathe.key";
    /** The stone the vanilla-interaction group clicks at, as a packed position. */
    private static final String TEST_BLOCK = "es.sword.vanilla_block";
    /** The stone this scenario puts in the crosshair, so teardown can take it away after an abort. */
    private static final String PLACED_BLOCK = "es.sword.placed_block";
    /** Whether the attack key is currently held, while a poll makes press edges. */
    private static final String ATTACK_DOWN = "es.sword.attack_down";
    /** Where the dodge was the last time a poll saw it, and where its section would have ended. */
    private static final String DODGE_LAST_AT = "es.sword.dodge.last_at";

    private static final String DODGE_ENDS_AT = "es.sword.dodge.ends_at";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement", "animation", "montage")
                .guiScale(2)
                .scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        List<String> serverWindows = new CopyOnWriteArrayList<>();
        List<String> clientWindows = new CopyOnWriteArrayList<>();
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(1500).step("build the sword character", ctx -> {
            SwordCharacterExample.Installed built = SwordCharacterExample.install(SOURCE, SwordSet.HF_MAN, NAME, true);
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefabRef() + ", blueprint " + built.blueprintRef());
            ctx.log("skin material " + built.skinMaterialRef());
            ctx.log("montages: " + built.drawMontageRef() + ", " + built.sheatheMontageRef() + ", "
                    + built.lightMontageRef() + ", " + built.heavyMontageRef() + ", " + built.dodgeMontageRef());
            ctx.log("missing " + built.missingClips());
        });

        s.group("it built what it says it built", g -> g.check(
                        "a prefab and a blueprint",
                        ctx -> built(ctx).prefabRef() != null
                                && !built(ctx).blueprintRef().isEmpty())
                .check(
                        "a skin material for the body",
                        ctx -> !built(ctx).skinMaterialRef().isEmpty())
                .check(
                        "the five montages",
                        ctx -> !built(ctx).drawMontageRef().isEmpty()
                                && !built(ctx).sheatheMontageRef().isEmpty()
                                && !built(ctx).lightMontageRef().isEmpty()
                                && built(ctx).heavyMontageRef() != null
                                && !built(ctx).dodgeMontageRef().isEmpty())
                .check(
                        "the armed jump states and the finisher, which this file has",
                        ctx -> built(ctx).jumpStates() && built(ctx).finisher())
                .check(
                        "and nothing this set names is missing",
                        ctx -> built(ctx).missingClips().isEmpty())
                // ⚠️⚠️ Exactly one variable is sent to the other players' clients, and which one is
                // the whole distinction (doc 39 §7). `Armed` is the sword script's decision, taken
                // on the server; miss it and the blade is out for the player holding it and away
                // for everybody else — with nothing at all to see in single player. Every other
                // variable here is worked out from the mover by the Event Graph on each client
                // already, so ticking one would pay bandwidth per tick for a number the receiver
                // was about to calculate anyway.
                .check("only Armed replicates, because only the server knows it", ctx -> {
                    var asset = com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.findByRef(
                            com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource.INSTANCE,
                            built(ctx).blueprintRef());
                    var names = asset == null
                            ? null
                            : com.lowdragmc.entitystudio.runtime.animation.ExposedVariables.replicatedNames(
                                    asset.get(
                                                            com.lowdragmc.entitystudio.gui.editor.resource
                                                                    .AnimationBlueprintResource.EXPOSED_TAG)
                                                    instanceof net.minecraft.nbt.ListTag list
                                            ? list
                                            : null);
                    ctx.log("replicated = " + names);
                    return names != null && names.size() == 1 && names.contains(SwordCharacterExample.ARMED);
                })
                // ⚠️⚠️ The per-bone table this character runs on, and the blend that names it
                // (doc 24 §4.15). Written onto a COPY of the imported rig, so this also says the
                // copy is what the prefab points at — a re-export of the model rewrites the import
                // and would take a table added there with it.
                .check("its own rig carries the upper-body table, on the whole upper body", ctx -> {
                    var rig = AssetLookup.findByRef(SkeletonResource.INSTANCE, namedSkeletonRef(NAME + "Rig"));
                    var profile = rig == null ? null : rig.profile(SwordCharacterExample.UPPER_BODY_PROFILE);
                    ctx.log(NAME + "Rig carries "
                            + (rig == null ? "nothing" : rig.profiles().keySet()));
                    return profile != null
                            && profile.mode() == BlendProfileMode.TIME_FACTOR
                            // the root of the upper body and its whole subtree, at the example's factor
                            && Math.abs(profile.scaleOf(SwordSet.HF_MAN.upperBodyRoot())
                                            - SwordCharacterExample.UPPER_BODY_BLEND_FACTOR)
                                    < 1e-4f
                            && profile.entries().size() == 1
                            && profile.entries().get(0).includeChildren();
                })
                .check("and the heavy's blend in is the one that names it", ctx -> {
                    var heavy = AssetLookup.findByRef(
                            MontageResource.INSTANCE, built(ctx).heavyMontageRef());
                    ctx.log("heavy blend in "
                            + (heavy == null
                                    ? "-"
                                    : heavy.blendIn().time() + "s '"
                                            + heavy.blendIn().blendProfile() + "'"));
                    return heavy != null
                            && SwordCharacterExample.UPPER_BODY_PROFILE.equals(
                                    heavy.blendIn().blendProfile())
                            && heavy.blendIn().time() > 0.2f;
                }));

        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        // ---- as an NPC ----

        // ⚠️ Scenarios build where the player stands and not all of them take it down: in a shard
        // this one followed the push scenario and its subject spawned into a bubble column, where a
        // walk goes nowhere. Open ground is a long way from wherever the previous scenario was.
        s.server("walk out to open ground", sc -> {
            var player = sc.player();
            double x = player.getX() + 120, z = player.getZ() + 120;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            // ⚠️ Load the chunk first. The heightmap of a chunk that is not loaded yet answers the
            // world's floor, and under a parallel run the destination is not loaded: the player was
            // teleported into the void, the subject spawned falling beside them, and the walk that
            // "went nowhere" was a body dropping through bedrock.
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(x, y, z, 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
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
        EsUiTest.frameSubject(s);

        s.group("sheathed and standing: the skin on the body, the blade's own texture on the blade", g -> {
            g.timeoutMs(15_000).waitUntil("the graph resolves", ctx -> instance(ctx) != null);
            g.check("it idles in the sheathed set, and the armed bit is off", ctx -> {
                ctx.log("states " + states(ctx) + ", armed "
                        + paramOf(EsUiTest.studioBlueprint(ctx), SwordCharacterExample.ARMED));
                return states(ctx).contains(SwordCharacterExample.SHEATHED_IDLE)
                        && !states(ctx).contains(SwordCharacterExample.ARMED_GROUND)
                        && away(paramOf(EsUiTest.studioBlueprint(ctx), SwordCharacterExample.ARMED));
            });
            g.step("watch what the drawer binds", ctx -> MeshDrawing.recordTextures(true));
            // an NPC is not a player, so the built-in player material dresses it in the skin of
            // the person LOOKING — the local player's — not in a default skin its UUID picks
            // by material, not as a flat set: the skin on the blade and the blade's texture on the
            // body would pass a set
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the body's built-in player material drew with MY skin and the blade's materials with hf_murasama",
                            ctx -> {
                                StudioEntity entity = EsUiTest.studioEntity(ctx);
                                LocalPlayer me = ctx.mc().player;
                                Map<String, ResourceLocation> drawn = MeshDrawing.recordedTexturesByMaterial();
                                ctx.log("bound " + drawn + "; my skin "
                                        + (me == null ? null : me.getSkin().texture()));
                                if (entity == null || me == null) {
                                    return false;
                                }
                                // and per entity: the same built-in on this body is this body's own binding. (Not
                                // "and not the default skin its UUID picks": the local player's own skin in a test
                                // world IS one of the default skins, and the NPC's UUID can land on the same one.
                                // The two-player proof is es_mp_sword's, where the two skins are known to differ.)
                                ResourceLocation onBody = MeshDrawing.recordedTexturesForEntity(entity.getId())
                                        .get(MaterialData.PLAYER);
                                ctx.log("on the NPC's body: " + onBody);
                                return skinAndBlade(drawn, me.getSkin().texture())
                                        && me.getSkin().texture().equals(onBody);
                            });
            g.check(
                    "and nothing fell back to the CPU",
                    ctx -> com.lowdragmc.entitystudio.client.render.RenderPaths.total(
                                    com.lowdragmc.entitystudio.client.render.RenderPath.CPU)
                            == 0);
            // the body has one material slot and the weapon two — the file's, not a numbering across
            // the file that gave the weapon a third, empty one
            g.check("the body renderer has one material slot and the weapon two", ctx -> {
                var blueprint = EsUiTest.studioBlueprint(ctx);
                var root = blueprint == null ? null : blueprint.owner();
                if (root == null) {
                    return false;
                }
                var renderers = root.getComponentsInChildren(
                        com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent.class,
                        new java.util.ArrayList<>());
                var slots = new java.util.TreeMap<String, Integer>();
                for (var renderer : renderers) {
                    slots.put(renderer.owner() == null ? "?" : renderer.owner().name(), renderer.materials().length);
                }
                ctx.log("material slots per renderer " + slots);
                return Integer.valueOf(1).equals(slots.get("Cube"))
                        && Integer.valueOf(2).equals(slots.get("cube.362"));
            });
            g.step("stop watching", ctx -> MeshDrawing.recordTextures(false));
            g.screenshot("70_sword_sheathed_idle");
        });

        s.server("give it something to steer it", sc -> {
            MovementComponent found = EsUiTest.mover(sc);
            if (found.owner() == null) {
                throw new IllegalStateException("the mover is not on a tree");
            }
            found.owner().addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        });
        s.group("the sheathed walk, sped up to the body's speed", g -> {
            g.step(
                    "remember where it stands",
                    ctx -> ctx.put(START_Z, (double) EsUiTest.studioEntity(ctx).getZ()));
            EsUiTest.esCommand(g, "walk 4");
            g.timeoutMs(15_000).waitUntil("it walks in the sheathed set", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                var mover = entity == null ? null : entity.esMovement();
                ctx.log("walk poll: states " + states(ctx) + ", speed "
                        + paramOf(EsUiTest.studioBlueprint(ctx), CharacterExample.SPEED)
                        + ", mover " + (mover == null ? "none" : mover.horizontalSpeed())
                        + ", at " + (entity == null ? "?" : entity.position()));
                return states(ctx).contains(SwordCharacterExample.SHEATHED_WALK)
                        && paramOf(EsUiTest.studioBlueprint(ctx), CharacterExample.SPEED) > 1.5f;
            });
            g.check("the walk plays faster than the clip, because the body is faster than the clip", ctx -> {
                float rate = paramOf(EsUiTest.studioBlueprint(ctx), SwordCharacterExample.WALK_RATE);
                ctx.log("walk rate " + rate);
                return rate > 1.5f && rate <= 3f;
            });
            g.timeoutMs(15_000).waitUntil("and it has gone somewhere", ctx -> {
                StudioEntity entity = EsUiTest.studioEntity(ctx);
                return entity != null && Math.abs(entity.getZ() - ctx.<Double>get(START_Z)) > 3.0;
            });
        });
        EsUiTest.frameSubject(s);
        s.screenshot("71_sword_sheathed_walk");
        EsUiTest.esCommand(s, "walk 0");
        s.server("clear the NPC", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), "es clear"));

        // ---- worn ----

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
        s.step(
                "look at the character",
                ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));

        s.group("worn: the same prefab walks the player, wearing the player's own skin", g -> {
            g.timeoutMs(20_000)
                    .waitUntil(
                            "the client takes the controls",
                            ctx -> EsUiTest.playerMover(ctx) != null
                                    && EsUiTest.playerMover(ctx).role() == MovementRole.AUTONOMOUS);
            g.timeoutMs(15_000).waitUntil("their own copy of the graph resolves", ctx -> {
                var blueprint = playerBlueprint(ctx);
                return blueprint != null && blueprint.instance() != null;
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "and its Event Graph runs on the animation workers",
                            ctx -> EsUiTest.eventGraphOnWorkers(ctx, playerBlueprint(ctx)));
            g.step("remember where the player was", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(PLAYER_START, player == null ? Double.NaN : player.getZ());
            });
            g.step("watch what the drawer binds", ctx -> MeshDrawing.recordTextures(true));
            g.settleMs(2000).step("hold W", ctx -> hold(ctx));
            g.check("the player walked", ctx -> {
                LocalPlayer player = ctx.mc().player;
                double moved = player == null ? 0 : Math.abs(player.getZ() - ctx.<Double>get(PLAYER_START));
                ctx.log("player travelled " + moved);
                return moved > 3.0;
            });
            g.check("in the sheathed walk", ctx -> {
                var blueprint = playerBlueprint(ctx);
                ctx.log("player states " + statesOf(blueprint) + ", speed "
                        + paramOf(blueprint, CharacterExample.SPEED));
                return statesOf(blueprint).contains(SwordCharacterExample.SHEATHED_WALK)
                        && paramOf(blueprint, CharacterExample.SPEED) > 1.5f;
            });
            // ⚠️ And the rig it is actually posed on is the example's own copy — the one carrying the
            // per-bone table. The asset having the table says nothing if the prefab still points at
            // the import, which is what the runtime would resolve a montage's profile name against.
            g.check("and it is posed on the example's own rig, the one with the table", ctx -> {
                var blueprint = playerBlueprint(ctx);
                String ref = blueprint == null ? "" : blueprint.skeletonRef();
                var rig = AssetLookup.findByRef(SkeletonResource.INSTANCE, ref);
                ctx.log("posed on '" + ref + "', carrying "
                        + (rig == null ? "nothing" : rig.profiles().keySet()));
                return rig != null && rig.profile(SwordCharacterExample.UPPER_BODY_PROFILE) != null;
            });
            g.check("and the skin material drew with THIS player's skin, the blade's with hf_murasama", ctx -> {
                LocalPlayer player = ctx.mc().player;
                Map<String, ResourceLocation> drawn = MeshDrawing.recordedTexturesByMaterial();
                ctx.log("bound " + drawn + "; the player's skin is "
                        + (player == null ? null : player.getSkin().texture()));
                return player != null && skinAndBlade(drawn, player.getSkin().texture());
            });
            g.step("stop watching, and let go", ctx -> {
                MeshDrawing.recordTextures(false);
                release(ctx);
            });
            g.screenshot("72_sword_worn");
        });

        s.group("R draws the blade: predicted here, served under the same key, and the armed set takes over", g -> {
            // ⚠️ Each window is recorded WITH the section it opened in ("DamageWindow@2"). Stage 2's
            // window opens 0.2 s after the jump — sooner than the harness gets through the steps
            // between seeing the jump and any "clear the list" step — so only a tag taken at fire
            // time can tell stage 2's window from stage 1's.
            g.step("listen on the server for every window", ctx -> {
                serverWindows.clear();
                var blueprint = EsUiTest.serverBlueprint(ctx);
                if (blueprint != null) {
                    blueprint.montages().addListener(new MontageListener() {
                        @Override
                        public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                            serverWindows.add(notifyName + "@" + sectionOf(blueprint, instanceId));
                        }
                    });
                    listenForTagWindows(blueprint, serverWindows);
                }
            });
            // ⚠️ And on THIS copy as well, because it is the one that decides. The client predicts,
            // so its own window opens a tick or two before the server has recorded it — a guard that
            // watched only the server's list would let a click through that the client already
            // considers inside the window, and the buffer group below would quietly be testing the
            // ordinary path instead.
            g.step("and listen here too", ctx -> {
                clientWindows.clear();
                var blueprint = playerBlueprint(ctx);
                if (blueprint != null) {
                    blueprint.montages().addListener(new MontageListener() {
                        @Override
                        public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                            clientWindows.add(notifyName + "@" + sectionOf(blueprint, instanceId));
                        }
                    });
                    listenForTagWindows(blueprint, clientWindows);
                }
            });
            // ⚠️ WALKING. The draw is an upper-body montage: the legs go on with the walk under it
            // and the body keeps moving. A full-body draw planted the legs in the draw clip's pose
            // while the body slid on — which is what it looked like at first, and what the
            // thigh-against-the-clip reading below tells from the real thing.
            g.settleMs(600).step("hold W", ctx -> hold(ctx));
            g.settleMs(150).step("press R, still walking", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.forwardAnd(player, SwordInputExample.DRAW_KEY);
                }
            });
            g.step("let go of R, keep walking", ctx -> {
                release(ctx);
                hold(ctx);
            });
            g.timeoutMs(10_000).waitUntil("the draw plays here at once, under a prediction key", ctx -> {
                MontageInstance draw = active(playerBlueprint(ctx), NAME + SwordCharacterExample.DRAW);
                if (draw == null || draw.predictionKey() == 0) {
                    return false;
                }
                ctx.put(DRAW_KEY, draw.predictionKey());
                return true;
            });
            g.check("on the upper-body slot, not the whole body", ctx -> {
                MontageInstance draw = active(playerBlueprint(ctx), NAME + SwordCharacterExample.DRAW);
                return draw != null && onUpperBodyOnly(draw.montage());
            });
            g.timeoutMs(3_000)
                    .waitUntil(
                            "under it the body keeps moving, the arm follows the draw clip and the thigh does not",
                            ctx -> walkingUnder(ctx, NAME + SwordCharacterExample.DRAW, DRAW_FROM));
            g.step("stop walking", ctx -> release(ctx));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the server played it under that key",
                            ctx -> servedUnder(
                                    EsUiTest.serverBlueprint(ctx),
                                    NAME + SwordCharacterExample.DRAW,
                                    ctx.get(DRAW_KEY)));
            g.timeoutMs(10_000).waitUntil("and both copies now say the blade is out", ctx -> {
                float here = paramOf(playerBlueprint(ctx), SwordCharacterExample.ARMED);
                float there = serverArmed(ctx);
                ctx.log("armed here " + here + ", on the server " + there);
                return here > 0.5f && there > 0.5f;
            });
            g.timeoutMs(10_000).waitUntil("the draw is over, blend-out included", ctx -> idle(playerBlueprint(ctx)));
            // the armed set is the one running now, and the sheathed one is no longer updated at
            // all: a blend that never switched would still list both
            g.timeoutMs(5_000).waitUntil("and the pose graph runs the armed set alone, still armed", ctx -> {
                var blueprint = playerBlueprint(ctx);
                List<String> states = statesOf(blueprint);
                ctx.log("player states " + states + ", armed " + paramOf(blueprint, SwordCharacterExample.ARMED));
                return states.contains(SwordCharacterExample.ARMED_GROUND)
                        && !states.contains(SwordCharacterExample.SHEATHED_IDLE)
                        && !states.contains(SwordCharacterExample.SHEATHED_WALK)
                        && paramOf(blueprint, SwordCharacterExample.ARMED) > 0.5f;
            });
            g.screenshot("73_sword_armed_idle");
        });

        s.group("a left click attacks, and a second click inside the window continues the chain", g -> {
            g.step("remember where the player stands", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(LIGHT_FROM, player == null ? null : player.position());
                serverWindows.clear();
            });
            g.settleMs(200).step("click", ctx -> HeldKeys.raw(SwordInputExample.ATTACK_KEY));
            g.settleMs(150).step("and let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("the first stage plays here, under a prediction key", ctx -> {
                MontageInstance light = active(playerBlueprint(ctx), NAME + SwordCharacterExample.LIGHT);
                if (light == null || light.predictionKey() == 0) {
                    return false;
                }
                ctx.log("light section " + light.currentSection() + ", key " + light.predictionKey());
                ctx.put(LIGHT_KEY, light.predictionKey());
                ctx.put(LIGHT_ID, light.instanceId());
                return "1".equals(light.currentSection());
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the server played it under that key",
                            ctx -> servedUnder(
                                    EsUiTest.serverBlueprint(ctx),
                                    NAME + SwordCharacterExample.LIGHT,
                                    ctx.get(LIGHT_KEY)));
            // the window opens 0.38 s into the stage; the server's copy says when, and it is the one
            // that has to accept the continuation
            g.timeoutMs(10_000)
                    .waitUntil(
                            "stage 1's combo window opened on the server",
                            ctx -> serverWindows.contains(SwordCharacterExample.COMBO_WINDOW.name() + "@1"));
            g.step("click again, inside the window", ctx -> HeldKeys.raw(SwordInputExample.ATTACK_KEY));
            g.settleMs(150).step("and let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("the SAME instance jumped to stage 2 here", ctx -> {
                MontageInstance light = active(playerBlueprint(ctx), NAME + SwordCharacterExample.LIGHT);
                ctx.log("light "
                        + (light == null
                                ? null
                                : light.currentSection() + " id " + light.instanceId() + " (first was "
                                        + ctx.get(LIGHT_ID) + ")"));
                return light != null
                        && "2".equals(light.currentSection())
                        && light.instanceId() == ctx.<Integer>get(LIGHT_ID);
            });
            g.timeoutMs(10_000).waitUntil("and the server's copy is in stage 2 too", ctx -> {
                MontageInstance light = active(EsUiTest.serverBlueprint(ctx), NAME + SwordCharacterExample.LIGHT);
                return light != null
                        && "2".equals(light.currentSection())
                        && light.predictionKey() == ctx.<Integer>get(LIGHT_KEY);
            });
            // stage 1's own damage window opened before the second click; stage 2's is the one tagged @2
            g.timeoutMs(10_000)
                    .waitUntil("stage 2's damage window opened on the server, where a hit is judged", ctx -> {
                        ctx.log("server windows " + serverWindows);
                        return serverWindows.contains(CharacterExample.DAMAGE_WINDOW + "@2");
                    });
            g.timeoutMs(10_000).waitUntil("the chain is over, blend-out included", ctx -> idle(playerBlueprint(ctx)));
            g.check("two stages lunged the body forward by their root motion", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var from = (net.minecraft.world.phys.Vec3) ctx.get(LIGHT_FROM);
                double moved = player == null || from == null
                        ? 0
                        : player.position().subtract(from).horizontalDistance();
                ctx.log("the two stages carried the body " + moved);
                return moved > 1.0;
            });
            g.check(
                    "and the blade is still out",
                    ctx -> paramOf(playerBlueprint(ctx), SwordCharacterExample.ARMED) > 0.5f);
        });

        // ---- ⭐⭐⭐ doc 34: the lunge is aimed ----
        //
        // A light attack with something near lunges ONTO it. The script's aim block (client and
        // server, each by its own search) makes the pig the warp target before the play, and the
        // stage's Motion Warping window bends the stage's travel to stop 1.2 blocks short of it and
        // turns the body to face it. The pig stands off to the side on purpose: dead ahead, "closed
        // on the pig" and "travelled as animated" are the same reading, and "faces it" is free.
        s.group("a light attack lunges onto a pig standing off to the side, and turns to face it", g -> {
            g.timeoutMs(10_000).waitUntil("idle first", ctx -> idle(playerBlueprint(ctx)));
            g.server("stand still and put a pig ahead and to the right, past one stage's own reach", sc -> {
                ServerPlayer player = sc.player();
                player.setDeltaMovement(Vec3.ZERO);
                double yaw = Math.toRadians(player.getYRot());
                Vec3 ahead = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw)).normalize();
                Vec3 right = new Vec3(-ahead.z, 0, ahead.x);
                Vec3 at = player.position().add(ahead.scale(WARP_PIG_AHEAD)).add(right.scale(WARP_PIG_ASIDE));
                var pig = net.minecraft.world.entity.EntityType.PIG.create(sc.level());
                if (pig == null) {
                    throw new IllegalStateException("no pig");
                }
                pig.goalSelector.removeAllGoals(goal -> true);
                // ⚠️ Invulnerable: the lunge brings the blade within reach and the stage's damage
                // window WOULD hit it, and a hit knocks a pig a block away — which reads, measured
                // afterwards, as a body that never closed on it. The hit is the next group's claim;
                // this one is the lunge, so the pig has to stay where it was put.
                pig.setInvulnerable(true);
                pig.moveTo(at.x, player.getY(), at.z, player.getYRot() + 180f, 0f);
                sc.level().addFreshEntity(pig);
                sc.put(WARP_PIG, pig.getId());
                sc.log("a pig at " + at + ", " + at.subtract(player.position()).horizontalDistance()
                        + " from the player at " + player.position() + " facing " + player.getYRot());
            });
            g.timeoutMs(10_000).waitUntil("the pig reaches this client", ctx -> warpPig(ctx) != null);
            g.step("remember how far it is", ctx -> {
                LocalPlayer player = ctx.mc().player;
                LivingEntity pig = warpPig(ctx);
                ctx.require("a player and the pig", player != null && pig != null);
                double before = player.position().subtract(pig.position()).horizontalDistance();
                ctx.put(WARP_BEFORE, before);
                ctx.put(WARP_NEAREST, before);
                ctx.put(WARP_BEST_OFF, 999f);
            });
            g.settleMs(0).step("swing once", ctx -> {
                HeldKeys.raw(SwordInputExample.ATTACK_KEY);
                ctx.put(WARP_PRESSED_AT, System.nanoTime());
            });
            // ⚠️⚠️ Watched from the press, not from after it: window 0 is over at about 0.36 s into the stage, and
            // waiting out the hold (200 ms) and a settle (150 ms) before looking left one poll of it alone and none
            // under four parallel clients (0.364, 2026-10-04) — F3+B "never marked" a target it had marked
            g.waitUntil("held a moment, watched", ctx -> {
                watchWarp(ctx);
                return System.nanoTime() - ctx.<Long>get(WARP_PRESSED_AT) > 200_000_000L;
            });
            g.settleMs(0).step("and let go", ctx -> release(ctx));
            // ⚠️ One poll for the whole stage, sampling as it goes, because the two things this
            // group claims are over before the stage is: the body is nearest the pig at the end of
            // the window, and faces it only until the montage ends and the look takes the facing
            // back (the turn is the montage's, and a montage that is over owns nothing). Asserting
            // either afterwards measured a body that had already stepped back and turned away.
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the stage plays out, watched tick by tick — which target each side holds, how near and how square the body gets",
                            ctx -> watchWarp(ctx) && ctx.get(WARP_PLAYED, null) != null && idle(playerBlueprint(ctx)));
            g.check(
                    "this client's copy of the body held the pig as 'target', following it",
                    ctx -> ctx.get(WARP_CLIENT_SAW, null) != null);
            // ⚠️⚠️ The user's report: "motion warp…f3+b 的标也不会立刻消失，而是走远一点才会". The target
            // outlives the swing (only the next swing drops it, or the distance condition), and F3+B
            // marked every target a body carried; Unreal marks only the ones a window is warping toward
            // (MotionWarpingComponent.cpp:621 "Skip inactive warp targets")
            g.check(
                    "F3+B marked the target while the window warped toward it",
                    ctx -> ctx.get(WARP_MARKED, null) != null);
            g.check("and marks nothing now the stage is over, though the body still holds the target", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var warping = player == null ? null : com.lowdragmc.entitystudio.runtime.warp.MotionWarpings.of(player);
                var held = warping == null ? null : warping.findWarpTarget(SwordCharacterExample.WARP_TARGET);
                var runtime =
                        player == null ? null : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(player);
                var shown = runtime == null
                        ? java.util.List.of()
                        : com.lowdragmc.entitystudio.client.render.WarpTargetOutlines.shownTargets(runtime);
                ctx.log("held " + held + "; marked " + shown);
                return held != null && shown.isEmpty();
            });
            // ⚠️ On the server's own thread. The poll above runs on the client's, and the server is
            // mutating this very list every tick in resolveInto — reading it from there is a torn
            // read waiting to be blamed on "the sweep drifts". The target outlives the swing (only
            // the next swing drops it), so afterwards is a perfectly good moment to ask.
            g.server("read what the server aimed at", sc -> {
                var warping = com.lowdragmc.entitystudio.runtime.warp.MotionWarpings.of(sc.player());
                var target = warping == null ? null : warping.findWarpTarget(SwordCharacterExample.WARP_TARGET);
                sc.log("server target " + target);
                sc.put(WARP_SERVER_SAW, target != null && target.entityId() == sc.<Integer>get(WARP_PIG));
            });
            g.check(
                    "and so did the server's copy, by its own search",
                    ctx -> Boolean.TRUE.equals(ctx.get(WARP_SERVER_SAW)));
            g.server("read where the server has the body", sc -> {
                ServerPlayer player = sc.player();
                sc.put(WARP_SERVER_AT, player.position());
            });
            g.check("the body closed on the pig, stopping short of it rather than on top of it", ctx -> {
                double before = ctx.get(WARP_BEFORE);
                double nearest = ctx.get(WARP_NEAREST);
                ctx.log("the pig was " + before + " away; the body came within " + nearest);
                // ⚠️ Not "arrived": the window is one stage's lunge, clamped at three times the
                // animation's own travel — what is pinned is the direction, most of the gap, and
                // that the bodies do not overlap
                return nearest < before - 0.8 && nearest > 0.5;
            });
            g.check("and the body faced the pig — the window turned it, the animation never would have", ctx -> {
                float off = ctx.get(WARP_BEST_OFF);
                ctx.log("at best " + off + " off the pig");
                return off < 20f;
            });
            g.check(
                    "and the server put the body where this client did — the same warp on both sides, no correction fight",
                    ctx -> {
                        LocalPlayer player = ctx.mc().player;
                        Vec3 serverAt = ctx.get(WARP_SERVER_AT);
                        double apart = player == null || serverAt == null
                                ? Double.NaN
                                : player.position().distanceTo(serverAt);
                        ctx.log("client " + (player == null ? null : player.position()) + ", server " + serverAt + ": "
                                + apart + " apart");
                        return apart < 0.35;
                    });
            g.screenshot("96b_sword_lunge");
            g.server("take the pig away", sc -> {
                var entity = sc.level().getEntity(sc.<Integer>get(WARP_PIG));
                if (entity != null) {
                    entity.discard();
                }
            });
            g.timeoutMs(10_000).waitUntil("and the target is gone with it, on this client", ctx -> {
                var warping = com.lowdragmc.entitystudio.runtime.warp.MotionWarpings.of(ctx.mc().player);
                // ⚠️ The target itself stays until the next swing drops it — a component does not
                // watch entities die; what goes is the entity it followed
                return warpPig(ctx) == null && warping != null;
            });
        });

        // ---- ⭐⭐⭐ doc 32: the swing actually hurts something ----
        //
        // Everything above is about the animation being right. This is about the attack being real:
        // the Damage Window sweeps the es:attack volume on the blade's joint, meets an ordinary
        // Minecraft pig — which carries no volume of ours and is met as its own box — and the window's
        // damage effect lands with the number off the notify's Set By Caller and hurts it, with the
        // player as the attacker, on the server.
        s.group("the blade takes health off an ordinary mob, and the server blames the attacker", g -> {
            g.server("stand still and put a pig within the blade's reach", sc -> {
                ServerPlayer player = sc.player();
                player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                double yaw = Math.toRadians(player.getYRot());
                net.minecraft.world.phys.Vec3 ahead =
                        new net.minecraft.world.phys.Vec3(-Math.sin(yaw), 0, Math.cos(yaw)).normalize();
                net.minecraft.world.phys.Vec3 at = player.position().add(ahead.scale(TARGET_AHEAD));
                var pig = net.minecraft.world.entity.EntityType.PIG.create(sc.level());
                if (pig == null) {
                    throw new IllegalStateException("no pig");
                }
                // ⚠️ Goals removed rather than setNoAi: no-AI skips travel() entirely, so the body
                // could not be knocked back and the knockback half of Apply Damage would be untested.
                pig.goalSelector.removeAllGoals(goal -> true);
                pig.moveTo(at.x, player.getY(), at.z, player.getYRot() + 180f, 0f);
                sc.level().addFreshEntity(pig);
                sc.put(TARGET_ID, pig.getId());
                sc.put(TARGET_HEALTH, pig.getHealth());
                sc.log("a pig at " + at + " with " + pig.getHealth() + " health, " + TARGET_AHEAD
                        + " ahead of the player at " + player.position());
            });
            g.timeoutMs(10_000).waitUntil("the pig reaches this client", ctx -> target(ctx) != null);
            g.settleMs(200).step("swing once", ctx -> HeldKeys.raw(SwordInputExample.ATTACK_KEY));
            g.settleMs(150).step("and let go", ctx -> release(ctx));
            // the health is a replicated field, so the hit is visible on this client too — which is
            // the honest way to watch it: a check reading the server's own number could not tell a
            // hit from a value that never left the server
            g.timeoutMs(10_000).waitUntil("it lost health where everybody can see it", ctx -> {
                LivingEntity pig = target(ctx);
                if (pig == null) {
                    return false;
                }
                ctx.log("pig health " + pig.getHealth() + " (was " + ctx.<Float>get(TARGET_HEALTH) + ")");
                return pig.getHealth() < ctx.<Float>get(TARGET_HEALTH) - 0.01f;
            });
            g.server("read what hurt it", sc -> {
                var entity = sc.level().getEntity(sc.<Integer>get(TARGET_ID));
                if (!(entity instanceof LivingEntity pig)) {
                    throw new IllegalStateException("the pig is gone");
                }
                var source = pig.getLastDamageSource();
                sc.put(TARGET_LOST, sc.<Float>get(TARGET_HEALTH) - pig.getHealth());
                sc.put(
                        TARGET_BLAMED,
                        source == null || source.getEntity() == null
                                ? ""
                                : source.getEntity().getName().getString());
                sc.put(
                        TARGET_MESSAGE,
                        source == null
                                ? ""
                                : source.getLocalizedDeathMessage(pig).getString());
                sc.put(TARGET_PUSHED, pig.getDeltaMovement().horizontalDistance());
                sc.put(TARGET_LENT, com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers.isLent(pig));
            });
            g.check("it lost exactly what the notify's Set By Caller said", ctx -> {
                float lost = ctx.get(TARGET_LOST);
                ctx.log("lost " + lost + ", the light stage's Set By Caller is " + LIGHT_DAMAGE_EXPECTED);
                return Math.abs(lost - LIGHT_DAMAGE_EXPECTED) < 0.01f;
            });
            // ⚠️⚠️ THE assertion the whole Apply Damage node exists for. KilaGraph's own
            // mc_damage_entity uses damageSources().generic(), which has no attacker — so there is no
            // "X was slain by Y", no aggro, no player statistic, and nothing for vanilla's knockback
            // to point away from. A hit whose blame is empty is the shape of that bug.
            g.check("and the server blames the player, by name, in the death message it would print", ctx -> {
                String blamed = ctx.get(TARGET_BLAMED);
                String message = ctx.get(TARGET_MESSAGE);
                LocalPlayer me = ctx.mc().player;
                String mine = me == null ? "?" : me.getName().getString();
                ctx.log("blamed '" + blamed + "' (I am '" + mine + "'), the message would read: " + message);
                return mine.equals(blamed) && message.contains(mine);
            });
            g.check("and the knockback pushed it", ctx -> {
                double pushed = ctx.get(TARGET_PUSHED);
                ctx.log("the pig was moving at " + pushed + " right after the hit");
                return pushed > 0.05;
            });
            // ⚠️⚠️ And it was NOT thrown into the air, which is the half of the launch that has no
            // visible effect and so would never be noticed: a light stage's window carries a launch
            // height of zero, and Launch Entity answers a zero by doing nothing. Were that wrong,
            // every swing of the chain would knock its target up — and, worse, every ordinary mob
            // the blade touched would be lent a mover it never gave back, so vanilla would stop
            // moving it for the rest of its life.
            g.check("but it was not thrown up: a light stage's window carries no launch", ctx -> {
                boolean lent = ctx.get(TARGET_LENT);
                ctx.log("lent a mover by the hit: " + lent);
                return !lent;
            });
            g.screenshot("96_sword_hit");
            g.timeoutMs(10_000).waitUntil("the swing is over", ctx -> idle(playerBlueprint(ctx)));
            g.server("take the pig away", sc -> {
                var entity = sc.level().getEntity(sc.<Integer>get(TARGET_ID));
                if (entity != null) {
                    entity.discard();
                }
            });
        });

        // ⚠️⚠️ A press the window has NOT opened for yet is remembered, and the window spends it —
        // the input buffer (doc 24 §4.17). The guard is what makes this a test: the second click is
        // required to land before the server has recorded the window opening, so a run where the
        // timing drifted late aborts instead of quietly re-testing the ordinary path above.
        s.group("a click slightly too early is remembered until the window opens", g -> {
            g.step("start again from idle", ctx -> {
                serverWindows.clear();
                clientWindows.clear();
            });
            // ⚠️ Short settles on purpose: the click has to land inside a band only as wide as the
            // buffer, and the poll below cannot reach back in time. Waiting 350 ms here is what the
            // first run of this group did, and it left 45 ms between the click and the window.
            g.settleMs(60).step("click", ctx -> HeldKeys.raw(SwordInputExample.ATTACK_KEY));
            g.settleMs(60).step("and let go", ctx -> release(ctx));
            // ⚠️⚠️ Clicked from inside the poll, and at a playhead the band says is right: the press
            // has to be late enough that the buffer outlives the wait for the window, and early
            // enough that the NEXT poll still lands before the window — that poll is what judges
            // "the press alone did nothing", and a click 45 ms early leaves no such frame. Too early
            // is not an option either: a press while nothing is playing starts a fresh stage 1.
            g.settleMs(40)
                    .timeoutMs(10_000)
                    .waitUntil("click a buffer's width before the window, then read the frame after it", ctx -> {
                        MontageInstance light = active(playerBlueprint(ctx), NAME + SwordCharacterExample.LIGHT);
                        if (light == null
                                || !"1".equals(light.currentSection())
                                        && !Boolean.TRUE.equals(ctx.get(BUFFER_CLICKED))) {
                            return false;
                        }
                        String window = SwordCharacterExample.COMBO_WINDOW.name() + "@1";
                        if (Boolean.TRUE.equals(ctx.get(BUFFER_CLICKED))) {
                            // the frame after the click, still short of the window: whatever the
                            // chain says here is the press's own doing, so it is worth recording
                            ctx.require(
                                    "the window has still not opened, so this frame can judge the press",
                                    !clientWindows.contains(window));
                            ctx.put(BUFFER_AFTER, light.currentSection());
                            ctx.log("the frame after the click: " + light.currentSection() + " at " + light.position()
                                    + " s");
                            return true;
                        }
                        float opens = windowOpensAt(light, SwordCharacterExample.COMBO_WINDOW.name());
                        ctx.require("the stage carries a combo window to be early for", opens > 0f);
                        if (light.position() < opens - CLICK_LEAD) {
                            return false;
                        }
                        // ⚠️ THIS copy's window, not the server's: this copy is the one whose script
                        // decides, and its window opens a tick or two before the server records one.
                        ctx.require(
                                "the window has not opened here yet",
                                light.position() < opens && !clientWindows.contains(window));
                        ctx.put(BUFFER_ID, light.instanceId());
                        ctx.put(BUFFER_AT, light.position());
                        ctx.log("clicking at " + light.position() + " s, " + (opens - light.position())
                                + " s before the window, which opens at " + opens);
                        HeldKeys.raw(SwordInputExample.ATTACK_KEY);
                        ctx.put(BUFFER_CLICKED, true);
                        return false;
                    });
            // ⚠️ And nothing happened on the frame of the click — the press was remembered, not used.
            // Without this the group would pass just as well against a build whose press path never
            // looked at the window and simply continued the chain then and there.
            g.check("the click did not advance anything by itself", ctx -> {
                ctx.log("the frame after the click read " + ctx.get(BUFFER_AFTER));
                return "1".equals(ctx.get(BUFFER_AFTER));
            });
            g.settleMs(150).step("and let go", ctx -> release(ctx));
            // ⚠️ Polled closely, and the buffer read on the same frame the stage changes: what is
            // being caught here — a window that advances the chain without spending the press —
            // leaves a remainder that the countdown erases within two ticks. A 60 ms poll would
            // read it as zero and call a broken build green.
            g.settleMs(20)
                    .timeoutMs(10_000)
                    .waitUntil("the chain continues into stage 2 with no further click", ctx -> {
                        MontageInstance light = active(playerBlueprint(ctx), NAME + SwordCharacterExample.LIGHT);
                        ctx.log("light " + (light == null ? null : light.currentSection() + " id " + light.instanceId())
                                + ", clicked at " + ctx.get(BUFFER_AT) + " s");
                        if (light == null
                                || !"2".equals(light.currentSection())
                                || light.instanceId() != ctx.<Integer>get(BUFFER_ID)) {
                            return false;
                        }
                        ctx.put(BUFFER_LEFT, bufferOf(ctx));
                        return true;
                    });
            // ⚠️⚠️ Spent, not merely used: the window zeroes the press before it continues the chain,
            // so one press buys one stage. Read rather than inferred, because with this set's numbers
            // the remainder cannot be inferred — a leftover of a buffer's width expires long before
            // stage 2's own window, so no amount of waiting would show it. The set the remainder
            // WOULD reach is any set whose cancel point is inside the buffer, which is exactly the
            // fast weapon an author writes next.
            g.check("the window spent the press rather than leaving it standing", ctx -> {
                Float left = ctx.get(BUFFER_LEFT);
                ctx.log("the buffer as stage 2 came up: " + left);
                return left != null && left == 0f;
            });
            g.timeoutMs(10_000).waitUntil("and the server was asked for it too", ctx -> {
                MontageInstance light = active(EsUiTest.serverBlueprint(ctx), NAME + SwordCharacterExample.LIGHT);
                return light != null && "2".equals(light.currentSection());
            });
            // ⚠️ And one press buys one stage, seen from the other end: the chain does not walk on.
            g.settleMs(700)
                    .step("let stage 2's own window come and go", ctx -> {})
                    .check("and it stopped at stage 2 — one press, one stage", ctx -> {
                        MontageInstance light = active(playerBlueprint(ctx), NAME + SwordCharacterExample.LIGHT);
                        String section = light == null ? "(over)" : light.currentSection();
                        ctx.log("a while later the chain is at " + section);
                        return light == null || "2".equals(section);
                    });
            g.timeoutMs(10_000).waitUntil("the chain is over, blend-out included", ctx -> idle(playerBlueprint(ctx)));
        });

        s.group("a right click is the heavy", g -> {
            // ⚠️⚠️⚠️ A victim for the finisher, and the reason it is here rather than left out: the
            // ONLY thing this file said about the launch was that a light stage does NOT throw its
            // target up. An assertion like that is satisfied by the feature being entirely absent —
            // if the Queue Layered Move node lost its trigger, every check in this scenario would
            // still be green. The positive half is below, on the finisher, which is the one window
            // in the example that carries a non-zero launch height.
            g.server("put a pig where the finisher will reach it", sc -> {
                ServerPlayer player = sc.player();
                player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                double yaw = Math.toRadians(player.getYRot());
                net.minecraft.world.phys.Vec3 ahead =
                        new net.minecraft.world.phys.Vec3(-Math.sin(yaw), 0, Math.cos(yaw)).normalize();
                net.minecraft.world.phys.Vec3 at = player.position().add(ahead.scale(TARGET_AHEAD));
                var pig = net.minecraft.world.entity.EntityType.PIG.create(sc.level());
                if (pig == null) {
                    throw new IllegalStateException("no pig");
                }
                // goals removed rather than setNoAi, for the reason the hit group gives: a no-AI body
                // skips travel() and could not be moved by anything we do to it
                pig.goalSelector.removeAllGoals(goal -> true);
                pig.moveTo(at.x, player.getY(), at.z, player.getYRot() + 180f, 0f);
                sc.level().addFreshEntity(pig);
                sc.put(LAUNCH_PIG, pig.getId());
                sc.put(LAUNCH_PIG_Y, pig.getY());
            });
            g.timeoutMs(10_000).waitUntil("it reaches this client", ctx -> {
                Integer id = ctx.get(LAUNCH_PIG);
                return id != null && ctx.level() != null && ctx.level().getEntity(id) != null;
            });
            g.settleMs(200).step("click", ctx -> {
                serverWindows.clear();
                HeldKeys.raw(SwordInputExample.HEAVY_KEY);
            });
            g.settleMs(150).step("and let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("the heavy plays here, from its own section, under a key", ctx -> {
                MontageInstance heavy = active(playerBlueprint(ctx), NAME + SwordCharacterExample.HEAVY);
                if (heavy == null || heavy.predictionKey() == 0) {
                    return false;
                }
                ctx.put(HEAVY_KEY, heavy.predictionKey());
                ctx.put(HEAVY_ID, heavy.instanceId());
                return SwordCharacterExample.HEAVY_SECTION.equals(heavy.currentSection());
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the server played it under that key",
                            ctx -> servedUnder(
                                    EsUiTest.serverBlueprint(ctx),
                                    NAME + SwordCharacterExample.HEAVY,
                                    ctx.get(HEAVY_KEY)));
            // ⚠️⚠️ And a second right click inside the HEAVY's own window QUEUES the finisher rather
            // than playing it: the heavy keeps its section and its instance, plays its recovery out,
            // and the finisher picks up at the section boundary (doc 24 §4.16). That is the other
            // half of the light chain's "cancel it now", and the two are told apart here by what the
            // press does NOT do — the section does not change on the frame of the click.
            g.timeoutMs(10_000).waitUntil("the heavy's own combo window opened on the server", ctx -> {
                ctx.log("server windows " + serverWindows);
                return serverWindows.contains(
                        SwordCharacterExample.COMBO_WINDOW.name() + "@" + SwordCharacterExample.HEAVY_SECTION);
            });
            g.step("click again, inside it", ctx -> HeldKeys.raw(SwordInputExample.HEAVY_KEY));
            g.settleMs(150).step("and let go", ctx -> release(ctx));
            g.check("the heavy is still the heavy — nothing was cut short", ctx -> {
                MontageInstance heavy = active(playerBlueprint(ctx), NAME + SwordCharacterExample.HEAVY);
                ctx.log("heavy " + (heavy == null ? null : heavy.currentSection() + " id " + heavy.instanceId()));
                return heavy != null
                        && SwordCharacterExample.HEAVY_SECTION.equals(heavy.currentSection())
                        && heavy.instanceId() == ctx.<Integer>get(HEAVY_ID);
            });
            // ⚠️ What this pair does NOT separate: whether the finisher arrived because this copy
            // queued it or because the server's did and replicated back. Both paths are wanted and
            // both are wired; telling them apart needs the two-client suite, where a copy that is
            // not the authority is a thing that exists (es_mp_*). What is asserted here is that the
            // press queued rather than jumped, which is the claim this group is about.
            g.timeoutMs(10_000).waitUntil("and it runs on into the finisher by itself, same instance", ctx -> {
                MontageInstance heavy = active(playerBlueprint(ctx), NAME + SwordCharacterExample.HEAVY);
                ctx.log("heavy " + (heavy == null ? null : heavy.currentSection() + " id " + heavy.instanceId()));
                return heavy != null
                        && SwordCharacterExample.FINISHER_SECTION.equals(heavy.currentSection())
                        && heavy.instanceId() == ctx.<Integer>get(HEAVY_ID);
            });
            g.timeoutMs(10_000).waitUntil("the server's copy went into the finisher too", ctx -> {
                MontageInstance heavy = active(EsUiTest.serverBlueprint(ctx), NAME + SwordCharacterExample.HEAVY);
                return heavy != null && SwordCharacterExample.FINISHER_SECTION.equals(heavy.currentSection());
            });
            g.timeoutMs(10_000).waitUntil("the finisher's damage window opened on the server", ctx -> {
                ctx.log("server windows " + serverWindows);
                return serverWindows.contains(
                        CharacterExample.DAMAGE_WINDOW + "@" + SwordCharacterExample.FINISHER_SECTION);
            });
            // ---- and the finisher THROWS what it hits, which nothing here used to say ----
            //
            // ⚠️⚠️ Read off the pig's height, on this client, because that is the half a player
            // sees. The mechanism — a layered move lent to the victim — is asserted right after,
            // and the two together are what separates "it was launched" from "something shoved it".
            // FINISHER_LAUNCH is 2.2 blocks; half of that is clear of any knockback hop.
            g.timeoutMs(10_000).waitUntil("the pig is thrown into the air", ctx -> {
                Integer id = ctx.get(LAUNCH_PIG);
                var pig = id == null || ctx.level() == null ? null : ctx.level().getEntity(id);
                if (pig == null) {
                    return false;
                }
                double up = pig.getY() - ctx.<Double>get(LAUNCH_PIG_Y);
                ctx.log("the pig is " + up + " above where it stood");
                return up > 1.0;
            });
            g.server("read what is carrying it", sc -> {
                var entity = sc.level().getEntity(sc.<Integer>get(LAUNCH_PIG));
                sc.put(
                        LAUNCH_PIG_LENT,
                        entity != null && com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers.isLent(entity));
            });
            // ⚠️ The mechanism, not just the height: a knock-up is a layered move on the VICTIM, so
            // "it went up" without this would also be true of vanilla's own knockback pointing up a
            // slope. This is the assertion the light stage's "it was NOT lent one" is the other half
            // of — and neither is worth much without the other.
            g.check("by a mover the hit lent it, which is what a knock-up is", ctx -> {
                boolean lent = ctx.get(LAUNCH_PIG_LENT);
                ctx.log("lent a mover by the hit: " + lent);
                return lent;
            });
            g.screenshot("97_sword_finisher_launch");
            g.server("take the pig away", sc -> {
                var entity = sc.level().getEntity(sc.<Integer>get(LAUNCH_PIG));
                if (entity != null) {
                    entity.discard();
                }
            });
            // ⚠️ Empty, not "no active instance": a montage blending out is still listed and still
            // counts as playing to the script's gate, so a key pressed in that tail is dropped —
            // which is what the first run of this scenario did to the dodge below.
            g.timeoutMs(10_000).waitUntil("and it is over, blend-out included", ctx -> idle(playerBlueprint(ctx)));
        });

        s.group("V standing still is the back-flip, and it carries the body", g -> {
            g.timeoutMs(8_000).waitUntil("tap V and watch the dodge until it is over", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player == null) {
                    return false;
                }
                if (!Boolean.TRUE.equals(ctx.get(DODGE_TAPPED))) {
                    ctx.put(DODGE_TAPPED, true);
                    ctx.put(DODGE_X, player.getX());
                    ctx.put(DODGE_Z, player.getZ());
                    ctx.put(DODGE_TRAVEL, 0.0);
                    ctx.put(DODGE_SEEN, false);
                    ctx.put(DODGE_MOVE_SEEN, false);
                    ctx.put(DODGE_SERVED, false);
                    ctx.put(DODGE_SECTION, "");
                    ctx.put(DODGE_KEY, 0);
                    ctx.put(DODGE_PATH, new java.util.ArrayList<net.minecraft.world.phys.Vec3>());
                    ctx.put(DODGE_SERVER_PATH, new java.util.ArrayList<net.minecraft.world.phys.Vec3>());
                    ctx.put(DODGE_TRACE, new java.util.ArrayList<String>());
                    ctx.put(DODGE_ENDED_AT, 0L);
                    HeldKeys.raw(SwordInputExample.DODGE_KEY);
                    return false;
                }
                return watchDodge(ctx, player);
            });
            g.step("let go", ctx -> release(ctx));
            g.check("it played from the back section, predicted under this copy's key", ctx -> {
                ctx.log("dodge section " + ctx.get(DODGE_SECTION) + ", key " + ctx.get(DODGE_KEY));
                return SwordCharacterExample.DODGE_B.equals(ctx.get(DODGE_SECTION)) && ctx.<Integer>get(DODGE_KEY) != 0;
            });
            g.check(
                    "its travel was a layered move in the player's own mover",
                    ctx -> Boolean.TRUE.equals(ctx.get(DODGE_MOVE_SEEN)));
            g.check("and it carried the body more than a block and a half", ctx -> {
                ctx.log("the dodge carried the body " + ctx.get(DODGE_TRAVEL));
                return ctx.<Double>get(DODGE_TRAVEL) > 1.5;
            });
            g.check(
                    "the server played it too, under this copy's key",
                    ctx -> Boolean.TRUE.equals(ctx.get(DODGE_SERVED)));
            // ⚠️ Reported from a real session: "after the dodge the body jumps back a stretch". A
            // correction that puts the body back is one large step against the dodge's direction;
            // the clip's own recovery (闪避前 steps back 0.3 in 0.6 s) is many small ones.
            g.check("and nothing put the body back afterwards", ctx -> largestBackstep(ctx) < 0.25);
            g.settleMs(300).step("a moment after", ctx -> {});
            g.check("and the dodge took its root-motion move with it", ctx -> {
                var mover = EsUiTest.playerMover(ctx);
                return mover != null
                        && mover.state().layered.moves().stream().noneMatch(m -> m instanceof MontageRootMotionMove);
            });
        });

        s.group("V while moving is the forward dodge", g -> {
            g.timeoutMs(10_000)
                    .waitUntil("the back-flip is over, blend-out included", ctx -> idle(playerBlueprint(ctx)));
            g.step("turn around, so the run-up is over ground already walked", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    player.setYRot(player.getYRot() + 180f);
                }
                ctx.put(DODGE_TAPPED, false);
            });
            g.settleMs(600).step("hold W", ctx -> hold(ctx));
            g.timeoutMs(8_000).waitUntil("tap V while walking and watch the dodge until it is over", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player == null) {
                    return false;
                }
                if (!Boolean.TRUE.equals(ctx.get(DODGE_TAPPED))) {
                    ctx.put(DODGE_TAPPED, true);
                    ctx.put(DODGE_X, player.getX());
                    ctx.put(DODGE_Z, player.getZ());
                    ctx.put(DODGE_TRAVEL, 0.0);
                    ctx.put(DODGE_SEEN, false);
                    ctx.put(DODGE_MOVE_SEEN, false);
                    ctx.put(DODGE_SERVED, false);
                    ctx.put(DODGE_SECTION, "");
                    ctx.put(DODGE_KEY, 0);
                    ctx.put(DODGE_PATH, new java.util.ArrayList<net.minecraft.world.phys.Vec3>());
                    ctx.put(DODGE_SERVER_PATH, new java.util.ArrayList<net.minecraft.world.phys.Vec3>());
                    ctx.put(DODGE_TRACE, new java.util.ArrayList<String>());
                    ctx.put(DODGE_ENDED_AT, 0L);
                    HeldKeys.forwardAnd(player, SwordInputExample.DODGE_KEY);
                    return false;
                }
                return watchDodge(ctx, player);
            });
            g.step("let go of everything", ctx -> release(ctx));
            g.check("it played from the forward section", ctx -> {
                ctx.log("dodge section " + ctx.get(DODGE_SECTION));
                return SwordCharacterExample.DODGE_F.equals(ctx.get(DODGE_SECTION));
            });
            // the walk alone would cover that distance: what makes it a dodge is the layered move
            g.check("as a layered move, not merely by walking", ctx -> Boolean.TRUE.equals(ctx.get(DODGE_MOVE_SEEN)));
            g.check("and nothing put the body back afterwards", ctx -> largestBackstep(ctx) < 0.25);
            g.check("and carried the body", ctx -> ctx.<Double>get(DODGE_TRAVEL) > 1.5);
            g.check("served under this copy's key", ctx -> Boolean.TRUE.equals(ctx.get(DODGE_SERVED)));
        });

        // ---- playing out of a recovery instead of waiting through it ----

        /*
         * ⚠️⚠️ The complaint: "the recovery is far too long — I have to wait until it stands still".
         * A dodge marks its tail with a CancelWindow and the graph reads it (Montage In Window): a
         * direction stops what is playing, a light attack goes in over it. Both halves are asserted
         * here because both are wiring the GameTest cannot reach — it can prove the window opens and
         * closes, not that this character's graph reads it.
         *
         * ⚠️ A STANDING dodge each time (V with nothing held), so that what cuts the montage short is
         * the one key this step presses. The moving dodge above holds W the whole way through, which
         * would cancel it for the other reason before this could tell them apart.
         */
        s.group("a dodge's recovery can be walked out of", g -> {
            g.timeoutMs(10_000)
                    .waitUntil("the forward dodge is over, blend-out included", ctx -> idle(playerBlueprint(ctx)));
            g.step("let go of everything", ctx -> release(ctx));
            // ⭐⭐⭐ From here the server's corrections are counted. This group is the reported bug,
            // step for step — dodge, cut it short in its own cancel window, walk out of it — and
            // until now it only ever asked whether the MONTAGE was cut, never where the BODY ended
            // up. A player watching it said the body "往回闪现一小段" and every check here was green.
            g.step("start counting corrections", ctx -> com.lowdragmc.entitystudio.runtime.movement.MoveDebug.reset());
            g.settleMs(400).step("tap V, standing still", ctx -> HeldKeys.raw(SwordInputExample.DODGE_KEY));
            g.settleMs(150).step("and let go of V", ctx -> release(ctx));
            g.timeoutMs(8_000)
                    .waitUntil(
                            "the dodge reaches the part of itself it will be cut short in",
                            ctx -> cancelable(ctx)
                                    && active(playerBlueprint(ctx), NAME + SwordCharacterExample.DODGE) != null);
            /*
             * ⚠️⚠️⚠️ The dodge's position is remembered on every poll, and the check below is on WHERE it
             * was when it went — not merely that it went. Review caught this: hf's dodge sections are
             * well under a second and the window opens four tenths in, so "it is gone within five
             * seconds" is satisfied by the dodge simply finishing. Delete the whole Stop Montage chain
             * from the example and that version of this group stayed green.
             */
            /*
             * ⚠️⚠️ Seeded with where the dodge IS, not with −1.
             *
             * The wait below only succeeds if it saw the dodge at least once before it went, which
             * was a way of insisting the dodge had really been there — and the step above has
             * already insisted on exactly that. Reset to −1 it became a race the cut can lose by
             * being prompt: once a cancelled montage stopped being resurrected by its own
             * replicated record, the dodge was gone before this wait's first poll and the wait
             * timed out on a sequence that had worked perfectly.
             */
            g.step("ask to walk", ctx -> {
                hold(ctx);
                MontageInstance dodging = active(playerBlueprint(ctx), NAME + SwordCharacterExample.DODGE);
                ctx.put(DODGE_LAST_AT, dodging == null ? -1f : dodging.position());
                ctx.put(DODGE_ENDS_AT, dodging == null ? -1f : sectionEndOf(dodging));
            });
            g.timeoutMs(5_000).waitUntil("the dodge goes away while the player asks to walk", ctx -> {
                MontageInstance dodging = active(playerBlueprint(ctx), NAME + SwordCharacterExample.DODGE);
                if (dodging == null) {
                    return ctx.<Float>get(DODGE_LAST_AT) >= 0f; // we saw it before it went
                }
                ctx.put(DODGE_LAST_AT, dodging.position());
                ctx.put(DODGE_ENDS_AT, sectionEndOf(dodging));
                return false;
            });
            g.check("and it was cut short rather than allowed to finish", ctx -> {
                float lastAt = ctx.get(DODGE_LAST_AT);
                float endsAt = ctx.get(DODGE_ENDS_AT);
                ctx.log("last seen at " + lastAt + ", its section ends at " + endsAt);
                // a whole blend-out's worth of margin: the cut takes CANCEL_BLEND_OUT (0.08 s) and a
                // natural end would have been reached within a frame of endsAt
                return lastAt >= 0f && endsAt > 0f && lastAt < endsAt - 0.2f;
            });
            g.settleMs(600).step("keep walking a moment longer", ctx -> {});
            /*
             * ⭐⭐⭐ And the body was never pulled.
             *
             * A correction is the server throwing this body back to where it says it should be, and
             * in a single-player world — one JVM, an integrated server, nothing else touching the
             * player — there is no honest reason for one. What the player sees when it happens is
             * the snap they reported.
             *
             * ⚠️ Measured from their own {@code /es movelog}: four rolls, four corrections,
             * 0.243 of a block each, every one of them
             * {@code BLAME MONTAGE PRESENCE | track -1.000 vs 0.050} — the server carrying no
             * montage travel at all while this copy carried some that had run for exactly one tick.
             * That is a predicting client inventing travel the authority will never have; see
             * {@code AnimationBlueprintComponent.carry}.
             */
            g.check("the server pulled the body during the dodge", ctx -> {
                int corrections = com.lowdragmc.entitystudio.runtime.movement.MoveDebug.serverCorrections();
                ctx.log("over the dodge and the walk out of it the server corrected this body " + corrections
                        + " time(s)");
                return corrections == 0;
            });
            g.step("stop walking", ctx -> release(ctx));
        });

        s.group("and a light attack cuts straight into one", g -> {
            g.timeoutMs(10_000).waitUntil("everything has settled", ctx -> idle(playerBlueprint(ctx)));
            g.settleMs(400).step("tap V again, standing still", ctx -> HeldKeys.raw(SwordInputExample.DODGE_KEY));
            g.settleMs(150).step("and let go of V", ctx -> release(ctx));
            g.timeoutMs(8_000)
                    .waitUntil(
                            "the dodge is cancelable again",
                            ctx -> cancelable(ctx)
                                    && active(playerBlueprint(ctx), NAME + SwordCharacterExample.DODGE) != null);
            g.step("click", ctx -> HeldKeys.raw(SwordInputExample.ATTACK_KEY));
            g.timeoutMs(5_000)
                    .waitUntil(
                            "the first light stage starts over the dodge",
                            ctx -> active(playerBlueprint(ctx), NAME + SwordCharacterExample.LIGHT) != null);
            g.check(
                    "and the dodge gave way to it",
                    ctx -> active(playerBlueprint(ctx), NAME + SwordCharacterExample.DODGE) == null);
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("the attack finishes", ctx -> idle(playerBlueprint(ctx)));
        });

        /*
         * ⚠️⚠️⚠️ The reported feel: <i>"我目前感觉打断体验很糟糕…感觉最后还会播一下 montage 的动画"</i>.
         * A player presses while they are still watching the dodge — BEFORE it is willing to be cut —
         * and the press used to be remembered for a fifth of a second and then thrown away, so the
         * dodge played its whole recovery and the attack arrived after it. The CancelWindow's own Begin
         * now spends that buffer, so the same early press cuts in the instant the window opens.
         *
         * ⚠️ The press here is deliberately made while `cancelable` is still FALSE, and the assertion
         * is that the light stage starts WITHOUT another press. A version that only honoured presses
         * inside the window would sit here until the timeout.
         */
        s.group("a press made too early is still spent the moment the window opens", g -> {
            g.timeoutMs(10_000).waitUntil("everything has settled", ctx -> idle(playerBlueprint(ctx)));
            // ⚠️ No settle between the tap and the pressing below, and that is the whole timing of this
            // group: hf's dodge sections are under a second, so four hundred milliseconds of settling
            // was most of one — the first press landed after the window had already opened and closed,
            // and the test timed out describing the feature as broken. Steps are cheap; a settle is a
            // deliberate wait, and here there is nothing to wait for.
            g.step("tap V once more", ctx -> HeldKeys.raw(SwordInputExample.DODGE_KEY));
            g.step("and let go of V", ctx -> release(ctx));
            /*
             * ⚠️⚠️ Pressed over and over while the dodge refuses to be cut, and every press is a
             * separate edge — held down is one press, and the graph listens for the edge. The last one
             * therefore lands within a frame or two of the window opening, which is inside the buffer's
             * fifth of a second; a single press at the start of the dodge is half a second early and is
             * SUPPOSED to be forgotten (the buffer is a buffer, not a queue).
             *
             * ⚠️ What this cannot rule out: an edge landing on the very frame the window opens, which
             * would start the attack by the ordinary path instead of from the buffer. The pressing stops
             * the moment `cancelable` turns true, so that is a one-frame window rather than the rule.
             */
            g.step("nothing pressed yet", ctx -> ctx.put(ATTACK_DOWN, false));
            g.timeoutMs(10_000).waitUntil("the light stage starts by itself from a press made too early", ctx -> {
                if (active(playerBlueprint(ctx), NAME + SwordCharacterExample.LIGHT) != null) {
                    release(ctx);
                    return true; // the buffered press was spent by the window
                }
                MontageInstance dodging = active(playerBlueprint(ctx), NAME + SwordCharacterExample.DODGE);
                if (dodging == null) {
                    return false; // still starting
                }
                if (cancelable(ctx)) {
                    // the window is open: stop pressing, so whatever starts now can only have
                    // come from a press made BEFORE it
                    release(ctx);
                    ctx.put(ATTACK_DOWN, false);
                    ctx.log("window open at " + String.format("%.2f", dodging.position()) + " of " + windowsOf(dodging)
                            + ", buffer " + bufferOf(ctx));
                    return false;
                }
                if (Boolean.TRUE.equals(ctx.get(ATTACK_DOWN))) {
                    release(ctx);
                    ctx.put(ATTACK_DOWN, false);
                } else {
                    HeldKeys.raw(SwordInputExample.ATTACK_KEY);
                    ctx.put(ATTACK_DOWN, true);
                }
                return false;
            });
            // ⚠️ The cut is the same frame as the start — the light's own play is what stops the dodge
            // (a play stops its group), so "the dodge is gone" is checked after the fact rather than
            // waited for. An earlier version of this poll required the dodge to still be there and
            // therefore could never see the moment it succeeded.
            g.check(
                    "and the dodge is gone rather than still finishing",
                    ctx -> active(playerBlueprint(ctx), NAME + SwordCharacterExample.DODGE) == null);
            g.timeoutMs(10_000).waitUntil("the attack finishes", ctx -> idle(playerBlueprint(ctx)));
        });

        s.group("R again sheathes, and the sheathed set takes over", g -> {
            g.timeoutMs(10_000)
                    .waitUntil("the forward dodge is over, blend-out included", ctx -> idle(playerBlueprint(ctx)));
            // walking again: the sheathe is the other upper-body montage
            g.settleMs(600).step("hold W", ctx -> hold(ctx));
            g.settleMs(150).step("press R, still walking", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.forwardAnd(player, SwordInputExample.DRAW_KEY);
                }
            });
            g.step("let go of R, keep walking", ctx -> {
                release(ctx);
                hold(ctx);
            });
            g.timeoutMs(10_000).waitUntil("the sheathe plays here, under a key", ctx -> {
                MontageInstance sheathe = active(playerBlueprint(ctx), NAME + SwordCharacterExample.SHEATHE);
                if (sheathe == null || sheathe.predictionKey() == 0) {
                    return false;
                }
                ctx.put(SHEATHE_KEY, sheathe.predictionKey());
                return true;
            });
            g.check("on the upper-body slot too", ctx -> {
                MontageInstance sheathe = active(playerBlueprint(ctx), NAME + SwordCharacterExample.SHEATHE);
                return sheathe != null && onUpperBodyOnly(sheathe.montage());
            });
            g.timeoutMs(3_000)
                    .waitUntil(
                            "and the body walks on under it, arm on the clip, thigh off it",
                            ctx -> walkingUnder(ctx, NAME + SwordCharacterExample.SHEATHE, SHEATHE_FROM));
            g.step("stop walking", ctx -> release(ctx));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the server played it under that key",
                            ctx -> servedUnder(
                                    EsUiTest.serverBlueprint(ctx),
                                    NAME + SwordCharacterExample.SHEATHE,
                                    ctx.get(SHEATHE_KEY)));
            // ⚠️ "away" is 0, not "anything under a half": both readers answer −1 for a copy that
            // has no blueprint at all, and a tree that was lost would otherwise pass as sheathed
            g.timeoutMs(10_000)
                    .waitUntil(
                            "both copies say the blade is away",
                            ctx -> away(paramOf(playerBlueprint(ctx), SwordCharacterExample.ARMED))
                                    && away(serverArmed(ctx)));
            g.timeoutMs(10_000).waitUntil("the sheathe is over, blend-out included", ctx -> idle(playerBlueprint(ctx)));
            g.timeoutMs(5_000).waitUntil("and the pose graph runs the sheathed set alone again", ctx -> {
                List<String> states = statesOf(playerBlueprint(ctx));
                ctx.log("player states " + states);
                return states.contains(SwordCharacterExample.SHEATHED_IDLE)
                        && !states.contains(SwordCharacterExample.ARMED_GROUND);
            });
            g.screenshot("74_sword_sheathed_again");
        });

        s.group("a combat key on a sheathed body draws first", g -> {
            g.settleMs(300).step("click", ctx -> HeldKeys.raw(SwordInputExample.ATTACK_KEY));
            g.settleMs(150).step("and let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("the draw plays, not an attack", ctx -> {
                var blueprint = playerBlueprint(ctx);
                return active(blueprint, NAME + SwordCharacterExample.DRAW) != null
                        && active(blueprint, NAME + SwordCharacterExample.LIGHT) == null;
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "and the blade is out again on both copies",
                            ctx -> paramOf(playerBlueprint(ctx), SwordCharacterExample.ARMED) > 0.5f
                                    && serverArmed(ctx) > 0.5f);
        });

        // ---- what vanilla is no longer allowed to do ----

        /*
         * ⚠️⚠️ The complaint this answers: wearing the character, the left button swung the sword AND
         * broke the block in front of the player. The combat context suppresses vanilla's click and is
         * live in third person only, so the same button is the character's behind the shoulder and
         * vanilla's inside the head — with nothing to configure in between.
         *
         * ⚠️ Creative, because the first-person half has to be able to SUCCEED: in survival an empty
         * hand does not break stone in one click, so "the block is still there" would pass in both
         * perspectives and the test would assert nothing. That is the second-gate trap this project has
         * been caught by four times.
         *
         * ⚠️ Through vanilla's own key mapping ({@link #vanillaAttack}), not ClientKeys: what is under
         * test is Minecraft's click path, and ClientKeys only feeds ours.
         */
        s.setGameMode(GameType.CREATIVE);
        s.group("the left button breaks blocks in first person and nothing of vanilla's in third", g -> {
            g.server("stand the player up facing +Z with stone in the crosshair", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                player.setDeltaMovement(0, 0, 0);
                // eye height is 1.62, so the block one above the feet and one step ahead is exactly
                // what the crosshair is on with pitch 0
                BlockPos target = player.blockPosition().above().south();
                // ⚠️ Remembered so teardown can take it away. The point of the group below is to
                // BREAK it, so on a clean pass there is nothing left — but an abort anywhere in it
                // leaves a stone block at head height one step from where every scenario starts.
                sc.put(PLACED_BLOCK, target.immutable());
                sc.player().level().setBlockAndUpdate(target, Blocks.STONE.defaultBlockState());
            });
            g.step(
                    "back behind the shoulder",
                    ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
            g.timeoutMs(10_000).waitUntil("the crosshair is on the stone", ctx -> {
                BlockPos pos = targeted(ctx);
                if (pos == null) {
                    return false;
                }
                ctx.put(TEST_BLOCK, pos.asLong());
                return true;
            });
            // ⚠️ The wait belongs to the CLICK, not to the check. A settle idles after its own step
            // and the builder hands it to the next one added, so this used to assert "the block is
            // untouched" a single frame after clicking — twelve times too early for a negative that
            // has to give the server time to break it.
            g.settleMs(750).step("click the vanilla attack key", ctx -> vanillaAttack(ctx));
            g.check("third person: the block is untouched, on the server too", ctx -> {
                ctx.log("client " + clientBlock(ctx) + ", server " + serverBlock(ctx));
                return !clientBlock(ctx).isAir() && !serverBlock(ctx).isAir();
            });
            g.step(
                    "go inside the head",
                    ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            g.settleMs(300).step("click again, at the same block", ctx -> vanillaAttack(ctx));
            g.timeoutMs(10_000)
                    .waitUntil("and now vanilla breaks it, because nothing suppresses it", ctx -> serverBlock(ctx)
                            .isAir());
            g.check("on the client as well, so the two ends agree", ctx -> clientBlock(ctx)
                    .isAir());
        });

        s.teardown(
                "back to first person",
                ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
        s.teardown("give the keyboard back", ctx -> release(ctx));
        s.teardownServer("take the character off and clean up", sc -> {
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            sc.server().getCommands().performPrefixedCommand(source, "es clear");
            sc.player().setGameMode(GameType.CREATIVE);
            BlockPos placed = sc.get(PLACED_BLOCK);
            if (placed != null) {
                sc.level().setBlockAndUpdate(placed, Blocks.AIR.defaultBlockState());
                sc.state().remove(PLACED_BLOCK);
            }
        });
    }

    // ---- watching a dodge ----

    /**
     * One poll of the dodge: travel, the layered move, the section, the server — false while it
     * plays, and for a while after, so that a body put back somewhere once the dodge is over is
     * seen. Every poll's position is kept; {@link #largestBackstep} reads them afterwards.
     */
    private static boolean watchDodge(TestContext ctx, LocalPlayer player) {
        var blueprint = playerBlueprint(ctx);
        MontageInstance dodge = active(blueprint, NAME + SwordCharacterExample.DODGE);
        List<net.minecraft.world.phys.Vec3> path = ctx.get(DODGE_PATH);
        path.add(player.position());
        // and the server's copy of the same body, to tell a correction from a clip
        var server = ctx.mc().getSingleplayerServer();
        var serverPlayer = server == null ? null : server.getPlayerList().getPlayer(player.getUUID());
        if (serverPlayer != null) {
            List<net.minecraft.world.phys.Vec3> serverPath = ctx.get(DODGE_SERVER_PATH);
            serverPath.add(serverPlayer.position());
        }
        // one line per poll, both copies: where each body is, where each montage is, whether each
        // mover still carries the move — what tells a correction's cause once one is seen
        List<String> trace = ctx.get(DODGE_TRACE);
        if (trace != null) {
            MontageInstance serverDodge = active(EsUiTest.serverBlueprint(ctx), NAME + SwordCharacterExample.DODGE);
            var clientMover = EsUiTest.playerMover(ctx);
            var serverMover = serverPlayer == null ? null : ESEntityRuntime.mover(serverPlayer);
            trace.add(String.format(
                    "#%d client %.3f/%.3f montage %s move %b | server %s montage %s move %b",
                    trace.size(),
                    player.getX(),
                    player.getZ(),
                    dodge == null ? "-" : String.format("%.3f", dodge.position()),
                    clientMover != null
                            && clientMover.state().layered.moves().stream()
                                    .anyMatch(m -> m instanceof MontageRootMotionMove),
                    serverPlayer == null ? "?" : String.format("%.3f/%.3f", serverPlayer.getX(), serverPlayer.getZ()),
                    serverDodge == null ? "-" : String.format("%.3f", serverDodge.position()),
                    serverMover != null
                            && serverMover.state().layered.moves().stream()
                                    .anyMatch(m -> m instanceof MontageRootMotionMove)));
        }
        double dx = player.getX() - ctx.<Double>get(DODGE_X);
        double dz = player.getZ() - ctx.<Double>get(DODGE_Z);
        ctx.put(DODGE_TRAVEL, Math.max(ctx.<Double>get(DODGE_TRAVEL), Math.sqrt(dx * dx + dz * dz)));
        var mover = EsUiTest.playerMover(ctx);
        if (mover != null && mover.state().layered.moves().stream().anyMatch(m -> m instanceof MontageRootMotionMove)) {
            ctx.put(DODGE_MOVE_SEEN, true);
        }
        if (dodge != null) {
            ctx.put(DODGE_SEEN, true);
            if (dodge.predictionKey() != 0) {
                ctx.put(DODGE_KEY, dodge.predictionKey());
                ctx.put(DODGE_SECTION, dodge.currentSection());
            }
        }
        int key = ctx.get(DODGE_KEY);
        if (key != 0 && servedUnder(EsUiTest.serverBlueprint(ctx), NAME + SwordCharacterExample.DODGE, key)) {
            ctx.put(DODGE_SERVED, true);
        }
        if (dodge != null) {
            ctx.put(DODGE_ENDED_AT, 0L);
            return false;
        }
        if (!Boolean.TRUE.equals(ctx.get(DODGE_SEEN))) {
            return false;
        }
        // over: keep watching for a moment, because "it put me back afterwards" is afterwards
        long endedAt = ctx.get(DODGE_ENDED_AT);
        if (endedAt == 0L) {
            ctx.put(DODGE_ENDED_AT, System.nanoTime());
            return false;
        }
        return System.nanoTime() - endedAt > 800_000_000L;
    }

    /**
     * The largest distance the body moved <b>against</b> the dodge's own direction between two polls
     * — a correction pulling it back reads as one big step the wrong way, where the clip's own
     * recovery is many small ones.
     */
    private static double largestBackstep(TestContext ctx) {
        List<net.minecraft.world.phys.Vec3> path = ctx.get(DODGE_PATH);
        if (path.size() < 3) {
            return 0;
        }
        var net = path.get(path.size() - 1).subtract(path.get(0));
        var along = new net.minecraft.world.phys.Vec3(net.x, 0, net.z);
        if (along.lengthSqr() < 1e-6) {
            return 0;
        }
        along = along.normalize();
        double worst = 0;
        int at = -1;
        for (int i = 1; i < path.size(); i++) {
            var step = path.get(i).subtract(path.get(i - 1));
            double forward = step.x * along.x + step.z * along.z;
            if (-forward > worst) {
                worst = -forward;
                at = i;
            }
        }
        double farthest = 0;
        for (var p : path) {
            farthest = Math.max(farthest, p.subtract(path.get(0)).horizontalDistance());
        }
        List<net.minecraft.world.phys.Vec3> serverPath = ctx.get(DODGE_SERVER_PATH);
        double serverNet = serverPath.size() < 2
                ? Double.NaN
                : serverPath
                        .get(serverPath.size() - 1)
                        .subtract(serverPath.get(0))
                        .horizontalDistance();
        double serverFarthest = 0;
        for (var p : serverPath) {
            serverFarthest =
                    Math.max(serverFarthest, p.subtract(serverPath.get(0)).horizontalDistance());
        }
        ctx.log("dodge path: " + path.size() + " polls, client farthest " + String.format("%.2f", farthest)
                + " net " + String.format("%.2f", net.horizontalDistance())
                + "; server farthest " + String.format("%.2f", serverFarthest) + " net "
                + String.format("%.2f", serverNet)
                + "; largest client step backwards " + String.format("%.3f", worst) + " at poll " + at
                + (at > 0 ? " (" + path.get(at - 1) + " -> " + path.get(at) + ")" : ""));
        List<String> trace = ctx.get(DODGE_TRACE);
        if (at > 0 && trace != null) {
            for (int i = Math.max(0, at - 6); i < Math.min(trace.size(), at + 3); i++) {
                ctx.log((i == at ? ">> " : "   ") + trace.get(i));
            }
        }
        return worst;
    }

    // ---- reading the subject ----

    private static SwordCharacterExample.Installed built(TestContext ctx) {
        return ctx.get(BUILT);
    }

    private static SwordCharacterExample.Installed built(com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        return sc.get(BUILT);
    }

    @Nullable
    private static com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance instance(TestContext ctx) {
        AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
        return blueprint == null ? null : blueprint.instance();
    }

    private static List<String> states(TestContext ctx) {
        return statesOf(EsUiTest.studioBlueprint(ctx));
    }

    private static List<String> statesOf(@Nullable AnimationBlueprintComponent blueprint) {
        var instance = blueprint == null ? null : blueprint.instance();
        return instance == null ? List.of() : instance.activeStateNames();
    }

    private static float paramOf(@Nullable AnimationBlueprintComponent blueprint, String variable) {
        var instance = blueprint == null ? null : blueprint.instance();
        if (instance == null) {
            return -1f;
        }
        int slot = instance.paramIndex(variable);
        return slot < 0 ? -1f : instance.getParam(slot);
    }

    /**
     * The skin material drew with {@code skin} and every other material — the blade's two — with the
     * blade's own texture. Asked per material, so the two cannot be swapped and still pass.
     */
    private static boolean skinAndBlade(Map<String, ResourceLocation> drawn, ResourceLocation skin) {
        ResourceLocation body = drawn.get(MaterialData.PLAYER);
        if (body == null || !body.equals(skin)) {
            return false;
        }
        boolean blade = false;
        for (var entry : drawn.entrySet()) {
            if (entry.getKey().equals(MaterialData.PLAYER)) {
                continue;
            }
            if (!entry.getValue().getPath().contains("hf_murasama")) {
                return false;
            }
            blade = true;
        }
        return blade;
    }

    /** A bool parameter read as false — and read at all: the readers answer −1 when there is nothing to read. */
    private static boolean away(float value) {
        return value >= 0f && value < 0.5f;
    }

    /** Where the section the instance is playing ends, in montage time — {@code -1} when unknown. */
    private static float sectionEndOf(MontageInstance instance) {
        Montage montage = instance.montage();
        for (int i = 0; i < montage.sectionCount(); i++) {
            if (montage.sectionName(i).equals(instance.currentSection())) {
                return montage.sectionEnd(i);
            }
        }
        return -1f;
    }

    /** Every window the playing montage carries, as {@code name[start,end)} — for a timing failure's log. */
    private static String windowsOf(MontageInstance instance) {
        Montage montage = instance.montage();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < montage.notifyCount(); i++) {
            var event = montage.notify(i);
            if (event.isState()) {
                out.append(out.isEmpty() ? "" : " ")
                        .append(event.label())
                        .append('[')
                        .append(String.format("%.2f", event.time()))
                        .append(',')
                        .append(String.format("%.2f", event.endTime()))
                        .append(')');
            }
        }
        return out.toString();
    }

    /**
     * Whether whatever this copy is playing has reached the part of itself it may be cut short in.
     *
     * <p>The same question the graph's {@code Has Tag} node asks, of the same ability system
     * component — so a scenario waiting for it cannot be waiting for something else.
     */
    private static boolean cancelable(TestContext ctx) {
        AnimationBlueprintComponent blueprint = playerBlueprint(ctx);
        var system = blueprint == null
                ? null
                : com.lowdragmc.entitystudio.runtime.ability.AbilitySystems.of(blueprint.owner());
        return system != null && system.hasTag(SwordCharacterExample.CANCEL_WINDOW);
    }

    // ---- vanilla's own click ----

    /**
     * <b>Presses and releases the player's real attack mapping</b>, the way {@code MouseHandler} does.
     *
     * <p>⚠️ Not {@code ClientKeys.hold}: that is the seam <i>our</i> actions read, and what is under
     * test here is Minecraft's own path — {@code handleKeybinds} consuming a click and calling
     * {@code startAttack}, which is where the interaction gate sits. A test that pressed our seam
     * would prove the character swings and say nothing about whether the block breaks.
     */
    private static void vanillaAttack(TestContext ctx) {
        KeyMapping attack = ctx.mc().options.keyAttack;
        KeyMapping.set(attack.getKey(), true);
        KeyMapping.click(attack.getKey());
        KeyMapping.set(attack.getKey(), false);
    }

    /** The block the crosshair is on, or null when it is on a mob or on nothing. */
    @Nullable
    private static BlockPos targeted(TestContext ctx) {
        HitResult hit = ctx.mc().hitResult;
        return hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK
                ? block.getBlockPos()
                : null;
    }

    private static BlockState clientBlock(TestContext ctx) {
        var level = ctx.mc().level;
        return level == null
                ? Blocks.AIR.defaultBlockState()
                : level.getBlockState(BlockPos.of(ctx.<Long>get(TEST_BLOCK)));
    }

    /**
     * The same block on the server.
     *
     * <p>⚠️ The load-bearing half. A suppression that only stopped the client's copy would leave the
     * block standing here for a moment and then let the server's answer put it back — the desync this
     * whole design is shaped to avoid ({@code VanillaInteraction}), and the one a client-only
     * assertion cannot see.
     */
    private static BlockState serverBlock(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        var local = ctx.mc().player;
        ServerPlayer player =
                server == null || local == null ? null : server.getPlayerList().getPlayer(local.getUUID());
        return player == null
                ? Blocks.AIR.defaultBlockState()
                : player.level().getBlockState(BlockPos.of(ctx.<Long>get(TEST_BLOCK)));
    }

    /** Nothing listed at all — not even a montage blending out, which the script's gate still counts as playing. */
    private static boolean idle(@Nullable AnimationBlueprintComponent blueprint) {
        return blueprint != null && blueprint.montages().instances().isEmpty();
    }

    /** The section the instance is in at the moment of asking — from a montage listener, the section a notify fired in. */
    private static String sectionOf(AnimationBlueprintComponent blueprint, int instanceId) {
        MontageInstance instance = blueprint.montages().instance(instanceId);
        return instance == null ? "?" : instance.currentSection();
    }

    /**
     * Records every tag window that opens on the body, as {@code tag@section}, beside the montage
     * windows the montage listener records: the combo and cancel windows are {@code Tag Window}
     * notifies now, held on the ability system component rather than counted by the player, so the
     * component is what says when one opened. The section is the playing montage's at that moment —
     * the notify fires from inside the montage's own advance, so it is the window's own section.
     */
    private static void listenForTagWindows(AnimationBlueprintComponent blueprint, List<String> into) {
        var system = com.lowdragmc.entitystudio.runtime.ability.AbilitySystems.of(blueprint.owner());
        if (system == null) {
            return;
        }
        system.addTagListener(
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE,
                (tag, now, was) -> {
                    if (now > was) {
                        MontageInstance playing =
                                blueprint.montages().instances().isEmpty()
                                        ? null
                                        : blueprint.montages().instances().get(0);
                        into.add(tag.name() + "@" + (playing == null ? "?" : playing.currentSection()));
                    }
                });
    }

    /** The active instance of the named montage on a blueprint, or null. */
    @Nullable
    private static MontageInstance active(@Nullable AnimationBlueprintComponent blueprint, String montageName) {
        if (blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if (instance.isActive() && montageName.equals(instance.montage().name())) {
                return instance;
            }
        }
        return null;
    }

    /** Whether the blueprint plays (or played) the montage under exactly {@code key} — this copy's key, not one of its own. */
    private static boolean servedUnder(@Nullable AnimationBlueprintComponent blueprint, String montageName, int key) {
        if (blueprint == null || key == 0) {
            return false;
        }
        return blueprint.montages().instances().stream()
                .anyMatch(i -> montageName.equals(i.montage().name()) && i.predictionKey() == key);
    }

    @Nullable
    private static AnimationBlueprintComponent playerBlueprint(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    /**
     * The reference of the skeleton asset called {@code name}, or {@code ""} for no such rig.
     *
     * <p>By the name in its path: two imported models each having an {@code Armature} is ordinary,
     * and the listing renames all but the first of them — {@link AssetLookup#assetName}.
     */
    private static String namedSkeletonRef(String name) {
        for (var entry : AssetLookup.listRefs(SkeletonResource.INSTANCE)) {
            if (name.equals(AssetLookup.assetName(entry.getKey()))) {
                return entry.getKey();
            }
        }
        return "";
    }

    /**
     * What the server's copy says about the blade, as {@code 1} or {@code 0} — read from its variable
     * context, because a server evaluates no pose graph and so has no parameter to read; the context
     * is what it replicates, and what its script's {@code Set Anim Variable} wrote into. {@code -1}
     * while there is no component at all.
     */
    private static float serverArmed(TestContext ctx) {
        var blueprint = EsUiTest.serverBlueprint(ctx);
        if (blueprint == null) {
            return -1f;
        }
        return blueprint.animContext().getBool(SwordCharacterExample.ARMED, false) ? 1f : 0f;
    }

    private static void hold(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.forward(player);
        }
    }

    /**
     * What the input script's {@value SwordInputExample#ATTACK_BUFFER_VAR} holds on this copy right
     * now, or {@code -1} when no script on the body keeps one. The buffer is a graph variable, and
     * {@code EsScriptRunner.variable} exists for exactly this — a test's only way to see what a run
     * left behind. Picked by which script has the variable rather than by name, so a tree that
     * grows a second script does not silently read the wrong one.
     */
    private static float bufferOf(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        var instance = player == null
                ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(
                        player, com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY);
        if (instance == null) {
            return -1f;
        }
        for (var script : instance.root()
                .getComponentsInChildren(
                        com.lowdragmc.entitystudio.runtime.script.ScriptComponent.class, new java.util.ArrayList<>())) {
            var runner = script.runner();
            if (runner != null
                    && runner.hasVariable(SwordInputExample.ATTACK_BUFFER_VAR)
                    && runner.variable(SwordInputExample.ATTACK_BUFFER_VAR) instanceof Number left) {
                return left.floatValue();
            }
        }
        return -1f;
    }

    /**
     * When {@code label}'s first window opens, in the montage's own seconds — the instant the
     * substepper reports it at, offset included. First, because a montage's notifies are sorted by
     * time: for the light chain that is stage 1's, which is the stage this is asked about.
     */
    private static float windowOpensAt(MontageInstance instance, String label) {
        Montage montage = instance.montage();
        for (int i = 0; i < montage.notifyCount(); i++) {
            if (label.equals(montage.notify(i).label())) {
                return montage.triggerTimeOf(i);
            }
        }
        return 0f;
    }

    /** The hit group's pig, as this client sees it; null until it arrives or after it is gone. */
    @Nullable
    private static LivingEntity target(TestContext ctx) {
        Integer id = ctx.get(TARGET_ID);
        var level = ctx.level();
        if (id == null || level == null) {
            return null;
        }
        return level.getEntity(id) instanceof LivingEntity living ? living : null;
    }

    private static void release(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.release(player);
        }
    }

    /**
     * One look at the lunge, banked: which target this client holds, how near and how square the body gets, whether
     * the stage played and whether F3+B marked the target.
     *
     * @return false when there is nothing to look at yet — no player, pig or mover
     */
    private static boolean watchWarp(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        LivingEntity pig = warpPig(ctx);
        var mover = EsUiTest.playerMover(ctx);
        if (player == null || pig == null || mover == null) {
            return false;
        }
        // the script's own doing, on this client, before the server has heard of the press:
        // the target is the pig, followed, offset back toward the body
        var clientWarping = com.lowdragmc.entitystudio.runtime.warp.MotionWarpings.of(player);
        var clientTarget =
                clientWarping == null ? null : clientWarping.findWarpTarget(SwordCharacterExample.WARP_TARGET);
        if (clientTarget != null && clientTarget.entityId() == pig.getId() && clientTarget.isFollowing()) {
            ctx.put(WARP_CLIENT_SAW, true);
        }
        double distance = player.position().subtract(pig.position()).horizontalDistance();
        ctx.put(WARP_NEAREST, Math.min(ctx.<Double>get(WARP_NEAREST), distance));
        float toPig = com.lowdragmc.entitystudio.core.warp.WarpMath.facingYaw(
                player.getX(), player.getZ(), pig.getX(), pig.getZ());
        float off = Math.abs(com.lowdragmc.entitystudio.core.warp.WarpMath.deltaAngleDeg(mover.state().yaw, toPig));
        ctx.put(WARP_BEST_OFF, Math.min(ctx.<Float>get(WARP_BEST_OFF), off));
        MontageInstance light = active(playerBlueprint(ctx), NAME + SwordCharacterExample.LIGHT);
        if (light != null) {
            ctx.put(WARP_PLAYED, true);
        }
        var runtime = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(player);
        if (runtime != null
                && clientTarget != null
                && com.lowdragmc.entitystudio.client.render.WarpTargetOutlines.shownTargets(runtime)
                        .contains(clientTarget)) {
            ctx.put(WARP_MARKED, true);
        }
        String warp = "no move";
        for (var move : mover.state().layered.moves()) {
            if (move instanceof MontageRootMotionMove montage) {
                var state = montage.warping().stateOf(0);
                warp = montage.warping().windows().size() + " windows, window 0 "
                        + (state == null ? "inactive" : state.phase + " from " + state.actualStartTime);
            }
        }
        ctx.log(String.format(
                "at %.2f/%.2f yaw %.1f (pig at %.1f) %.2f away | montage %s | client %s | %s",
                player.getX(),
                player.getZ(),
                mover.state().yaw,
                toPig,
                distance,
                light == null ? "-" : String.format("%.3f", light.position()),
                clientTarget,
                warp));
        return true;
    }

    /** The lunge group's pig, as this client sees it; null until it arrives or after it is gone. */
    @Nullable
    private static LivingEntity warpPig(TestContext ctx) {
        Integer id = ctx.get(WARP_PIG);
        var level = ctx.level();
        if (id == null || level == null) {
            return null;
        }
        return level.getEntity(id) instanceof LivingEntity living ? living : null;
    }

    /** The montage plays on the upper-body slot and nowhere else. */
    private static boolean onUpperBodyOnly(Montage montage) {
        return montage.isValidSlot(SwordCharacterExample.UPPER_BODY_SLOT)
                && !montage.isValidSlot(MontageSlotTrack.DEFAULT_SLOT);
    }

    /**
     * Under an upper-body montage, polled: the body has moved since the first look (kept under
     * {@code fromKey}), the arm is where the montage's clip puts it at this position, and the thigh
     * is <b>not</b> — it is the walk's. A full-body montage passes the first two and fails the third
     * at every poll: its thigh is the clip's, to the degree.
     */
    private static boolean walkingUnder(TestContext ctx, String montageName, String fromKey) {
        LocalPlayer player = ctx.mc().player;
        var blueprint = playerBlueprint(ctx);
        MontageInstance instance = active(blueprint, montageName);
        if (player == null || instance == null) {
            return false;
        }
        Vec3 from = ctx.get(fromKey);
        if (from == null) {
            ctx.put(fromKey, player.position());
            return false;
        }
        Quaternionf arm = boneRotation(blueprint, ARM);
        Quaternionf thigh = boneRotation(blueprint, THIGH);
        Quaternionf armInClip = clipRotation(instance, ARM);
        Quaternionf thighInClip = clipRotation(instance, THIGH);
        if (arm == null || thigh == null || armInClip == null || thighInClip == null) {
            ctx.log("nothing to read: arm " + arm + ", thigh " + thigh + ", in the clip " + armInClip + " / "
                    + thighInClip);
            return false;
        }
        double moved = player.position().distanceTo(from);
        float armOff = degreesBetween(arm, armInClip);
        float thighOff = degreesBetween(thigh, thighInClip);
        ctx.log(String.format(
                "%s @%.2f: moved %.2f, arm off its clip by %.1f deg, thigh off it by %.1f deg",
                montageName, instance.position(), moved, armOff, thighOff));
        return moved > 0.5 && armOff < 15f && thighOff > 10f;
    }

    /**
     * The live local rotation of a named bone on the player's rig, or null — taken off its world
     * matrix against its parent's. ⚠️ Not {@code transform().localRotation()}: a driven bone takes
     * its matrix from the pose and its own TRS stays the reference pose (which read as "105° off
     * the clip" the first time this was written).
     */
    @Nullable
    private static Quaternionf boneRotation(@Nullable AnimationBlueprintComponent blueprint, String bone) {
        ESObject root = blueprint == null ? null : blueprint.poseRoot();
        if (root == null) {
            return null;
        }
        Map<String, ESObject> byName = new HashMap<>();
        ESObject.collectByName(root, byName);
        ESObject object = byName.get(bone);
        ESObject parent = object == null ? null : object.parent();
        if (parent == null) {
            return null;
        }
        Matrix4f local = new Matrix4f(parent.transform().localToWorld())
                .invert()
                .mul(object.transform().localToWorld());
        return local.getNormalizedRotation(new Quaternionf());
    }

    /** A bone's local rotation as the montage's first clip has it at the montage's position, or null. */
    @Nullable
    private static Quaternionf clipRotation(MontageInstance instance, String bone) {
        var track = instance.montage().slotTrack(0);
        if (track.segments().isEmpty()) {
            return null;
        }
        var segment = track.segments().get(0);
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, segment.clipName());
        if (clip == null) {
            return null;
        }
        float time = segment.animStart() + (instance.position() - segment.startPos());
        for (int i = 0; i < clip.trackCount(); i++) {
            Track candidate = clip.track(i);
            if (candidate.path() == TrackPath.ROTATION && candidate.jointName().equals(bone)) {
                float[] out = new float[4];
                candidate.sample(time, -1, out);
                return new Quaternionf(out[0], out[1], out[2], out[3]);
            }
        }
        return null;
    }

    private static float degreesBetween(Quaternionf a, Quaternionf b) {
        float dot = Math.min(1f, Math.abs(a.dot(b)));
        return (float) Math.toDegrees(2 * Math.acos(dot));
    }
}
