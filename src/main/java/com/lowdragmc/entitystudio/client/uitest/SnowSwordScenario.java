package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.gui.editor.example.SnowSwordExample;
import com.lowdragmc.entitystudio.gui.editor.example.SnowSwordInput;
import com.lowdragmc.entitystudio.gui.editor.example.SnowSwordMoves;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TagTableResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>The snow-parting blade, worn and played</b> — every row of its combo table pressed through the real keyboard
 * path, and what each press started read off both the player's client and the server. The Wither Queen's scenario's
 * construction ({@code AresWitherQueenScenario}): the order moves started in, and where each took over, on both
 * sides.
 *
 * <p>⭐ And what this rig needed of the framework: its root is its hips and every locomotion clip moves them, so the
 * walk, the run and the jump are checked for keeping the hips over the body (Force Root Lock); and the jump for
 * clearing two blocks.
 */
@LDLRegisterClient(
        name = "es_snow_sword",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SnowSwordScenario implements UIScenario {

    private static final String MOUNT = "body";
    private static final String BUILT = "es.snow.built";
    private static final String STATES = "es.snow.states";
    private static final String CLIENT = "es.snow.client";
    private static final String SERVER = "es.snow.server";
    private static final String PRESSED_AT = "es.snow.pressed_at";
    private static final String PRESSED_FRAMES = "es.snow.pressed_frames";
    private static final String GROUND = "es.snow.ground";
    private static final String APEX = "es.snow.apex";
    private static final String HIPS = "es.snow.hips";
    private static final String HIP_READINGS = "es.snow.hip_readings";
    private static final String STRUCK = "es.snow.struck";
    private static final String FROM_XZ = "es.snow.from_xz";
    private static final String STOPPED_AT = "es.snow.stopped_at";
    private static final String DIFFICULTY = "es.snow.difficulty";
    /** Where the body faced when the group started recording, and how far it has turned from that since. */
    private static final String FACING_FROM = "es.snow.facing_from";

    private static final String FACING_DRIFT = "es.snow.facing_drift";
    /** A walk's {@link Slip}, by what was held. */
    private static final String SLIP = "es.snow.slip.";

    private static final String SPAWNING = "es.snow.spawning";
    private static final String PIG = "es.snow.pig";
    private static final String PIG_HEALTH = "es.snow.pig_health";

    private static final KeySpec LIGHT = KeySpec.raw(SnowSwordInput.LIGHT_KEY);
    private static final KeySpec HEAVY = KeySpec.raw(SnowSwordInput.HEAVY_KEY);
    private static final KeySpec SKILL = KeySpec.raw(SnowSwordInput.SKILL_KEY);
    private static final KeySpec BLOCK = KeySpec.raw(SnowSwordInput.BLOCK_KEY);
    private static final KeySpec SPRINT = KeySpec.vanilla("key.sprint");
    /** Well past the hold's threshold. */
    private static final int HOLD_MS = (int) (SnowSwordInput.HOLD_SECONDS * 1000f) + 250;
    /** What it is granted: the moves (one combo graph), the block pressed and held, and the three reactions to a blow. */
    private static final int ABILITIES = 1 + 5;
    /** What plays: every move, the block, the parries and the knock back. */
    private static final int MONTAGES = SnowSwordMoves.MOVES.size() + 3;
    /** A zombie's blow on normal — under the knock back's threshold. */
    private static final float BLOW = 3f;
    /** And one over it. */
    private static final float HEAVY_BLOW = 8f;
    /** Where the blade comes down in the first light stage, from where it stands. */
    private static final double PIG_AHEAD = 1.6;
    /**
     * How far off the body the hips may be drawn while it walks or runs, along the ground, blocks — the cycle's own
     * sway. Played as authored they were up to three blocks ahead: the walk travels 3.25 a cycle in its pose.
     */
    private static final float HIPS_STAY = 0.35f;
    /** And how high over the feet while it jumps — standing they are at 0.9; as authored the jump drew them at 2.8. */
    private static final float HIPS_HEIGHT = 1.3f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "animation", "abilities")
                .guiScale(2)
                .scenarioTimeoutMs(900_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(1500).step("build the snow-parting blade", ctx -> {
            SnowSwordExample.Installed built = SnowSwordExample.install();
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefabRef() + ", set " + built.abilitySetRef());
        });
        built(s);

        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SURVIVAL)
                .server("walk out to open ground, facing +Z", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 300, z = player.getZ() + 300;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    // ⚠️ the chunk first: an unloaded chunk's heightmap answers the world's floor
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level()
                            .getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("wear it", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es mount @s " + MOUNT + " " + ((SnowSwordExample.Installed) sc.get(BUILT)).prefabRef()
                                        + " replace"));
        s.step("behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));

        s.group("it is worn and steered", g -> {
            g.timeoutMs(20_000)
                    .waitUntil(
                            "the client is steering its own body",
                            ctx -> EsUiTest.playerMover(ctx) != null
                                    && EsUiTest.playerMover(ctx).role() == MovementRole.AUTONOMOUS);
            g.timeoutMs(20_000).waitUntil("its blueprint resolves", ctx -> {
                var blueprint = blueprint(ctx);
                return blueprint != null && blueprint.instance() != null;
            });
            g.timeoutMs(20_000).waitUntil("the server's grants reach its own client", ctx -> {
                AbilitySystemComponent system = clientSystem(ctx);
                return system != null && system.abilities().size() == ABILITIES;
            });
            g.check("and the block pressed and the block held are the ones bound to their inputs", ctx -> {
                AbilitySystemComponent system = clientSystem(ctx);
                return system != null
                        && system.findAllAbilitySpecsFromInputID(SnowSwordMoves.BLOCK_INPUT)
                                        .size()
                                == 1
                        && system.findAllAbilitySpecsFromInputID(SnowSwordMoves.BLOCK_HELD_INPUT)
                                        .size()
                                == 1;
            });
            // ⭐ struck, its camera does not tilt and the sound plays (the user, 10-27) — on the client that draws it
            g.check("⭐ struck, its camera does not tilt, and it sounds as it is", ctx -> {
                var self = ctx.mc().player;
                float tilt = com.lowdragmc.entitystudio.runtime.camera.CameraComponent.hurtTiltOf(self);
                float sound = com.lowdragmc.entitystudio.runtime.ability.VanillaDamageBridge.factor(
                        self, com.lowdragmc.entitystudio.core.ability.VanillaRule.HURT_SOUND);
                ctx.log("its hurt tilt " + tilt + ", its hurt sound " + sound);
                return tilt == 0f && sound == 1f;
            });
            g.timeoutMs(20_000).waitUntil("standing", ctx -> SnowSwordExample.IDLE.equals(activeState(ctx)));
            g.step(
                    "write down what its client plays",
                    ctx -> ctx.put(CLIENT, Recorder.on("client", blueprint(ctx), clientSystem(ctx))));
            g.screenshot("70_snow_idle");
        });
        s.server("and what the server plays, on the server's thread", sc -> {
            var player = sc.player();
            sc.put(SERVER, Recorder.on("server", EsUiTest.blueprintOf(player), AbilitySystems.of(player)));
        });

        locomotion(s);
        strafeSwitch(s);
        strides(s);
        runFacing(s);
        jump(s);
        lightChain(s);
        chainRhythm(s);
        charge(s);
        heavyChain(s);
        warArts(s);
        steering(s);
        blows(s);
        crates(s);
        aiming(s);
        sideBlows(s);
        block(s);
        struck(s);
        noJumpingMidSwing(s);
        inputContextWindow(s);
        walkOutOfTheRecovery(s);

        // ⚠️⚠️ Leave the client as it was found: the scenarios after this one in the same run start from it
        s.teardown("close any menu", ctx -> ctx.mc().setScreen(null));
        s.teardown("give the keyboard back", ctx -> release(ctx));
        s.teardown("back to first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.teardownServer("take it off", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s " + MOUNT));
        s.teardownServer("the difficulty and the spawning back", SnowSwordScenario::worldBack);
        s.teardownServer("the aiming's pigs away", SnowSwordScenario::pigsAway);
        s.teardownServer("stop writing down the server's ticks", SnowSwordScenario::stopProbe);
    }

    // ---- what it built ----

    private static void built(ScenarioBuilder s) {
        s.group("it built what the table says", g -> g.check(
                        "a montage and an ability for every move, the blocks and the reactions", ctx -> {
                            ctx.log(built(ctx).montages().size() + " montages, "
                                    + built(ctx).abilities().size() + " abilities, wanted " + MONTAGES + " and "
                                    + ABILITIES);
                            return built(ctx).montages().size() == MONTAGES
                                    && built(ctx).abilities().size() == ABILITIES;
                        })
                // ⚠️ The rule the whole character is built under: two windows that overlap are on two tracks
                .check("no track of any montage holds two notify states that overlap", ctx -> {
                    List<String> clashes = new ArrayList<>();
                    for (var entry : built(ctx).montages().entrySet()) {
                        Montage montage = AssetLookup.findByRef(MontageResource.INSTANCE, entry.getValue());
                        if (montage == null) {
                            clashes.add(entry.getKey() + ": not in the library");
                            continue;
                        }
                        clashes.addAll(overlaps(entry.getKey(), montage));
                    }
                    ctx.log("clashes: " + clashes);
                    return clashes.isEmpty();
                })
                .check("every blow is an Attack Window on the Attack track, sweeping the blade", ctx -> {
                    List<String> wrong = new ArrayList<>();
                    int windows = 0;
                    for (SnowSwordMoves.Move move : SnowSwordMoves.MOVES) {
                        Montage montage = AssetLookup.findByRef(
                                MontageResource.INSTANCE, built(ctx).montages().get(move.name()));
                        if (montage == null) {
                            wrong.add(move.name() + ": not in the library");
                            continue;
                        }
                        int found = 0;
                        for (int i = 0; i < montage.notifyCount(); i++) {
                            NotifyEvent event = montage.notify(i);
                            boolean window = event.instance() instanceof AttackNotify;
                            if (window != (event.track() == SnowSwordExample.ATTACK_TRACK)) {
                                wrong.add(move.name() + ": " + event.label() + " on track " + event.track());
                            }
                            if (event.instance() instanceof AttackNotify attack) {
                                found++;
                                if (!SnowSwordExample.WEAPON_COLLIDER.equals(attack.sourceUnder())) {
                                    wrong.add(move.name() + ": sweeps under '" + attack.sourceUnder() + "'");
                                }
                            }
                        }
                        if (found != move.blows().size()) {
                            wrong.add(move.name() + ": " + found + " windows for "
                                    + move.blows().size() + " blows");
                        }
                        windows += found;
                    }
                    ctx.log(windows + " blow windows; wrong: " + wrong);
                    return wrong.isEmpty() && windows > 0;
                })
                .check("every asset of it is in its own folder, listed for each of their types", ctx -> {
                    SnowSwordExample.Installed built = built(ctx);
                    String marker = "/ldlib2/resources/" + built.folder() + "/";
                    List<String> refs = new ArrayList<>(List.of(
                            built.blueprintRef(),
                            built.walkSpaceRef(),
                            built.abilitySetRef(),
                            built.tagTableRef(),
                            built.input().contextRef(),
                            built.input().scriptRef(),
                            built.input().blockAction(),
                            built.guardScriptRef(),
                            built.comboGraphRef()));
                    refs.addAll(built.montages().values());
                    refs.addAll(built.abilities().values());
                    refs.addAll(built.effects().values());
                    refs.addAll(built.input().actions().values());
                    refs.addAll(built.lockedClips());
                    List<String> outside = refs.stream()
                            .filter(ref -> !ref.replace('\\', '/').contains(marker))
                            .toList();
                    List<String> unlisted = new ArrayList<>();
                    for (var type : List.<com.lowdragmc.lowdraglib2.editor.resource.Resource<?>>of(
                            MontageResource.INSTANCE,
                            ClipResource.INSTANCE,
                            BlendSpaceResource.INSTANCE,
                            AnimationBlueprintResource.INSTANCE,
                            AbilityResource.INSTANCE,
                            AbilitySetResource.INSTANCE,
                            InputActionResource.INSTANCE,
                            InputContextResource.INSTANCE,
                            ScriptResource.INSTANCE,
                            com.lowdragmc.entitystudio.gui.editor.resource.ComboGraphResource.INSTANCE,
                            TagTableResource.INSTANCE,
                            EffectResource.INSTANCE)) {
                        boolean listed = type.getResourceInstance().getCustomProviders().values().stream()
                                .flatMap(List::stream)
                                .anyMatch(provider -> provider instanceof FileResourceProvider<?> files
                                        && files.resourceLocation.getName().equals(built.folder()));
                        if (!listed) {
                            unlisted.add(type.getName());
                        }
                    }
                    ctx.log(refs.size() + " assets; outside its folder " + outside + "; types not listing it "
                            + unlisted);
                    return outside.isEmpty() && unlisted.isEmpty();
                })
                .check("and none of it is left in the library's own folder", ctx -> {
                    java.io.File[] left = new java.io.File(ResourceFolders.root(), ResourceFolders.LIBRARY)
                            .listFiles((dir, name) -> name.startsWith(SnowSwordExample.PREFIX));
                    ctx.log("left in global: " + (left == null ? "[]" : java.util.Arrays.toString(left)));
                    return left == null || left.length == 0;
                })
                .check("its tags are declared, each with what it means", ctx -> {
                    List<String> undeclared = new ArrayList<>();
                    for (var entry : SnowSwordMoves.tagTable()) {
                        GameplayTag tag = com.lowdragmc.entitystudio.core.tags.GameplayTags.lookup(entry.name());
                        if (tag == null || tag.comment().isEmpty()) {
                            undeclared.add(entry.name());
                        }
                    }
                    var table = AssetLookup.findByRef(
                            TagTableResource.INSTANCE, built(ctx).tagTableRef());
                    ctx.log(SnowSwordMoves.tagTable().size() + " tags; undeclared " + undeclared);
                    return undeclared.isEmpty()
                            && table != null
                            && table.toTable().entries().size()
                                    == SnowSwordMoves.tagTable().size();
                })
                .check("the file's leftover takes were left out of the import", ctx -> {
                    List<String> imported = new ArrayList<>();
                    for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
                        for (String leftover : SnowSwordMoves.LEFTOVER_CLIPS) {
                            if (entry.getKey().contains(leftover)) {
                                imported.add(leftover);
                            }
                        }
                    }
                    ctx.log("leftovers in the library: " + imported);
                    return imported.isEmpty();
                })
                // ⭐ Force Root Lock: the state machine plays these, and they move their root
                .check("the walk, the run and the jump hold their root; the landing plays it", ctx -> {
                    List<String> wrong = new ArrayList<>();
                    for (String ref : built(ctx).lockedClips()) {
                        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
                        if (clip == null || !clip.forceRootLock() || clip.rootMotion() == null) {
                            wrong.add(ref + (clip == null ? " missing" : " lock " + clip.forceRootLock()));
                        }
                    }
                    Clip land = AssetLookup.findByRef(
                            ClipResource.INSTANCE, built(ctx).landRef());
                    if (land == null || land.forceRootLock()) {
                        wrong.add("the landing " + (land == null ? "missing" : "locked"));
                    }
                    ctx.log("wrong: " + wrong);
                    return wrong.isEmpty();
                })
                // the height stays in the pose — the crouches are drawn, and no move's root motion lifts the body
                .check("no clip's root motion carries height", ctx -> {
                    List<String> lifting = new ArrayList<>();
                    for (var entry : built(ctx).montages().entrySet()) {
                        Montage montage = AssetLookup.findByRef(MontageResource.INSTANCE, entry.getValue());
                        if (montage == null || montage.slotTrack(0).segments().isEmpty()) {
                            continue;
                        }
                        for (var segment : montage.slotTrack(0).segments()) {
                            Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, segment.clipName());
                            if (clip == null || clip.rootMotion() == null) {
                                continue;
                            }
                            float rise = 0f;
                            for (float t = 0f; t <= clip.duration(); t += 0.05f) {
                                rise = Math.max(rise, Math.abs(clip.rootMotion().riseAt(t)));
                            }
                            if (rise > 1e-3f) {
                                lifting.add(entry.getKey() + " " + rise);
                            }
                        }
                    }
                    ctx.log("lifting: " + lifting);
                    return lifting.isEmpty();
                })
                // ⭐ and the turn stays there too: the hips twist 125° and back within a swing of a clip drawn in one
                // facing, and lifted, that twist turned the body with every swing
                .check("no clip's root motion turns the body", ctx -> {
                    List<String> turning = new ArrayList<>();
                    List<String> refs = new ArrayList<>(built(ctx).lockedClips());
                    refs.add(built(ctx).landRef());
                    for (String ref : built(ctx).montages().values()) {
                        Montage montage = AssetLookup.findByRef(MontageResource.INSTANCE, ref);
                        if (montage != null) {
                            montage.slotTrack(0).segments().forEach(segment -> refs.add(segment.clipName()));
                        }
                    }
                    for (String ref : refs) {
                        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
                        if (clip != null
                                && clip.rootMotion() != null
                                && clip.rootMotion().rotation() != null) {
                            turning.add(clip.name());
                        }
                    }
                    ctx.log("clips " + refs.size() + ", turning: " + turning);
                    return refs.size() > SnowSwordMoves.MOVES.size() && turning.isEmpty();
                }));
    }

    // ---- moving ----

    private static void locomotion(ScenarioBuilder s) {
        s.group("it walks four ways and runs, its hips over its body all the while", g -> {
            g.step("clear the record", ctx -> {
                ctx.put(STATES, new ArrayList<String>());
                ctx.put(HIPS, 0f);
                ctx.put(HIP_READINGS, 0);
            });
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("it walks", ctx -> reached(ctx, SnowSwordExample.WALK));
            hipsFor(g, "and keeps walking", 1500, SnowSwordExample.WALK);
            g.step("and sprint", ctx -> ClientKeys.hold(SPRINT, 1f));
            g.timeoutMs(10_000).waitUntil("it runs", ctx -> reached(ctx, SnowSwordExample.RUN));
            hipsFor(g, "and keeps running", 1500, SnowSwordExample.RUN);
            g.screenshot("71_snow_run");
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, SnowSwordExample.IDLE));
            g.check("the hips stayed over the body", ctx -> {
                float far = ctx.get(HIPS);
                int readings = ctx.get(HIP_READINGS);
                ctx.log("the hips were at most " + far + " off the body along the ground, over " + readings
                        + " frames");
                return readings > 20 && far < HIPS_STAY;
            });
            g.step("hold A", ctx -> HeldKeys.left(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("it walks sideways", ctx -> reached(ctx, SnowSwordExample.WALK));
            g.settleMs(600).step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, SnowSwordExample.IDLE));
            g.check("in that order", ctx -> moving(ctx)
                    .equals(List.of(
                            SnowSwordExample.WALK,
                            SnowSwordExample.RUN,
                            SnowSwordExample.IDLE,
                            SnowSwordExample.WALK,
                            SnowSwordExample.IDLE)));
        });
    }

    /**
     * ⭐ <b>The feet hold the ground</b>, walking straight and on the diagonal. Halfway between two of its four walks the
     * blend strides at 0.71 of a straight walk's speed, and the play rate (set from the body's speed, for a straight
     * walk) left the rest as the planted foot sliding; Stride Warping in Graph mode takes it up.
     */
    private static void strides(ScenarioBuilder s) {
        s.group("its feet hold the ground, walking straight and on the diagonal", g -> {
            strideFor(g, "straight", 1f, 0f);
            strideFor(g, "diagonal", 1f, -1f);
            g.check("straight, the stride is as drawn", ctx -> {
                Slip slip = ctx.get(SLIP + "straight");
                slip.settle();
                ctx.log("straight: " + slip);
                return slip.readings > 20 && Math.abs(slip.meanScale() - 1f) < 0.15f;
            });
            g.check("on the diagonal, the stride is lengthened to the body's speed", ctx -> {
                Slip slip = ctx.get(SLIP + "diagonal");
                slip.settle();
                ctx.log("diagonal: " + slip);
                return slip.readings > 20 && slip.meanScale() > 1.2f;
            });
            // ⚠️ Against walking straight, not against 0: the walk slides a little as it is drawn. Measured, warped:
            // 0.26 on the diagonal, 1.13 straight; the control with the warp off: 1.45 on the diagonal, 1.08 straight
            g.check("so a foot on the ground slides no more on the diagonal than walking straight", ctx -> {
                Slip straight = ctx.get(SLIP + "straight");
                Slip diagonal = ctx.get(SLIP + "diagonal");
                return straight.time > 0.15f && diagonal.time > 0.15f && diagonal.speed() < straight.speed();
            });
        });
    }

    /**
     * ⭐ <b>On a diagonal it walks facing the camera and runs facing where it goes</b> (the user, 11-08: 斜着奔跑的时候进入到
     * 移动方向决定角色朝向): the walk is four-way and the run forward only, so its input script turns Orient To Movement
     * on while it sprints ({@code InputExample.faceTravelWhileSprinting}) — and off again once it walks.
     */
    private static void runFacing(ScenarioBuilder s) {
        s.group("on a diagonal it walks facing the camera, and runs facing where it goes", g -> {
            g.step("clear the record", ctx -> ctx.put(STATES, new ArrayList<String>()));
            walkDiagonal(g, "walking");
            g.step("and sprint", ctx -> ClientKeys.hold(SPRINT, 1f));
            g.timeoutMs(10_000).waitUntil("it runs", ctx -> reached(ctx, SnowSwordExample.RUN));
            g.timeoutMs(5_000).waitUntil("⭐ running, it faces where it goes, off the camera", ctx -> {
                float[] off = facing(ctx);
                ctx.log("running: " + off[0] + "° off the camera, " + off[1] + "° off its travel");
                return Math.abs(off[1]) < 10f && Math.abs(off[0]) > 35f;
            });
            g.screenshot("71b_snow_run_diagonal");
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, SnowSwordExample.IDLE));
            walkDiagonal(g, "walking again");
            g.step("let go again", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and stands again", ctx -> reached(ctx, SnowSwordExample.IDLE));
        });
    }

    /** W and D held until it walks facing the camera, its travel some 45° off. */
    private static void walkDiagonal(ScenarioBuilder g, String label) {
        g.step(label + ": hold W and D", ctx -> HeldKeys.hold(ctx.mc().player, 1f, -1f, false));
        g.timeoutMs(10_000).waitUntil(label + ": it walks", ctx -> reached(ctx, SnowSwordExample.WALK));
        g.timeoutMs(5_000).waitUntil("⭐ " + label + ", it faces the camera, off its travel", ctx -> {
            float[] off = facing(ctx);
            ctx.log(label + ": " + off[0] + "° off the camera, " + off[1] + "° off its travel");
            return Math.abs(off[0]) < 5f && Math.abs(off[1]) > 35f;
        });
    }

    /** How far the body faces from the camera, and from where it is going, in degrees. */
    private static float[] facing(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        MovementComponent mover = player == null ? null : ESEntityRuntime.drivingMover(player);
        if (mover == null) {
            return new float[] {Float.NaN, Float.NaN};
        }
        Vector3f velocity = mover.getVelocity();
        float travel = (float) Math.toDegrees(Math.atan2(-velocity.x, velocity.z));
        float body = bodyYaw();
        return new float[] {
            net.minecraft.util.Mth.wrapDegrees(body - player.getYRot()),
            net.minecraft.util.Mth.wrapDegrees(body - travel)
        };
    }

    /**
     * ⭐ <b>A to D</b>, the three ways a hand does it: straight across, with the keys a moment apart, and with D down a
     * moment before A comes up — both held, which asks for nothing. Every frame from the switch is recorded: the
     * machine's state, whether it is asked to move, the direction it is drawn at, the body's speed over the ground, and
     * the stride scale (user report, 2026-10-02: "中间会有个站直双腿不怎么动的一小段").
     */
    private static void strafeSwitch(ScenarioBuilder s) {
        s.group("A to D: it walks on through the turn", g -> {
            switchFor(g, "straight across", Switch.ACROSS);
            switchFor(g, "a moment apart", Switch.APART);
            switchFor(g, "both held a moment", Switch.BOTH);
        });
    }

    private enum Switch {
        ACROSS,
        APART,
        BOTH
    }

    private static final String SWITCH = "es.snow.switch.";
    /** How soon after a swing is let go the body should be walking: vanilla's take-off is two ticks. */
    private static final int WALKING_BY_MS = 150;
    /** The vanilla mapping for A, to let it go alone. */
    private static final KeySpec LEFT_KEY = KeySpec.vanilla("key.left");
    /**
     * How long the keys are apart, or both down: about a tick, a hand changing keys. A walk let go stands on its third
     * tick ({@code SnowSwordExample.STOPPED_SPEED}), so a change within two walks on.
     */
    private static final int SWITCH_GAP_MS = 50;

    private static void switchFor(ScenarioBuilder g, String label, Switch how) {
        g.step("hold A, " + label, ctx -> {
            ctx.put(STATES, new ArrayList<String>());
            ctx.put(SWITCH + label, new ArrayList<String>());
            ctx.put(SWITCH + label + ".min", Float.MAX_VALUE);
            ctx.put(SWITCH + label + ".stood", false);
            HeldKeys.left(ctx.mc().player);
        });
        g.timeoutMs(10_000)
                .settleMs(800)
                .waitUntil("it walks left, " + label, ctx -> reached(ctx, SnowSwordExample.WALK));
        g.step("switch to D, " + label, ctx -> {
            ctx.put(PRESSED_AT, System.nanoTime());
            switch (how) {
                case ACROSS -> {
                    // ⚠️ let go first: HeldKeys only presses, and A still down with D is the BOTH case
                    release(ctx);
                    HeldKeys.right(ctx.mc().player);
                }
                case APART -> release(ctx);
                case BOTH -> HeldKeys.right(ctx.mc().player);
            }
        });
        g.timeoutMs(12_000).waitUntil("the turn recorded, " + label, ctx -> {
            long since = (System.nanoTime() - ctx.<Long>get(PRESSED_AT)) / 1_000_000L;
            if (how != Switch.ACROSS && since >= SWITCH_GAP_MS && ctx.get(SWITCH + label + ".pressed") == null) {
                ctx.put(SWITCH + label + ".pressed", true);
                if (how == Switch.APART) {
                    HeldKeys.right(ctx.mc().player);
                } else {
                    ClientKeys.hold(LEFT_KEY, 0f);
                }
            }
            var blueprint = blueprint(ctx);
            var instance = blueprint == null ? null : blueprint.instance();
            MovementComponent mover = ESEntityRuntime.drivingMover(ctx.mc().player);
            if (instance != null && mover != null) {
                float scale = Float.NaN;
                for (var node :
                        instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.StrideWarpingNode.class)) {
                    scale = node.bound(instance).strideScale();
                }
                String state = instance.activeStateName();
                if (SnowSwordExample.IDLE.equals(state)) {
                    ctx.put(SWITCH + label + ".stood", true);
                }
                if (SnowSwordExample.WALK.equals(state) && scale == scale) {
                    ctx.put(SWITCH + label + ".min", Math.min(ctx.<Float>get(SWITCH + label + ".min"), scale));
                }
                ctx.<List<String>>get(SWITCH + label)
                        .add(String.format(
                                "%4d %-5s moving %.0f dir %6.1f speed %.2f stride %.2f",
                                since,
                                instance.activeStateName(),
                                instance.getParam(instance.paramIndex(SnowSwordExample.MOVING)),
                                instance.getParam(instance.paramIndex(
                                        com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DIRECTION)),
                                mover.getGroundSpeed(),
                                scale));
            }
            return since >= 1200;
        });
        g.step("stop, " + label, ctx -> release(ctx));
        g.timeoutMs(10_000).waitUntil("and stands, " + label, ctx -> reached(ctx, SnowSwordExample.IDLE));
        g.check("it never stood through the turn, nor drew its strides in, " + label, ctx -> {
            List<String> frames = ctx.get(SWITCH + label);
            // the first frames, where the turn is
            for (int i = 0; i < Math.min(frames.size(), 30); i++) {
                ctx.log(frames.get(i));
            }
            boolean stood = ctx.get(SWITCH + label + ".stood");
            float narrowest = ctx.get(SWITCH + label + ".min");
            ctx.log("stood " + stood + ", narrowest stride " + narrowest + ", over " + frames.size() + " frames");
            return frames.size() > 20 && !stood && narrowest >= 0.99f;
        });
    }

    /** Walks with {@code forward} and {@code strafe} held, and measures its feet for two seconds once it is steady. */
    private static void strideFor(ScenarioBuilder g, String label, float forward, float strafe) {
        g.step("walk " + label, ctx -> {
            ctx.put(STATES, new ArrayList<String>());
            ctx.put(SLIP + label, new Slip());
            HeldKeys.hold(ctx.mc().player, forward, strafe, false);
        });
        g.timeoutMs(10_000).waitUntil("it walks " + label, ctx -> reached(ctx, SnowSwordExample.WALK));
        g.settleMs(800).step("steady, " + label, ctx -> ctx.put(PRESSED_AT, System.nanoTime()));
        g.timeoutMs(12_000).waitUntil("its feet watched, " + label, ctx -> {
            ctx.<Slip>get(SLIP + label).frame(ctx);
            return (System.nanoTime() - ctx.<Long>get(PRESSED_AT)) / 1_000_000L >= 2000;
        });
        g.step("stop", ctx -> release(ctx));
        g.timeoutMs(10_000).waitUntil("and stands, " + label, ctx -> reached(ctx, SnowSwordExample.IDLE));
    }

    /**
     * <b>How far a foot on the ground slides.</b> For each stretch of frames a foot is on the ground (its ankle within
     * {@link #GROUNDED} of the lowest either ankle came), where it went in the world: its own travel in the rig plus
     * the body's over the same frames, which cancel for a foot standing still. Summed over the stretches and divided
     * by their time, a speed: 0 for feet that hold the ground.
     *
     * <p>⚠️ <b>Only the frames on the ground.</b> The first version took the lower of the two feet as the planted one,
     * and read 2.3 a second walking straight: this walk lifts its feet high, both are off the ground a quarter of the
     * cycle, and the lower of two swinging feet is not standing on anything. ⚠️ And per stretch, not per frame: a pose
     * that lags the body by a frame swings the difference back and forth, which summed frame by frame adds up.
     *
     * <p>⚠️ The walk itself is not drawn planted (measured off the file, at its own speed: an ankle is on the ground
     * a fifth of the cycle, and slides 0.8 a second walking forward and 2.1 walking left while it is), so this is a
     * comparison, not a target of 0.
     */
    static final class Slip {
        static final float GROUNDED = 0.05f;
        /** Per frame: both ankles in the rig, the body's travel since the last frame in the rig, and that time. */
        private final List<float[]> frames = new ArrayList<>();

        private long last;
        float slid;
        float time;
        float bodySpeed;
        private float scales;
        private int readings;

        void frame(TestContext ctx) {
            long now = System.nanoTime();
            float dt = last == 0L ? 0f : (now - last) / 1e9f;
            last = now;
            var blueprint = blueprint(ctx);
            var skeleton = blueprint == null ? null : blueprint.poseSkeleton();
            var pose = blueprint == null ? null : blueprint.modelPose();
            var instance = blueprint == null ? null : blueprint.instance();
            MovementComponent mover = ESEntityRuntime.drivingMover(ctx.mc().player);
            if (skeleton == null
                    || pose == null
                    || instance == null
                    || mover == null
                    || dt <= 0f
                    || dt > 0.1f
                    || !SnowSwordExample.WALK.equals(activeState(ctx))) {
                // ⚠️ a break, not a skip: the body went on moving over this gap and the feet with it, and a stretch
                // joined across it would count the body's travel without the frame it happened in
                frames.add(null);
                return;
            }
            Vector3f[] feet = new Vector3f[2];
            for (int i = 0; i < 2; i++) {
                int joint = skeleton.indexOf(SnowSwordExample.LEGS.get(i).foot());
                feet[i] = pose.matrix(joint).getTranslation(new Vector3f());
            }
            // the body's velocity in the rig's own space, where the feet are
            Vector3f velocity =
                    new org.joml.Matrix4f(instance.rigToWorld()).invert().transformDirection(mover.getVelocity());
            velocity.y = 0f;
            frames.add(new float[] {
                feet[0].x, feet[0].y, feet[0].z, feet[1].x, feet[1].y, feet[1].z, velocity.x * dt, velocity.z * dt, dt
            });
            bodySpeed = Math.max(bodySpeed, velocity.length());
            for (var node : instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.StrideWarpingNode.class)) {
                scales += node.bound(instance).strideScale();
                readings++;
            }
        }

        /** Works {@link #slid} and {@link #time} out of the frames: the lowest ankle first, then each foot's stretches. */
        void settle() {
            float ground = Float.MAX_VALUE;
            for (float[] f : frames) {
                if (f != null) {
                    ground = Math.min(ground, Math.min(f[1], f[4]));
                }
            }
            slid = 0f;
            time = 0f;
            for (int foot = 0; foot < 2; foot++) {
                int at = foot * 3;
                int start = -1;
                float dx = 0f;
                float dz = 0f;
                float span = 0f;
                for (int k = 0; k <= frames.size(); k++) {
                    boolean down =
                            k < frames.size() && frames.get(k) != null && frames.get(k)[at + 1] < ground + GROUNDED;
                    if (down && start >= 0) {
                        dx += frames.get(k)[6];
                        dz += frames.get(k)[7];
                        span += frames.get(k)[8];
                    } else if (down) {
                        start = k;
                    } else if (start >= 0) {
                        float[] first = frames.get(start);
                        float[] end = frames.get(k - 1);
                        slid += (float) Math.hypot(end[at] - first[at] + dx, end[at + 2] - first[at + 2] + dz);
                        time += span;
                        start = -1;
                        dx = 0f;
                        dz = 0f;
                        span = 0f;
                    }
                }
            }
        }

        float speed() {
            return time > 0f ? slid / time : Float.NaN;
        }

        float meanScale() {
            return readings > 0 ? scales / readings : Float.NaN;
        }

        @Override
        public String toString() {
            return String.format(
                    "a foot on the ground slid %.2f a second over %.2f s on the ground, the body going"
                            + " %.2f; stride scale %.2f over %d frames",
                    speed(), time, bodySpeed, meanScale(), readings);
        }
    }

    /** Watches the hips for {@code ms}, keeping the furthest they are drawn off the body, in {@code state}. */
    private static void hipsFor(ScenarioBuilder g, String label, int ms, String state) {
        g.step(label, ctx -> ctx.put(PRESSED_AT, System.nanoTime()));
        g.timeoutMs(ms + 10_000).waitUntil(label + " :watched", ctx -> {
            Vector3f hips = hips(ctx);
            if (hips != null && state.equals(activeState(ctx))) {
                ctx.put(HIPS, Math.max(ctx.<Float>get(HIPS), (float) Math.hypot(hips.x, hips.z)));
                ctx.put(HIP_READINGS, ctx.<Integer>get(HIP_READINGS) + 1);
            }
            return (System.nanoTime() - ctx.<Long>get(PRESSED_AT)) / 1_000_000L >= ms;
        });
    }

    private static void jump(ScenarioBuilder s) {
        s.group("it jumps two blocks high, its hips held on the way, and lands", g -> {
            g.step("clear the record", ctx -> {
                ctx.put(STATES, new ArrayList<String>());
                ctx.put(GROUND, ctx.mc().player.getY());
                ctx.put(APEX, 0.0);
                ctx.put(HIPS, 0f);
                ctx.put(HIP_READINGS, 0);
            });
            g.step("press space", ctx -> HeldKeys.jump(ctx.mc().player));
            g.timeoutMs(5_000).waitUntil("it takes off", ctx -> !ctx.mc().player.onGround());
            g.step("let go of space", ctx -> release(ctx));
            g.timeoutMs(5_000).waitUntil("and comes down", ctx -> {
                LocalPlayer player = ctx.mc().player;
                reached(ctx, "");
                ctx.put(APEX, Math.max(ctx.<Double>get(APEX), player.getY() - ctx.<Double>get(GROUND)));
                Vector3f hips = hips(ctx);
                if (hips != null) {
                    ctx.put(HIPS, Math.max(ctx.<Float>get(HIPS), hips.y));
                    ctx.put(HIP_READINGS, ctx.<Integer>get(HIP_READINGS) + 1);
                }
                return player.onGround() && player.getY() - ctx.<Double>get(GROUND) < 0.01;
            });
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, SnowSwordExample.IDLE));
            g.check("over two blocks up", ctx -> {
                double apex = ctx.get(APEX);
                ctx.log("the feet rose " + apex);
                return apex > 2.0;
            });
            g.check("its hips never drawn a jump above the body", ctx -> {
                float high = ctx.get(HIPS);
                int readings = ctx.get(HIP_READINGS);
                ctx.log("the hips at most " + high + " over the feet, over " + readings + " frames");
                return readings > 10 && high > 0.3f && high < HIPS_HEIGHT;
            });
            g.check("the take-off, the landing, and standing", ctx -> {
                List<String> seen = moving(ctx);
                return seen.size() >= 3
                        && seen.getFirst().equals(SnowSwordExample.JUMP)
                        && seen.contains(SnowSwordExample.LAND)
                        && seen.getLast().equals(SnowSwordExample.IDLE);
            });
        });
    }

    // ---- the chains ----

    private static void lightChain(ScenarioBuilder s) {
        s.group("the light chain: four taps, each stage taking over where the one before was drawn to hand over", g -> {
            startRecording(g);
            tap(g, "tap", LIGHT);
            watch(g, "the first stage's blade lands", ctx -> inChainWindow(ctx, "Light1"));
            tap(g, "tap during its swing", LIGHT);
            watch(g, "the second's", ctx -> inChainWindow(ctx, "Light2"));
            tap(g, "tap", LIGHT);
            // ⚠️ the third's window opens at its last blade, 1.18, and its committed part ends at 1.33: a tap made
            // once the window is open lands past it and starts the fourth at once, which says nothing of the queue
            tapIntoWindow(g, "tap as the third's last blade lands", LIGHT, "Light3");
            watch(g, "and the fourth", ctx -> position(ctx, "Light4") > 0f);
            g.screenshot("72_snow_light4");
            settle(g);
            g.check(
                    "four stages in order, on both sides",
                    ctx -> started(ctx, List.of("Light1", "Light2", "Light3", "Light4")));
            g.check(
                    "each queued to its stage's hand-over frame",
                    ctx -> handedOver(ctx, "Light2", 0.817f)
                            && handedOver(ctx, "Light3", 0.667f)
                            && handedOver(ctx, "Light4", 1.33f));
            // the combo's own invariant, on both sides: a stage comes in no earlier than the one before's cancel point
            g.check("each came in once the one before had reached its cancel point, on both sides", ctx -> {
                boolean ok = true;
                for (Recorder side : sides(ctx)) {
                    ctx.log(side.side + " played " + side.log);
                    for (int i = 1; i < side.starts.size(); i++) {
                        String before = side.starts.get(i - 1);
                        Float at = side.handovers.get(side.starts.get(i));
                        if (at != null && at < row(before).committedUntil() - early(side)) {
                            ctx.log(side.side + ": " + side.starts.get(i) + " came in at " + at + " of " + before);
                            ok = false;
                        }
                    }
                }
                return ok;
            });
            g.check("and the body kept its facing through all four", SnowSwordScenario::facingHeld);
        });
    }

    private static void heavyChain(ScenarioBuilder s) {
        s.group("the heavy chain: R four times", g -> {
            startRecording(g);
            tap(g, "R", HEAVY);
            watch(g, "the first stage's blade lands", ctx -> inChainWindow(ctx, "Heavy1"));
            tap(g, "R during its swing", HEAVY);
            watch(g, "the second's", ctx -> inChainWindow(ctx, "Heavy2"));
            tap(g, "R", HEAVY);
            watch(g, "the third's", ctx -> inChainWindow(ctx, "Heavy3"));
            tap(g, "R", HEAVY);
            watch(g, "and the fourth", ctx -> position(ctx, "Heavy4") > 0f);
            settle(g);
            g.check(
                    "four stages in order, on both sides",
                    ctx -> started(ctx, List.of("Heavy1", "Heavy2", "Heavy3", "Heavy4")));
            g.check(
                    "each queued to its stage's hand-over frame",
                    ctx -> handedOver(ctx, "Heavy2", 0.783f)
                            && handedOver(ctx, "Heavy3", 0.833f)
                            && handedOver(ctx, "Heavy4", 0.600f));
            g.check("and the body kept its facing through all four", SnowSwordScenario::facingHeld);
        });
    }

    private static void charge(ScenarioBuilder s) {
        s.group("the left button held is the light charge: the wind-up and its release in one", g -> {
            startRecording(g);
            hold(g, "hold", LIGHT);
            watch(g, "it winds up and lets go", ctx -> position(ctx, "Charge") > SnowSwordMoves.CHARGING_LENGTH + 0.5f);
            settle(g);
            g.check("the charge, and nothing else, on both sides", ctx -> started(ctx, List.of("Charge")));
            // the wind-up twists the hips 146° away: lifted, the release swung behind the body
            g.check("and it swung the way the body faced", SnowSwordScenario::facingHeld);
        });
        s.group("R while it winds up is the frost night slash, which cuts it", g -> {
            startRecording(g);
            hold(g, "hold", LIGHT);
            watch(g, "it winds up", ctx -> position(ctx, "Charge") > 0f);
            tap(g, "R", HEAVY);
            watch(g, "the slash", ctx -> position(ctx, "FrostNight") > 0f);
            g.screenshot("73_snow_frost_night");
            settle(g, 15_000);
            g.check(
                    "the charge, then the slash — no heavy stage",
                    ctx -> started(ctx, List.of("Charge", "FrostNight")));
            g.check("which cut it in its wind-up", ctx -> cutBefore(ctx, "FrostNight", SnowSwordMoves.CHARGING_LENGTH));
            g.check("and the body kept its facing", SnowSwordScenario::facingHeld);
        });
    }

    private static void warArts(ScenarioBuilder s) {
        s.group("the war arts: the back side button three times", g -> {
            startRecording(g);
            tap(g, "tap", SKILL);
            watch(g, "the first's blade lands", ctx -> inChainWindow(ctx, "Skill1"));
            tap(g, "tap", SKILL);
            watch(g, "the second's", ctx -> inChainWindow(ctx, "Skill2"));
            tap(g, "tap", SKILL);
            watch(g, "the third", ctx -> position(ctx, "Skill3") > 0f);
            settle(g, 15_000);
            g.check("s1, s2, s3 on both sides", ctx -> started(ctx, List.of("Skill1", "Skill2", "Skill3")));
            g.check("s3 from s2's hand-over frame", ctx -> handedOver(ctx, "Skill3", 1.00f));
            g.check("and the body kept its facing through all three", SnowSwordScenario::facingHeld);
        });
        s.group("the special: the side button held — and it leaves hot blood", g -> {
            startRecording(g);
            hold(g, "hold", SKILL);
            watch(g, "the special plays", ctx -> position(ctx, "Special") > 0.5f);
            g.timeoutMs(5_000)
                    .waitUntilServer("hot blood on the server", sc -> serverHas(sc, SnowSwordMoves.HOT_BLOOD));
            g.timeoutMs(5_000).waitUntil("and on its client", ctx -> hasTag(ctx, SnowSwordMoves.HOT_BLOOD));
            g.screenshot("74_snow_special");
            settle(g, 15_000);
            g.check("the special, and nothing else", ctx -> started(ctx, List.of("Special")));
            g.check("and the body kept its facing", SnowSwordScenario::facingHeld);
        });
        s.group("hot-blooded, the third war art is the forked one", g -> {
            startRecording(g);
            tap(g, "tap", SKILL);
            watch(g, "the first's blade lands", ctx -> inChainWindow(ctx, "Skill1"));
            tap(g, "tap", SKILL);
            watch(g, "the second's", ctx -> inChainWindow(ctx, "Skill2"));
            tap(g, "tap", SKILL);
            watch(g, "the forked third", ctx -> position(ctx, "Skill3S") > 0f);
            g.screenshot("75_snow_s3s");
            settle(g, 15_000);
            g.check("s1, s2, s3s on both sides", ctx -> started(ctx, List.of("Skill1", "Skill2", "Skill3S")));
            g.check("s3s after s2's hand-over frame", ctx -> waitedFor(ctx, "Skill3S", 1.00f));
            g.check("still hot-blooded", ctx -> hasTag(ctx, SnowSwordMoves.HOT_BLOOD));
            g.check("and the body kept its facing through all three", SnowSwordScenario::facingHeld);
        });
    }

    // ---- steering ----

    private static final String FACING_BEFORE = "es.snow.facing_before";

    /**
     * ⭐ <b>The camera and a movement key steer a move</b>, as they steer the queen's (user report, 2026-10-02:
     * "light a或者放技能的时候不能够通过w + 鼠标移动 + turn 来调整montage播放时的朝向了" — the mover had
     * {@code allowTurnDuringRootMotion} off). ⚠️ Both, as hers: the body faces the camera only while it is asked to move.
     * ⚠️ W only for 0.4 s, inside each move's committed part — held past it, it walks out of the move, and a body that
     * has walked out turns with the camera anyway, which would prove nothing.
     */
    private static void steering(ScenarioBuilder s) {
        steered(s, "a light swing turns with the camera", LIGHT, "Light1", false);
        steered(s, "and so does a war art", SKILL, "Skill1", false);
        // ⚠️ W at the press is no direction to aim along (SnowSwordMoves.AIM_AHEAD_CONE): an aimed play would lock the
        // turning, and this is the key the steering is done with
        steered(s, "and one pressed with W held", SKILL, "Skill1", true);
    }

    private static void steered(ScenarioBuilder s, String title, KeySpec key, String move, boolean forwardFirst) {
        s.group(title, g -> {
            startRecording(g);
            if (forwardFirst) {
                g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
                g.settleMs(AIM_KEY_AHEAD_MS).step("and go on", ctx -> {});
            }
            tap(g, "tap", key);
            watch(g, move + " plays", ctx -> position(ctx, move) > 0.3f);
            g.step("note the facing, turn the camera a quarter and hold W", ctx -> {
                ctx.put(FACING_BEFORE, facings(ctx));
                ctx.mc().player.setYRot(ctx.mc().player.getYRot() + 90f);
                HeldKeys.forward(ctx.mc().player);
            });
            g.settleMs(400).step("let go", ctx -> {
                ctx.put(FACING_BEFORE + ".at", position(ctx, move));
                release(ctx);
            });
            g.check("it turned, on both sides, while the move went on", ctx -> {
                float[] before = ctx.get(FACING_BEFORE);
                float[] after = facings(ctx);
                float at = ctx.get(FACING_BEFORE + ".at");
                boolean ok = at > 0.3f;
                for (int side = 0; side < 2; side++) {
                    float turned = Math.abs(net.minecraft.util.Mth.wrapDegrees(after[side] - before[side]));
                    ctx.log((side == 0 ? "client" : "server") + " turned " + turned + "° under " + move
                            + ", still playing at " + at);
                    ok &= turned > 20f;
                }
                return ok;
            });
            // the camera stays turned: a step forward once the move is over faces the body to it for what follows
            settle(g, 15_000);
            g.step("a step forward", ctx -> HeldKeys.forward(ctx.mc().player));
            g.settleMs(400).step("let go", ctx -> release(ctx));
            settle(g);
        });
    }

    /** The body's facing on this client and on the server, in that order. */
    private static float[] facings(TestContext ctx) {
        var player = ctx.mc().player;
        var server = ctx.mc().getSingleplayerServer();
        Entity serverPlayer =
                server == null || player == null ? null : server.getPlayerList().getPlayer(player.getUUID());
        MovementComponent serverMover = serverPlayer == null ? null : ESEntityRuntime.drivingMover(serverPlayer);
        return new float[] {bodyYaw(), serverMover == null ? Float.NaN : serverMover.yaw()};
    }

    // ---- the blade ----

    private static void blows(ScenarioBuilder s) {
        s.group("its first light swing takes a blow's worth of health off a pig", g -> {
            startRecording(g);
            g.server("put a pig where the blade comes down", sc -> {
                net.minecraft.server.level.ServerPlayer player = sc.player();
                MovementComponent mover = ESEntityRuntime.drivingMover(player);
                float yaw = mover == null ? player.getYRot() : mover.yaw();
                double radians = Math.toRadians(yaw);
                var pig = net.minecraft.world.entity.EntityType.PIG.create(sc.level());
                if (pig == null) {
                    throw new IllegalStateException("no pig");
                }
                pig.goalSelector.removeAllGoals(goal -> true);
                pig.moveTo(
                        player.getX() - Math.sin(radians) * PIG_AHEAD,
                        player.getY(),
                        player.getZ() + Math.cos(radians) * PIG_AHEAD,
                        yaw + 180f,
                        0f);
                sc.level().addFreshEntity(pig);
                sc.put(PIG, pig.getId());
                sc.put(PIG_HEALTH, pig.getHealth());
            });
            g.timeoutMs(10_000).waitUntil("the pig reaches this client", ctx -> pig(ctx) != null);
            tap(g, "tap", LIGHT);
            watch(g, "the first stage swings", ctx -> position(ctx, "Light1") > 0.5f);
            g.timeoutMs(10_000).waitUntil("it lost a light blow's health where everybody can see it", ctx -> {
                var pig = pig(ctx);
                if (pig == null) {
                    return false;
                }
                float lost = ctx.<Float>get(PIG_HEALTH) - pig.getHealth();
                ctx.log("pig lost " + lost);
                return Math.abs(lost - SnowSwordMoves.LIGHT_DAMAGE) < 0.01f;
            });
            settle(g);
            g.server("take the pig away", sc -> {
                var pig = sc.level().getEntity(sc.<Integer>get(PIG));
                if (pig != null) {
                    pig.discard();
                }
            });
        });
    }

    // ---- a crate: a rigid body of the level's physics (doc 56 §19) ----

    private static final String CRATE = "es.snow.crate";
    private static final String CRATE_FROM = "es.snow.crate_from";

    /**
     * ⭐ <b>Its first light swing pushes a crate it strikes</b> — the hit is only a hit, and the sword's own Shove script
     * pushes the crate away from the blade ({@code SnowSwordExample.shoveScript}, doc 56 §19.4 #1). A crate of the level's
     * physics, synced, so its client sees it go too.
     */
    private static void crates(ScenarioBuilder s) {
        s.group("its first light swing pushes a crate it strikes", g -> {
            startRecording(g);
            g.server("put a crate where the blade comes down", sc -> {
                net.minecraft.server.level.ServerPlayer player = sc.player();
                MovementComponent mover = ESEntityRuntime.drivingMover(player);
                double radians = Math.toRadians(mover == null ? player.getYRot() : mover.yaw());
                var physics = com.lowdragmc.minebox3d.mc.LevelPhysics.of(sc.level());
                var crate = physics.createBody(new com.lowdragmc.minebox3d.physics.BodyDef()
                        .type(com.lowdragmc.minebox3d.physics.BodyType.DYNAMIC)
                        .position(
                                player.getX() - Math.sin(radians) * PIG_AHEAD,
                                player.getY() + 0.5,
                                player.getZ() + Math.cos(radians) * PIG_AHEAD)
                        .name("es_test:crate"));
                crate.createShape(
                        new com.lowdragmc.minebox3d.physics.ShapeDef().density(200),
                        com.lowdragmc.minebox3d.physics.Geometry.Box.of(0.5f, 0.5f, 0.5f));
                com.lowdragmc.minebox3d.mc.LevelBodies.setSynced(crate, true);
                // only the Shove moves it: a body walking into it would push it off as well
                com.lowdragmc.minebox3d.mc.LevelBodies.setPushedByEntities(crate, false);
                sc.put(CRATE, crate);
            });
            g.settleMs(1000).server("where it rests", sc -> {
                var crate = sc.<com.lowdragmc.minebox3d.physics.Body>get(CRATE);
                sc.put(CRATE_FROM, crate.position(new org.joml.Vector3d()));
            });
            tap(g, "tap", LIGHT);
            watch(g, "the first stage swings", ctx -> position(ctx, "Light1") > 0.5f);
            g.timeoutMs(10_000).waitUntil("the crate is pushed off, away from the body", ctx -> {
                var server = ctx.mc().getSingleplayerServer();
                var crate = ctx.<com.lowdragmc.minebox3d.physics.Body>get(CRATE);
                var player = ctx.mc().player;
                if (server == null || player == null || !crate.isValid()) {
                    return false;
                }
                org.joml.Vector3d from = ctx.get(CRATE_FROM);
                org.joml.Vector3d now = server.submit(() -> crate.position(new org.joml.Vector3d()))
                        .join();
                double away = Math.hypot(now.x - player.getX(), now.z - player.getZ())
                        - Math.hypot(from.x - player.getX(), from.z - player.getZ());
                ctx.log("the crate went " + String.format("%.2f", away) + " further off");
                return away > 0.3;
            });
            g.screenshot("73_snow_crate_pushed");
            settle(g);
        });
        s.teardownServer("the crate away", sc -> {
            Object crate = sc.get(CRATE);
            if (crate instanceof com.lowdragmc.minebox3d.physics.Body body && body.isValid()) {
                body.destroy();
            }
        });
    }

    // ---- aiming: Motion Warping toward what is near where the move would land ----

    private static final String AIM_PIGS = "es.snow.aim.pigs";
    private static final String AIM_FROM = "es.snow.aim.from";
    /** How long a movement key is held before a move is pressed. */
    private static final int AIM_KEY_AHEAD_MS = 150;

    /**
     * ⭐ <b>A move bends its travel toward what is near where it would land</b> (user's words, 2026-10-03: "平A和技能的攻击
     * 加一下root wraping，能自动锁定贴近一定范围内的目标…那个按一下侧键，然后月牙形飞过去攻击的技能…以本来要飞到的目的地为原点附近范围内
     * 的做root wraping，最好还能有direction的支持"). Read on both sides as the move's blade is done: facing the pig, and
     * stopped short of it.
     */
    private static void aiming(ScenarioBuilder s) {
        // a light swing steps half a block: a pig off to the side, three blocks out, is near where it lands
        aimed(
                s,
                "a light swing turns to a pig off to the side and closes on it",
                LIGHT,
                "Light1",
                0.5f,
                new double[][] {{2.4, 1.6}},
                0,
                null,
                2.2);
        // ⚠️ one nearer than the stop: faced, not turned from — the stopped-short point is behind the body — and struck
        // where the body stands, not backed away from (SnowSwordMoves.AIM_FACE)
        aimed(
                s,
                "a pig already in reach is turned to, not backed away from",
                LIGHT,
                "Light1",
                0.5f,
                new double[][] {{0.9, 0.6}},
                0,
                null,
                1.25);
        // the side button's war art flies six blocks: a pig near there is the one; one at the body's feet is not
        aimed(
                s,
                "the side button's dash lands at a pig near where it would fly, not at one at its feet",
                SKILL,
                "Skill1",
                0.85f,
                new double[][] {{5.0, 1.8}, {1.6, 0.0}},
                0,
                null,
                2.2);
        // the key decides which way it looks: the same two pigs, one ahead and one to the right, at the dash's reach
        aimed(
                s,
                "with D held, the dash looks right and lands at the pig there",
                SKILL,
                "Skill1",
                0.85f,
                new double[][] {{6.0, 0.0}, {0.0, 6.0}},
                1,
                HeldKeys::right,
                2.2);
        aimed(
                s,
                "and with nothing held, at the one ahead",
                SKILL,
                "Skill1",
                0.85f,
                new double[][] {{6.0, 0.0}, {0.0, 6.0}},
                0,
                null,
                2.2);
        // and with nothing there, the key is still the way it goes
        s.group("with A held and nothing near, the dash goes left", g -> {
            startRecording(g);
            g.step("note where it stands, and hold A", ctx -> {
                ctx.put(
                        AIM_FROM,
                        new double[] {ctx.mc().player.getX(), ctx.mc().player.getZ(), bodyYaw()});
                HeldKeys.left(ctx.mc().player);
            });
            // ⚠️ the key a moment ahead of the press, as a player's comes: the press reads the key the body is already
            // walking with (the server's copy no longer aims — it takes this client's pick, doc 54 §10)
            g.settleMs(AIM_KEY_AHEAD_MS).step("tap the side button", ctx -> ClientKeys.hold(SKILL, 1f));
            g.settleMs(100).step("let go of everything", ctx -> release(ctx));
            watch(g, "the dash is through", ctx -> position(ctx, "Skill1") > 0.85f);
            g.check(
                    "it went left, the way the key asked, and faces that way",
                    ctx -> wentLeft(
                            ctx.get(AIM_FROM),
                            ctx.mc().player.getX(),
                            ctx.mc().player.getZ(),
                            bodyYaw(),
                            ctx,
                            "client"));
            g.checkServer("and on the server", sc -> {
                MovementComponent mover = ESEntityRuntime.drivingMover(sc.player());
                return mover != null
                        && wentLeft(
                                sc.get(AIM_FROM),
                                sc.player().getX(),
                                sc.player().getZ(),
                                mover.yaw(),
                                null,
                                "server");
            });
            settle(g, 15_000);
            g.step("a step forward", ctx -> HeldKeys.forward(ctx.mc().player));
            g.settleMs(400).step("let go", ctx -> release(ctx));
            settle(g);
        });
    }

    /**
     * Pigs at {@code (ahead, right)} of the body, the move pressed (with {@code key} held, when there is one), and read
     * once the move's blade is done: it faces pig {@code expected}, and stands short of it — no further than
     * {@code farthest}.
     */
    private static void aimed(
            ScenarioBuilder s,
            String title,
            KeySpec press,
            String move,
            float doneBy,
            double[][] pigs,
            int expected,
            @Nullable java.util.function.Consumer<LocalPlayer> key,
            double farthest) {
        s.group(title, g -> {
            startRecording(g);
            g.server("put the pigs down", sc -> {
                // ⚠️ a group that failed before it took its pigs away left them: every move aims now, and would aim
                // at those
                pigsAway(sc);
                net.minecraft.server.level.ServerPlayer player = sc.player();
                MovementComponent mover = ESEntityRuntime.drivingMover(player);
                double radians = Math.toRadians(mover == null ? player.getYRot() : mover.yaw());
                List<Integer> ids = new ArrayList<>();
                for (double[] at : pigs) {
                    var pig = net.minecraft.world.entity.EntityType.PIG.create(sc.level());
                    if (pig == null) {
                        throw new IllegalStateException("no pig");
                    }
                    pig.goalSelector.removeAllGoals(goal -> true);
                    // ⚠️ invulnerable: a blow that lands throws it, and a thrown pig reads as one the move missed
                    pig.setInvulnerable(true);
                    double x = player.getX() - Math.sin(radians) * at[0] - Math.cos(radians) * at[1];
                    double z = player.getZ() + Math.cos(radians) * at[0] - Math.sin(radians) * at[1];
                    pig.moveTo(x, player.getY(), z, 0f, 0f);
                    sc.level().addFreshEntity(pig);
                    ids.add(pig.getId());
                }
                sc.put(AIM_PIGS, ids);
            });
            g.timeoutMs(10_000).waitUntil("the pigs reach this client", ctx -> {
                List<Integer> ids = ctx.get(AIM_PIGS);
                return ids != null && ids.stream().allMatch(id -> ctx.mc().level.getEntity(id) != null);
            });
            if (key != null) {
                // ⚠️ a moment ahead of the press, as a player's comes (the server's copy takes this client's pick)
                g.step("hold the key", ctx -> key.accept(ctx.mc().player));
                g.settleMs(AIM_KEY_AHEAD_MS).step("and press", ctx -> ClientKeys.hold(press, 1f));
            } else {
                g.step("press", ctx -> ClientKeys.hold(press, 1f));
            }
            // everything let go: a key held past the move's committed part walks out of it, and the body turns with the
            // camera again — Skill1's is over 0.07 s after its blade
            g.settleMs(100).step("let go of everything", ctx -> release(ctx));
            watch(g, move + "'s blade is done", ctx -> position(ctx, move) > doneBy);
            g.check("facing the pig, and stopped short of it, on this client", ctx -> {
                int id = ctx.<List<Integer>>get(AIM_PIGS).get(expected);
                Entity pig = ctx.mc().level.getEntity(id);
                return pig != null
                        && aimedAt(
                                ctx,
                                ctx.mc().player.getX(),
                                ctx.mc().player.getZ(),
                                bodyYaw(),
                                pig.getX(),
                                pig.getZ(),
                                farthest,
                                "client");
            });
            g.checkServer("and on the server", sc -> {
                int id = sc.<List<Integer>>get(AIM_PIGS).get(expected);
                Entity pig = sc.level().getEntity(id);
                MovementComponent mover = ESEntityRuntime.drivingMover(sc.player());
                return pig != null
                        && mover != null
                        && aimedAt(
                                null,
                                sc.player().getX(),
                                sc.player().getZ(),
                                mover.yaw(),
                                pig.getX(),
                                pig.getZ(),
                                farthest,
                                "server");
            });
            settle(g, 15_000);
            g.server("take the pigs away", SnowSwordScenario::pigsAway);
            // facing the camera again for what follows
            g.step("a step forward", ctx -> HeldKeys.forward(ctx.mc().player));
            g.settleMs(400).step("let go", ctx -> release(ctx));
            settle(g);
        });
    }

    /**
     * Whether a body that stood at {@code from} ({@code x, z, yaw}) and is now at {@code (x, z)} facing {@code yaw} went
     * more than three blocks to its left, more left than ahead or back, and faces left within 20°.
     */
    private static boolean wentLeft(
            double[] from, double x, double z, float yaw, @Nullable TestContext ctx, String side) {
        double radians = Math.toRadians(from[2]);
        double dx = x - from[0];
        double dz = z - from[1];
        // the body's own right is (−cos, −sin); left is the opposite, a yaw 90° less
        double left = dx * Math.cos(radians) + dz * Math.sin(radians);
        double ahead = -dx * Math.sin(radians) + dz * Math.cos(radians);
        float off = Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - ((float) from[2] - 90f)));
        String line = String.format("%s: went %.2f left and %.2f ahead, facing %.1f° off left", side, left, ahead, off);
        if (ctx != null) {
            ctx.log(line);
        } else {
            com.lowdragmc.entitystudio.EntityStudio.LOGGER.info("[es_snow_sword] {}", line);
        }
        return left > 3.0 && Math.abs(ahead) < left && off < 20f;
    }

    /** The pigs an aiming group put down, if any are still there. */
    private static void pigsAway(ServerContext sc) {
        List<Integer> ids = sc.get(AIM_PIGS);
        if (ids == null) {
            return;
        }
        for (int id : ids) {
            Entity pig = sc.level().getEntity(id);
            if (pig != null) {
                pig.discard();
            }
        }
        sc.put(AIM_PIGS, List.<Integer>of());
    }

    /** Whether a body at {@code (x, z)} facing {@code yaw} faces the pig within 20° and stands 0.8–{@code farthest} from it. */
    private static boolean aimedAt(
            @Nullable TestContext ctx,
            double x,
            double z,
            float yaw,
            double pigX,
            double pigZ,
            double farthest,
            String side) {
        double dx = pigX - x;
        double dz = pigZ - z;
        double distance = Math.hypot(dx, dz);
        float toward = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float off = Math.abs(net.minecraft.util.Mth.wrapDegrees(toward - yaw));
        String line = String.format("%s: %.2f from the pig, facing %.1f° off it", side, distance, off);
        if (ctx != null) {
            ctx.log(line);
        } else {
            com.lowdragmc.entitystudio.EntityStudio.LOGGER.info("[es_snow_sword] {}", line);
        }
        return off < 20f && distance > 0.8 && distance < farthest;
    }

    // ---- the side button's blows, where they land ----

    private static final String PROBE = "es.snow.probe";
    private static final String REPORTS = "es.snow.reports";
    private static final String STOPPED_DRAWING_AT = "es.snow.stopped_drawing_at";

    /**
     * ⭐ <b>A war art's blow lands on what it flew at</b> (user report, 2026-10-03: "后侧键发动的攻击老是打不到人，即便我把
     * 武器的collider弄大了也一样"). Every tick of the server's swing written down — where the montage is, the body, the
     * blade, how far the blade is from the pig's box, whether a window is open — and every frame of this client's, so a
     * miss says which of them was where.
     */
    private static void sideBlows(ScenarioBuilder s) {
        // ⚠️ a man, not a pig: as tall as the one who swings, which is who these blows are drawn against — a pig is
        // half the height and half again as wide, and is met by a blade that would pass a man by
        var man = net.minecraft.world.entity.EntityType.VILLAGER;
        blowLands(s, "the war art's blow lands on someone where it flies", SKILL, "Skill1", man, 6.0, 0.0, false);
        blowLands(s, "and on someone half way there", SKILL, "Skill1", man, 3.0, 0.0, false);
        // ⏳ not one past where it would land (8.5): the dash stretched that far is fast enough at the contact that the
        // server's animation running a tick or two ahead of its body (Unreal ties the two — doc 32 §9.3) misses it one
        // run in two
        blowLands(s, "and on someone off to the side of it", SKILL, "Skill1", man, 5.5, 2.0, false);
        blowLands(s, "the special's blow lands on someone in front", SKILL, "Special", man, 2.0, 0.0, true);
        blowLands(s, "a light swing's on someone two blocks off", LIGHT, "Light1", man, 2.0, 0.5, false);
        blowLands(s, "a heavy one's too", HEAVY, "Heavy1", man, 2.5, -0.5, false);
        // ⭐ first person: the body is not drawn, so not posed — nothing is reported, and the server's own sweep lands
        // the blow as it did before reports (doc 32 §10.5)
        blowLands(
                s,
                "in first person the war art's blow lands by the server's own sweep, nothing reported",
                SKILL,
                "Skill1",
                man,
                3.0,
                0.0,
                false,
                true);
        // ⭐ two war arts chained at one man: s1's blow, then both of s2's — s2 dashes on 2.6 blocks after its first,
        // and a warp window for each blow keeps him in reach of the second (SnowSwordMoves.Contact)
        s.group("the first two war arts chained at someone: all three blows land", g -> {
            startRecording(g);
            putDown(g, man, 6.0, 0.0);
            g.timeoutMs(10_000).waitUntil("nothing is playing", SnowSwordScenario::nothingPlaying);
            tap(g, "tap", SKILL);
            watch(g, "the first's blade lands", ctx -> inChainWindow(ctx, "Skill1"));
            tap(g, "tap again", SKILL);
            watch(g, "the second's blows are done", ctx -> position(ctx, "Skill2") > 0.95f, 15_000);
            g.settleMs(500).checkServer("three blows' worth off him", sc -> {
                var target =
                        sc.level().getEntity(sc.<List<Integer>>get(AIM_PIGS).getFirst());
                float lost = target instanceof net.minecraft.world.entity.LivingEntity living
                        ? 200f - living.getHealth()
                        : -1f;
                com.lowdragmc.entitystudio.EntityStudio.LOGGER.info(
                        "[es_snow_sword] Skill1 then Skill2: lost {}", lost);
                return Math.abs(lost - 3 * SnowSwordMoves.SKILL_DAMAGE) < 0.01f;
            });
            settle(g, 15_000);
            g.server("take him away", SnowSwordScenario::pigsAway);
            g.step("a step forward", ctx -> HeldKeys.forward(ctx.mc().player));
            g.settleMs(400).step("let go", ctx -> release(ctx));
            settle(g);
        });
    }

    /** A still, two-hundred-health {@code kind} at {@code (ahead, right)} of the body, on both sides. */
    private static void putDown(
            ScenarioBuilder g,
            net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob> kind,
            double ahead,
            double right) {
        g.server("put him down", sc -> {
            pigsAway(sc);
            net.minecraft.server.level.ServerPlayer player = sc.player();
            MovementComponent mover = ESEntityRuntime.drivingMover(player);
            double radians = Math.toRadians(mover == null ? player.getYRot() : mover.yaw());
            var target = kind.create(sc.level());
            if (target == null) {
                throw new IllegalStateException("no " + kind);
            }
            target.setNoAi(true);
            var health = target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
            if (health != null) {
                health.setBaseValue(200);
            }
            target.setHealth(200f);
            target.moveTo(
                    player.getX() - Math.sin(radians) * ahead - Math.cos(radians) * right,
                    player.getY(),
                    player.getZ() + Math.cos(radians) * ahead - Math.sin(radians) * right,
                    0f,
                    0f);
            sc.level().addFreshEntity(target);
            sc.put(AIM_PIGS, List.of(target.getId()));
        });
        g.timeoutMs(10_000).waitUntil("he reaches this client", ctx -> {
            List<Integer> ids = ctx.get(AIM_PIGS);
            return ids != null && !ids.isEmpty() && ctx.mc().level.getEntity(ids.getFirst()) != null;
        });
    }

    private static void blowLands(
            ScenarioBuilder s,
            String title,
            KeySpec press,
            String move,
            net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob> kind,
            double ahead,
            double right,
            boolean hold) {
        blowLands(s, title, press, move, kind, ahead, right, hold, false);
    }

    /**
     * @param firstPerson swung from first person, where nothing draws the body and so nothing poses it: this client
     *                    reports nothing (its blade is where the last drawn frame left it), and the blow lands by the
     *                    server's own sweep, as every blow did before reports (doc 32 §10.5)
     */
    private static void blowLands(
            ScenarioBuilder s,
            String title,
            KeySpec press,
            String move,
            net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob> kind,
            double ahead,
            double right,
            boolean hold,
            boolean firstPerson) {
        SnowSwordMoves.Move played = SnowSwordMoves.MOVES.stream()
                .filter(m -> m.name().equals(move))
                .findFirst()
                .orElseThrow();
        float doneBy = played.lastBlowEnd() + 0.15f;
        s.group(title, g -> {
            startRecording(g);
            g.server("put the target there, and write down every tick", sc -> {
                pigsAway(sc);
                stopProbe(sc);
                stopReports(sc);
                net.minecraft.server.level.ServerPlayer player = sc.player();
                net.minecraft.server.level.ServerLevel level = sc.level();
                MovementComponent mover = ESEntityRuntime.drivingMover(player);
                double radians = Math.toRadians(mover == null ? player.getYRot() : mover.yaw());
                var target = kind.create(level);
                if (target == null) {
                    throw new IllegalStateException("no " + kind);
                }
                // ⚠️ still: a target that wanders or is knocked away reads as a blow that missed
                target.setNoAi(true);
                var health = target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
                if (health != null) {
                    health.setBaseValue(200);
                }
                target.setHealth(200f);
                double x = player.getX() - Math.sin(radians) * ahead - Math.cos(radians) * right;
                double z = player.getZ() + Math.cos(radians) * ahead - Math.sin(radians) * right;
                target.moveTo(x, player.getY(), z, 0f, 0f);
                level.addFreshEntity(target);
                int id = target.getId();
                sc.put(AIM_PIGS, List.of(id));
                List<String> rows = new CopyOnWriteArrayList<>();
                int[] tick = {0};
                java.util.function.Consumer<net.neoforged.neoforge.event.tick.ServerTickEvent.Post> watcher = e -> {
                    tick[0]++;
                    String row =
                            probeRow(player, EsUiTest.blueprintOf(player), level.getEntity(id), move, "t" + tick[0]);
                    if (row != null) {
                        rows.add(row);
                    }
                };
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                        net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, watcher);
                sc.put(PROBE, watcher);
                sc.put(PROBE + ".rows", rows);
                // ⭐ and every hit this client's blade reported on him that the server bore out (doc 32 §10)
                List<Boolean> reported = new CopyOnWriteArrayList<>();
                java.util.function.Consumer<com.lowdragmc.entitystudio.runtime.combat.AttackReportEvent> heard = e -> {
                    if (e.hit().attacker() == player
                            && e.hit().target() != null
                            && e.hit().target().getId() == id) {
                        reported.add(e.hit().firstHitOnTarget());
                    }
                };
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(heard);
                sc.put(REPORTS, heard);
                sc.put(REPORTS + ".heard", reported);
            });
            g.timeoutMs(10_000).waitUntil("the target reaches this client", ctx -> {
                List<Integer> ids = ctx.get(AIM_PIGS);
                return ids != null && !ids.isEmpty() && ctx.mc().level.getEntity(ids.getFirst()) != null;
            });
            g.step("write down every frame here too", ctx -> ctx.put(PROBE + ".client", new ArrayList<String>()));
            // ⚠️ nothing still playing: a move blending out of the group before would take the press, or refuse it
            g.timeoutMs(10_000).waitUntil("nothing is playing", SnowSwordScenario::nothingPlaying);
            if (hold) {
                hold(g, "hold", press);
            } else {
                tap(g, "tap", press);
            }
            if (firstPerson) {
                // ⚠️ pressed behind the shoulder and turned to first person as it starts: the blade's keys are a
                // third-person context (SnowSwordInput.controls), so a press made in first person reaches nothing
                g.step("first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
                g.timeoutMs(5_000).waitUntil("nothing draws the body any more", ctx -> {
                    var runtime = ESEntityRuntime.of(ctx.mc().player);
                    if (runtime == null || runtime.drawnRecently()) {
                        return false;
                    }
                    ctx.put(STOPPED_DRAWING_AT, position(ctx, move));
                    return true;
                });
                g.check("before the blade's window opens — so it is swung unposed", ctx -> {
                    float at = ctx.<Float>get(STOPPED_DRAWING_AT);
                    ctx.log("no longer drawn at " + at + "; the first blow from "
                            + played.blows().getFirst().from());
                    return at >= 0f && at < played.blows().getFirst().from();
                });
            }
            watch(g, move + "'s blows are done", ctx -> {
                Entity pig = ctx.mc()
                        .level
                        .getEntity(ctx.<List<Integer>>get(AIM_PIGS).getFirst());
                String row = probeRow(
                        ctx.mc().player,
                        blueprint(ctx),
                        pig,
                        move,
                        String.format("f%.3f", System.nanoTime() / 1e9 % 1000));
                if (row != null) {
                    ctx.<List<String>>get(PROBE + ".client").add(row);
                }
                return position(ctx, move) > doneBy;
            });
            g.settleMs(500).checkServer("the target took the blow", sc -> {
                List<String> rows = sc.get(PROBE + ".rows");
                stopProbe(sc);
                var target =
                        sc.level().getEntity(sc.<List<Integer>>get(AIM_PIGS).getFirst());
                float lost = target instanceof net.minecraft.world.entity.LivingEntity living
                        ? 200f - living.getHealth()
                        : -1f;
                com.lowdragmc.entitystudio.EntityStudio.LOGGER.info(
                        "[es_snow_sword] {} on {} at ({}, {}): lost {}",
                        move,
                        kind.toShortString(),
                        ahead,
                        right,
                        lost);
                // what the server's swing was, tick by tick, for a blow that missed: where the blade and the body were
                if (lost <= 0f) {
                    for (String row : rows) {
                        com.lowdragmc.entitystudio.EntityStudio.LOGGER.info("[es_snow_sword] server {}", row);
                    }
                }
                return lost > 0f;
            });
            // ⭐⭐ What this client saw land went up and was borne out (doc 32 §10) — the report of the blow is heard
            // whether or not the server's own sweep struck him first; and the two together are still one blow each,
            // never a blow and its report
            g.checkServer(
                    firstPerson
                            ? "in first person this client reported nothing, and the server's own sweep landed it once"
                            : "this client reported the blow, the server bore it out, and it landed once",
                    sc -> {
                        List<Boolean> heard = sc.get(REPORTS + ".heard");
                        stopReports(sc);
                        var target = sc.level()
                                .getEntity(sc.<List<Integer>>get(AIM_PIGS).getFirst());
                        float lost = target instanceof net.minecraft.world.entity.LivingEntity living
                                ? 200f - living.getHealth()
                                : -1f;
                        float most = played.blows().size() * played.damage();
                        com.lowdragmc.entitystudio.EntityStudio.LOGGER.info(
                                "[es_snow_sword] {}{}: {} report(s) borne out (first on him: {}), lost {} of at most {}",
                                move,
                                firstPerson ? " in first person" : "",
                                heard.size(),
                                heard,
                                lost,
                                most);
                        return (firstPerson ? heard.isEmpty() : !heard.isEmpty()) && lost <= most + 0.01f;
                    });
            if (firstPerson) {
                g.step("back behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
            }
            // ⭐ what it struck wears a bar with its health over its head, here too (user's ask, 2026-10-03: "给被攻击的对象
            // 挂上生命值的 worldui和ares witehred一样")
            g.timeoutMs(5_000).waitUntil("a health bar hangs over the struck one's head, here too", ctx -> {
                Entity target = ctx.mc()
                        .level
                        .getEntity(ctx.<List<Integer>>get(AIM_PIGS).getFirst());
                var bar = target == null
                        ? null
                        : ESEntityRuntime.instance(
                                target, com.lowdragmc.entitystudio.gui.editor.example.TargetHealthBars.MOUNT);
                var ui = bar == null
                        ? null
                        : bar.root().getComponent(com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent.class);
                if (ui == null) {
                    return false;
                }
                float over = bar.root().transform().localPosition().y();
                float head = target.getType().getDimensions().height();
                ctx.log("the bar " + over + " up, the one struck " + head + " tall");
                return ui.isActive()
                        && Math.abs(over
                                        - head
                                        - com.lowdragmc.entitystudio.gui.editor.example.TargetHealthBars.CLEARANCE)
                                < 1e-3f;
            });
            g.check("(this client's frames while a window was open)", ctx -> {
                for (String row : ctx.<List<String>>get(PROBE + ".client")) {
                    if (row.contains(" open 1 ")) {
                        ctx.log(row);
                    }
                }
                return true;
            });
            settle(g, 15_000);
            g.server("take the target away", SnowSwordScenario::pigsAway);
            g.step("a step forward", ctx -> HeldKeys.forward(ctx.mc().player));
            g.settleMs(400).step("let go", ctx -> release(ctx));
            settle(g);
        });
    }

    /** Stops listening for reports, if a group still is. */
    private static void stopReports(ServerContext sc) {
        Object heard = sc.get(REPORTS);
        if (heard instanceof java.util.function.Consumer<?>) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(heard);
            sc.put(REPORTS, "stopped");
        }
    }

    /** Stops writing down the server's ticks, if a group still is. */
    private static void stopProbe(ServerContext sc) {
        Object watcher = sc.get(PROBE);
        if (watcher instanceof java.util.function.Consumer<?>) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(watcher);
            sc.put(PROBE, "stopped");
        }
    }

    /**
     * One line of where things are while {@code move} plays on {@code body}: the montage's position, the body, the
     * blade's middle and how far the blade (its long axis, less its thickness) is from the pig's box, how many
     * attack windows the body has open, and the pig's health. Null while the move is not playing.
     */
    @Nullable
    private static String probeRow(
            Entity body,
            @Nullable AnimationBlueprintComponent blueprint,
            @Nullable Entity pig,
            String move,
            String when) {
        if (blueprint == null) {
            return null;
        }
        MontageInstance playing = null;
        for (MontageInstance instance : blueprint.montages().instances()) {
            if ((SnowSwordExample.PREFIX + move).equals(instance.montage().name()) && instance.isActive()) {
                playing = instance;
            }
        }
        if (playing == null) {
            return null;
        }
        var blade = blueprint.owner().root().findByName(SnowSwordExample.WEAPON_COLLIDER);
        var collider = blade == null
                ? null
                : blade.getComponent(com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.class);
        String bladeText = "no blade";
        double gap = Double.NaN;
        if (collider != null && collider.isInWorld()) {
            org.joml.Vector3d middle = collider.worldPositionAbsolute(new org.joml.Vector3d());
            com.lowdragmc.entitystudio.core.collision.EsShape shape =
                    collider.worldShape(new com.lowdragmc.entitystudio.core.collision.EsShape());
            boolean cuboid = shape.kind == com.lowdragmc.entitystudio.core.collision.EsShape.Kind.BOX;
            float length = cuboid ? shape.halfExtents.z : shape.halfHeight;
            Vector3f half = (cuboid ? new Vector3f(0f, 0f, length) : new Vector3f(0f, length, 0f))
                    .rotate(collider.worldRotation());
            float thickness = cuboid ? Math.max(shape.halfExtents.x, shape.halfExtents.y) : shape.radius;
            bladeText = String.format("blade (%.2f %.2f %.2f) half %.2f", middle.x, middle.y, middle.z, length);
            if (pig != null) {
                var box = pig.getBoundingBox();
                gap = Double.MAX_VALUE;
                for (int i = 0; i <= 10; i++) {
                    double t = i / 5.0 - 1.0;
                    double px = middle.x + half.x * t, py = middle.y + half.y * t, pz = middle.z + half.z * t;
                    double dx = Math.max(0, Math.max(box.minX - px, px - box.maxX));
                    double dy = Math.max(0, Math.max(box.minY - py, py - box.maxY));
                    double dz = Math.max(0, Math.max(box.minZ - pz, pz - box.maxZ));
                    gap = Math.min(gap, Math.sqrt(dx * dx + dy * dy + dz * dz) - thickness);
                }
            }
        }
        int open = 0;
        for (var window : com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows.view()) {
            if (window.info().attacker() == body) {
                open++;
            }
        }
        // where the mover's own copy of the montage is: the travel it has carried the body by
        float carried = Float.NaN;
        MovementComponent mover = ESEntityRuntime.drivingMover(body);
        if (mover != null) {
            for (var layered : mover.state().layered.moves()) {
                if (layered instanceof com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove montage
                        && montage.montageRef.contains(SnowSwordExample.PREFIX + move)) {
                    carried = montage.startPosition + montage.elapsed * montage.playRate;
                }
            }
        }
        return String.format(
                "%s pos %.3f mover %.3f body (%.2f %.2f %.2f) %s gap %.2f open %d pig (%.2f %.2f) hp %.0f",
                when,
                playing.position(),
                carried,
                body.getX(),
                body.getY(),
                body.getZ(),
                bladeText,
                gap,
                open,
                pig == null ? Double.NaN : pig.getX(),
                pig == null ? Double.NaN : pig.getZ(),
                pig instanceof net.minecraft.world.entity.LivingEntity living ? living.getHealth() : Float.NaN);
    }

    /**
     * ⭐ <b>The chain's rhythm</b> (user's words, 2026-10-03): "连击的区间有点太快了…我觉的是造成伤害的附近的区域" — a press
     * before a stage's blade lands is dropped; and "light4的过程中直接按左键会直接触发下一轮的light1…应该打完了4后才能再
     * 触发（至少也要取消了后摇后）" — during the fourth stage a press starts nothing, and once it is walked out of one does.
     */
    private static void chainRhythm(ScenarioBuilder s) {
        // ⭐⭐ The way a player presses (user report, 2026-10-03: "现在light a和后侧键skill都只能连击刀第二段就没了，无论怎么按"):
        // mashed, a press every 0.15 s, not one tap placed in each window
        s.group("mashing left: all four light stages, once each", g -> {
            startRecording(g);
            mash(g, "mash left for four seconds", LIGHT, 4_000);
            settle(g, 15_000);
            g.check(
                    "the four, in order, on both sides",
                    ctx -> started(ctx, List.of("Light1", "Light2", "Light3", "Light4")));
        });
        s.group("mashing the side button: all three war arts, once each", g -> {
            startRecording(g);
            mash(g, "mash the side button for three seconds", SKILL, 3_000);
            settle(g, 15_000);
            g.check(
                    "the three, in order, on both sides",
                    ctx -> started(ctx, List.of("Skill1", "Skill2", "Skill3"))
                            || started(ctx, List.of("Skill1", "Skill2", "Skill3S")));
        });
        // ⚠️ on the war art, whose window opens at 0.45: a tap fires as its key comes up, a few frames after the press,
        // and the light swing's opens at 0.26 — a tap made at its start was landing inside it
        s.group("a tap before the war art's blade lands is dropped: no second war art", g -> {
            startRecording(g);
            tap(g, "tap", SKILL);
            watch(g, "the first war art has begun", ctx -> position(ctx, "Skill1") > 0.05f);
            tap(g, "tap too early", SKILL);
            g.check("(it was let go well before its blade lands)", ctx -> {
                float at = position(ctx, "Skill1");
                ctx.log("let go at " + at + ", its window opening at "
                        + row("Skill1").chainOpens());
                return at >= 0f && at < row("Skill1").chainOpens();
            });
            settle(g, 15_000);
            g.check("only the first war art, on both sides", ctx -> started(ctx, List.of("Skill1")));
        });
        s.group("during the fourth light stage a tap starts nothing; walked out of, a tap starts the chain over", g -> {
            startRecording(g);
            tap(g, "tap", LIGHT);
            watch(g, "the first's blade lands", ctx -> inChainWindow(ctx, "Light1"));
            tap(g, "tap", LIGHT);
            watch(g, "the second's", ctx -> inChainWindow(ctx, "Light2"));
            tap(g, "tap", LIGHT);
            tapIntoWindow(g, "tap as the third's last blade lands", LIGHT, "Light3");
            watch(g, "the fourth swings", ctx -> position(ctx, "Light4") > 1.0f);
            tap(g, "tap during it", LIGHT);
            watch(
                    g,
                    "it is past its committed part",
                    ctx -> position(ctx, "Light4") > row("Light4").committedUntil() + 0.3f);
            tap(g, "tap in its recovery", LIGHT);
            g.settleMs(400)
                    .check(
                            "no new chain started, on both sides",
                            ctx -> started(ctx, List.of("Light1", "Light2", "Light3", "Light4")));
            g.step("walk out of it", ctx -> HeldKeys.forward(ctx.mc().player));
            watch(g, "it is walked out of", ctx -> position(ctx, "Light4") < 0f);
            // cut, not played out: walking ended it
            g.check("cut on its client", ctx -> ctx.<Recorder>get(CLIENT).log.stream()
                    .anyMatch(line -> line.startsWith("Light4 cut at")));
            g.step("stop", ctx -> release(ctx));
            tap(g, "tap", LIGHT);
            watch(g, "a new chain starts", ctx -> position(ctx, "Light1") > 0.1f);
            settle(g, 15_000);
            g.check(
                    "the four, and a new first, on both sides",
                    ctx -> started(ctx, List.of("Light1", "Light2", "Light3", "Light4", "Light1")));
        });
    }

    // ---- the block ----

    /** When the block's key went up and where the body stood: seconds, x, z — and {@code .path}, every frame since. */
    private static final String BLOCK_LET_GO = "es.snow.block.let_go";

    private static void block(ScenarioBuilder s) {
        // ⭐⭐ The way the player did it (user report, 2026-10-03: "按住走路，右键格挡然后松开右键，根本就没感受到无缝连接走路，
        // 还是会等一段后摇…走路动画都走出来了，人物还没动"): walking all along, the block raised and let go under it
        walkingBlock(
                s,
                "walking, raise the block, let it go in its loop: the body walks on at once, on both sides",
                -1,
                false);
        walkingBlock(
                s,
                "walking, tap the block — let go in its opening: the body walks on at once, on both sides",
                150,
                false);
        walkingBlock(s, "running, raise the block and let it go: the body runs on at once, on both sides", -1, true);
        // the guard keeps the key's intent with OverrideVelocity on the ground — and in the air takes Unreal's
        // OverrideAll, the one a fall keeps its gravity under: raised mid-jump, it must still come down
        s.group("a guard raised in the air comes down with the body", g -> {
            g.step("note the ground and jump", ctx -> {
                ctx.put(GROUND, ctx.mc().player.getY());
                HeldKeys.jump(ctx.mc().player);
            });
            g.timeoutMs(5_000).waitUntil("it takes off", ctx -> !ctx.mc().player.onGround());
            g.step("raise the guard on the way up", ctx -> {
                release(ctx);
                ClientKeys.hold(BLOCK, 1f);
            });
            watch(g, "the guard comes up in the air", ctx -> position(ctx, SnowSwordExample.BLOCK) > 0f);
            g.check("still in the air as it does", ctx -> !ctx.mc().player.onGround());
            g.timeoutMs(3_000).waitUntil("and the body lands under it", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player.onGround() && player.getY() - ctx.<Double>get(GROUND) < 0.01;
            });
            g.check("with the guard still up", ctx -> position(ctx, SnowSwordExample.BLOCK) > 0f);
            g.step("let go", ctx -> ClientKeys.hold(BLOCK, 0f));
            settle(g);
        });
        // ⭐ walking out of the lowering (user's words, 2026-10-03: "格挡完的后摇有点长，要站直了才能走路…可以和平a一样，可以
        // 取消后摇动画，直接走路") — its montage gone on both sides well inside the lowering's second, and the body away
        s.group("let go and walk: the block's lowering is walked out of, on both sides", g -> {
            startRecording(g);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(g, "the block holds", ctx -> SnowSwordMoves.BLOCK_LOOP.equals(section(ctx, SnowSwordExample.BLOCK)));
            g.step("let go, and walk", ctx -> {
                ClientKeys.hold(BLOCK, 0f);
                HeldKeys.forward(ctx.mc().player);
                ctx.put(BLOCK_LET_GO, new double[] {
                    System.nanoTime() / 1e9,
                    ctx.mc().player.getX(),
                    ctx.mc().player.getZ()
                });
                ctx.put(BLOCK_LET_GO + ".path", new ArrayList<double[]>());
            });
            watch(g, "the block's montage is gone", ctx -> {
                walkedOutPath(ctx);
                return position(ctx, SnowSwordExample.BLOCK) < 0f;
            });
            g.check("well before the lowering would have played out", ctx -> {
                double after = System.nanoTime() / 1e9 - ctx.<double[]>get(BLOCK_LET_GO)[0];
                ctx.log(String.format("gone %.2f s after the key went up", after));
                return after < 0.5;
            });
            // ⚠️ every frame from the key going up, so the path has no hole where the step back would be
            g.timeoutMs(5_000).waitUntil("walking for a while", ctx -> {
                walkedOutPath(ctx);
                return System.nanoTime() / 1e9 - ctx.<double[]>get(BLOCK_LET_GO)[0] > 0.8;
            });
            // cut, on both sides — a server that played the lowering out would have it blend out by itself
            g.check("its montage cut on both sides, not played out", ctx -> {
                boolean ok = true;
                for (Recorder side : sides(ctx)) {
                    ctx.log(side.side + ": " + side.log);
                    ok &= side.log.stream().anyMatch(line -> line.startsWith(SnowSwordExample.BLOCK + " cut at"))
                            && side.log.stream()
                                    .noneMatch(line -> line.startsWith(SnowSwordExample.BLOCK + " blends out"));
                }
                return ok;
            });
            g.check("and the body walked away", ctx -> {
                double[] at = ctx.get(BLOCK_LET_GO);
                double gone = Math.hypot(
                        ctx.mc().player.getX() - at[1], ctx.mc().player.getZ() - at[2]);
                ctx.log(String.format("%.2f blocks", gone));
                return gone > 0.8;
            });
            // ⚠️ The lowering steps back. A jump to its section and the stop in one tick once left the jump's travel
            // running through the blend-out: 0.09 back, and 0.2 s before the walk took the body
            g.check("never carried back by the lowering", ctx -> {
                double[] at = ctx.get(BLOCK_LET_GO);
                List<double[]> path = ctx.get(BLOCK_LET_GO + ".path");
                double[] last = path.getLast();
                double dx = last[1] - at[1], dz = last[2] - at[2];
                double length = Math.max(1e-6, Math.hypot(dx, dz));
                double back = 0;
                for (int i = 0; i < path.size(); i++) {
                    double[] p = path.get(i);
                    double along = ((p[1] - at[1]) * dx + (p[2] - at[2]) * dz) / length;
                    back = Math.min(back, along);
                    if (i < 30) {
                        ctx.log(String.format("%.3f s: %.2f along the way it went", p[0] - at[0], along));
                    }
                }
                ctx.log(String.format("at most %.3f back", -back));
                return back > -0.03;
            });
            g.step("stop", ctx -> release(ctx));
            settle(g);
        });
        s.group("the block is up while right click is held, and comes down when it is let go", g -> {
            startRecording(g);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(g, "the block holds", ctx -> SnowSwordMoves.BLOCK_LOOP.equals(section(ctx, SnowSwordExample.BLOCK)));
            g.check("blocking", ctx -> hasTag(ctx, SnowSwordMoves.BLOCKING));
            g.screenshot("76_snow_block");
            g.step("let go", ctx -> release(ctx));
            watch(g, "it comes down", ctx -> SnowSwordMoves.BLOCK_END.equals(section(ctx, SnowSwordExample.BLOCK)));
            g.check("no longer blocking", ctx -> !hasTag(ctx, SnowSwordMoves.BLOCKING));
            settle(g);
            g.check("the block, and nothing else", ctx -> started(ctx, List.of(SnowSwordExample.BLOCK)));
            // the guard stance twists the hips 109° to the left: lifted, the body was left facing that way
            g.check("and the body faces where it did before the block", SnowSwordScenario::facingHeld);
        });
        // ⚠️ With a stage waiting behind the swing: the block's montage alone would cut the swing playing too, so what
        // says the block CANCELS the attacks is the second stage never playing
        s.group("the block cuts a light swing, and the stage waiting behind it", g -> {
            startRecording(g);
            tap(g, "tap", LIGHT);
            watch(g, "the swing's blade lands", ctx -> inChainWindow(ctx, "Light1"));
            tap(g, "tap again, in its committed part", LIGHT);
            watch(g, "the second stage waits", SnowSwordScenario::aMoveWaits);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(g, "the block comes up", ctx -> position(ctx, SnowSwordExample.BLOCK) > 0f);
            g.step("let go", ctx -> release(ctx));
            settle(g);
            g.check(
                    "the swing, cut by the block — and no second stage",
                    ctx -> started(ctx, List.of("Light1", SnowSwordExample.BLOCK))
                            && cutBefore(ctx, SnowSwordExample.BLOCK, 0.817f));
        });
        s.group("the block waits for a war art, and comes up after its committed part", g -> {
            startRecording(g);
            tap(g, "tap the side button", SKILL);
            watch(g, "the war art plays", ctx -> position(ctx, "Skill1") > 0.2f);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(g, "the block comes up", ctx -> position(ctx, SnowSwordExample.BLOCK) > 0f, 15_000);
            g.step("let go", ctx -> release(ctx));
            settle(g, 15_000);
            g.check(
                    "the war art, then the block once it was over",
                    ctx -> started(ctx, List.of("Skill1", SnowSwordExample.BLOCK))
                            && waitedFor(ctx, SnowSwordExample.BLOCK, 0.92f));
        });
    }

    private static void struck(ScenarioBuilder s) {
        s.server("make the world able to hurt it — and nothing else able to", sc -> {
            sc.put(DIFFICULTY, sc.level().getDifficulty());
            sc.server().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
            sc.put(SPAWNING, sc.level().getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING));
            sc.level().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, sc.server());
        });

        s.group(
                "a blow on the raised block is blocked: nothing lost, the block reels, the striker is pushed back",
                g -> {
                    startRecording(g);
                    heal(g);
                    raiseTheBlock(g);
                    strike(g, "a pig in front strikes it", BLOW);
                    g.check(
                            "none of it reached its health",
                            ctx -> Math.abs(ctx.<Struck>get(STRUCK).health()) < 1e-3f);
                    g.check("and the pig was pushed away as a raised shield pushes", ctx -> {
                        double pushed = ctx.<Struck>get(STRUCK).pushed();
                        ctx.log("pushed away at " + pushed + " a tick");
                        return pushed > 0.3 && pushed < 0.8;
                    });
                    watch(
                            g,
                            "the block reels, on its client",
                            ctx -> SnowSwordMoves.BLOCK_HIT.equals(section(ctx, SnowSwordExample.BLOCK)));
                    watch(g, "and on the server", ctx -> ctx.<Recorder>get(SERVER)
                            .entered
                            .contains(SnowSwordExample.BLOCK + "/" + SnowSwordMoves.BLOCK_HIT));
                    watch(
                            g,
                            "and holds again after it",
                            ctx -> SnowSwordMoves.BLOCK_LOOP.equals(section(ctx, SnowSwordExample.BLOCK)));
                    g.step("let go", ctx -> release(ctx));
                    settle(g);
                    g.check("the block, and nothing else", ctx -> started(ctx, List.of(SnowSwordExample.BLOCK)));
                });

        s.group("a blow in the block's opening is parried — the first parry", g -> {
            startRecording(g);
            heal(g);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            strikeInTheOpening(g, "a pig in front strikes it in the opening", BLOW);
            g.check("nothing lost", ctx -> Math.abs(ctx.<Struck>get(STRUCK).health()) < 1e-3f);
            g.check(
                    "and the pig thrown back twice as far as a block throws it",
                    ctx -> ctx.<Struck>get(STRUCK).pushed() > 0.8);
            watch(g, "the parry plays, on its client", ctx -> position(ctx, SnowSwordExample.PARRY) > 0f);
            // ⚠️ at once, before the screenshot stalls a frame: still held past the deflection, the block comes back
            g.step("let go", ctx -> release(ctx));
            g.screenshot("77_snow_parry");
            settle(g);
            g.check(
                    "the block, then the parry",
                    ctx -> started(ctx, List.of(SnowSwordExample.BLOCK, SnowSwordExample.PARRY)));
            g.check(
                    "its first section, on both sides",
                    ctx -> sections(ctx, SnowSwordExample.PARRY, SnowSwordMoves.PARRY_SECTIONS.get(0)));
            g.check("and the body kept its facing", SnowSwordScenario::facingHeld);
        });

        s.group("the next is the second parry — and R after it is the frost night slash", g -> {
            startRecording(g);
            heal(g);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            strikeInTheOpening(g, "a pig in front strikes it in the opening", BLOW);
            watch(g, "the parry plays", ctx -> position(ctx, SnowSwordExample.PARRY) > 0f);
            g.step("let go of the block", ctx -> ClientKeys.hold(BLOCK, 0f));
            // the counter is the guard's effect, which reaches this client beside the parry
            watch(g, "R is the slash now, here", ctx -> hasTag(ctx, SnowSwordMoves.R1_READY));
            tap(g, "R", HEAVY);
            watch(g, "the slash follows", ctx -> position(ctx, "FrostNight") > 0f);
            settle(g, 15_000);
            g.check(
                    "the block, the parry, the slash",
                    ctx -> started(ctx, List.of(SnowSwordExample.BLOCK, SnowSwordExample.PARRY, "FrostNight")));
            g.check(
                    "the second section, on both sides",
                    ctx -> sections(ctx, SnowSwordExample.PARRY, SnowSwordMoves.PARRY_SECTIONS.get(1)));
            // ⚠️ In the second section's own time: it starts where the first ends, so any position in it is past the
            // first's deflection
            g.check(
                    "the slash as the parry's deflection is over",
                    ctx -> handedOver(
                            ctx, "FrostNight", SnowSwordMoves.PARRY_ENDS.get(0) + SnowSwordMoves.PARRY_SLIDE));
            g.check("and the body kept its facing", SnowSwordScenario::facingHeld);
        });

        // ⭐ The key still down through the parry raises the block again behind the slide, where R pressed in the
        // deflection waits too: the slash, let in first, cancels the block waiting — which rising a moment later would
        // have
        // cut it. And R mashed on as it swings is dropped while R is still the slash: one slash (the slash's own way to
        // the heavy chain, which the body cannot take then — SnowSwordMoves.WAYS, doc 57 §11.16)
        s.group("held through a parry, R mashed in the deflection is one slash", g -> {
            startRecording(g);
            heal(g);
            g.step("press right click, and keep it down", ctx -> ClientKeys.hold(BLOCK, 1f));
            strikeInTheOpening(g, "a pig in front strikes it in the opening", BLOW);
            watch(g, "the parry plays", ctx -> position(ctx, SnowSwordExample.PARRY) > 0f);
            watch(g, "R is the slash now, here", ctx -> hasTag(ctx, SnowSwordMoves.R1_READY));
            tap(g, "R", HEAVY);
            watch(g, "the slash follows", ctx -> position(ctx, "FrostNight") > 0f);
            tap(g, "R again, as it swings", HEAVY);
            g.step("let go of the block", ctx -> ClientKeys.hold(BLOCK, 0f));
            settle(g, 15_000);
            g.check(
                    "the block, the parry, one slash",
                    ctx -> started(ctx, List.of(SnowSwordExample.BLOCK, SnowSwordExample.PARRY, "FrostNight")));
        });

        // ⭐ Held through a parry, the block comes back as the deflection ends — straight into its loop: no parry
        // without a press. A blow then is blocked, not parried
        s.group("held through a parry, the block comes back into its loop, and a blow then is only blocked", g -> {
            startRecording(g);
            heal(g);
            g.step("press right click, and keep it down", ctx -> ClientKeys.hold(BLOCK, 1f));
            strikeInTheOpening(g, "a pig in front strikes it in the opening", BLOW);
            watch(g, "the parry plays", ctx -> position(ctx, SnowSwordExample.PARRY) > 0f);
            watch(
                    g,
                    "and the block is up again",
                    ctx -> hasTag(ctx, SnowSwordMoves.BLOCKING) && position(ctx, SnowSwordExample.BLOCK) > 0f);
            g.timeoutMs(5_000).waitUntilServer("on the server too, in its loop and with no opening", sc -> {
                MontageInstance block = serverInstance(sc, SnowSwordExample.BLOCK);
                return block != null
                        && SnowSwordMoves.BLOCK_LOOP.equals(block.currentSection())
                        && serverHas(sc, SnowSwordMoves.BLOCKING)
                        && !serverHas(sc, SnowSwordMoves.PARRY_WINDOW);
            });
            strike(g, "a pig in front strikes it again", BLOW);
            g.check(
                    "none of that reached its health either",
                    ctx -> Math.abs(ctx.<Struck>get(STRUCK).health()) < 1e-3f);
            watch(g, "the block reels", ctx -> SnowSwordMoves.BLOCK_HIT.equals(section(ctx, SnowSwordExample.BLOCK)));
            g.step("let go", ctx -> release(ctx));
            settle(g);
            g.check(
                    "the block, the parry, the block again — no second parry",
                    ctx -> started(
                            ctx, List.of(SnowSwordExample.BLOCK, SnowSwordExample.PARRY, SnowSwordExample.BLOCK)));
            // ⚠️ the section it STARTED in: the blow above can land inside its blend-in, and move it on to the hit
            g.check("which started at its loop, on both sides", ctx -> {
                boolean ok = true;
                for (Recorder side : sides(ctx)) {
                    String in = side.startedIn.get(SnowSwordExample.BLOCK);
                    ctx.log(side.side + ": the block came back in " + in);
                    ok &= SnowSwordMoves.BLOCK_LOOP.equals(in);
                }
                return ok;
            });
        });

        s.group("walked out of a parry, R is still the slash", g -> {
            startRecording(g);
            heal(g);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            strikeInTheOpening(g, "a pig in front strikes it in the opening", BLOW);
            watch(g, "the parry plays", ctx -> position(ctx, SnowSwordExample.PARRY) > 0f);
            g.step("let go of the block, and walk", ctx -> {
                ClientKeys.hold(BLOCK, 0f);
                HeldKeys.forward(ctx.mc().player);
            });
            watch(g, "the parry is walked out of", ctx -> position(ctx, SnowSwordExample.PARRY) < 0f);
            g.check("R is still the slash", ctx -> hasTag(ctx, SnowSwordMoves.R1_READY));
            tap(g, "R", HEAVY);
            watch(g, "the slash", ctx -> position(ctx, "FrostNight") > 0f);
            settle(g, 15_000);
            g.check(
                    "the block, the parry, the slash — no heavy stage",
                    ctx -> started(ctx, List.of(SnowSwordExample.BLOCK, SnowSwordExample.PARRY, "FrostNight")));
        });

        s.group("a heavy blow on the raised block throws it back, and is blocked all the same", g -> {
            startRecording(g);
            heal(g);
            raiseTheBlock(g);
            g.step("note where it stands", ctx -> remember(ctx));
            strike(g, "a pig in front strikes it hard", HEAVY_BLOW);
            // let go, so the block does not come back over the knock back as its slide ends
            g.step("let go", ctx -> release(ctx));
            g.check(
                    "none of it reached its health",
                    ctx -> Math.abs(ctx.<Struck>get(STRUCK).health()) < 1e-3f);
            watch(g, "it is thrown back", ctx -> position(ctx, SnowSwordExample.KNOCKED) > 0.8f);
            g.check("a long way back", ctx -> {
                double moved = moved(ctx);
                ctx.log("moved " + moved);
                return moved > 3.0;
            });
            g.screenshot("78_snow_knocked");
            settle(g);
            g.check(
                    "the block, then the knock back",
                    ctx -> started(ctx, List.of(SnowSwordExample.BLOCK, SnowSwordExample.KNOCKED)));
            g.check("and the body kept its facing", SnowSwordScenario::facingHeld);
        });

        // ⭐ The block lives through its lowering now: pressed again then, the same run raises it from its opening —
        // so its parry is there again, as it was when a press started a new block. Here, not with the block's other
        // groups: the world is peaceful until this part makes it able to hurt
        s.group("pressed again as it comes down, the block goes up from its opening — and parries", g -> {
            startRecording(g);
            heal(g);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(g, "the block holds", ctx -> SnowSwordMoves.BLOCK_LOOP.equals(section(ctx, SnowSwordExample.BLOCK)));
            g.step("let go", ctx -> ClientKeys.hold(BLOCK, 0f));
            watch(g, "it comes down", ctx -> SnowSwordMoves.BLOCK_END.equals(section(ctx, SnowSwordExample.BLOCK)));
            g.step("press right click again", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(
                    g,
                    "it goes up from its opening",
                    ctx -> SnowSwordMoves.BLOCK_START.equals(section(ctx, SnowSwordExample.BLOCK)));
            strikeInTheOpening(g, "a pig in front strikes it in the opening", BLOW);
            g.check(
                    "parried: nothing lost, the pig thrown back as a parry throws it",
                    ctx -> Math.abs(ctx.<Struck>get(STRUCK).health()) < 1e-3f
                            && ctx.<Struck>get(STRUCK).pushed() > 0.8);
            watch(g, "the parry plays", ctx -> position(ctx, SnowSwordExample.PARRY) > 0f);
            g.step("let go", ctx -> release(ctx));
            settle(g);
            g.check(
                    "one block, then the parry — on both sides",
                    ctx -> started(ctx, List.of(SnowSwordExample.BLOCK, SnowSwordExample.PARRY)));
        });

        s.server("the world back as it was, and it healed", sc -> {
            worldBack(sc);
            sc.player().setHealth(sc.player().getMaxHealth());
        });
    }

    /**
     * ⭐ <b>"攻击的时候不可以一边打一边跳"</b> (the user, 2026-10-27): space held through a swing's committed part leaves the
     * body on the ground — its montage's Input Lock Window takes the jump out of what the player's client asks — and
     * held on past it, still no jump until it is let go of and pressed again.
     */
    private static void noJumpingMidSwing(ScenarioBuilder s) {
        s.group("space held through a swing does not jump", g -> {
            tap(g, "tap", LIGHT);
            watch(g, "the swing is under way", ctx -> position(ctx, "Light1") > 0.1f);
            g.step("hold space", ctx -> {
                ctx.put(SWITCH + "jump.floor", ctx.mc().player.getY());
                HeldKeys.jump(ctx.mc().player);
            });
            g.timeoutMs(5_000).waitUntil("past its committed part", ctx -> {
                double floor = ctx.<Double>get(SWITCH + "jump.floor");
                if (ctx.mc().player.getY() > floor + 0.2) {
                    ctx.put(SWITCH + "jump.rose", true);
                }
                float at = position(ctx, "Light1");
                return at < 0f || at > SnowSwordMoves.MOVES.get(0).committedUntil() + 0.2f;
            });
            g.check("⭐ it never left the ground", ctx -> ctx.get(SWITCH + "jump.rose") == null);
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(5_000).waitUntil("the swing over", ctx -> position(ctx, "Light1") < 0f);
        });
    }

    private static final String WINDOW_CONTEXT = "estest:snow_window_context";

    /**
     * ⭐ <b>An Input Context Window on the player's own body</b> (doc 57, Unreal's Add / Remove Mapping Context around a
     * move): its context is asked for on this client while the playhead is inside the window, and only then — a copy of
     * the first light stage's montage carrying nothing but the window, played on this client's own blueprint.
     */
    private static void inputContextWindow(ScenarioBuilder s) {
        s.group("an input context window adds its context to the player's for its span", g -> {
            g.step("play a montage with only the window, here", ctx -> {
                Montage light = AssetLookup.findByRef(
                        MontageResource.INSTANCE, built(ctx).montages().get("Light1"));
                Montage windowed = new Montage(
                        "SnowWindowContext",
                        Montage.DEFAULT_GROUP,
                        List.of(light.slotTrack(0)),
                        Montage.defaultSections(),
                        light.blendIn(),
                        light.blendOut(),
                        -1f,
                        true,
                        "",
                        0,
                        new com.lowdragmc.entitystudio.core.notify.NotifyEvent[] {
                            com.lowdragmc.entitystudio.core.notify.NotifyEvent.state(
                                    1,
                                    0.2f,
                                    0.4f,
                                    0,
                                    new com.lowdragmc.entitystudio.runtime.notify.InputContextWindowNotify(
                                            WINDOW_CONTEXT))
                        });
                ctx.require(
                        "not asked for before",
                        !com.lowdragmc.entitystudio.runtime.input.MappingContexts.isAdded(WINDOW_CONTEXT));
                blueprint(ctx).montages().play(windowed, "", 1f, 0f, true);
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "⭐ asked for inside the window",
                            ctx -> com.lowdragmc.entitystudio.runtime.input.MappingContexts.isAdded(WINDOW_CONTEXT));
            g.timeoutMs(5_000)
                    .waitUntil(
                            "⭐ and given back once it closes",
                            ctx -> !com.lowdragmc.entitystudio.runtime.input.MappingContexts.isAdded(WINDOW_CONTEXT));
            g.step("stop it", ctx -> blueprint(ctx).montages().stop(0f, null));
        });
    }

    private static void walkOutOfTheRecovery(ScenarioBuilder s) {
        s.group("moving walks out of a swing's recovery", g -> {
            startRecording(g);
            tap(g, "tap", LIGHT);
            watch(g, "the swing is past its blow and its chain window", ctx -> position(ctx, "Light1") > 1.1f);
            g.step("push forward", ctx -> {
                ctx.put(STOPPED_AT, -1f);
                HeldKeys.forward(ctx.mc().player);
            });
            watch(g, "the swing lets go", ctx -> {
                MontageInstance swing = null;
                var blueprint = blueprint(ctx);
                for (MontageInstance each : blueprint == null
                        ? List.<MontageInstance>of()
                        : blueprint.montages().instances()) {
                    if ((SnowSwordExample.PREFIX + "Light1")
                            .equals(each.montage().name())) {
                        swing = each;
                    }
                }
                if (swing != null && !swing.isActive() && ctx.<Float>get(STOPPED_AT) < 0f) {
                    ctx.put(STOPPED_AT, swing.position());
                }
                return swing == null || !swing.isActive();
            });
            g.check("long before its end", ctx -> {
                float at = ctx.get(STOPPED_AT);
                ctx.log("the swing was let go at " + at);
                return at > 0f && at < 2.5f;
            });
            g.step("watch the body as the swing fades", ctx -> {
                ctx.put(PRESSED_AT, System.nanoTime());
                ctx.put(SWITCH + "walkout", new ArrayList<String>());
            });
            g.timeoutMs(5_000).waitUntil("the fade recorded", ctx -> {
                long since = (System.nanoTime() - ctx.<Long>get(PRESSED_AT)) / 1_000_000L;
                MovementComponent mover = ESEntityRuntime.drivingMover(ctx.mc().player);
                var blueprint = blueprint(ctx);
                float weight = 0f;
                for (MontageInstance each : blueprint == null
                        ? List.<MontageInstance>of()
                        : blueprint.montages().instances()) {
                    weight = Math.max(weight, each.weight());
                }
                if (mover != null) {
                    ctx.<List<String>>get(SWITCH + "walkout")
                            .add(String.format(
                                    "%4d montage %.2f speed %.2f state %s",
                                    since, weight, mover.getGroundSpeed(), activeState(ctx)));
                    if (since >= WALKING_BY_MS && ctx.get(SWITCH + "walkout.speed") == null) {
                        ctx.put(SWITCH + "walkout.speed", mover.getGroundSpeed());
                    }
                }
                return since >= 500;
            });
            // ⭐ The body is the keys' from the cut, while the swing's picture fades: Unreal's montage stop takes the
            // travel with it. Faded over the blend instead, the body stood under walking legs — measured 0.04 a
            // second at this point (user report, 2026-10-02)
            g.check("walking, not standing under walking legs, as the swing fades", ctx -> {
                List<String> frames = ctx.get(SWITCH + "walkout");
                for (int i = 0; i < Math.min(frames.size(), 25); i++) {
                    ctx.log(frames.get(i));
                }
                Float speed = ctx.get(SWITCH + "walkout.speed");
                ctx.log("going " + speed + " a second " + WALKING_BY_MS + " ms into the fade");
                return speed != null && speed > 2.5f;
            });
            g.step("let go", ctx -> release(ctx));
            settle(g);
        });
    }

    // ---- struck ----

    /** What a blow did: the health lost, and how fast the striker was sent away along the ground, blocks a tick. */
    private record Struck(float health, double pushed) {}

    private static void worldBack(ServerContext sc) {
        net.minecraft.world.Difficulty was = sc.get(DIFFICULTY);
        if (was != null) {
            sc.server().setDifficulty(was, true);
        }
        Boolean spawning = sc.get(SPAWNING);
        if (spawning != null) {
            sc.level().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(spawning, sc.server());
        }
    }

    /** Right click held until the block is in its loop, on both sides — past its parry, able to reel. */
    private static void raiseTheBlock(ScenarioBuilder g) {
        g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
        watch(g, "the block holds", ctx -> SnowSwordMoves.BLOCK_LOOP.equals(section(ctx, SnowSwordExample.BLOCK)));
        g.timeoutMs(5_000).waitUntilServer("on the server too", sc -> {
            MontageInstance block = serverInstance(sc, SnowSwordExample.BLOCK);
            return block != null
                    && SnowSwordMoves.BLOCK_LOOP.equals(block.currentSection())
                    && !serverHas(sc, SnowSwordMoves.PARRY_WINDOW);
        });
    }

    private static void heal(ScenarioBuilder g) {
        g.server("at full health", sc -> sc.player().setHealth(sc.player().getMaxHealth()));
    }

    /**
     * <b>A pig strikes it</b> — {@code amount} of a mob's melee, dealt on the server by a pig two blocks in front of its
     * body. Read at once: the health lost, and how fast the pig was sent away. The pig goes with it.
     */
    private static void strike(ScenarioBuilder g, String label, float amount) {
        g.server(label, sc -> strikeNow(sc, label, amount));
    }

    /**
     * The same, struck on the first server tick the block's opening is held — in the same step that sees it, so the
     * quarter second cannot go by between the look and the blow.
     */
    private static void strikeInTheOpening(ScenarioBuilder g, String label, float amount) {
        g.timeoutMs(5_000).waitUntilServer(label, sc -> {
            if (!serverHas(sc, SnowSwordMoves.PARRY_WINDOW)) {
                return false;
            }
            strikeNow(sc, label, amount);
            return true;
        });
    }

    private static void strikeNow(ServerContext sc, String label, float amount) {
        net.minecraft.server.level.ServerPlayer player = sc.player();
        MovementComponent mover = ESEntityRuntime.drivingMover(player);
        double yaw = Math.toRadians(mover == null ? player.yBodyRot : mover.yaw());
        var pig = net.minecraft.world.entity.EntityType.PIG.create(sc.level());
        if (pig == null) {
            throw new IllegalStateException("no pig");
        }
        pig.goalSelector.removeAllGoals(goal -> true);
        pig.moveTo(player.getX() - Math.sin(yaw) * 2, player.getY(), player.getZ() + Math.cos(yaw) * 2, 0f, 0f);
        sc.level().addFreshEntity(pig);
        float health = player.getHealth();
        player.invulnerableTime = 0;
        EsDamage.apply(player, amount, pig, null, "");
        double dx = pig.getX() - player.getX(), dz = pig.getZ() - player.getZ();
        double length = Math.max(1e-6, Math.hypot(dx, dz));
        var push = pig.getDeltaMovement();
        Struck struck = new Struck(health - player.getHealth(), (push.x * dx + push.z * dz) / length);
        sc.put(STRUCK, struck);
        sc.log(label + ": " + struck);
        pig.discard();
    }

    /** Whether its server copy holds {@code tag} — the server's thread only. */
    private static boolean serverHas(ServerContext sc, String tag) {
        AbilitySystemComponent system = AbilitySystems.of(sc.player());
        return system != null && system.hasTag(GameplayTag.of(tag));
    }

    @Nullable
    private static MontageInstance serverInstance(ServerContext sc, String move) {
        var blueprint = EsUiTest.blueprintOf(sc.player());
        if (blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if ((SnowSwordExample.PREFIX + move).equals(instance.montage().name()) && instance.isActive()) {
                return instance;
            }
        }
        return null;
    }

    // ---- recording ----

    /**
     * <b>What one side plays</b> — the queen's recorder: the montages in the order they started, where the one before
     * had got to as each took over, the section each was in as it finished blending in, and every section entered.
     * Listens on the thread that owns them; read here only through its concurrent lists.
     */
    static final class Recorder implements MontageListener {
        final String side;
        final List<String> starts = new CopyOnWriteArrayList<>();
        final Map<String, Float> handovers = new ConcurrentHashMap<>();
        /** The section each was in as it finished blending in. */
        final Map<String, String> sections = new ConcurrentHashMap<>();
        /** And the one it started in — what a blow landing during the blend-in cannot have moved it from. */
        final Map<String, String> startedIn = new ConcurrentHashMap<>();

        final List<String> entered = new CopyOnWriteArrayList<>();
        final List<String> log = new CopyOnWriteArrayList<>();
        final AtomicInteger playing = new AtomicInteger();
        volatile boolean acting;
        /** The side's ability system, read on the side's own thread as a montage starts. */
        @Nullable
        private AbilitySystemComponent system;

        @Nullable
        private MontageInstance latest;

        private Recorder(String side) {
            this.side = side;
        }

        static Recorder on(String side, AnimationBlueprintComponent blueprint, AbilitySystemComponent system) {
            Recorder recorder = new Recorder(side);
            recorder.system = system;
            recorder.playing.set(blueprint.montages().instances().size());
            blueprint.montages().addListener(recorder);
            GameplayTag acting = GameplayTag.of(SnowSwordMoves.ACTING);
            recorder.acting = system.hasTag(acting);
            system.addTagListener(acting, EventType.NEW_OR_REMOVED, (tag, now, was) -> recorder.acting = now > 0);
            return recorder;
        }

        void clear() {
            starts.clear();
            handovers.clear();
            sections.clear();
            startedIn.clear();
            entered.clear();
            log.clear();
        }

        boolean atRest() {
            return playing.get() <= 0 && !acting;
        }

        @Override
        public void onMontageStarted(MontageInstance instance) {
            playing.incrementAndGet();
            String move = move(instance);
            if (move == null) {
                return;
            }
            MontageInstance before = latest;
            boolean handing = before != null && before.isValid();
            if (handing) {
                handovers.put(move, before.position());
            }
            starts.add(move);
            startedIn.put(move, instance.currentSection());
            log.add(move + (handing ? " from " + move(before) + " at " + String.format("%.3f", before.position()) : "")
                    + " in " + instance.currentSection() + " key " + instance.predictionKey());
            latest = instance;
        }

        @Override
        public void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
            String move = move(instance);
            if (move != null) {
                log.add(move + (interrupted ? " cut" : " blends out") + " at "
                        + String.format("%.3f", instance.position()));
            }
        }

        @Override
        public void onMontageBlendedIn(MontageInstance instance) {
            String move = move(instance);
            if (move != null) {
                sections.put(move, instance.currentSection());
            }
        }

        @Override
        public void onMontageEnded(Montage montage, String assetRef, int instanceId, boolean interrupted) {
            playing.decrementAndGet();
        }

        @Override
        public void onMontageSectionChanged(MontageInstance instance, String section, boolean looped) {
            String move = move(instance);
            if (move != null && !looped) {
                entered.add(move + "/" + section);
            }
        }

        @Nullable
        private static String move(MontageInstance instance) {
            String name = instance.montage().name();
            return name.startsWith(SnowSwordExample.PREFIX) ? name.substring(SnowSwordExample.PREFIX.length()) : null;
        }
    }

    private static void startRecording(ScenarioBuilder g) {
        g.step("start recording", ctx -> {
            ctx.<Recorder>get(CLIENT).clear();
            ctx.<Recorder>get(SERVER).clear();
            ctx.put(FACING_FROM, bodyYaw());
            ctx.put(FACING_DRIFT, 0f);
            ctx.put(LONGEST_FRAME, 0f);
        });
    }

    /** The longest frame the group watched, seconds, by the client's own clock — see {@link #handedOver}. */
    private static final String LONGEST_FRAME = "es.snow.longest_frame";

    private static void timeFrame(TestContext ctx) {
        Float longest = ctx.get(LONGEST_FRAME);
        if (longest != null) {
            ctx.put(LONGEST_FRAME, Math.max(longest, ctx.mc().getTimer().getRealtimeDeltaTicks() / 20f));
        }
    }

    /** Where the body faces on this client: its mover's yaw. */
    private static float bodyYaw() {
        LocalPlayer player = net.minecraft.client.Minecraft.getInstance().player;
        MovementComponent mover = player == null ? null : ESEntityRuntime.drivingMover(player);
        return mover != null ? mover.yaw() : player == null ? 0f : player.getYRot();
    }

    /** Called every frame a group watches: the furthest the body has turned from where the recording began. */
    private static void followFacing(TestContext ctx) {
        Float from = ctx.get(FACING_FROM);
        Float drift = ctx.get(FACING_DRIFT);
        if (from == null || drift == null) {
            return;
        }
        float now = Math.abs(net.minecraft.util.Mth.wrapDegrees(bodyYaw() - from));
        if (now > drift) {
            ctx.put(FACING_DRIFT, now);
        }
    }

    /**
     * ⭐⭐ <b>The block let go under keys already walking</b>, the way the player did it (user report, 2026-10-03:
     * "按住走路，右键格挡然后松开右键，根本就没感受到无缝连接走路，还是会等一段后摇…走路动画都走出来了，人物还没动"). Every
     * frame from the key going up: where the body is here and on the server, how fast it goes here, whether the
     * block's montage still plays. Counted in ticks of each side's own, not in wall time.
     *
     * @param holdMs how long the key is down before it goes up, or −1 for until the block is in its loop and a moment
     */
    private static void walkingBlock(ScenarioBuilder s, String title, int holdMs, boolean run) {
        s.group(title, g -> {
            startRecording(g);
            g.step(run ? "run" : "walk", ctx -> {
                HeldKeys.forward(ctx.mc().player);
                if (run) {
                    ClientKeys.hold(SPRINT, 1f);
                }
            });
            g.settleMs(600)
                    .step(
                            "press right click, still " + (run ? "running" : "walking"),
                            ctx -> ClientKeys.hold(BLOCK, 1f));
            if (holdMs < 0) {
                watch(
                        g,
                        "the block holds",
                        ctx -> SnowSwordMoves.BLOCK_LOOP.equals(section(ctx, SnowSwordExample.BLOCK)));
                g.settleMs(500).step("hold it a moment", ctx -> {});
            } else {
                watch(g, "the block comes up", ctx -> position(ctx, SnowSwordExample.BLOCK) > 0f);
                g.settleMs(holdMs).step("hold it a moment", ctx -> {});
            }
            g.step("let go of right click only", ctx -> {
                ctx.log("just before: " + poseLine(ctx));
                ctx.put(BLOCK_LET_GO + ".states", new ArrayList<String>(List.of(locomotionState(ctx))));
                var animation = blueprint(ctx).instance();
                ctx.put(BLOCK_LET_GO + ".moving", animation.getParam(animation.paramIndex(SnowSwordExample.MOVING)));
                ClientKeys.hold(BLOCK, 0f);
                var player = ctx.mc().player;
                var sp = ctx.mc().getSingleplayerServer().getPlayerList().getPlayer(player.getUUID());
                ctx.put(BLOCK_LET_GO, new double[] {
                    player.tickCount, player.getX(), player.getZ(), sp.tickCount, sp.getX(), sp.getZ()
                });
                ctx.put(BLOCK_LET_GO + ".path", new ArrayList<double[]>());
                ctx.put(BLOCK_LET_GO + ".poses", new ArrayList<String>());
            });
            // client tick, client x z, client speed, client montage, server tick, server x z
            g.timeoutMs(10_000).waitUntil("a second of frames, here and on the server", ctx -> {
                double[] at = ctx.get(BLOCK_LET_GO);
                var player = ctx.mc().player;
                var sp = ctx.mc().getSingleplayerServer().getPlayerList().getPlayer(player.getUUID());
                MovementComponent mover = ESEntityRuntime.drivingMover(player);
                ctx.<List<double[]>>get(BLOCK_LET_GO + ".path").add(new double[] {
                    player.tickCount - at[0],
                    player.getX(),
                    player.getZ(),
                    mover == null ? 0 : mover.state().horizontalSpeed(),
                    position(ctx, SnowSwordExample.BLOCK),
                    sp.tickCount - at[3],
                    sp.getX(),
                    sp.getZ()
                });
                ctx.<List<String>>get(BLOCK_LET_GO + ".poses").add((player.tickCount - at[0]) + ": " + poseLine(ctx));
                ctx.<List<String>>get(BLOCK_LET_GO + ".states").add(locomotionState(ctx));
                return player.tickCount - at[0] >= 20 && sp.tickCount - at[3] >= 20;
            });
            g.step("what the pose was made of, frame by frame", ctx -> {
                for (String line : ctx.<List<String>>get(BLOCK_LET_GO + ".poses")) {
                    ctx.log(line);
                }
            });
            // ⭐ user report, 2026-10-04: "先按住方向键，然后按住右键进入格挡，然后松开右键，在blend进移动的过程中会出现一小段，人物
            // 站直的的动画，但是人物同时在移动" — the guard had stopped the body, the key's intent was lost under it, the machine
            // went to Idle, and the walk came back through an Idle → Walk crossfade on a body already walking
            String moving = run ? SnowSwordExample.RUN : SnowSwordExample.WALK;
            // the cause, asked directly: whether the machine was caught mid-crossfade is the frame's luck
            g.check("under the guard, the animation still reads the key held", ctx -> {
                float held = ctx.get(BLOCK_LET_GO + ".moving");
                ctx.log("Moving just before the key went up: " + held);
                return held > 0.5f;
            });
            g.check("the legs under the guard " + (run ? "run" : "walk") + " on, and never stand", ctx -> {
                List<String> states = ctx.get(BLOCK_LET_GO + ".states");
                ctx.log("locomotion states from just before the key went up: " + states);
                return states.stream().allMatch(moving::equals);
            });
            g.check(
                    "its montage gone at once, the body going, the server's body too — and neither carried back",
                    ctx -> {
                        double[] at = ctx.get(BLOCK_LET_GO);
                        List<double[]> path = ctx.get(BLOCK_LET_GO + ".path");
                        double[] last = path.getLast();
                        double dx = last[1] - at[1], dz = last[2] - at[2];
                        double length = Math.max(1e-6, Math.hypot(dx, dz));
                        double gone = -1, going = -1, serverGoing = -1, back = 0;
                        for (double[] p : path) {
                            if (gone < 0 && p[4] < 0) {
                                gone = p[0];
                            }
                            if (going < 0 && p[3] > 2.0) {
                                going = p[0];
                            }
                            double serverAlong = ((p[6] - at[4]) * dx + (p[7] - at[5]) * dz) / length;
                            if (serverGoing < 0 && serverAlong > 0.1) {
                                serverGoing = p[5];
                            }
                            back = Math.min(
                                    back, Math.min(((p[1] - at[1]) * dx + (p[2] - at[2]) * dz) / length, serverAlong));
                        }
                        ctx.log(String.format(
                                "ticks after the key went up — montage gone here %.0f, going here %.0f, "
                                        + "the server's body going %.0f; at most %.3f back; %.2f blocks in a second",
                                gone, going, serverGoing, -back, length));
                        return gone >= 0
                                && gone <= 2
                                && going >= 0
                                && going <= 4
                                && serverGoing >= 0
                                && serverGoing <= 6
                                && back > -0.03;
                    });
            g.step("stop", ctx -> release(ctx));
            settle(g);
        });
    }

    /** The locomotion machine's state as the animation has it, or {@code ""} with none. */
    private static String locomotionState(TestContext ctx) {
        var blueprint = blueprint(ctx);
        var animation = blueprint == null ? null : blueprint.instance();
        return animation == null ? "" : animation.activeStateName();
    }

    /**
     * What the drawn pose is made of this frame: the locomotion machine's state, the block montage's weight and
     * section, and what the machine's rules read.
     */
    private static String poseLine(TestContext ctx) {
        var blueprint = blueprint(ctx);
        var animation = blueprint == null ? null : blueprint.instance();
        if (animation == null) {
            return "no animation";
        }
        // blending out too: that is the window this is for
        MontageInstance block = null;
        for (MontageInstance each : blueprint.montages().instances()) {
            if ((SnowSwordExample.PREFIX + SnowSwordExample.BLOCK)
                    .equals(each.montage().name())) {
                block = each;
            }
        }
        MovementComponent mover = ESEntityRuntime.drivingMover(ctx.mc().player);
        return String.format(
                java.util.Locale.ROOT,
                "state %s | block %s | Moving %.0f LocomotionSpeed %.2f | speed %.2f",
                animation.activeStateName(),
                block == null
                        ? "-"
                        : String.format(
                                java.util.Locale.ROOT,
                                "w %.2f %s @ %.2f",
                                block.weight(),
                                block.currentSection(),
                                block.position()),
                animation.getParam(animation.paramIndex(SnowSwordExample.MOVING)),
                animation.getParam(animation.paramIndex(SnowSwordExample.LOCOMOTION_SPEED)),
                mover == null ? 0f : mover.state().horizontalSpeed());
    }

    /** Where the body is this frame, since the block's key went up — see the block's walk-out group. */
    private static void walkedOutPath(TestContext ctx) {
        var player = ctx.mc().player;
        ctx.<List<double[]>>get(BLOCK_LET_GO + ".path")
                .add(new double[] {System.nanoTime() / 1e9, player.getX(), player.getZ()});
    }

    /**
     * ⭐ <b>The body kept its facing through every move of the group</b>, to within two degrees. Every move of this
     * file is drawn in one facing with its hips twisting under it, and while the import lifted that twist as a turn
     * the body spun with every swing: 125° by {@code a1}'s hand-over, and the next stage swung from there.
     */
    private static boolean facingHeld(TestContext ctx) {
        followFacing(ctx);
        float drift = ctx.<Float>get(FACING_DRIFT);
        ctx.log("the body turned at most " + String.format("%.2f", drift) + "° from where it began");
        return drift < 2f;
    }

    private static List<Recorder> sides(TestContext ctx) {
        return List.of(ctx.get(CLIENT), ctx.get(SERVER));
    }

    private static final List<String> TRACED = List.of(
            SnowSwordMoves.ACTING,
            SnowSwordMoves.COMMITTED,
            SnowSwordMoves.REACTION_WAITING,
            SnowSwordMoves.R1_READY,
            SnowSwordMoves.BLOCKING,
            SnowSwordMoves.PARRY_WINDOW,
            SnowSwordMoves.HOT_BLOOD);

    /** One line per change in what the client holds and plays, so a chain that stops says where. */
    private static void trace(TestContext ctx) {
        AbilitySystemComponent system = clientSystem(ctx);
        AnimationBlueprintComponent blueprint = blueprint(ctx);
        if (system == null || blueprint == null) {
            return;
        }
        StringBuilder state = new StringBuilder("client:");
        for (String tag : TRACED) {
            int count = system.tagCount(GameplayTag.of(tag));
            if (count > 0) {
                state.append(' ')
                        .append(tag.substring("state.snow.".length()))
                        .append('=')
                        .append(count);
            }
        }
        state.append(" | playing");
        StringBuilder positions = new StringBuilder();
        for (MontageInstance instance : blueprint.montages().instances()) {
            state.append(' ').append(instance.montage().name()).append(instance.isActive() ? "" : "(out)");
            positions.append(' ').append(String.format("%.2f", instance.position()));
        }
        String key = "es.snow.trace";
        String line = state.toString();
        if (!line.equals(ctx.get(key))) {
            ctx.put(key, line);
            ctx.log(line + " @" + positions);
        }
    }

    private static void watch(ScenarioBuilder g, String label, Predicate<TestContext> until) {
        watch(g, label, until, 10_000);
    }

    private static void watch(ScenarioBuilder g, String label, Predicate<TestContext> until, int timeoutMs) {
        g.timeoutMs(timeoutMs).waitUntil(label, ctx -> {
            trace(ctx);
            followFacing(ctx);
            timeFrame(ctx);
            return until.test(ctx);
        });
    }

    private static void settle(ScenarioBuilder g) {
        settle(g, 12_000);
    }

    /** Everything played out, nothing held, no move running — on both sides, so the next group starts from rest. */
    private static void settle(ScenarioBuilder g, int timeoutMs) {
        g.step("let go of every key", ctx -> release(ctx));
        watch(
                g,
                "and it is at rest",
                ctx -> nothingPlaying(ctx)
                        && !hasTag(ctx, SnowSwordMoves.ACTING)
                        && ctx.<Recorder>get(SERVER).atRest(),
                timeoutMs);
    }

    private static boolean started(TestContext ctx, List<String> wanted) {
        boolean ok = true;
        for (Recorder side : sides(ctx)) {
            ctx.log(side.side + " " + side.starts + ", hand-overs " + side.handovers + " — " + side.log);
            ok &= side.starts.equals(wanted);
        }
        return ok;
    }

    /** Whether {@code move} took over, on both sides, no earlier than {@code frame} and not much later. */
    /**
     * ⚠️ Late by up to 0.15 and the group's longest frame: a playhead moves a frame at a time, so the frame that crosses
     * a window's end lands anywhere up to a frame past it, and a stalled one (0.16 s under four shards at once in the
     * queen's) lands that much later. Early by {@link #early}.
     */
    private static boolean handedOver(TestContext ctx, String move, float frame) {
        Float longest = ctx.get(LONGEST_FRAME);
        float late = 0.15f + (longest == null ? 0f : longest);
        return handovers(ctx, move, (side, at) -> at >= frame - early(side) && at <= frame + late, "at " + frame);
    }

    private static boolean waitedFor(TestContext ctx, String move, float frame) {
        return handovers(ctx, move, (side, at) -> at >= frame - early(side), "no earlier than " + frame);
    }

    /**
     * How far before the frame a side may read the hand-over. The client — the one that predicts, and the one the player
     * sees — waits for the frame itself. ⚠️ The server is a tick more: it ends the stage before when the client's end
     * reaches it, as Unreal's does (the predicting client's {@code CallServerEndAbility},
     * {@code AbilitySystemComponent_Abilities.cpp:2156} → {@code RemoteEndOrCancelAbility} {@code :2163} → the task's
     * {@code StopPlayingMontage}, {@code AbilityTask_PlayMontageAndWait.cpp:198-209}), and its copy of that stage
     * started a tick behind the client's, when the activation reached it. Recorded (2026-10-02, 6 chains running): the
     * server's stage cut at 1.300, its window shut by the cut, the next stage in; the client's window shut at 1.343. One
     * run in four lands the arrival on the tick before the server's own window would have shut.
     */
    private static float early(Recorder side) {
        return "server".equals(side.side) ? 0.07f : 0.02f;
    }

    private static boolean cutBefore(TestContext ctx, String move, float frame) {
        return handovers(ctx, move, (side, at) -> at < frame, "before " + frame);
    }

    private static boolean handovers(TestContext ctx, String move, BiPredicate<Recorder, Float> wanted, String what) {
        boolean ok = true;
        for (Recorder side : sides(ctx)) {
            Float at = side.handovers.get(move);
            boolean fine = at != null && wanted.test(side, at);
            ctx.log(side.side + ": " + move + " took over at " + at + ", wanted " + what);
            if (!fine) {
                ctx.log(side.side + " played " + side.log);
            }
            ok &= fine;
        }
        return ok;
    }

    private static boolean sections(TestContext ctx, String move, String section) {
        boolean ok = true;
        for (Recorder side : sides(ctx)) {
            String seen = side.sections.get(move);
            ctx.log(side.side + ": " + move + " in " + seen);
            ok &= section.equals(seen);
        }
        return ok;
    }

    // ---- keys ----

    /** Down for (at least) two frames and up — counted in frames, so a slow frame cannot turn a tap into a hold. */
    private static void tap(ScenarioBuilder g, String label, KeySpec key) {
        pressFor(g, label, key, 0);
    }

    /** Down 60 ms, up 90 ms, for {@code ms} — a player mashing the key — then up. */
    private static void mash(ScenarioBuilder g, String label, KeySpec key, int ms) {
        g.step(label, ctx -> {
            ClientKeys.hold(key, 1f);
            ctx.put(PRESSED_AT, System.nanoTime());
        });
        g.timeoutMs(ms + 10_000).waitUntil(label + " :mashing", ctx -> {
            trace(ctx);
            long since = (System.nanoTime() - ctx.<Long>get(PRESSED_AT)) / 1_000_000L;
            ClientKeys.hold(key, since % 150 < 60 ? 1f : 0f);
            return since >= ms;
        });
        g.step(label + " :let go", ctx -> ClientKeys.hold(key, 0f));
    }

    /**
     * A tap whose key comes up just inside {@code move}'s chain window: pressed a little before the window opens, let
     * go as soon as it is open — a tap fires as its key comes up, so it lands in the window's first frames.
     */
    private static void tapIntoWindow(ScenarioBuilder g, String label, KeySpec key, String move) {
        watch(g, label + " :nearly", ctx -> position(ctx, move) > row(move).chainOpens() - 0.1f);
        g.step(label, ctx -> {
            ClientKeys.hold(key, 1f);
            ctx.put(PRESSED_FRAMES, 0);
        });
        g.timeoutMs(10_000).waitUntil(label + " :held", ctx -> {
            trace(ctx);
            int frames = ctx.<Integer>get(PRESSED_FRAMES) + 1;
            ctx.put(PRESSED_FRAMES, frames);
            return frames >= 2 && inChainWindow(ctx, move);
        });
        g.step(label + " :let go", ctx -> ClientKeys.hold(key, 0f));
    }

    private static void hold(ScenarioBuilder g, String label, KeySpec key) {
        pressFor(g, label, key, HOLD_MS);
    }

    private static void pressFor(ScenarioBuilder g, String label, KeySpec key, int ms) {
        g.step(label, ctx -> {
            ClientKeys.hold(key, 1f);
            ctx.put(PRESSED_AT, System.nanoTime());
            ctx.put(PRESSED_FRAMES, 0);
        });
        g.timeoutMs(ms + 10_000).waitUntil(label + " :held", ctx -> {
            trace(ctx);
            int frames = ctx.<Integer>get(PRESSED_FRAMES) + 1;
            ctx.put(PRESSED_FRAMES, frames);
            return frames >= 2 && (System.nanoTime() - ctx.<Long>get(PRESSED_AT)) / 1_000_000L >= ms;
        });
        g.step(label + " :let go", ctx -> ClientKeys.hold(key, 0f));
    }

    private static void release(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.release(player);
        }
        for (KeySpec key : List.of(LIGHT, HEAVY, SKILL, BLOCK, SPRINT)) {
            ClientKeys.hold(key, 0f);
        }
    }

    // ---- reading it ----

    private static SnowSwordExample.Installed built(TestContext ctx) {
        return ctx.get(BUILT);
    }

    @Nullable
    private static AnimationBlueprintComponent blueprint(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    @Nullable
    private static AbilitySystemComponent clientSystem(TestContext ctx) {
        return ctx.mc().player == null ? null : AbilitySystems.of(ctx.mc().player);
    }

    private static boolean hasTag(TestContext ctx, String tag) {
        AbilitySystemComponent system = clientSystem(ctx);
        return system != null && system.hasTag(GameplayTag.of(tag));
    }

    @Nullable
    private static MontageInstance instance(TestContext ctx, String move) {
        var blueprint = blueprint(ctx);
        if (blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if ((SnowSwordExample.PREFIX + move).equals(instance.montage().name()) && instance.isActive()) {
                return instance;
            }
        }
        return null;
    }

    /**
     * Whether {@code move} is past where its chain window opens — its last blow ({@code Move.chainOpens}) — so that a
     * press now is the next stage; a press before it is dropped.
     */
    private static boolean inChainWindow(TestContext ctx, String move) {
        return position(ctx, move) > row(move).chainOpens() + 0.03f;
    }

    private static SnowSwordMoves.Move row(String move) {
        return SnowSwordMoves.MOVES.stream()
                .filter(m -> m.name().equals(move))
                .findFirst()
                .orElseThrow();
    }

    /** Whether the client's combo has a move waiting for the playing one's cancel point. */
    private static boolean aMoveWaits(TestContext ctx) {
        AbilitySystemComponent system = clientSystem(ctx);
        if (system == null) {
            return false;
        }
        for (var spec : system.abilities()) {
            var combo = system.goingCombo(spec);
            if (combo != null && combo.pendingMove() != null) {
                return true;
            }
        }
        return false;
    }

    /** How far into its montage {@code move} is, or −1 while it is not playing. */
    private static float position(TestContext ctx, String move) {
        MontageInstance instance = instance(ctx, move);
        return instance == null ? -1f : instance.position();
    }

    private static String section(TestContext ctx, String move) {
        MontageInstance instance = instance(ctx, move);
        return instance == null ? "" : instance.currentSection();
    }

    private static boolean nothingPlaying(TestContext ctx) {
        var blueprint = blueprint(ctx);
        return blueprint == null || blueprint.montages().instances().isEmpty();
    }

    private static String activeState(TestContext ctx) {
        var blueprint = blueprint(ctx);
        var instance = blueprint == null ? null : blueprint.instance();
        return instance == null ? "" : instance.activeStateName();
    }

    /**
     * Where the hips are drawn, off the body's feet in its own space — the {@code Root} joint of the posed model.
     * Null before there is a pose.
     */
    @Nullable
    private static Vector3f hips(TestContext ctx) {
        var blueprint = blueprint(ctx);
        var skeleton = blueprint == null ? null : blueprint.poseSkeleton();
        var pose = blueprint == null ? null : blueprint.modelPose();
        if (skeleton == null || pose == null) {
            return null;
        }
        int joint = skeleton.indexOf("Root");
        return joint < 0 || joint >= pose.size() ? null : pose.matrix(joint).getTranslation(new Vector3f());
    }

    /** Notes the state the machine is in, if it changed, and whether it is {@code wanted}. */
    private static boolean reached(TestContext ctx, String wanted) {
        String state = activeState(ctx);
        List<String> states = ctx.get(STATES);
        if (!state.isEmpty() && (states.isEmpty() || !states.getLast().equals(state))) {
            states.add(state);
        }
        return wanted.equals(state);
    }

    /** The states seen, from the first that was not standing. */
    private static List<String> moving(TestContext ctx) {
        List<String> states = ctx.get(STATES);
        int first = 0;
        while (first < states.size() && SnowSwordExample.IDLE.equals(states.get(first))) {
            first++;
        }
        List<String> seen = states.subList(first, states.size());
        ctx.log("states " + seen);
        return seen;
    }

    private static void remember(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        ctx.put(
                FROM_XZ,
                player == null ? new double[] {Double.NaN, Double.NaN} : new double[] {player.getX(), player.getZ()});
    }

    private static double moved(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        double[] from = ctx.get(FROM_XZ);
        return player == null ? Double.NaN : Math.hypot(player.getX() - from[0], player.getZ() - from[1]);
    }

    @Nullable
    private static net.minecraft.world.entity.LivingEntity pig(TestContext ctx) {
        Integer id = ctx.get(PIG);
        Entity entity =
                id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
        return entity instanceof net.minecraft.world.entity.LivingEntity living ? living : null;
    }

    /** Every pair of state notifies that share a track and overlap in time. */
    private static List<String> overlaps(String name, Montage montage) {
        List<String> clashes = new ArrayList<>();
        for (int i = 0; i < montage.notifyCount(); i++) {
            NotifyEvent a = montage.notify(i);
            if (!a.isState()) {
                continue;
            }
            for (int j = i + 1; j < montage.notifyCount(); j++) {
                NotifyEvent b = montage.notify(j);
                if (b.isState() && a.track() == b.track() && a.time() < b.endTime() && b.time() < a.endTime()) {
                    clashes.add(name + " track " + a.track() + ": [" + a.time() + ", " + a.endTime() + "] and ["
                            + b.time() + ", " + b.endTime() + "]");
                }
            }
        }
        return clashes;
    }
}
