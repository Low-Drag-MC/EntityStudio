package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.combo.ComboWindows;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.gui.editor.example.AresMoves;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenInput;
import com.lowdragmc.entitystudio.gui.editor.example.GroundReticle;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ComboGraphResource;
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
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifies;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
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
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The Wither Queen, worn and played</b> — every row of the combo table pressed through the real
 * keyboard path, and what each press started read off both the player's client and the server.
 *
 * <p>⚠️ <b>What is asserted is the order moves started in and where each one took over</b>, on both
 * sides. "A montage played" is true of a press that cut the swing before it as well as of one that
 * waited for its blow, so the chain is checked by where the stage before was when the next began —
 * the committed windows end at measured frames ({@link AresMoves}), and a stage that took over
 * anywhere else would say so here. The server's list being the same as the client's is what says the
 * predictions were accepted rather than played and taken back.
 *
 * <p>⚠️ <b>Each side is written down on its own thread</b> ({@link Recorder}): the server's montage list
 * and tag counts are never walked from this one.
 */
@LDLRegisterClient(
        name = "es_ares_wither_queen",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AresWitherQueenScenario implements UIScenario {

    private static final String MOUNT = "body";
    private static final String BUILT = "es.ares.built";
    private static final String STATES = "es.ares.states";
    private static final String CLIENT = "es.ares.client";
    private static final String SERVER = "es.ares.server";
    private static final String FROM_XZ = "es.ares.from_xz";
    private static final String STOPPED_AT = "es.ares.stopped_at";

    private static final KeySpec ATTACK = KeySpec.raw(AresWitherQueenInput.ATTACK_KEY);
    private static final KeySpec SKILL = KeySpec.raw(AresWitherQueenInput.SKILL_KEY);
    private static final KeySpec DODGE = KeySpec.raw(AresWitherQueenInput.DODGE_KEY);
    private static final KeySpec BLOCK = KeySpec.raw(AresWitherQueenInput.BLOCK_KEY);
    /** While the ultimate's circle is up: puts it down — the attack's own button, which it takes while aiming. */
    private static final KeySpec CONFIRM = KeySpec.raw(GroundReticle.CONFIRM_KEY);
    /** And takes it away — the block's button. */
    private static final KeySpec CANCEL = KeySpec.raw(GroundReticle.CANCEL_KEY);
    /**
     * How long a confirm or a cancel click is held: well inside a tap, and long enough that the aim's keys are
     * gone while it is still down — so what those buttons mean again under it is what hears it come up.
     */
    private static final int CLICK_MS = 150;
    /** How far down she looks to aim the ultimate: its circle a few blocks out on the ground, not at its range. */
    private static final float AIM_PITCH = 20f;
    /** Vanilla's sprint — what the running groups hold, for the sprint itself. */
    private static final KeySpec SPRINT = KeySpec.vanilla("key.sprint");

    private static final KeySpec SNEAK = KeySpec.vanilla("key.sneak");

    private static final String FACING_BEFORE = "es.ares.facing_before";
    private static final String PIG = "es.ares.pig";
    private static final String PIG_HEALTH = "es.ares.pig_health";
    private static final String PIG_LOST = "es.ares.pig_lost";
    private static final String PIG_BLAMED = "es.ares.pig_blamed";
    /** Where the blade comes down in the first stage, from where she stands — see {@link #blows}. */
    private static final double PIG_AHEAD = 2.5;

    private static final String PAUSED_AT = "es.ares.paused_at";
    private static final String PRESSED_AT = "es.ares.pressed_at";
    private static final String PRESSED_FRAMES = "es.ares.pressed_frames";
    /** Well past the hold's threshold. */
    private static final int HOLD_MS = (int) (AresWitherQueenInput.HOLD_SECONDS * 1000f) + 250;
    /**
     * What she is granted: the two keys' combos, the ultimate, the dodge, the block and the parry, and the two reactions
     * to a blow.
     */
    private static final int ABILITIES = 3 + 5;
    /** What plays: every move, the dodge, the block and the parry, and the stagger. */
    private static final int MONTAGES = AresMoves.MOVES.size() + 4;

    private static final String STRUCK = "es.ares.struck";
    private static final String DIFFICULTY = "es.ares.difficulty";
    private static final String SPAWNING = "es.ares.spawning";
    private static final String ARROWS = "es.ares.arrows";
    private static final String ARROW_COUNTER = "es.ares.arrow_counter";
    private static final String SKELETON = "es.ares.skeleton";
    /** The server's game time when the skeleton was put down, and how many ticks its four arrows took. */
    private static final String ARROWS_FROM = "es.ares.arrows_from";

    private static final String ARROWS_TOOK = "es.ares.arrows_took";
    /** A minute of the server's: three times what four arrows take, misses and all. */
    private static final long ARROW_TICKS = 1200;

    private static final String HEALTH_BEFORE = "es.ares.health_before";
    private static final String COLD_CLIP = "es.ares.cold_clip";
    private static final String READ_BEFORE = "es.ares.read_before";
    private static final String OPEN_MS = "es.ares.open_ms";
    private static final String OPEN_STARTED = "es.ares.open_started";
    private static final String HEALTH_AFTER = "es.ares.health_after";
    private static final String TRAIL_BEFORE = "es.ares.trail_before";
    private static final String BAR_WORN_AT = "es.ares.bar_worn_at";
    private static final String STRUCK_AT = "es.ares.struck_at";
    private static final String GROUND = "es.ares.ground";
    /** A zombie's blow on normal. */
    private static final float BLOW = 3f;

    /**
     * A modifier as a player presses it: the key itself, which picks the row, and the vanilla mapping
     * bound to it — ctrl is vanilla's sprint, shift its sneak — which the row must not care about.
     */
    private enum Modifier {
        SPRINT(AresWitherQueenInput.SPRINT_MODIFIER_KEY, AresWitherQueenScenario.SPRINT),
        CROUCH(AresWitherQueenInput.CROUCH_MODIFIER_KEY, AresWitherQueenScenario.SNEAK);

        final KeySpec key;
        final KeySpec vanilla;

        Modifier(String key, KeySpec vanilla) {
            this.key = KeySpec.raw(key);
            this.vanilla = vanilla;
        }

        void hold(boolean down) {
            ClientKeys.hold(key, down ? 1f : 0f);
            ClientKeys.hold(vanilla, down ? 1f : 0f);
        }
    }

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

        s.settleMs(1500).step("build the Wither Queen", ctx -> {
            AresWitherQueenExample.Installed built = AresWitherQueenExample.install();
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefabRef() + ", set " + built.abilitySetRef());
        });

        s.group("it built what the table says", g -> g.check(
                        "a montage for every move, the dodge, the block, the parry and the stagger; an ability for each "
                                + "key's combo, the ultimate, the dodge, the block, the parry and the reactions",
                        ctx -> {
                            ctx.log(built(ctx).montages().size() + " montages, "
                                    + built(ctx).abilities().size() + " abilities, wanted " + MONTAGES + " and "
                                    + ABILITIES);
                            return built(ctx).montages().size() == MONTAGES
                                    && built(ctx).abilities().size() == ABILITIES;
                        })
                // ⭐ the two combo graphs: every row of its key a box playing its montage — its cancel point marked on
                // it where its committed part ends — every way on an arrow
                .check("each key's combo graph: a box per move of its key, an arrow per way on", ctx -> {
                    List<String> wrong = new ArrayList<>();
                    for (AresMoves.Kind kind : AresMoves.Kind.values()) {
                        String name = AresWitherQueenExample.comboName(kind);
                        var graph = AssetLookup.findByRef(
                                ComboGraphResource.INSTANCE, built(ctx).combos().get(name));
                        if (graph == null) {
                            wrong.add(name + ": not in the library");
                            continue;
                        }
                        for (AresMoves.Move move : AresMoves.comboMoves(kind)) {
                            var box = graph.moveNamed(move.name());
                            Montage played =
                                    box == null ? null : AssetLookup.findByRef(MontageResource.INSTANCE, box.montage());
                            if (box == null
                                    || played == null
                                    || !box.montage()
                                            .equals(built(ctx).montages().get(move.name()))
                                    || Math.abs(ComboWindows.of(played).cancelPoint()
                                                    - Math.min(move.committedUntil(), played.length()))
                                            > 1e-4f) {
                                wrong.add(name + ": " + move.name());
                            }
                        }
                        if (graph.moves().size() != AresMoves.comboMoves(kind).size()
                                || graph.links().size()
                                        != AresMoves.comboWays(kind).size()) {
                            wrong.add(name + ": " + graph.moves().size() + " boxes, "
                                    + graph.links().size() + " arrows");
                        }
                    }
                    ctx.log("wrong: " + wrong);
                    return wrong.isEmpty();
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
                // ⭐ The blows: a window over every stretch the blade swings, on a track of their own —
                // called Attack — and sweeping the blade and nothing else
                .check("every blow is an Attack Window on the Attack track, alone there, sweeping the blade", ctx -> {
                    List<String> wrong = new ArrayList<>();
                    int windows = 0;
                    int attackTrack = AresWitherQueenExample.ATTACK_TRACK;
                    for (AresMoves.Move move : AresMoves.MOVES) {
                        Montage montage = AssetLookup.findByRef(
                                MontageResource.INSTANCE, built(ctx).montages().get(move.name()));
                        if (montage == null) {
                            wrong.add(move.name() + ": not in the library");
                            continue;
                        }
                        int found = 0;
                        int beams = 0;
                        for (int i = 0; i < montage.notifyCount(); i++) {
                            NotifyEvent event = montage.notify(i);
                            boolean window = event.instance() instanceof AttackNotify;
                            if (window != (event.track() == attackTrack)) {
                                wrong.add(move.name() + ": " + event.label() + " on track " + event.track());
                            }
                            if (event.instance() instanceof AttackNotify attack
                                    && attack.sourceMode() == AttackNotify.SourceMode.SHAPE) {
                                beams++;
                            } else if (event.instance() instanceof AttackNotify attack) {
                                found++;
                                if (!AresMoves.WEAPON_COLLIDER.equals(attack.sourceUnder())) {
                                    wrong.add(move.name() + ": sweeps under '" + attack.sourceUnder() + "'");
                                }
                            }
                        }
                        if (found != move.blows().size()) {
                            wrong.add(move.name() + ": " + found + " windows for "
                                    + move.blows().size() + " blows");
                        }
                        if (beams != (move.beam() == null ? 0 : 1)) {
                            wrong.add(move.name() + ": " + beams + " beams");
                        }
                        var tracks = montage.notifyTracks();
                        if (tracks.length <= attackTrack || !"Attack".equals(tracks[attackTrack].name())) {
                            wrong.add(move.name() + ": its track " + attackTrack + " is not called Attack");
                        }
                        windows += found;
                    }
                    ctx.log(windows + " blow windows; wrong: " + wrong);
                    return wrong.isEmpty() && windows > 0;
                })
                // ⚠️ Her own folder, not the library's: every asset she has, and a provider on it for each of
                // their types — what makes the resource panels list her apart
                .check("every asset of hers is in her own folder, listed for each of their types", ctx -> {
                    AresWitherQueenExample.Installed built = built(ctx);
                    String marker = "/ldlib2/resources/" + built.folder() + "/";
                    List<String> refs = new ArrayList<>(List.of(
                            built.blueprintRef(),
                            built.walkSpaceRef(),
                            built.abilitySetRef(),
                            built.tagTableRef(),
                            built.input().contextRef(),
                            built.input().scriptRef(),
                            built.input().dodgeAction(),
                            built.input().blockAction(),
                            built.guardScriptRef()));
                    refs.addAll(built.montages().values());
                    refs.addAll(built.abilities().values());
                    refs.addAll(built.combos().values());
                    refs.addAll(built.effects().values());
                    refs.addAll(built.input().actions().values());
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
                            TagTableResource.INSTANCE,
                            EffectResource.INSTANCE,
                            ComboGraphResource.INSTANCE)) {
                        boolean listed = type.getResourceInstance().getCustomProviders().values().stream()
                                .flatMap(List::stream)
                                .anyMatch(provider -> provider instanceof FileResourceProvider<?> files
                                        && files.resourceLocation.getName().equals(built.folder()));
                        if (!listed) {
                            unlisted.add(type.getName());
                        }
                    }
                    ctx.log(refs.size() + " assets; outside her folder " + outside + "; types not listing it "
                            + unlisted);
                    return outside.isEmpty() && unlisted.isEmpty();
                })
                .check("and none of hers is left in the library's own folder", ctx -> {
                    java.io.File[] left = new java.io.File(ResourceFolders.root(), ResourceFolders.LIBRARY)
                            .listFiles((dir, name) -> name.startsWith(AresWitherQueenExample.PREFIX));
                    ctx.log("left in global: " + (left == null ? "[]" : java.util.Arrays.toString(left)));
                    return left == null || left.length == 0;
                })
                .check("her tags are declared, each with what it means", ctx -> {
                    List<String> undeclared = new ArrayList<>();
                    for (var entry : AresMoves.tagTable()) {
                        GameplayTag tag = com.lowdragmc.entitystudio.core.tags.GameplayTags.lookup(entry.name());
                        if (tag == null || tag.comment().isEmpty()) {
                            undeclared.add(entry.name());
                        }
                    }
                    var table = AssetLookup.findByRef(
                            TagTableResource.INSTANCE, built(ctx).tagTableRef());
                    ctx.log(AresMoves.tagTable().size() + " tags; undeclared " + undeclared + "; table "
                            + (table == null
                                    ? "missing"
                                    : table.toTable().entries().size() + " rows"));
                    return undeclared.isEmpty()
                            && table != null
                            && table.toTable().entries().size()
                                    == AresMoves.tagTable().size();
                })
                // ⚠️⚠️ The block turned right, snapped front and ended facing left, and the small laser went
                // off to the right: the importer lifted her centre of mass's sway and turn out of these
                // in-place clips, because it chose the root motion joint clip by clip and her Root stands
                // still in them. One joint for the file now — and these carry nothing to lift
                .check("her in-place moves take no travel and no turn from their pose", ctx -> {
                    List<String> lifted = new ArrayList<>();
                    for (String move :
                            List.of(AresWitherQueenExample.BLOCK, AresWitherQueenExample.PARRY, "SmallLaser")) {
                        Montage montage = AssetLookup.findByRef(
                                MontageResource.INSTANCE, built(ctx).montages().get(move));
                        if (montage == null) {
                            lifted.add(move + ": no montage");
                            continue;
                        }
                        for (var segment : montage.slotTrack(0).segments()) {
                            var clip = AssetLookup.findByRef(ClipResource.INSTANCE, segment.clipName());
                            if (clip == null || !clip.enableRootMotion()) {
                                lifted.add(move + "/" + segment.clipName()
                                        + (clip == null ? " missing" : " does not hold the body"));
                                continue;
                            }
                            // Root's constant channel still makes a track: it must carry nothing
                            var motion = clip.rootMotion();
                            if (motion == null) {
                                continue;
                            }
                            float travel = motion.samplePosition(clip.duration(), new org.joml.Vector3f())
                                    .distance(motion.samplePosition(0f, new org.joml.Vector3f()));
                            float turn = motion.rotation() == null
                                    ? 0f
                                    : Math.abs(motion.deltaYawBetween(0f, clip.duration(), false));
                            if (!"Root".equals(motion.jointName()) || travel > 1e-3f || turn > 1e-3f) {
                                lifted.add(move + "/" + segment.clipName() + " lifts " + travel + " and " + turn
                                        + " rad from " + motion.jointName());
                            }
                        }
                    }
                    ctx.log("lifting or loose: " + lifted);
                    return lifted.isEmpty();
                })
                .check("the set grants every one, and only the block from a key", ctx -> {
                    AbilitySetDef set = AssetPickers.find(
                            ESAssetKinds.ABILITY_SET, built(ctx).abilitySetRef());
                    if (set == null) {
                        return false;
                    }
                    List<AbilitySetDef.Entry> keyed = set.abilities().stream()
                            .filter(e -> e.inputId() != AbilitySpec.NO_INPUT)
                            .toList();
                    ctx.log(set.abilities().size() + " rows, on an input " + keyed);
                    return set.abilities().size() == ABILITIES
                            && keyed.size() == 1
                            && keyed.getFirst().inputId() == AresMoves.BLOCK_INPUT
                            && keyed.getFirst()
                                    .ability()
                                    .equals(built(ctx).abilities().get(AresWitherQueenExample.BLOCK));
                })
                // ⭐ as they were fitted in the editor: the beam over its own box, striking again every half second
                // with its number on it, and the FX over the same stretch on a track of its own
                .check("the big laser has its beam and its FX as they were fitted", ctx -> {
                    Montage montage = AssetLookup.findByRef(
                            MontageResource.INSTANCE, built(ctx).montages().get("BigLaser"));
                    if (montage == null) {
                        return false;
                    }
                    NotifyEvent beam = null;
                    NotifyEvent fx = null;
                    for (int i = 0; i < montage.notifyCount(); i++) {
                        NotifyEvent event = montage.notify(i);
                        if (event.instance() instanceof AttackNotify attack
                                && attack.sourceMode() == AttackNotify.SourceMode.SHAPE) {
                            beam = event;
                        } else if (event.instance()
                                instanceof com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify) {
                            fx = event;
                        }
                    }
                    if (beam == null || fx == null) {
                        ctx.log("beam " + beam + ", fx " + fx);
                        return false;
                    }
                    AttackNotify attack = (AttackNotify) beam.instance();
                    var shown = (com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify) fx.instance();
                    float worth = attack.actions().setByCaller.stream()
                            .filter(row -> row.tag.equals(
                                    com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DAMAGE_TAG))
                            .map(row -> row.value)
                            .findFirst()
                            .orElse(-1f);
                    ctx.log("beam " + beam.time() + "+" + beam.duration() + " box " + attack.shape().shape.halfExtents
                            + " at " + attack.shape().offset + " every " + attack.rules().reHitSeconds + " worth "
                            + worth
                            + "; fx " + shown.fx() + " " + fx.time() + "+" + fx.duration() + " at "
                            + shown.locationOffset()
                            + " turned " + shown.rotationOffset() + " on '" + montage.notifyTracks()[fx.track()].name()
                            + "'");
                    return Math.abs(beam.time() - 49f / 30f) < 1e-4f
                            && Math.abs(beam.endTime() - 123f / 30f) < 1e-4f
                            && Math.abs(attack.shape().shape.halfExtents.z - 6.342624f) < 1e-4f
                            && Math.abs(attack.shape().offset.z + 7.5775933f) < 1e-4f
                            && Math.abs(attack.rules().reHitSeconds - AresMoves.BEAM_REHIT_SECONDS) < 1e-6f
                            && Math.abs(worth - AresMoves.BEAM_DAMAGE) < 1e-6f
                            && "photon:ares_wither_queen/laser".equals(shown.fx())
                            && Math.abs(fx.time() - beam.time()) < 1e-4f
                            && Math.abs(fx.endTime() - beam.endTime()) < 1e-4f
                            && Math.abs(shown.rotationOffset().y - 180f) < 1e-4f
                            && AresWitherQueenExample.FX_TRACK.equals(montage.notifyTracks()[fx.track()].name());
                })
                .check("the summon fires its heal at the swipe, on a track of its own", ctx -> {
                    Montage montage = AssetLookup.findByRef(
                            MontageResource.INSTANCE, built(ctx).montages().get("SkillB"));
                    if (montage == null) {
                        return false;
                    }
                    for (int i = 0; i < montage.notifyCount(); i++) {
                        NotifyEvent event = montage.notify(i);
                        if (event.instance()
                                instanceof com.lowdragmc.entitystudio.runtime.notify.MontageNotify notify) {
                            ctx.log(notify.name() + " at " + event.time() + " on '"
                                    + montage.notifyTracks()[event.track()].name() + "'");
                            return AresMoves.HEAL.equals(notify.name())
                                    && Math.abs(event.time() - 0.82f) < 1e-4f
                                    && AresWitherQueenExample.CAST_TRACK.equals(
                                            montage.notifyTracks()[event.track()].name());
                        }
                    }
                    return false;
                })
                // ⭐ the ultimate's aim: carried to the point and turned to it by warp windows, the vortex raised and
                // blown apart by two notifies on its cast track, and the vortex a Radial Force of the table's numbers
                .check(
                        "the ultimate is aimed: its carry, its turn, its pull and its blast as the table has them",
                        ctx -> {
                            AresMoves.Move ultimate = AresMoves.MOVES.stream()
                                    .filter(move -> move.aimed() != null)
                                    .findFirst()
                                    .orElse(null);
                            Montage montage = ultimate == null
                                    ? null
                                    : AssetLookup.findByRef(
                                            MontageResource.INSTANCE,
                                            built(ctx).montages().get(ultimate.name()));
                            if (montage == null) {
                                return false;
                            }
                            AresMoves.Aimed aimed = ultimate.aimed();
                            List<String> seen = new ArrayList<>();
                            List<String> wrong = new ArrayList<>();
                            int windows = 0;
                            for (int i = 0; i < montage.notifyCount(); i++) {
                                NotifyEvent event = montage.notify(i);
                                String track = montage.notifyTracks()[event.track()].name();
                                if (event.instance()
                                        instanceof com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify warp) {
                                    windows++;
                                    var bent = (com.lowdragmc.entitystudio.core.warp.WarpModifier) warp.warpModifier();
                                    seen.add(track + " " + event.time() + "–" + event.endTime()
                                            + (bent.warpTranslation ? " carries" : "")
                                            + (bent.warpRotation ? " turns" : ""));
                                    boolean row = aimed.warps().stream()
                                            .anyMatch(w -> Math.abs(w.from() - event.time()) < 1e-4f
                                                    && Math.abs(w.to() - event.endTime()) < 1e-4f
                                                    && w.carries() == bent.warpTranslation
                                                    && w.turns() == bent.warpRotation
                                                    && bent.warpTargetName.equals(
                                                            w.above()
                                                                    ? AresMoves.WARP_TARGET_ABOVE
                                                                    : AresMoves.WARP_TARGET));
                                    String wantedTrack = bent.warpTranslation
                                            ? AresWitherQueenExample.WARP_TRACK
                                            : AresWitherQueenExample.TURN_TRACK;
                                    // ⚠️ height and all: across the ground alone shears a rising clip's rise away
                                    if (!row || !wantedTrack.equals(track) || bent.ignoreVertical) {
                                        wrong.add(track + " " + event.time());
                                    }
                                } else if (event.instance()
                                        instanceof com.lowdragmc.entitystudio.runtime.notify.MontageNotify notify) {
                                    seen.add(track + " " + notify.name() + " at " + event.time());
                                    // the pull, and nothing else: the vortex bursts by itself
                                    float wanted = AresMoves.PULL.equals(notify.name())
                                            ? aimed.vortex().pullAt()
                                            : -1f;
                                    if (wanted < 0f
                                            || Math.abs(event.time() - wanted) > 1e-4f
                                            || !AresWitherQueenExample.CAST_TRACK.equals(track)) {
                                        wrong.add(notify.name() + " at " + event.time() + " on " + track);
                                    }
                                }
                            }
                            ESObject vortex = built(ctx).vortexRef() == null
                                    ? null
                                    : ESAssets.client()
                                            .get(
                                                    ESAssetKinds.PREFAB,
                                                    built(ctx).vortexRef().toString());
                            var force = vortex == null
                                    ? null
                                    : vortex.getComponent(
                                            com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent.class);
                            var look = vortex == null
                                    ? null
                                    : vortex.getComponent(
                                            com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent.class);
                            var own = vortex == null
                                    ? null
                                    : vortex.getComponent(
                                            com.lowdragmc.entitystudio.runtime.script.ScriptComponent.class);
                            AresMoves.Vortex table = aimed.vortex();
                            ctx.log("seen " + seen + "; wrong " + wrong + "; vortex "
                                    + (force == null
                                            ? "missing"
                                            : force.radius() + " eye " + force.innerRadius() + " pull "
                                                    + force.forceStrength() + " shove " + force.impulseStrength())
                                    + ", showing " + (look == null ? "nothing" : look.fx())
                                    + ", run by " + (own == null ? "nothing" : own.scriptRef()));
                            return wrong.isEmpty()
                                    && windows == aimed.warps().size()
                                    && seen.size() == windows + 1
                                    && force != null
                                    && force.radius() == table.radius()
                                    && force.innerRadius() == table.eye()
                                    && force.forceStrength() == table.pull()
                                    && force.impulseStrength() == table.blastImpulse()
                                    && look != null
                                    && table.fx().equals(look.fx())
                                    && look.playOnEnable()
                                    && !look.loop()
                                    && own != null
                                    && !own.scriptRef().isEmpty();
                        })
                // ⭐ every FX as it was fitted in the editor: each row of the table, fired once or over its stretch,
                // placed, scaled and paced as it says, on the move's vfx track
                .check("every move shows its FX as the table has them, on its vfx track", ctx -> {
                    List<String> wrong = new ArrayList<>();
                    int shownAll = 0;
                    for (AresMoves.Move move : AresMoves.MOVES) {
                        Montage montage = AssetLookup.findByRef(
                                MontageResource.INSTANCE, built(ctx).montages().get(move.name()));
                        if (montage == null) {
                            wrong.add(move.name() + ": no montage");
                            continue;
                        }
                        List<NotifyEvent> shown = new ArrayList<>();
                        for (int i = 0; i < montage.notifyCount(); i++) {
                            if (montage.notify(i).instance()
                                    instanceof com.lowdragmc.entitystudio.client.notify.PlaysPhotonFx) {
                                shown.add(montage.notify(i));
                            }
                        }
                        shownAll += shown.size();
                        if (shown.size() != move.fx().size()) {
                            wrong.add(move.name() + ": " + shown.size() + " FX for "
                                    + move.fx().size());
                            continue;
                        }
                        for (int i = 0; i < shown.size(); i++) {
                            NotifyEvent event = shown.get(i);
                            AresMoves.Fx fx = move.fx().get(i);
                            var plays = (com.lowdragmc.entitystudio.client.notify.PlaysPhotonFx) event.instance();
                            boolean window =
                                    plays instanceof com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify;
                            if (!fx.fx().equals(plays.fx())
                                    || window != fx.window()
                                    || Math.abs(event.time() - fx.at()) > 1e-4f
                                    || window && Math.abs(event.duration() - fx.length()) > 1e-4f
                                    || !plays.locationOffset().equals(fx.offset(), 1e-5f)
                                    || !plays.rotationOffset().equals(fx.rotation(), 1e-4f)
                                    || Math.abs(plays.scale().x - fx.scale()) > 1e-5f
                                    || Math.abs(plays.playRate() - fx.playRate()) > 1e-5f
                                    || !AresWitherQueenExample.FX_TRACK.equals(
                                            montage.notifyTracks()[event.track()].name())) {
                                wrong.add(move.name() + ": " + plays.fx() + " at " + event.time());
                            }
                        }
                    }
                    ctx.log(shownAll + " FX; "
                            + (wrong.isEmpty() ? "all as the table has them" : String.join("; ", wrong)));
                    return wrong.isEmpty() && shownAll >= 12;
                })
                // and the spark of a blow the block takes, a hair into its hit — never on the end's last frame
                .check("the block's hit plays the spark's cue, just inside it", ctx -> {
                    Montage montage = AssetLookup.findByRef(
                            MontageResource.INSTANCE, built(ctx).montages().get(AresWitherQueenExample.BLOCK));
                    if (montage == null || montage.sectionIndex(AresMoves.BLOCK_HIT) < 0) {
                        return false;
                    }
                    float hitAt = montage.sectionStart(montage.sectionIndex(AresMoves.BLOCK_HIT));
                    for (int i = 0; i < montage.notifyCount(); i++) {
                        NotifyEvent event = montage.notify(i);
                        if (event.instance() instanceof GameplayCueNotifies.Burst spark) {
                            ctx.log(spark.gameplayCue() + " at " + event.time() + ", the hit from " + hitAt);
                            return AresMoves.BLOCK_HIT_CUE.equals(
                                            spark.gameplayCue().name())
                                    && event.time() > hitAt
                                    && event.time() < hitAt + 0.05f;
                        }
                    }
                    return false;
                })
                // and the cue looks as the FX notify it took over from did: the spark in front of her chest, following
                // her
                .check("the spark's cue is the FX, in front of her chest, following her", ctx -> {
                    GameplayCueNotify found =
                            GameplayCueManager.notifyFor(ESAssets.client(), GameplayTag.of(AresMoves.BLOCK_HIT_CUE));
                    ctx.log("the cue " + found);
                    if (!(found instanceof GameplayCueNotifyDef def)
                            || def.style() != GameplayCueNotifyDef.Style.BURST
                            || def.burst().particles().size() != 1) {
                        return false;
                    }
                    CueParticle spark = def.burst().particles().getFirst();
                    return AresMoves.BLOCK_HIT_FX.equals(spark.fx())
                            && spark.bone().isEmpty()
                            && spark.attached()
                            && spark.offset().equals(AresMoves.BLOCK_HIT_FX_OFFSET);
                })
                // a blow the block takes is a jump to its hit, which runs back into the loop, and a lowered block
                // never runs on into it
                .check("the block has a hit that leads back into its loop, after an end that leads nowhere", ctx -> {
                    Montage montage = AssetLookup.findByRef(
                            MontageResource.INSTANCE, built(ctx).montages().get(AresWitherQueenExample.BLOCK));
                    if (montage == null) {
                        return false;
                    }
                    int hit = montage.sectionIndex(AresMoves.BLOCK_HIT);
                    int end = montage.sectionIndex(AresMoves.BLOCK_END);
                    ctx.log("hit #" + hit + " → "
                            + (hit < 0 ? "-" : montage.section(hit).next()) + ", end #" + end + " → "
                            + (end < 0 ? "-" : montage.section(end).next()));
                    return hit > end
                            && end >= 0
                            && AresMoves.BLOCK_LOOP.equals(montage.section(hit).next())
                            && !montage.section(end).hasNext();
                })
                // the server alone knows a blow landed: it starts them, and her player's client runs them after it
                .check("the two reactions are the server's to start", ctx -> {
                    List<String> wrong = new ArrayList<>();
                    for (String reaction : List.of(AresWitherQueenExample.BLOCKED, AresWitherQueenExample.HIT_REACT)) {
                        var def = AssetPickers.find(
                                ESAssetKinds.ABILITY, built(ctx).abilities().get(reaction));
                        var policy = def == null ? null : def.settings().net().executionPolicy();
                        if (policy != com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy.SERVER_INITIATED) {
                            wrong.add(reaction + ": " + policy);
                        }
                    }
                    ctx.log("not server initiated: " + wrong);
                    return wrong.isEmpty();
                }));

        // ⚠️⚠️ Reported: "首次打开montage的editor好久，完全就是阻塞了线程". Her montages' clips are in her own
        // folder, which the library lists last — so a lookup that walks the library to find one reads every
        // clip in front of it, on the render thread. A clip of the library's own that nothing has read is
        // the witness: opening her montage must leave it unread
        s.group("opening her big laser's montage reads the clip it plays, and none of the library's", g -> {
            g.step("find a clip in the library nothing has read yet", ctx -> {
                FileResourceProvider<?> library = ResourceFolders.library(ClipResource.INSTANCE);
                ctx.require("the library has a clip folder", library != null);
                String cold = null;
                for (var entry : library) {
                    if (!library.getContents().containsKey(entry.getKey())) {
                        cold = entry.getKey().getPathWithType();
                        break;
                    }
                }
                ctx.require("some clip of the library is unread", cold != null);
                ctx.put(COLD_CLIP, cold);
                ctx.put(READ_BEFORE, library.getContents().size());
            });
            g.step("open the montage from her folder", ctx -> {
                var provider = ResourceFolders.folder(MontageResource.INSTANCE, AresWitherQueenExample.FOLDER);
                ctx.require(
                        "her montage panel is there",
                        EsUiTest.openResourceType(ctx, MontageResource.INSTANCE, provider));
                var panel = EsUiTest.providerContainer(ctx, MontageResource.INSTANCE, provider);
                ctx.require(
                        "and on screen",
                        panel instanceof com.lowdragmc.entitystudio.gui.editor.montage.MontageProviderContainer);
                long started = System.nanoTime();
                ctx.put(OPEN_STARTED, started);
                ((com.lowdragmc.entitystudio.gui.editor.montage.MontageProviderContainer) panel)
                        .openForEdit(com.lowdragmc.lowdraglib2.editor.resource.IResourcePath.parse(
                                built(ctx).montages().get("BigLaser")));
                ctx.put(OPEN_MS, (System.nanoTime() - started) / 1_000_000L);
            });
            g.timeoutMs(30_000).waitUntil("its editor is up, previewing on her rig", ctx -> {
                var view = EsUiTest.montageView(ctx);
                boolean ready = view != null && view.preview().skeleton() != null;
                if (ready) {
                    ctx.log("previewing " + (System.nanoTime() - ctx.<Long>get(OPEN_STARTED)) / 1_000_000L
                            + " ms after it was asked for");
                }
                return ready;
            });
            g.check("and the library's clips are as unread as they were", ctx -> {
                FileResourceProvider<?> library = ResourceFolders.library(ClipResource.INSTANCE);
                String cold = ctx.get(COLD_CLIP);
                boolean unread = library.getContents().keySet().stream()
                        .noneMatch(path -> path.getPathWithType().equals(cold));
                ctx.log("opened in " + ctx.<Long>get(OPEN_MS) + " ms; the library's read clips "
                        + ctx.<Integer>get(READ_BEFORE) + " → "
                        + library.getContents().size() + "; " + cold + (unread ? " still unread" : " read"));
                return unread;
            });
            // ⚠️ And the lookup itself, LDLib2's: asking where a clip that has been read lives must look among
            // what has been read, not read everything listed in front of it — an asset picker asks it of
            // every clip picked
            g.check("and asking where one of her clips lives reads none of the library's either", ctx -> {
                FileResourceProvider<?> library = ResourceFolders.library(ClipResource.INSTANCE);
                Montage montage = AssetLookup.findByRef(
                        MontageResource.INSTANCE, built(ctx).montages().get("BigLaser"));
                String ref = montage.slotTrack(0).segments().getFirst().clipName();
                var clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
                int before = library.getContents().size();
                var path = ClipResource.INSTANCE.getResourceInstance().findResourcePath(clip);
                int after = library.getContents().size();
                ctx.log(ref + " found at " + (path == null ? null : path.getPathWithType())
                        + "; the library's read clips " + before + " → " + after);
                return path != null && path.getPathWithType().equals(ref) && after == before;
            });
            g.step("close it", ctx -> {
                var view = EsUiTest.montageView(ctx);
                if (view != null && view.getViewContainer() != null) {
                    view.getViewContainer().removeView(view);
                }
            });
        });

        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SURVIVAL)
                .server("walk out to open ground, facing +Z", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 200, z = player.getZ() + 200;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    // ⚠️ the chunk first: an unloaded chunk's heightmap answers the world's floor
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level()
                            .getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("wear her", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es mount @s " + MOUNT + " "
                                        + ((AresWitherQueenExample.Installed) sc.get(BUILT)).prefabRef() + " replace"));
        s.step("behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));

        s.group("she is worn and steered", g -> {
            g.timeoutMs(20_000)
                    .waitUntil(
                            "the client is steering its own body",
                            ctx -> EsUiTest.playerMover(ctx) != null
                                    && EsUiTest.playerMover(ctx).role() == MovementRole.AUTONOMOUS);
            g.timeoutMs(20_000).waitUntil("her blueprint resolves", ctx -> {
                var blueprint = blueprint(ctx);
                return blueprint != null && blueprint.instance() != null;
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "and its Event Graph runs on the animation workers",
                            ctx -> EsUiTest.eventGraphOnWorkers(ctx, blueprint(ctx)));
            g.timeoutMs(20_000).waitUntil("the server's grants reach her own client", ctx -> {
                AbilitySystemComponent system = clientSystem(ctx);
                return system != null && system.abilities().size() == ABILITIES;
            });
            g.check("and the block is the one bound to its input", ctx -> {
                AbilitySystemComponent system = clientSystem(ctx);
                return system != null
                        && system.findAllAbilitySpecsFromInputID(AresMoves.BLOCK_INPUT)
                                        .size()
                                == 1;
            });
            g.timeoutMs(20_000).waitUntil("standing", ctx -> standing(ctx));
            g.step(
                    "write down what her client plays",
                    ctx -> ctx.put(
                            CLIENT,
                            Recorder.on("client", blueprint(ctx), clientSystem(ctx), EsUiTest.playerMover(ctx))));
            g.screenshot("70_ares_idle");
        });
        s.server("and what the server plays, on the server's thread", sc -> {
            var player = sc.player();
            sc.put(
                    SERVER,
                    Recorder.on(
                            "server",
                            EsUiTest.blueprintOf(player),
                            AbilitySystems.of(player),
                            ESEntityRuntime.drivingMover(player)));
        });

        cooldown(s);
        locomotion(s);
        flight(s);
        normalA(s);
        normalB(s);
        heavyIntoTheThird(s);
        sprintRows(s);
        crouchRows(s);
        skills(s);
        aimCircle(s);
        ultimateAndAfter(s);
        steering(s);
        vortex(s);
        blows(s);
        dodges(s);
        interruptions(s);
        block(s);
        blockSeam(s);
        parries(s);
        parrySeam(s);
        struck(s);
        walkOutOfTheRecovery(s);
        menus(s);
        pausing(s);
        toggledSprint(s);

        // ⚠️⚠️ Leave the client as it was found: the scenarios after this one in the same run start from
        // it. Without this she stayed mounted, far out, under her own camera — and every world scenario
        // after her timed out waiting for things that never reached a client left like that
        s.teardown("close any menu", ctx -> ctx.mc().setScreen(null));
        s.teardown("give the keyboard back", ctx -> release(ctx));
        s.teardown("sprint off toggle", ctx -> ctx.mc().options.toggleSprint().set(false));
        s.teardown("back to first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.teardownServer("take her off", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s " + MOUNT));
        // put back after her blows already; here too, for a run that stopped in the middle of them
        s.teardownServer("the difficulty and the spawning back", AresWitherQueenScenario::worldBack);
        s.teardownServer("cooldowns counted again", sc -> ignoreCooldowns(sc, false));
    }

    /**
     * ⭐ <b>A skill cools down</b> (doc 52 §4.18.3 item 2): skill B cast, she holds its cooldown's tag for its twenty
     * seconds — on the server and on her own client — and the keys again while she does bring nothing: her client does
     * not start the skill key's combo for them, its one arrow for them going to a move on cooldown. Skill B for its
     * twenty seconds, which outlast the move and the settling after it.
     * Her other moves are not held by it: skill A and the first light attack play.
     *
     * <p>From here on the cooldowns are switched off ({@code /es ability ignorecooldowns}): the groups below cast the
     * same skills again and again, which is what they are about.
     */
    private static void cooldown(ScenarioBuilder s) {
        s.group("a skill cools down", g -> {
            startRecording(g);
            g.step("hold sprint", ctx -> Modifier.SPRINT.hold(true));
            tap(g, "tap G", SKILL);
            watch(g, "skill B plays", ctx -> position(ctx, "SkillB") > 0.5f);
            g.step("let go of sprint", ctx -> Modifier.SPRINT.hold(false));
            settle(g, 15_000);
            g.check("skill B played, once", ctx -> started(ctx, List.of("SkillB")));
            g.check("⭐ and is cooling down, for its twenty seconds", ctx -> coolingDown(ctx, clientSystem(ctx)));
            g.checkServer("⭐ on the server too", sc -> coolingDown(null, AbilitySystems.of(sc.player())));
            startRecording(g);
            g.step("listen for her client starting anything", ctx -> {
                List<String> begun = new ArrayList<>();
                ctx.put(REFUSED, begun);
                ctx.put(
                        STOP_LISTENING,
                        clientSystem(ctx)
                                .onAbilityActivated(
                                        run -> begun.add(run.spec().def().id())));
            });
            g.step("hold sprint", ctx -> Modifier.SPRINT.hold(true));
            tap(g, "tap G again while it cools down", SKILL);
            g.settleMs(1_000).step("and give it a second", ctx -> {});
            g.step("let go of sprint", ctx -> Modifier.SPRINT.hold(false));
            g.check("⭐ nothing started", ctx -> started(ctx, List.of()) && !hasTag(ctx, AresMoves.ACTING));
            // the skill key's combo answers no press its graph has no arrow for that it may take now — skill B's only
            // one
            // goes to a move on cooldown — so it does not start at all, rather than start and find nothing to play
            g.check("⭐ her client did not even start the skill key's combo for it", ctx -> {
                ctx.<Runnable>get(STOP_LISTENING).run();
                List<String> begun = ctx.get(REFUSED);
                ctx.log("started: " + begun);
                return begun.isEmpty();
            });
            g.check("and it is still cooling down", ctx -> hasTag(ctx, SKILL_B_COOLING));
            // its cooldown is its own: her other moves play while it lasts
            startRecording(g);
            tap(g, "tap G, no sprint", SKILL);
            watch(g, "⭐ skill A plays while skill B cools down", ctx -> position(ctx, "SkillA") > 0.3f);
            settle(g, 15_000);
            g.check("skill A, once", ctx -> started(ctx, List.of("SkillA")));
            startRecording(g);
            tap(g, "click", ATTACK);
            watch(g, "⭐ and so does the first light attack", ctx -> position(ctx, "Light1") > 0.3f);
            settle(g);
            g.check("the first light attack, once", ctx -> started(ctx, List.of("Light1")));
        });
        s.server("from here on her moves do not wait their cooldowns out", sc -> ignoreCooldowns(sc, true));
    }

    /**
     * Skill B's cooldown tag, written out: read through the move's own {@code cooldownTag()}, a check would hold whatever
     * that said — one tag for every move, too.
     */
    private static final String SKILL_B_COOLING = "cooldown.ares.skillb";
    /** How long skill B cools down for, seconds. */
    private static final float SKILL_B_COOLDOWN = 20f;

    private static final String REFUSED = "es.ares.refused";
    private static final String STOP_LISTENING = "es.ares.refused.stop";

    /** Whether {@code system} holds skill B's cooldown, of its twenty seconds, some of them left. */
    private static boolean coolingDown(@Nullable TestContext ctx, @Nullable AbilitySystemComponent system) {
        if (system == null) {
            return false;
        }
        GameplayTag tag = GameplayTag.of(SKILL_B_COOLING);
        AbilitySystemComponent.EffectTime time = system.cooldownTimeRemaining(GameplayTagContainer.of(tag));
        if (ctx != null) {
            ctx.log("skill B cooling: " + system.hasTag(tag) + ", " + time);
        }
        return system.hasTag(tag)
                && Math.abs(time.duration() - SKILL_B_COOLDOWN) < 0.05f
                && time.remaining() > 0f
                && time.remaining() <= SKILL_B_COOLDOWN;
    }

    /** {@code /es ability ignorecooldowns}, the server's cheat. */
    private static void ignoreCooldowns(com.lowdragmc.lowdraglib2.uitest.ServerContext sc, boolean ignore) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es ability ignorecooldowns " + ignore);
    }

    // ---- menus and the pause ----

    /**
     * ⚠️⚠️ <b>A click in a menu is the menu's.</b> The GLFW callbacks fire for a click on a menu button
     * exactly as for a click in the world, and every one used to reach the attack: skills went off from
     * the pause menu and the editor, and the click that closed a menu — still down as it closed — was a
     * tap once it came up. Posted as the device posts them, press and release: in a headless run the
     * button's level never goes down, so the edges are all a tap has, and all it needs
     * ({@code TapTrigger}: a release it did not see held is a tap).
     */
    private static void menus(ScenarioBuilder s) {
        s.group("the same click in the world is an attack — the control for the two below", g -> {
            startRecording(g);
            g.step("click", ctx -> click(GLFW.GLFW_MOUSE_BUTTON_LEFT));
            watch(g, "the first stage plays", ctx -> started(ctx, "Light1"));
            settle(g);
            g.check("the first attack, on both sides", ctx -> started(ctx, List.of("Light1")));
        });
        s.group("clicks and keys in a menu start nothing", g -> {
            startRecording(g);
            g.step("open the pause menu", ctx -> ctx.mc().setScreen(new PauseScreen(true)));
            g.step("click, and tap the skill and the dodge keys, in it", ctx -> {
                click(GLFW.GLFW_MOUSE_BUTTON_LEFT);
                key(GLFW.GLFW_KEY_G);
                key(GLFW.GLFW_KEY_LEFT_ALT);
            });
            g.settleMs(600);
            g.check(
                    "nothing started, nothing waiting",
                    ctx -> ctx.<Recorder>get(CLIENT).starts.isEmpty() && !hasTag(ctx, AresMoves.ACTING));
            g.step("close it", ctx -> ctx.mc().setScreen(null));
        });
        s.group("nor does the click that closes a menu", g -> {
            startRecording(g);
            g.step("open a menu", ctx -> ctx.mc().setScreen(new ChatScreen("")));
            g.step(
                    "press in it",
                    ctx -> NeoForge.EVENT_BUS.post(
                            new InputEvent.MouseButton.Pre(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_PRESS, 0)));
            g.step("which closes it, the button still down", ctx -> ctx.mc().setScreen(null));
            g.step(
                    "and it comes up in the world",
                    ctx -> NeoForge.EVENT_BUS.post(
                            new InputEvent.MouseButton.Pre(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_RELEASE, 0)));
            g.settleMs(600);
            g.check("no attack", ctx -> ctx.<Recorder>get(CLIENT).starts.isEmpty() && !hasTag(ctx, AresMoves.ACTING));
        });
    }

    /**
     * ⚠️⚠️ <b>Paused, she stands still — and finishes the move on her feet.</b> The world's trees used
     * to advance on real time under the pause menu while the mover and the server stood still: the
     * montage played on, its windows closed, the abilities waiting on them went on, and the body was
     * left wherever the frozen half had put it — in the air, for a move that rises.
     */
    private static void pausing(ScenarioBuilder s) {
        s.group("the pause menu freezes her mid-move, and she lands after it", g -> {
            startRecording(g);
            tap(g, "tap G", SKILL);
            watch(g, "skill A, in the air", ctx -> position(ctx, "SkillA") > 1f);
            g.step("pause", ctx -> ctx.mc().setScreen(new PauseScreen(true)));
            g.timeoutMs(5_000).waitUntil("the game is paused", ctx -> ctx.mc().isPaused());
            g.step("note where the move is", ctx -> ctx.put(PAUSED_AT, position(ctx, "SkillA")));
            g.settleMs(1000);
            g.check("a second later it has not moved on", ctx -> {
                float then = ctx.get(PAUSED_AT);
                float now = position(ctx, "SkillA");
                ctx.log("skill A at " + then + " when paused, " + now + " a second later");
                return then > 0f && Math.abs(now - then) < 0.01f;
            });
            g.step("unpause", ctx -> ctx.mc().setScreen(null));
            settle(g, 15_000);
            g.check("the skill played out, once, on both sides", ctx -> started(ctx, List.of("SkillA")));
            g.check("and she is on her feet again", ctx -> onFoot(ctx));
        });
    }

    /** A left click as GLFW reports one: down and up, through the event the game hears it by. */
    private static void click(int button) {
        NeoForge.EVENT_BUS.post(new InputEvent.MouseButton.Pre(button, GLFW.GLFW_PRESS, 0));
        NeoForge.EVENT_BUS.post(new InputEvent.MouseButton.Pre(button, GLFW.GLFW_RELEASE, 0));
    }

    /** A key tapped, likewise. */
    private static void key(int key) {
        NeoForge.EVENT_BUS.post(new InputEvent.Key(key, 0, GLFW.GLFW_PRESS, 0));
        NeoForge.EVENT_BUS.post(new InputEvent.Key(key, 0, GLFW.GLFW_RELEASE, 0));
    }

    // ---- locomotion ----

    private static void locomotion(ScenarioBuilder s) {
        s.group("a forward start, walk and stop play their own clips", g -> {
            g.step("clear the record", ctx -> ctx.put(STATES, new ArrayList<String>()));
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(10_000)
                    .waitUntil("she starts with walk_start", ctx -> reached(ctx, AresWitherQueenExample.WALK_START));
            g.timeoutMs(10_000).waitUntil("and walks", ctx -> reached(ctx, AresWitherQueenExample.WALK));
            g.screenshot("71_ares_walk");
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000)
                    .waitUntil("she stops with walk_end", ctx -> reached(ctx, AresWitherQueenExample.WALK_END));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, AresWitherQueenExample.IDLE));
            g.check("in that order", ctx -> moving(ctx)
                    .equals(List.of(
                            AresWitherQueenExample.WALK_START,
                            AresWitherQueenExample.WALK,
                            AresWitherQueenExample.WALK_END,
                            AresWitherQueenExample.IDLE)));
        });
        s.group("a sideways start and stop cross-fade instead of playing the forward ones", g -> {
            g.step("clear the record", ctx -> ctx.put(STATES, new ArrayList<String>()));
            g.step("hold A", ctx -> HeldKeys.left(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("she walks", ctx -> reached(ctx, AresWitherQueenExample.WALK));
            g.settleMs(600).step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, AresWitherQueenExample.IDLE));
            g.check("with no forward start or stop in between", ctx -> moving(ctx)
                    .equals(List.of(AresWitherQueenExample.WALK, AresWitherQueenExample.IDLE)));
        });
        s.group("a sprint from standing plays run_start into the run", g -> {
            g.step("clear the record", ctx -> ctx.put(STATES, new ArrayList<String>()));
            g.step("hold W and sprint", ctx -> {
                HeldKeys.forward(ctx.mc().player);
                ClientKeys.hold(SPRINT, 1f);
            });
            g.timeoutMs(10_000)
                    .waitUntil("she starts with run_start", ctx -> reached(ctx, AresWitherQueenExample.RUN_START));
            g.timeoutMs(10_000).waitUntil("and runs", ctx -> reached(ctx, AresWitherQueenExample.RUN));
            g.screenshot("72_ares_run");
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000)
                    .waitUntil("and stops with walk_end", ctx -> reached(ctx, AresWitherQueenExample.WALK_END));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, AresWitherQueenExample.IDLE));
        });
        s.group("a sprint from a walk plays walk_run into the run", g -> {
            g.step("clear the record", ctx -> ctx.put(STATES, new ArrayList<String>()));
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("she walks", ctx -> reached(ctx, AresWitherQueenExample.WALK));
            g.step("and sprint", ctx -> ClientKeys.hold(SPRINT, 1f));
            g.timeoutMs(10_000)
                    .waitUntil("she changes up with walk_run", ctx -> reached(ctx, AresWitherQueenExample.WALK_TO_RUN));
            g.timeoutMs(10_000).waitUntil("and runs", ctx -> reached(ctx, AresWitherQueenExample.RUN));
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, AresWitherQueenExample.IDLE));
        });
        s.group("standing long enough plays the long idle once", g -> {
            g.timeoutMs(20_000)
                    .waitUntil("idle_special", ctx -> AresWitherQueenExample.IDLE_SPECIAL.equals(activeState(ctx)));
            g.screenshot("73_ares_idle_special");
            g.step("and moving ends it", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("she walks off", ctx -> {
                String state = activeState(ctx);
                return AresWitherQueenExample.WALK_START.equals(state) || AresWitherQueenExample.WALK.equals(state);
            });
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> standing(ctx));
        });
    }

    /**
     * <b>She flies as a creative player does</b> — space tapped twice — and walks and runs in the air as on the
     * ground; out of creative, flight goes, and she falls.
     */
    private static void flight(ScenarioBuilder s) {
        s.group(
                "in creative a double tap of space flies her, walking and running in the air; survival drops her",
                g -> {
                    g.server("creative", sc -> sc.player().setGameMode(GameType.CREATIVE));
                    g.timeoutMs(5_000)
                            .waitUntil(
                                    "her client may fly", ctx -> ctx.mc().player.getAbilities().mayfly);
                    g.step(
                            "note the ground",
                            ctx -> ctx.put(GROUND, ctx.mc().player.getY()));
                    HeldKeys.tapThenHoldJump(g, "tap space, then hold it");
                    g.timeoutMs(3_000).waitUntil("she flies", ctx -> flying(ctx));
                    g.settleMs(500).step("and climbs a while", ctx -> {});
                    g.step("let go", ctx -> release(ctx));
                    g.check("well off the ground", ctx -> {
                        double up = ctx.mc().player.getY() - ctx.<Double>get(GROUND);
                        ctx.log(up + " blocks up");
                        return up > 1.0;
                    });
                    g.step("clear the record, and hold W", ctx -> {
                        ctx.put(STATES, new ArrayList<String>());
                        HeldKeys.forward(ctx.mc().player);
                    });
                    g.timeoutMs(10_000)
                            .waitUntil("she walks through the air", ctx -> reached(ctx, AresWitherQueenExample.WALK));
                    g.step("and sprints", ctx -> ClientKeys.hold(SPRINT, 1f));
                    g.timeoutMs(10_000).waitUntil("and runs", ctx -> reached(ctx, AresWitherQueenExample.RUN));
                    g.check(
                            "flying all along",
                            ctx -> flying(ctx) && !ctx.mc().player.onGround());
                    g.screenshot("74_ares_fly_run");
                    g.step("let go", ctx -> release(ctx));
                    g.server("back to survival", sc -> sc.player().setGameMode(GameType.SURVIVAL));
                    g.timeoutMs(5_000).waitUntil("flight goes", ctx -> !flying(ctx));
                    g.checkServer("on the server too", sc -> {
                        MovementComponent mover = ESEntityRuntime.drivingMover(sc.player());
                        return mover != null && !MovementModes.FLYING.equals(mover.modeId());
                    });
                    g.timeoutMs(10_000).waitUntil("and she falls to the ground", ctx -> ctx.mc()
                            .player
                            .onGround());
                    g.timeoutMs(10_000).waitUntil("and stands", ctx -> standing(ctx));
                    heal(g);
                });
    }

    private static boolean flying(TestContext ctx) {
        MovementComponent mover = EsUiTest.playerMover(ctx);
        return mover != null && MovementModes.FLYING.equals(mover.modeId());
    }

    // ---- the chain ----

    private static void normalA(ScenarioBuilder s) {
        s.group("Normal A: four taps, each stage taking over where the one before was drawn to hand over", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            watch(g, "the first stage plays", ctx -> position(ctx, "Light1") > 0.3f);
            tap(g, "tap during its swing", ATTACK);
            // ⚠️ No screenshot until the presses are over: a capture stalls a frame for hundreds of
            // milliseconds, and a key held across that frame reads as held that long — a tap turned
            // into a hold, which is a different move
            watch(g, "the second stage plays", ctx -> position(ctx, "Light2") > 0.2f);
            tap(g, "tap", ATTACK);
            watch(g, "the third", ctx -> position(ctx, "Light3") > 0.2f);
            tap(g, "tap", ATTACK);
            watch(g, "and Normal A's last blow", ctx -> position(ctx, "Light4B") > 0f);
            g.screenshot("74_ares_light4b");
            settle(g);
            g.check(
                    "four stages in order, on both sides",
                    ctx -> started(ctx, List.of("Light1", "Light2", "Light3", "Light4B")));
            g.check(
                    "each queued to its stage's hand-over frame",
                    ctx -> handedOver(ctx, "Light2", 1.05f)
                            && handedOver(ctx, "Light3", 0.80f)
                            && handedOver(ctx, "Light4B", 0.75f));
            // ⚠️ the check that says a stage handing over did not land her under the next one's feet
            g.check(
                    "each in the air as it came in, on both sides",
                    ctx -> flew(ctx, List.of("Light1", "Light2", "Light3", "Light4B")));
            g.check("and on her feet again after", ctx -> onFoot(ctx));
        });
    }

    private static void normalB(ScenarioBuilder s) {
        s.group("Normal B: three taps and a hold", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            watch(g, "the first stage plays", ctx -> position(ctx, "Light1") > 0.3f);
            tap(g, "tap", ATTACK);
            watch(g, "the second", ctx -> position(ctx, "Light2") > 0.2f);
            tap(g, "tap", ATTACK);
            watch(g, "the third", ctx -> position(ctx, "Light3") > 0.1f);
            hold(g, "hold", ATTACK);
            watch(g, "Normal B's last blow", ctx -> position(ctx, "Light4A") > 0f);
            g.screenshot("75_ares_light4a");
            settle(g, 15_000);
            g.check(
                    "the hold took the fourth stage's other ending",
                    ctx -> started(ctx, List.of("Light1", "Light2", "Light3", "Light4A")));
            g.check("from the third stage's hand-over frame", ctx -> handedOver(ctx, "Light4A", 0.75f));
            g.check(
                    "each in the air as it came in",
                    ctx -> flew(ctx, List.of("Light1", "Light2", "Light3", "Light4A")));
        });
        // ⭐ walking, the stage waiting for the cancel point still comes (the C5 review): it goes on as the playhead
        // reaches the point, inside that very advance — before the first stage's input lock ends there, which would
        // have
        // a held key end the stage on the mover's next tick and take the waiting one with it
        s.group("walking, a tap during the first stage is still the second", g -> {
            startRecording(g);
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            tap(g, "tap", ATTACK);
            tapWhen(g, "tap again, as the first stage swings", ATTACK, ctx -> position(ctx, "Light1") > 0.1f);
            watch(g, "so the second waits for the cancel point", ctx -> waiting(ctx, "Light2"));
            watch(g, "⭐ and follows, the key still held", ctx -> position(ctx, "Light2") > 0f);
            g.step("let go of W", ctx -> release(ctx));
            settle(g);
            g.check("the first stage, then the second", ctx -> started(ctx, List.of("Light1", "Light2")));
            g.check("from the first stage's hand-over frame", ctx -> handedOver(ctx, "Light2", 1.05f));
        });
    }

    private static void heavyIntoTheThird(ScenarioBuilder s) {
        s.group("the double slash, and a tap after it is the third attack", g -> {
            startRecording(g);
            hold(g, "hold", ATTACK);
            watch(g, "the double slash plays", ctx -> position(ctx, "Heavy") > 0.5f);
            tap(g, "tap during it", ATTACK);
            watch(g, "the third attack follows", ctx -> position(ctx, "Light3") > 0f);
            settle(g);
            g.check("the double slash, then the third attack", ctx -> started(ctx, List.of("Heavy", "Light3")));
            g.check("which waited for the slash to be over", ctx -> waitedFor(ctx, "Light3", 2.45f));
            g.check("both in the air as they came in", ctx -> flew(ctx, List.of("Heavy", "Light3")));
        });
    }

    private static void sprintRows(ScenarioBuilder s) {
        s.group("with sprint held a tap dashes", g -> {
            startRecording(g);
            g.step("hold ctrl", ctx -> Modifier.SPRINT.hold(true));
            tap(g, "tap", ATTACK);
            watch(g, "the dash attack plays", ctx -> position(ctx, "Dash") > 0f);
            g.step("let go of ctrl", ctx -> Modifier.SPRINT.hold(false));
            settle(g);
            g.check("the dash, and nothing else", ctx -> started(ctx, List.of("Dash")));
        });
        s.group("with sprint held a hold throws the scythe, and a tap after it is the third attack", g -> {
            startRecording(g);
            g.step("hold ctrl", ctx -> Modifier.SPRINT.hold(true));
            hold(g, "hold", ATTACK);
            watch(g, "the scythe flies", ctx -> position(ctx, "Scythe") > 0.3f);
            g.step("let go of ctrl", ctx -> Modifier.SPRINT.hold(false));
            tap(g, "tap", ATTACK);
            watch(g, "the third attack follows", ctx -> position(ctx, "Light3") > 0f);
            settle(g);
            g.check("the scythe, then the third attack", ctx -> started(ctx, List.of("Scythe", "Light3")));
            g.check("which waited for the throw to be over", ctx -> waitedFor(ctx, "Light3", 2.43f));
        });
    }

    private static void crouchRows(ScenarioBuilder s) {
        s.group("with crouch held a tap fires the small laser — and she does not crouch", g -> {
            startRecording(g);
            g.step("hold shift", ctx -> Modifier.CROUCH.hold(true));
            tap(g, "tap", ATTACK);
            watch(g, "the small laser plays", ctx -> position(ctx, "SmallLaser") > 0f);
            g.check("standing, not crouched", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null && !player.isCrouching();
            });
            g.step("let go of shift", ctx -> Modifier.CROUCH.hold(false));
            settle(g);
            g.check("the small laser, and nothing else", ctx -> started(ctx, List.of("SmallLaser")));
        });
        s.group("with crouch held a hold fires the big laser, and a tap after it is the third attack", g -> {
            startRecording(g);
            g.step("hold shift", ctx -> Modifier.CROUCH.hold(true));
            hold(g, "hold", ATTACK);
            watch(g, "the big laser plays", ctx -> position(ctx, "BigLaser") > 0.5f);
            g.step("let go of shift", ctx -> Modifier.CROUCH.hold(false));
            tap(g, "tap", ATTACK);
            // ⚠️⚠️ A hitch while the third attack waits, on purpose. A frame this long leaves the body
            // "not drawn recently", so its montages change from the frame's clock to the tick's — and
            // that change used to end every open notify window and begin it again: the laser's
            // committed tag went and came back, and the waiting attack took the gap and cut the laser
            // at 0.78 s. A screenshot here did it by accident; this does it every time
            g.step("a hitch while it waits", ctx -> {
                try {
                    Thread.sleep(HITCH_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            g.screenshot("76_ares_big_laser");
            watch(g, "the third attack follows", ctx -> position(ctx, "Light3") > 0f, 12_000);
            settle(g);
            g.check("the big laser, then the third attack", ctx -> started(ctx, List.of("BigLaser", "Light3")));
            // ⚠️⚠️ The player's copy against the window LESS THE HITCH. Only this client froze; its server
            // ran on, and a stalled frame's time is dropped here as vanilla drops it (DeltaTracker: over 7
            // ticks counts as half a tick), so the player's copy comes out of the hitch behind the server.
            // The server reaches the end of the laser first and its end ends the player's run too, as
            // Unreal's ClientEndAbility ends a predicting instance (SetPredicting sets
            // bCanBeEndedByOtherInstance, GameplayAbilityTypes.cpp:165-168) — measured at 5.51 against
            // the server's 5.80. The window flicker this group is here for cut it at 0.78.
            g.check(
                    "which waited for the laser to be over, hitch and all",
                    ctx -> handovers(
                            ctx,
                            "Light3",
                            (side, at) ->
                                    at >= 5.6f - 0.02f - (side == ctx.<Recorder>get(CLIENT) ? HITCH_MS / 1000f : 0f),
                            "no earlier than 5.6, less the hitch on the player's copy"));
        });
        // ⭐ the user, 2026-10-27: 放 laser 的时候鼠标转就直接控制角色转向 — her big laser's Turn Window for whoever wears
        // her: the camera alone, no key held, turns her after it, at its rate and not round at once (doc 57 §4.1)
        s.group("the camera alone steers her big laser, at its rate", g -> {
            startRecording(g);
            g.step("hold shift", ctx -> Modifier.CROUCH.hold(true));
            hold(g, "hold", ATTACK);
            watch(
                    g,
                    "the big laser plays",
                    ctx -> position(ctx, "BigLaser") > 0.5f && serverPosition(ctx, "BigLaser") > 0.5f);
            g.step("let go of shift; note her facing and turn the camera a quarter, no key held", ctx -> {
                Modifier.CROUCH.hold(false);
                ctx.put(FACING_BEFORE, facings(ctx));
                ctx.put(PRESSED_AT, System.nanoTime());
                ctx.mc().player.setYRot(ctx.mc().player.getYRot() + 90f);
                ctx.mc().player.yRotO = ctx.mc().player.getYRot();
            });
            // ⚠️ a wait of its own: settleMs is the pause AFTER the step it is put on, and on the check it ran at once
            g.timeoutMs(5_000)
                    .waitUntil(
                            "a second of the laser",
                            ctx -> (System.nanoTime() - ctx.<Long>get(PRESSED_AT)) / 1_000_000L >= 1000);
            g.check(
                    "⭐ she turned after it, on both sides, about " + (int) AresMoves.LASER_STEER_RATE
                            + "° a second — not round at once",
                    ctx -> {
                        float[] before = ctx.get(FACING_BEFORE);
                        float[] after = facings(ctx);
                        boolean ok = true;
                        for (int side = 0; side < 2; side++) {
                            float turned = Math.abs(net.minecraft.util.Mth.wrapDegrees(after[side] - before[side]));
                            ctx.log((side == 0 ? "client" : "server") + " turned " + turned
                                    + "° in a second of the laser");
                            ok &= turned > AresMoves.LASER_STEER_RATE * 0.5f
                                    && turned < AresMoves.LASER_STEER_RATE * 1.6f;
                        }
                        return ok;
                    });
            g.timeoutMs(10_000).waitUntil("the laser over", ctx -> position(ctx, "BigLaser") < 0f);
            settle(g);
        });
    }

    /** How long the big laser's hitch freezes the client for. */
    private static final int HITCH_MS = 600;

    private static void skills(ScenarioBuilder s) {
        skill(s, "a tap of the skill key is skill A", null, false, "SkillA");
        skill(s, "with sprint held it is skill B", Modifier.SPRINT, false, "SkillB");
        skill(s, "with crouch held it is skill C", Modifier.CROUCH, false, "SkillC");
        skill(s, "held, it is the ultimate", null, true, "Ultimate");
    }

    private static void skill(ScenarioBuilder s, String title, @Nullable Modifier modifier, boolean held, String move) {
        s.group(title, g -> {
            startRecording(g);
            if (modifier != null) {
                g.step("hold the modifier", ctx -> modifier.hold(true));
            }
            if (held) {
                castUltimate(g);
            } else {
                tap(g, "tap G", SKILL);
            }
            watch(g, move + " plays", ctx -> position(ctx, move) > 0.5f);
            g.screenshot("77_ares_" + move.toLowerCase());
            if (modifier != null) {
                g.step("let go of the modifier", ctx -> modifier.hold(false));
            }
            settle(g, 15_000);
            g.check(move + ", and nothing else", ctx -> started(ctx, List.of(move)));
            g.check("and on her feet again", ctx -> onFoot(ctx));
        });
    }

    // ---- the dodge ----

    private static void dodges(ScenarioBuilder s) {
        dodge(s, "forward", 1f, 0f, "F");
        dodge(s, "back", -1f, 0f, "B");
        dodge(s, "left", 0f, 1f, "L");
        dodge(s, "right", 0f, -1f, "R");
        dodge(s, "with nothing held", 0f, 0f, "B");
    }

    private static void dodge(ScenarioBuilder s, String label, float forward, float strafe, String section) {
        s.group("a dodge " + label + " plays its " + section + " section", g -> {
            startRecording(g);
            if (forward != 0f || strafe != 0f) {
                g.step("hold the direction", ctx -> HeldKeys.hold(ctx.mc().player, forward, strafe, false));
                g.settleMs(200);
            }
            tap(g, "tap alt", DODGE);
            watch(g, "the dodge plays", ctx -> started(ctx, AresWitherQueenExample.DODGE));
            g.step("let go", ctx -> release(ctx));
            settle(g);
            g.check("the dodge, and nothing else", ctx -> started(ctx, List.of(AresWitherQueenExample.DODGE)));
            // ⚠️ on both sides: the direction reaches the server only as the event's magnitude
            g.check(
                    "in the " + section + " section, on both sides",
                    ctx -> sections(ctx, AresWitherQueenExample.DODGE, section));
        });
    }

    /** Where the first light stage's committed part ends — and its recovery, the dodge's window, begins. */
    private static final float LIGHT1_RECOVERY = AresMoves.MOVES.stream()
            .filter(m -> m.name().equals("Light1"))
            .findFirst()
            .orElseThrow()
            .committedUntil();

    /**
     * Where a dodge is pressed "just before" that recovery: late enough that its wait for the recovery is inside
     * {@link AresMoves#DODGE_BUFFER_SECONDS}, and otherwise as early as can be — the press is taken on the next client
     * tick, frames long under load, and has to land while the blow still plays.
     */
    private static final float JUST_BEFORE_RECOVERY = LIGHT1_RECOVERY - AresMoves.DODGE_BUFFER_SECONDS + 0.02f;

    /**
     * ⭐ <b>When the dodge may cut an attack</b> (the user, 2026-10-27: 收招段能闪，出伤段闪不出 — doc 57): only in the
     * attack's recovery, its montage's Interruptible Window; pressed while the blade is still out, it waits up to
     * {@link AresMoves#DODGE_BUFFER_SECONDS} for the recovery and comes out as it opens, and pressed earlier than that
     * it is dropped.
     */
    private static void interruptions(ScenarioBuilder s) {
        s.group("a dodge pressed early in an attack's blow is dropped: the swing plays on", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            // as early in the blow as it shows: well before the dodge's wait for the recovery begins
            tapWhen(g, "tap alt, as the first stage swings", DODGE, ctx -> position(ctx, "Light1") > 0.1f);
            watch(g, "into its recovery, well past the dodge's wait", ctx -> {
                float at = position(ctx, "Light1");
                return at < 0f || at > LIGHT1_RECOVERY + 0.2f;
            });
            settle(g);
            g.check("⭐ the swing, and no dodge, on both sides", ctx -> started(ctx, List.of("Light1")));
        });
        s.group("a dodge pressed just before an attack's recovery comes out as the recovery opens", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            // ⚠️ heard, not polled for: under load a frame is longer than the wait
            g.step("listen for her client refusing the dodge", ctx -> {
                List<AbilitySystemComponent.AbilityFailed> refused = new ArrayList<>();
                ctx.put(REFUSED, refused);
                ctx.put(STOP_LISTENING, clientSystem(ctx).onAbilityFailed(failed -> {
                    if (!started(ctx, AresWitherQueenExample.DODGE)
                            && failed.spec()
                                    .def()
                                    .settings()
                                    .assetTags()
                                    .hasTag(GameplayTag.of(AresMoves.DODGE_ABILITY))) {
                        refused.add(failed);
                    }
                }));
            });
            tapWhen(
                    g,
                    "tap alt, the first stage near the end of its blow",
                    DODGE,
                    ctx -> position(ctx, "Light1") > JUST_BEFORE_RECOVERY);
            watch(g, "the dodge takes over", ctx -> started(ctx, AresWitherQueenExample.DODGE));
            settle(g);
            g.check("the swing, then the dodge", ctx -> started(ctx, List.of("Light1", AresWitherQueenExample.DODGE)));
            // refused as it was pressed — still in the blow — and out all the same with no second press: it waited
            g.check("⭐ having waited on this client for the recovery", ctx -> {
                ctx.<Runnable>get(STOP_LISTENING).run();
                return !ctx.<List<AbilitySystemComponent.AbilityFailed>>get(REFUSED)
                        .isEmpty();
            });
            // ⭐ on the server too: it held the client's request until its own play reached the recovery, rather than
            // let
            // it in early by the allowance it gives a client (AbilitySystemComponent.interruptWindowSlack) — which
            // would
            // be a quarter of a second early, where it was pressed. ⚠️ Within a tick and a frame of it, either side:
            // the
            // side behind starts it as it hears the other did (startIfHeld, and a client on the server's word), and
            // which
            // one is behind, and by how much, is the two loops' phase — measured 0.014 to 0.05 s
            g.check(
                    "⭐ not before the recovery, on both sides",
                    ctx -> handovers(
                            ctx,
                            AresWitherQueenExample.DODGE,
                            (side, at) -> at >= LIGHT1_RECOVERY - 0.1f,
                            "no earlier than the recovery"));
            g.check(
                    "and as soon as it opened",
                    ctx -> cutBefore(
                            ctx, AresWitherQueenExample.DODGE, LIGHT1_RECOVERY + AresMoves.DODGE_BUFFER_SECONDS));
        });
        s.group("in an attack's recovery a dodge cuts it at once", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            watch(g, "the first stage in its recovery", ctx -> position(ctx, "Light1") > LIGHT1_RECOVERY + 0.1f);
            tap(g, "tap alt", DODGE);
            watch(g, "the dodge takes over", ctx -> started(ctx, AresWitherQueenExample.DODGE));
            settle(g);
            g.check("the swing, then the dodge", ctx -> started(ctx, List.of("Light1", AresWitherQueenExample.DODGE)));
            g.check(
                    "before the swing was over",
                    ctx -> cutBefore(ctx, AresWitherQueenExample.DODGE, LIGHT1_RECOVERY + 0.6f));
        });
        s.group("but waits for a skill", g -> {
            startRecording(g);
            tap(g, "tap G", SKILL);
            watch(g, "skill A plays", ctx -> position(ctx, "SkillA") > 0.5f);
            tap(g, "tap alt", DODGE);
            watch(g, "the dodge follows", ctx -> started(ctx, AresWitherQueenExample.DODGE), 10_000);
            settle(g);
            g.check("the skill, then the dodge", ctx -> started(ctx, List.of("SkillA", AresWitherQueenExample.DODGE)));
            g.check("only once the skill was over", ctx -> waitedFor(ctx, AresWitherQueenExample.DODGE, 4.3f));
        });
        // ⭐ the waiting dodge goes before the waiting attack: the dodge is tried again as the swing's committed part
        // ends, before the combo reaches its cancel point and goes on (AbilitySystemComponent.changeTags)
        s.group("a dodge pressed just before the recovery takes back an attack that was still waiting", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            // from its first frame: what follows has to fit in before the recovery, frames long under load
            tapWhen(g, "tap again, as the first stage swings", ATTACK, ctx -> position(ctx, "Light1") > 0f);
            watch(g, "so the second waits for the cancel point", ctx -> waiting(ctx, "Light2"));
            tapWhen(
                    g,
                    "tap alt, near the end of its blow",
                    DODGE,
                    ctx -> position(ctx, "Light1") > JUST_BEFORE_RECOVERY);
            watch(g, "the dodge takes over", ctx -> started(ctx, AresWitherQueenExample.DODGE));
            settle(g);
            g.check(
                    "the swing and the dodge — the second stage never came",
                    ctx -> started(ctx, List.of("Light1", AresWitherQueenExample.DODGE)));
        });
        // ⭐ the skill key's combo waits for the attack's recovery as a press waiting for a window (doc 57), and one
        // press
        // waits at a time, the last: the dodge pressed after it takes its place (doc 57 §11.13)
        s.group("a dodge pressed just before the recovery takes back a skill waiting behind the attack, too", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            // from its first frame: what follows has to fit in before the recovery, frames long under load
            tapWhen(g, "tap G, as the first stage swings", SKILL, ctx -> position(ctx, "Light1") > 0f);
            watch(g, "so the skill waits for the recovery", ctx -> waitsForAWindow(ctx, AresMoves.SKILL_ABILITY));
            tapWhen(
                    g,
                    "tap alt, near the end of its blow",
                    DODGE,
                    ctx -> position(ctx, "Light1") > JUST_BEFORE_RECOVERY);
            watch(g, "the dodge takes over", ctx -> started(ctx, AresWitherQueenExample.DODGE));
            settle(g, 15_000);
            g.check(
                    "the swing and the dodge — no skill",
                    ctx -> started(ctx, List.of("Light1", AresWitherQueenExample.DODGE)));
        });
        // ⭐ and pressed after the dodge, the skill waits for the dodge's travel: what a combo cuts lets it in over its
        // recovery — the dodge's too (AresMoves.CUT_A_REACTION_RECOVERING)
        s.group("a skill pressed during a dodge comes out once its travel is spent", g -> {
            startRecording(g);
            tap(g, "tap alt", DODGE);
            tapWhen(g, "tap G, as it dodges", SKILL, ctx -> position(ctx, AresWitherQueenExample.DODGE) > 0f);
            watch(g, "the skill follows", ctx -> position(ctx, "SkillA") > 0f, 10_000);
            settle(g, 15_000);
            g.check("the dodge, then the skill", ctx -> started(ctx, List.of(AresWitherQueenExample.DODGE, "SkillA")));
            g.check(
                    "which let the dodge's committed part play out",
                    ctx -> waitedFor(
                            ctx,
                            "SkillA",
                            AresMoves.DODGE_COMMITTED_UNTIL.get(AresMoves.DODGE_SECTIONS.indexOf("B")) - 0.02f));
        });
        // ⚠️⚠️ The first frame of what cuts a swing. Its committed window opens at the first update after its play,
        // and the cut swing's closes at that same update — first. With nothing held in between, the skill waiting
        // behind the swing took that gap and cut it before it began. Found with the dodge; a parry, which still cuts an
        // attack anywhere in it, is made the same way
        s.group("a skill waiting behind an attack comes out after a parry made meanwhile", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            // from its first frame: what follows has to fit in before the recovery, frames long under load
            tapWhen(g, "tap G, as the first stage swings", SKILL, ctx -> position(ctx, "Light1") > 0f);
            watch(g, "so the skill waits for the recovery", ctx -> waitsForAWindow(ctx, AresMoves.SKILL_ABILITY));
            g.settleMs(200).step("hold left", ctx -> HeldKeys.hold(ctx.mc().player, 0f, 1f, false));
            tap(g, "click right: a parry", BLOCK);
            g.step("let go of left", ctx -> release(ctx));
            watch(g, "the skill follows", ctx -> position(ctx, "SkillA") > 0f, 10_000);
            settle(g, 15_000);
            g.check(
                    "the swing, the parry, then the skill",
                    ctx -> started(ctx, List.of("Light1", AresWitherQueenExample.PARRY, "SkillA")));
            // the parry is committed to its end, so the skill waiting behind it comes out once it is over — with no
            // hand-over at all, the parry no longer playing — and the bug was a hand-over on its first frame
            g.check("which let the parry's swing play out, not cut on its first frame", ctx -> {
                boolean ok = true;
                for (Recorder side : sides(ctx)) {
                    Float at = side.handovers.get("SkillA");
                    ctx.log(side.side + ": SkillA took over the parry at " + at);
                    ok &= at == null || at >= 0.2f;
                }
                return ok;
            });
        });
    }

    // ---- the ultimate ----

    /**
     * <b>Her aim circle, as drawn</b> (doc 41 §17.10): green where it can go and red where it cannot — the colour its
     * script sets on its material, read off what reached the draw ({@code MeshDrawing}'s recording) rather than off
     * the renderer — sized to the vortex from the parameters it was handed; a click where it cannot go casts nothing
     * and leaves it up, and a right click takes it away.
     */
    private static void aimCircle(ScenarioBuilder s) {
        s.teardown("stop recording draws", ctx -> MeshDrawing.recordTextures(false));
        s.group("her aim circle: green where it can go, red where it cannot, as its script colours it", g -> {
            startRecording(g);
            g.step("record what is drawn", ctx -> MeshDrawing.recordTextures(true));
            g.step("look down a little, where the circle is to go", ctx -> look(ctx, AIM_PITCH));
            hold(g, "hold G", SKILL);
            watch(g, "its circle is up, green", ctx -> {
                var reticle = reticle(ctx);
                return reticle != null && reticle.isTargetValid();
            });
            watch(g, "its script coloured it green, as drawn", ctx -> tinted(ctx, GroundReticle.VALID_TINT));
            g.check("and sized it to the vortex, from the parameters it was handed", ctx -> {
                var reticle = reticle(ctx);
                org.joml.Vector3f scale = reticle == null || reticle.owner() == null
                        ? new org.joml.Vector3f()
                        : new org.joml.Vector3f(
                                reticle.owner().root().transform().localScale());
                ctx.log("circle scale " + scale);
                return Math.abs(scale.x - AresMoves.VORTEX_RADIUS) < 1e-3f;
            });
            g.step("look down at her feet", ctx -> look(ctx, 80f));
            watch(g, "red: nearer than the circle is wide", ctx -> {
                var reticle = reticle(ctx);
                return reticle != null && !reticle.isTargetValid();
            });
            watch(g, "its script coloured it red, as drawn", ctx -> tinted(ctx, GroundReticle.INVALID_TINT));
            pressFor(g, "left click where it cannot go", CONFIRM, CLICK_MS);
            g.settleMs(400)
                    .check(
                            "nothing is cast, and the circle stays up",
                            ctx -> reticle(ctx) != null && !started(ctx, "Ultimate"));
            pressFor(g, "right click takes it away", CANCEL, CLICK_MS);
            watch(g, "and it goes", ctx -> reticle(ctx) == null);
            g.step("stop recording, and look ahead again", ctx -> {
                MeshDrawing.recordTextures(false);
                look(ctx, 0f);
            });
        });
    }

    /**
     * Whether her circle's ring was last drawn in {@code expected} — the Tint its script set, as it reached the draw
     * ({@code MeshDrawing}'s recording), not as the renderer would answer if asked.
     */
    private static boolean tinted(TestContext ctx, org.joml.Vector4f expected) {
        var reticle = reticle(ctx);
        var ring = reticle == null || reticle.owner() == null
                ? null
                : reticle.owner()
                        .root()
                        .getComponentInChildren(com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase.class);
        var material = ring == null ? null : ring.materialForSlot(0);
        float[] tint = material == null ? null : MeshDrawing.recordedTintForMaterial(material.name());
        ctx.log("drawn tint " + (tint == null ? null : java.util.Arrays.toString(tint)));
        return tint != null
                && Math.abs(tint[0] - expected.x) < 1e-3f
                && Math.abs(tint[1] - expected.y) < 1e-3f
                && Math.abs(tint[2] - expected.z) < 1e-3f
                && Math.abs(tint[3] - expected.w) < 1e-3f;
    }

    /**
     * <b>She comes down after the ultimate, whatever was pressed in it</b> — on both sides. Reported
     * once as "stuck in flight after skillsx, space rises, nothing descends"; not reproduced by any
     * of these, which are the presses a player makes during a nine-second skill in the air.
     */
    private static void ultimateAndAfter(ScenarioBuilder s) {
        ultimateWith(s, "walked out of mid-air with W", g -> {
            g.settleMs(2500).step("wait into the hover", ctx -> {});
            g.settleMs(1500).step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            g.step("let go of W", ctx -> release(ctx));
        });
        ultimateWith(s, "an attack tapped during it", g -> {
            g.settleMs(2000).step("wait", ctx -> {});
            tap(g, "tap", ATTACK);
        });
        ultimateWith(s, "a skill tapped during it", g -> {
            g.settleMs(2000).step("wait", ctx -> {});
            tap(g, "tap G", SKILL);
        });
        // it starts over (restarts), so its circle comes up again — and a right click takes it away
        ultimateWith(s, "held again in its recovery, its new circle taken away", g -> {
            watch(g, "its committed part is over", ctx -> position(ctx, "Ultimate") > 8.75f, 15_000);
            hold(g, "hold G again", SKILL);
            watch(g, "a new circle comes up", ctx -> reticle(ctx) != null);
            pressFor(g, "right click takes it away", CANCEL, CLICK_MS);
            watch(g, "and it goes", ctx -> reticle(ctx) == null);
            // ⚠️ the block's own button: held on as the aim's keys went, it is the block's again as it comes up
            g.settleMs(800)
                    .check(
                            "and the right click that took it away raised no block",
                            ctx -> !started(ctx, AresWitherQueenExample.BLOCK) && !hasTag(ctx, AresMoves.BLOCKING));
        });
        ultimateWith(s, "a dodge pressed during it", g -> {
            g.settleMs(2000).step("wait", ctx -> {});
            tap(g, "tap alt", DODGE);
        });
        ultimateWith(s, "right click held through it", g -> {
            g.settleMs(2000).step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(g, "the block comes up after it", ctx -> started(ctx, AresWitherQueenExample.BLOCK), 15_000);
            g.step("let go", ctx -> release(ctx));
        });
    }

    private static void ultimateWith(
            ScenarioBuilder s, String title, java.util.function.Consumer<ScenarioBuilder> during) {
        s.group("the ultimate, " + title + ": she comes down", g -> {
            startRecording(g);
            castUltimate(g);
            watch(g, "the ultimate plays", ctx -> position(ctx, "Ultimate") > 0.3f);
            during.accept(g);
            settle(g, 30_000);
            g.check("on her feet on both sides", ctx -> {
                ctx.log("starts " + ctx.<Recorder>get(CLIENT).starts + " / " + ctx.<Recorder>get(SERVER).starts);
                return onFoot(ctx);
            });
            // not stuck for the rest of the run if she was
            g.server("put her down if she is not", sc -> {
                var mover = ESEntityRuntime.drivingMover(sc.player());
                if (mover != null && MovementModes.FLYING.equals(mover.modeId())) {
                    mover.queueNextMode(MovementModes.FALLING);
                }
            });
            g.settleMs(1500).step("and land", ctx -> {});
        });
    }

    /**
     * ⭐ <b>The ultimate, cast</b>: G held, its circle comes up where she looks — down at the ground a few blocks
     * out — and a left click puts it down. The look goes back ahead after, as every group expects it.
     *
     * <p>⚠️ The click is held a while ({@link #CLICK_MS}) on purpose: the aim's keys go while it is still down, and
     * what it means again under them — her attack, tapped — is what hears it come up. It used to: every cast was
     * followed by a swing.
     */
    private static void castUltimate(ScenarioBuilder g) {
        g.step("look down a little, where the circle is to go", ctx -> look(ctx, AIM_PITCH));
        aimUltimate(g);
        g.step("look ahead again", ctx -> look(ctx, 0f));
    }

    /** G held, the circle up and green where she is already looking, and a left click. */
    private static void aimUltimate(ScenarioBuilder g) {
        hold(g, "hold G", SKILL);
        watch(g, "its circle is up, green", ctx -> {
            var reticle = reticle(ctx);
            return reticle != null && reticle.isTargetValid();
        });
        g.step("note where it stands", ctx -> ctx.put(CIRCLE, reticle(ctx).location()));
        pressFor(g, "left click puts it down", CONFIRM, CLICK_MS);
        watch(g, "and the circle is taken down", ctx -> reticle(ctx) == null);
    }

    // ---- the vortex ----

    /**
     * ⭐⭐⭐ <b>The ultimate, aimed, and what it does there</b>: she is carried above the circle and hovers, a vortex
     * rises where it was put down and draws in whatever stands within its radius — every living thing but her — and
     * bursts as its FX does ({@link AresMoves#VORTEX_BLAST_AFTER} after it rose, 7.1 into her montage): one blow of
     * {@link AresMoves#BLAST_DAMAGE}, enough for anything ordinary, to all in {@link AresMoves#BLAST_RADIUS}. Read on
     * the server, where bodies move and lose health: two ordinary pigs inside the radius, on either side of the
     * circle, and one outside the burst. <b>Every</b> blow each takes is written down — the burst's is the only
     * one there may be: her blade strikes nothing on the way.
     */
    private static void vortex(ScenarioBuilder s) {
        s.group(
                "⭐ the ultimate, aimed: carried above the circle, she pulls what is in it to the middle and bursts it",
                g -> {
                    startRecording(g);
                    g.server("two pigs inside the vortex's reach round a spot ahead of her, one outside it", sc -> {
                        net.minecraft.server.level.ServerPlayer player = sc.player();
                        MovementComponent mover = ESEntityRuntime.drivingMover(player);
                        double yaw = Math.toRadians(mover == null ? player.yBodyRot : mover.yaw());
                        net.minecraft.world.phys.Vec3 ahead =
                                new net.minecraft.world.phys.Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
                        net.minecraft.world.phys.Vec3 side = new net.minecraft.world.phys.Vec3(-ahead.z, 0, ahead.x);
                        net.minecraft.world.phys.Vec3 centre =
                                ground(sc, player.position().add(ahead.scale(VORTEX_AHEAD)));
                        List<net.minecraft.world.phys.Vec3> spots = List.of(
                                ground(sc, centre.add(side.scale(VORTEX_ASIDE))),
                                ground(sc, centre.add(side.scale(-VORTEX_ASIDE))),
                                ground(sc, centre.add(ahead.scale(AresMoves.BLAST_RADIUS + 1.5))));
                        List<Integer> pigs = new ArrayList<>();
                        for (net.minecraft.world.phys.Vec3 spot : spots) {
                            var pig = net.minecraft.world.entity.EntityType.PIG.create(sc.level());
                            if (pig == null) {
                                throw new IllegalStateException("no pig");
                            }
                            // goals removed rather than no-AI: no-AI skips travel(), so no pull could move it. Ordinary
                            // pigs, ten health: the burst is to finish them
                            pig.goalSelector.removeAllGoals(goal -> true);
                            pig.moveTo(spot.x, spot.y, spot.z, 0f, 0f);
                            sc.level().addFreshEntity(pig);
                            pigs.add(pig.getId());
                        }
                        // every blow anything takes, and whether it was a burst's (radial) — for her too
                        Map<Integer, List<Float>> blasted = new ConcurrentHashMap<>();
                        java.util.function.Consumer<
                                        net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent>
                                ear = event -> {
                                    boolean radial = event.getSource()
                                                    instanceof
                                                    com.lowdragmc.entitystudio.runtime.combat.EsDamageSource es
                                            && es.radial() != null;
                                    // a blow that is not the burst's goes in as a negative, so one of those is never
                                    // missed
                                    blasted.computeIfAbsent(
                                                    event.getEntity().getId(), id -> new CopyOnWriteArrayList<>())
                                            .add(radial ? event.getAmount() : -event.getAmount());
                                };
                        NeoForge.EVENT_BUS.addListener(
                                net.neoforged.bus.api.EventPriority.LOWEST,
                                true,
                                net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent.class,
                                ear);
                        sc.put(VORTEX_PIGS, pigs);
                        sc.put(VORTEX_CENTRE, centre);
                        sc.put(VORTEX_STARTS, spots);
                        sc.put(BLASTED, blasted);
                        sc.put(BLAST_EAR, ear);
                        // the circle stands a footprint short of where the aim meets the ground (the ground trace's
                        // first try is that far back towards her), so the aim is a footprint past the spot
                        sc.put(AIMED, ground(sc, centre.add(ahead.scale(AresWitherQueenExample.AIM_FOOTPRINT))));
                        sc.log("pigs at " + spots + " round " + centre + ", she is at " + player.position());
                    });
                    g.timeoutMs(10_000)
                            .waitUntil("the pigs reach this client", ctx -> ctx.<List<Integer>>get(VORTEX_PIGS).stream()
                                    .allMatch(id -> ctx.mc().level != null
                                            && ctx.mc().level.getEntity(id) != null));
                    g.step("look at the spot", ctx -> lookAt(ctx, ctx.get(AIMED)));
                    aimUltimate(g);
                    g.check("the circle was put down on the spot", ctx -> {
                        net.minecraft.world.phys.Vec3 circle = ctx.get(CIRCLE);
                        net.minecraft.world.phys.Vec3 centre = ctx.get(VORTEX_CENTRE);
                        ctx.log("the circle at " + circle + ", the spot " + centre);
                        return horizontal(circle, centre) < 0.8;
                    });
                    watch(g, "the ultimate plays", ctx -> position(ctx, "Ultimate") > 0.3f);
                    g.step("look ahead again", ctx -> look(ctx, 0f));
                    watch(
                            g,
                            "a vortex stands on her client, where the circle was",
                            ctx -> {
                                var vortex = vortexOn(ctx.mc().level);
                                return vortex != null && horizontal(vortex.levelOrigin(1f), ctx.get(CIRCLE)) < 0.5;
                            },
                            10_000);
                    watch(g, "into the hover", ctx -> position(ctx, "Ultimate") > 2.6f, 10_000);
                    g.checkServer("⭐ she was carried there: above the circle, high", sc -> {
                        net.minecraft.world.phys.Vec3 circle = sc.get(CIRCLE);
                        net.minecraft.world.phys.Vec3 at = sc.player().position();
                        sc.log("she is at " + at + ", the circle at " + circle + ": " + horizontal(at, circle)
                                + " off it, " + (at.y - circle.y) + " above");
                        // ⚠️ the height is the one that went: warped across the ground alone, her rise was sheared away
                        // and she hovered a block up
                        return horizontal(at, circle) < 1.0 && at.y - circle.y > 3.0;
                    });
                    g.checkServer("and the server's vortex is there too, pulling", sc -> vortexOn(sc.level()) != null);
                    // the burst is 7.1 into the montage (2.40 + 4.7): half a second short of it, all pulled and none
                    // struck
                    watch(g, "most of the way through the pull", ctx -> position(ctx, "Ultimate") > 6.6f, 15_000);
                    g.checkServer("not struck yet — by the burst or by her blade", sc -> {
                        Map<Integer, List<Float>> blasted = sc.get(BLASTED);
                        sc.log("struck so far " + blasted);
                        return sc.<List<Integer>>get(VORTEX_PIGS).stream().noneMatch(blasted::containsKey);
                    });
                    g.checkServer(
                            "⭐ the two inside are drawn in to the middle, and the one outside is where it was", sc -> {
                                net.minecraft.world.phys.Vec3 centre = sc.get(CIRCLE);
                                List<net.minecraft.world.phys.Vec3> starts = sc.get(VORTEX_STARTS);
                                List<Integer> ids = sc.get(VORTEX_PIGS);
                                boolean ok = true;
                                for (int i = 0; i < ids.size(); i++) {
                                    Entity pig = sc.level().getEntity(ids.get(i));
                                    if (pig == null) {
                                        sc.log("pig " + i + " is gone");
                                        return false;
                                    }
                                    double was = horizontal(starts.get(i), centre);
                                    double now = horizontal(pig.position(), centre);
                                    sc.log("pig " + i + ": " + was + " → " + now + " from the middle, moved "
                                            + horizontal(pig.position(), starts.get(i)));
                                    ok &= i < 2 ? now < was - 1.5 : horizontal(pig.position(), starts.get(i)) < 0.3;
                                }
                                return ok;
                            });
                    watch(g, "past the burst", ctx -> position(ctx, "Ultimate") > 7.6f, 5_000);
                    g.checkServer(
                            "⭐ the burst struck the two inside once each, for all of it, and killed them — not the one "
                                    + "outside, nor her",
                            sc -> {
                                Map<Integer, List<Float>> blasted = sc.get(BLASTED);
                                List<Integer> ids = sc.get(VORTEX_PIGS);
                                sc.log("struck " + blasted + " — the pigs " + ids + ", she is "
                                        + sc.player().getId());
                                boolean once = true;
                                for (int i = 0; i < 2; i++) {
                                    List<Float> blows = blasted.get(ids.get(i));
                                    Entity pig = sc.level().getEntity(ids.get(i));
                                    sc.log("pig " + i + ": " + blows + ", "
                                            + (pig == null ? "gone" : pig.isAlive() ? "alive" : "dead"));
                                    once &= blows != null
                                            && blows.equals(List.of(AresMoves.BLAST_DAMAGE))
                                            && (pig == null || !pig.isAlive());
                                }
                                return once
                                        && !blasted.containsKey(ids.get(2))
                                        && !blasted.containsKey(sc.player().getId());
                            });
                    watch(g, "past the slam", ctx -> position(ctx, "Ultimate") > 8.6f, 5_000);
                    // ⚠️ across the ground too: the clip drifts 2.4 back as it falls, which the last warp window takes
                    // out
                    g.checkServer("⭐ and the slam brought her down onto it", sc -> {
                        net.minecraft.world.phys.Vec3 circle = sc.get(CIRCLE);
                        net.minecraft.world.phys.Vec3 at = sc.player().position();
                        sc.log("she is at " + at + ": " + (at.y - circle.y) + " over the circle's ground, "
                                + horizontal(at, circle) + " off it");
                        return Math.abs(at.y - circle.y) < 0.5 && horizontal(at, circle) < 1.0;
                    });
                    g.checkServer(
                            "⭐ the vortex outlives her move, its burst still fading",
                            sc -> vortexOn(sc.level()) != null);
                    // it goes twelve seconds after it rose — its FX's last wave — which is some six after she lands
                    watch(g, "and then it is gone from her client", ctx -> vortexOn(ctx.mc().level) == null, 15_000);
                    g.checkServer("and from the server", sc -> vortexOn(sc.level()) == null);
                    settle(g, 30_000);
                    g.check(
                            "the ultimate, and nothing else, on both sides — the click that put the circle down swung nothing",
                            ctx -> started(ctx, List.of("Ultimate")));
                    g.check("and she is on her feet again", ctx -> onFoot(ctx));
                    g.server("take the pigs away, and stop listening", sc -> {
                        for (int id : sc.<List<Integer>>get(VORTEX_PIGS)) {
                            Entity pig = sc.level().getEntity(id);
                            if (pig != null) {
                                pig.discard();
                            }
                        }
                        NeoForge.EVENT_BUS.unregister(sc.<Object>get(BLAST_EAR));
                    });
                });
    }

    private static final String CIRCLE = "es.ares.circle";
    private static final String AIMED = "es.ares.aimed";
    private static final String VORTEX_PIGS = "es.ares.vortex_pigs";
    private static final String VORTEX_CENTRE = "es.ares.vortex_centre";
    private static final String VORTEX_STARTS = "es.ares.vortex_starts";
    private static final String BLASTED = "es.ares.blasted";
    private static final String BLAST_EAR = "es.ares.blast_ear";
    /** How far ahead of her the vortex group puts its circle down. */
    private static final double VORTEX_AHEAD = 6.0;
    /** How far to either side of the circle the two pigs inside its reach stand: inside the radius, outside the eye. */
    private static final double VORTEX_ASIDE = 4.0;

    /** The body in {@code level} whose prefab has a Radial Force on it — the vortex's tree — or null. */
    @Nullable
    private static com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance vortexOn(
            @Nullable net.minecraft.world.level.Level level) {
        Iterable<Entity> bodies = level instanceof net.minecraft.server.level.ServerLevel server
                ? server.getAllEntities()
                : level instanceof net.minecraft.client.multiplayer.ClientLevel client
                        ? client.entitiesForRendering()
                        : List.of();
        for (Entity entity : bodies) {
            var tree =
                    entity instanceof com.lowdragmc.entitystudio.runtime.entity.StudioEntity body && !body.isRemoved()
                            ? ESEntityRuntime.instance(body, com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY)
                            : null;
            if (tree != null
                    && tree.root().getComponent(com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent.class)
                            != null) {
                return tree;
            }
        }
        return null;
    }

    /** {@code at} put down on the ground there — the world here is not flat. */
    private static net.minecraft.world.phys.Vec3 ground(ServerContext sc, net.minecraft.world.phys.Vec3 at) {
        int bx = (int) Math.floor(at.x), bz = (int) Math.floor(at.z);
        sc.level().getChunk(bx >> 4, bz >> 4);
        int y = sc.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz);
        return new net.minecraft.world.phys.Vec3(at.x, y, at.z);
    }

    private static double horizontal(net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    /** The circle this client has up, or null — read off her own ability system, where its actor is listed. */
    @Nullable
    private static com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent reticle(TestContext ctx) {
        AbilitySystemComponent system = clientSystem(ctx);
        if (system == null) {
            return null;
        }
        for (var actor : system.spawnedTargetActors()) {
            if (actor instanceof com.lowdragmc.entitystudio.runtime.ability.target.TraceTargetActor trace
                    && trace.reticle() != null
                    && !trace.reticle().isDestroyed()) {
                return trace.reticle();
            }
        }
        return null;
    }

    /** The camera's pitch, the way a mouse leaves it. */
    private static void look(TestContext ctx, float pitch) {
        LocalPlayer player = ctx.mc().player;
        player.setXRot(pitch);
        player.xRotO = pitch;
    }

    /** The camera turned to look at {@code target} from her eyes. */
    private static void lookAt(TestContext ctx, net.minecraft.world.phys.Vec3 target) {
        LocalPlayer player = ctx.mc().player;
        net.minecraft.world.phys.Vec3 d = target.subtract(player.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
        player.setYRot(yaw);
        player.yRotO = yaw;
        look(ctx, pitch);
    }

    // ---- steering ----

    /**
     * ⭐ <b>The ultimate is hers to aim, not the camera's</b>: she faces the camera, her mover lets it
     * turn every other move as it carries her ({@code allowTurnDuringRootMotion}), and the ultimate's
     * play is locked ({@code RootMotionTurn.LOCKED} on its Play Montage And Wait). Against skill A, the
     * same camera turn at the same point of a move that is steered — without it, "she did not turn" is
     * also what a test whose turn never reached her reports.
     *
     * <p>⚠️ The camera <b>and</b> a movement key: {@code orientRotationToMovement} is off on her, which
     * is "face where the camera looks <i>while moving</i>" — held D alone turned her by exactly
     * nothing under skill A, and so did the camera alone. The report was "WASD" for this reason.
     */
    private static void steering(ScenarioBuilder s) {
        steered(s, "skill A turns with the camera", false, "SkillA", true);
        steered(s, "the ultimate does not", true, "Ultimate", false);
    }

    private static void steered(ScenarioBuilder s, String title, boolean held, String move, boolean turns) {
        s.group(title, g -> {
            startRecording(g);
            if (held) {
                castUltimate(g);
            } else {
                tap(g, "tap G", SKILL);
            }
            // ⚠️ the ultimate from past its own turn: it faces her to the circle over 1.25–1.55 s, which is its aim
            // turning her and not the camera — on both sides: the server's copy plays a tick or two behind, and the
            // last tick of that turn is the biggest (some 30°), which it once was still to make
            float from = held ? 1.6f : 0.5f;
            watch(g, move + " plays", ctx -> position(ctx, move) > from && serverPosition(ctx, move) > from);
            g.step("note her facing, turn the camera a quarter and hold W", ctx -> {
                ctx.put(FACING_BEFORE, facings(ctx));
                ctx.mc().player.setYRot(ctx.mc().player.getYRot() + 90f);
                HeldKeys.forward(ctx.mc().player);
            });
            g.settleMs(1000).step("let go", ctx -> release(ctx));
            g.check(turns ? "she turned, on both sides" : "she did not turn, on either side", ctx -> {
                float[] before = ctx.get(FACING_BEFORE);
                float[] after = facings(ctx);
                boolean ok = true;
                for (int side = 0; side < 2; side++) {
                    float turned = Math.abs(net.minecraft.util.Mth.wrapDegrees(after[side] - before[side]));
                    ctx.log((side == 0 ? "client" : "server") + " turned " + turned + "° under " + move);
                    ok &= turns ? turned > 20f : turned < 1f;
                }
                if (!ok) {
                    // what each side played and when its committed part let go — a side whose move had already ended
                    // turns with the camera, as it should, and that is a clock, not a steering fault
                    for (Recorder recorder : sides(ctx)) {
                        ctx.log(recorder.side + " played " + recorder.log + ", " + move + " at " + position(ctx, move));
                    }
                }
                return ok;
            });
            // ⚠️ The camera stays where it was turned, and a step forward once the move is over faces
            // her to it — the dodges after this read their sections against it. Standing, she is only
            // dragged to the edge of her leash (65° off, after the locked ultimate), and turned back
            // she was left a quarter off it.
            settle(g, 30_000);
            g.step("a step forward", ctx -> HeldKeys.forward(ctx.mc().player));
            g.settleMs(400).step("let go", ctx -> release(ctx));
            settle(g);
            g.check("and on her feet again, facing the camera", ctx -> {
                float[] now = facings(ctx);
                float off = Math.abs(net.minecraft.util.Mth.wrapDegrees(
                        now[0] - ctx.mc().player.getYRot()));
                ctx.log("her facing is " + off + "° off the camera");
                return onFoot(ctx) && off < 10f;
            });
        });
    }

    // ---- the blows ----

    /**
     * ⭐⭐⭐ <b>Her blows are real</b>: the first stage's window sweeps the volume on her blade, meets an
     * ordinary Minecraft pig — which carries no volume of ours and is met as its own box — and the
     * window's damage effect lands on the server with the number off the window, blamed on the player
     * she is. The rest of this scenario is about the animation being right; this is about it hurting.
     *
     * <p>Where the pig stands is where the blade comes down: 1.3–2.0 blocks out in front of her, low, at
     * the middle of the window, while the swing carries her about a block and a quarter forward.
     */
    private static void blows(ScenarioBuilder s) {
        s.group("her first swing takes a blow's worth of health off a pig, blamed on the player she is", g -> {
            startRecording(g);
            g.server("put a pig where the blade comes down", sc -> {
                net.minecraft.server.level.ServerPlayer player = sc.player();
                MovementComponent mover = ESEntityRuntime.drivingMover(player);
                float yaw = mover == null ? player.getYRot() : mover.yaw();
                double radians = Math.toRadians(yaw);
                net.minecraft.world.phys.Vec3 at =
                        player.position().add(-Math.sin(radians) * PIG_AHEAD, 0, Math.cos(radians) * PIG_AHEAD);
                var pig = net.minecraft.world.entity.EntityType.PIG.create(sc.level());
                if (pig == null) {
                    throw new IllegalStateException("no pig");
                }
                // goals removed rather than no-AI: no-AI skips travel(), so a knockback could not move it
                pig.goalSelector.removeAllGoals(goal -> true);
                pig.moveTo(at.x, player.getY(), at.z, yaw + 180f, 0f);
                sc.level().addFreshEntity(pig);
                sc.put(PIG, pig.getId());
                sc.put(PIG_HEALTH, pig.getHealth());
                sc.log("a pig at " + at + " with " + pig.getHealth() + " health, " + PIG_AHEAD + " ahead of her at "
                        + player.position() + " facing " + yaw);
            });
            g.timeoutMs(10_000).waitUntil("the pig reaches this client", ctx -> pig(ctx) != null);
            tap(g, "tap", ATTACK);
            watch(g, "the first stage swings", ctx -> position(ctx, "Light1") > 0.3f);
            // the health is a replicated field, so the hit is watched on this client — a check reading the
            // server's own number could not tell a hit from a value that never left the server
            g.timeoutMs(10_000).waitUntil("it lost health where everybody can see it", ctx -> {
                net.minecraft.world.entity.LivingEntity pig = pig(ctx);
                if (pig == null) {
                    return false;
                }
                ctx.log("pig health " + pig.getHealth() + " (was " + ctx.<Float>get(PIG_HEALTH) + ")");
                return pig.getHealth() < ctx.<Float>get(PIG_HEALTH) - 0.01f;
            });
            // ⚠️ At once: vanilla forgets the last damage source 40 ticks after it (LivingEntity
            // .getLastDamageSource), and her swing takes longer than that to finish
            g.server("read what hurt it", sc -> {
                var entity = sc.level().getEntity(sc.<Integer>get(PIG));
                if (!(entity instanceof net.minecraft.world.entity.LivingEntity pig)) {
                    throw new IllegalStateException("the pig is gone");
                }
                var source = pig.getLastDamageSource();
                sc.put(PIG_LOST, sc.<Float>get(PIG_HEALTH) - pig.getHealth());
                sc.put(
                        PIG_BLAMED,
                        source == null || source.getEntity() == null
                                ? ""
                                : source.getEntity().getName().getString());
                // the tick of the blow, by its own age: its hurt flash counts down from the blow. ⚠️ Not
                // getLastHurtByMobTimestamp — vanilla stamps that again as it forgets the striker, 100 ticks on
                if (pig.hurtTime <= 0) {
                    throw new IllegalStateException("the blow is too long ago to date");
                }
                sc.put(STRUCK_AT, pig.tickCount - (pig.hurtDuration - pig.hurtTime));
            });
            // what she struck wears a bar with its health over its head, for everyone who sees it
            g.timeoutMs(5_000).waitUntil("a health bar hangs over the pig's head, here too", ctx -> {
                var pig = pig(ctx);
                PrefabInstance bar =
                        pig == null ? null : ESEntityRuntime.instance(pig, AresWitherQueenExample.TARGET_HEALTH_MOUNT);
                WorldUIComponent ui = bar == null ? null : bar.root().getComponent(WorldUIComponent.class);
                if (ui == null) {
                    return false;
                }
                float over = bar.root().transform().localPosition().y();
                float head = pig.getType().getDimensions().height();
                ctx.log("the bar " + over + " up, the pig " + head + " tall");
                return ui.isActive() && Math.abs(over - head - AresWitherQueenExample.TARGET_HEALTH_CLEARANCE) < 1e-3f;
            });
            g.screenshot("82_ares_target_health");
            g.timeoutMs(9_000).waitUntilServer("and comes off a while after the blow", sc -> {
                var pig = sc.level().getEntity(sc.<Integer>get(PIG));
                if (pig != null && IESEntity.of(pig).esMount(AresWitherQueenExample.TARGET_HEALTH_MOUNT) == null) {
                    sc.put(BAR_WORN_AT, pig.tickCount - sc.<Integer>get(STRUCK_AT));
                    return true;
                }
                return false;
            });
            g.check("five seconds after it", ctx -> {
                int worn = ctx.get(BAR_WORN_AT);
                ctx.log("worn " + worn + " ticks after the blow");
                return worn >= AresWitherQueenExample.TARGET_HEALTH_SECONDS * 20 - 1
                        && worn <= AresWitherQueenExample.TARGET_HEALTH_SECONDS * 20 + 5;
            });
            g.timeoutMs(3_000)
                    .waitUntil(
                            "and is gone here too",
                            ctx -> pig(ctx) != null
                                    && ESEntityRuntime.instance(pig(ctx), AresWitherQueenExample.TARGET_HEALTH_MOUNT)
                                            == null);
            g.server("take the pig away", sc -> {
                var pig = sc.level().getEntity(sc.<Integer>get(PIG));
                if (pig != null) {
                    pig.discard();
                }
            });
            settle(g);
            g.check("it lost exactly one light blow", ctx -> {
                float lost = ctx.get(PIG_LOST);
                ctx.log("lost " + lost + ", a light blow is " + AresMoves.LIGHT_DAMAGE);
                return Math.abs(lost - AresMoves.LIGHT_DAMAGE) < 0.01f;
            });
            g.check("and the server blames the player, by name", ctx -> {
                String blamed = ctx.get(PIG_BLAMED);
                String player = ctx.mc().player.getName().getString();
                ctx.log("blamed '" + blamed + "', the player is '" + player + "'");
                return player.equals(blamed);
            });
        });
    }

    /** The pig {@link #blows} put down, as this client has it — null until it arrives. */
    @Nullable
    private static net.minecraft.world.entity.LivingEntity pig(TestContext ctx) {
        Integer id = ctx.get(PIG);
        var entity =
                id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
        return entity instanceof net.minecraft.world.entity.LivingEntity living ? living : null;
    }

    /** Her facing on the client and on the server, in that order. */
    private static float[] facings(TestContext ctx) {
        MovementComponent client = EsUiTest.playerMover(ctx);
        Entity player = serverPlayer(ctx);
        MovementComponent server = player == null ? null : ESEntityRuntime.drivingMover(player);
        return new float[] {client == null ? Float.NaN : client.yaw(), server == null ? Float.NaN : server.yaw()};
    }

    // ---- the block ----

    /**
     * ⚠️⚠️ <b>Where block_start meets block_loop, nothing jumps.</b> The two clips draw the same
     * body but disagree about her unweighted helper joint, {@code Bone001_All} — 57 degrees apart
     * there, its children turned back to match — so any blend between the two poses in joint space
     * swings what hangs off it. Throttled, the skipped frames were exactly such a blend, and the two
     * skulls on it jumped a tenth of a block out and back: the flicker. Read off the drawn pose,
     * every frame from the press until the loop is well under way.
     */
    private static void blockSeam(ScenarioBuilder s) {
        s.group("the block's opening runs into its loop without a jump", g -> {
            startRecording(g);
            g.step("press right click", ctx -> {
                ClientKeys.hold(BLOCK, 1f);
                ctx.put(SKULL_JUMP, 0f);
                ctx.put(SKULL_FRAMES, 0);
                ctx.put(SKULLS_AT, new float[0]);
                ctx.put(SKULL_LAST, new float[0]);
                ctx.put(SKULL_FRAME, Integer.MIN_VALUE);
            });
            watch(g, "from the press to well into the loop, frame by frame", ctx -> {
                float[] now = skulls(ctx);
                float[] before = ctx.get(SKULLS_AT);
                float seconds = poseFrameSeconds(ctx, SKULL_FRAME);
                if (seconds < 0) {
                    // not one frame since the last read: its movement is over a time not known — and not joined to
                    // the next frame's
                    ctx.put(SKULL_LAST, new float[0]);
                } else if (now.length == 6 && before.length == 6) {
                    // ⚠️ In sixtieths of a second: a slow frame moves the skulls further for no jump at all (0.072 in
                    // one stalled frame, five scenarios run in one client, 2026-10-02), and a jump is a jump in any
                    // frame. The frame is the client's own, not the gap between two polls
                    // ⚠️⚠️ and it is the one the pose was advanced by — ESFrameDriver's, timed at RenderFrameEvent.Pre.
                    // DeltaTracker's realtime delta is timed at the top of runTick, before the client ticks that run
                    // ahead of the frame, so a frame that ran a tick after one that ran none moved the skulls a tick's
                    // work further than it said. Alone a tick is quick; under parallel clients it is not — 0.067 a
                    // sixtieth under four, 0.075 under two, on a swing that runs at 0.043 alone (2026-10-03 to -05)
                    float frame = Math.max(seconds, 1f / 60f);
                    float moved = Math.max(dist(now, before, 0), dist(now, before, 3));
                    // over two frames, as parrySeam measures. A real jump still shows: the 0.1 out and back this guards
                    // is 0.1 over both frames, and a 0.1 step beside an ordinary frame is 0.07
                    float[] last = ctx.get(SKULL_LAST);
                    if (last.length == 2) {
                        float jump = (last[0] + moved) / ((last[1] + frame) * 60f);
                        ctx.put(SKULL_JUMP, Math.max(ctx.<Float>get(SKULL_JUMP), jump));
                        ctx.put(SKULL_FRAMES, ctx.<Integer>get(SKULL_FRAMES) + 1);
                    }
                    ctx.put(SKULL_LAST, new float[] {moved, frame});
                }
                ctx.put(SKULLS_AT, now);
                return position(ctx, AresWitherQueenExample.BLOCK) > 0.9f;
            });
            // measured on enough frames to have crossed the seam, or it proved nothing
            g.check("the skulls never moved more than a sixteenth of a block in a frame, over any two", ctx -> {
                float jump = ctx.get(SKULL_JUMP);
                int frames = ctx.get(SKULL_FRAMES);
                ctx.log("the most either skull moved in a sixtieth of a second, over two frames: " + jump + ", over "
                        + frames + " pairs");
                return frames >= 30 && jump < 1f / 16f;
            });
            g.step("let go", ctx -> release(ctx));
            settle(g);
        });
    }

    /**
     * ⚠️ <b>Right click with A or D held — a parry out of a strafe, and the block after it — without a
     * jump.</b> Reported twice: "按住a和d的时候按右键block，会有一个blend的动画跳变". Read off the drawn
     * pose frame by frame, over the joints that swing furthest: the skulls, the weapon, the hands, the head.
     */
    private static void parrySeam(ScenarioBuilder s) {
        s.group("a parry out of a strafe, and the block it raises, without a jump", g -> {
            startRecording(g);
            // ⚠️ settleMs is the wait AFTER its step: the side has to be in the move action's value before
            // the click, or the click is a plain block
            g.settleMs(800).step("strafe right", ctx -> {
                HeldKeys.hold(ctx.mc().player, 0f, -1f, false);
                ctx.put(SEAM_LOG, new ArrayList<String>());
                ctx.put(SEAM_AT, new float[0]);
                ctx.put(SEAM_FRAME, Integer.MIN_VALUE);
                ctx.put(SEAM_SINCE, System.nanoTime());
            });
            watch(g, "strafing, frame by frame", ctx -> {
                sampleSeam(ctx);
                return System.nanoTime() - ctx.<Long>get(SEAM_SINCE) > 1_300_000_000L;
            });
            g.settleMs(0).step("press right click, holding both", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(
                    g,
                    "frame by frame, until the block is well up",
                    ctx -> {
                        sampleSeam(ctx);
                        return AresMoves.BLOCK_LOOP.equals(section(ctx, AresWitherQueenExample.BLOCK))
                                && position(ctx, AresWitherQueenExample.BLOCK) > 1.2f;
                    },
                    15_000);
            g.check(
                    "a parry, then the block, on both sides",
                    ctx -> started(ctx, List.of(AresWitherQueenExample.PARRY, AresWitherQueenExample.BLOCK)));
            // ⚠️ By speed, not by distance a frame: a frame is a different length on every machine, and a
            // swing is supposed to move. Measured before the fix: 52 blocks a second on the sword hand in
            // the parry's blend in, against at most 7 anywhere else — a swing, a blend, the start's seam
            g.check("no joint moved faster than 20 blocks a second over any two frames", ctx -> {
                List<String> log = ctx.get(SEAM_LOG);
                // the parry's opening, frame by frame, for whoever reads this after it goes red
                // the parry's opening, and the strafe just before it — the body's own speed is the b field
                int first = 0;
                while (first < log.size() && !log.get(first).contains("Parry")) {
                    first++;
                }
                ctx.log("the parry's opening: "
                        + log.subList(Math.max(0, first - 6), Math.min(log.size(), first + 14)));
                double fastest = 0;
                String where = "";
                for (int i = 1; i < log.size(); i++) {
                    double speed = seamSpeed(log.get(i - 1), log.get(i));
                    if (speed > fastest) {
                        fastest = speed;
                        where = log.get(i - 1) + " → " + log.get(i);
                    }
                }
                ctx.log(log.size() + " frames; the fastest pair: "
                        + String.format(java.util.Locale.ROOT, "%.1f", fastest) + "/s at " + where);
                return log.size() >= 60 && fastest < 20;
            });
            g.step("let go", ctx -> release(ctx));
            settle(g);
        });
    }

    private static final String SEAM_LOG = "es.ares.seam_log";
    private static final String SEAM_AT = "es.ares.seam_at";
    /** The frame driver's frame the joints were last read in ({@link #poseFrameSeconds}). */
    private static final String SEAM_FRAME = "es.ares.seam_frame";

    private static final String SEAM_SINCE = "es.ares.seam_since";
    private static final String SEAM_BODY = "es.ares.seam_body";

    /**
     * How fast over two consecutive {@link #sampleSeam} lines: their distances over their times — each the frame the
     * pose was advanced by ({@link #poseFrameSeconds}). Two, not one: a frame of a few milliseconds beside ordinary
     * ones still moves the swing a little for its sliver, and a real pop still stands out over two.
     */
    private static double seamSpeed(String first, String second) {
        double seconds = seamField(first, 2) + seamField(second, 2);
        return seconds <= 0 ? 0 : (seamField(first, 0) + seamField(second, 0)) / seconds;
    }

    /** A number of a {@link #sampleSeam} line: 0 the distance, 2 the seconds since the last. */
    private static double seamField(String line, int field) {
        String value = line.split(" ")[field];
        return Double.parseDouble(field == 2 ? value.substring(0, value.length() - 1) : value);
    }

    /** One frame of {@link #parrySeam}: the fastest of the joints, in blocks a second, and what is playing. */
    private static void sampleSeam(TestContext ctx) {
        float[] now = seamJoints(ctx);
        float[] before = ctx.get(SEAM_AT);
        // the frame the pose moved by — a pair across a missed frame, or none, is not logged
        float dt = poseFrameSeconds(ctx, SEAM_FRAME);
        if (now.length > 0 && now.length == before.length && dt > 0) {
            float jump = 0f;
            int which = 0;
            for (int i = 0; i < now.length; i += 3) {
                float d = dist(now, before, i);
                if (d > jump) {
                    jump = d;
                    which = i / 3;
                }
            }
            // and the body, as drawn: how fast it travels across the ground this frame
            net.minecraft.world.phys.Vec3 drawn =
                    ctx.mc().player.getPosition(com.lowdragmc.entitystudio.client.fx.ClientFrames.partialTicks());
            net.minecraft.world.phys.Vec3 was = ctx.get(SEAM_BODY);
            double travel = was == null ? 0 : Math.hypot(drawn.x - was.x, drawn.z - was.z) / Math.max(dt, 1e-4f);
            ctx.<List<String>>get(SEAM_LOG)
                    .add(String.format(
                            java.util.Locale.ROOT,
                            "%.3f %.1f/s %.4fs j%d b%.2f %s",
                            jump,
                            jump / Math.max(dt, 1e-4f),
                            dt,
                            which,
                            travel,
                            playing(ctx)));
        }
        ctx.put(SEAM_AT, now);
        ctx.put(
                SEAM_BODY,
                ctx.mc().player.getPosition(com.lowdragmc.entitystudio.client.fx.ClientFrames.partialTicks()));
    }

    /** The joints that swing furthest, in the drawn pose, model space — x, y, z each, or nothing. */
    private static float[] seamJoints(TestContext ctx) {
        var blueprint = blueprint(ctx);
        var skeleton = blueprint == null ? null : blueprint.poseSkeleton();
        var pose = blueprint == null ? null : blueprint.modelPose();
        if (skeleton == null || pose == null) {
            return new float[0];
        }
        List<String> bones =
                List.of("Bone091", "Bone093", "Weapon", "Bone001 R Hand", "Bone001 L Hand", "Bone001 Head");
        float[] out = new float[bones.size() * 3];
        int i = 0;
        for (String bone : bones) {
            int joint = skeleton.indexOf(bone);
            if (joint < 0 || joint >= pose.size()) {
                return new float[0];
            }
            org.joml.Vector3f p = pose.matrix(joint).getTranslation(new org.joml.Vector3f());
            out[i++] = p.x;
            out[i++] = p.y;
            out[i++] = p.z;
        }
        return out;
    }

    /** What her montage player is playing, name @ position × weight, for a log line. */
    private static String playing(TestContext ctx) {
        var blueprint = blueprint(ctx);
        if (blueprint == null) {
            return "-";
        }
        StringBuilder out = new StringBuilder();
        for (MontageInstance instance : blueprint.montages().instances()) {
            out.append(String.format(
                    "%s[%s]@%.2fx%.2f ",
                    instance.montage().name().replace(AresWitherQueenExample.PREFIX, ""),
                    instance.currentSection(),
                    instance.position(),
                    instance.weight()));
        }
        return out.toString().trim();
    }

    private static final String SKULL_JUMP = "es.ares.skull_jump";
    private static final String SKULL_FRAMES = "es.ares.skull_frames";
    private static final String SKULLS_AT = "es.ares.skulls_at";
    /** The last frame's distance and length, for {@link #blockSeam}'s two-frame speed. */
    private static final String SKULL_LAST = "es.ares.skull_last";
    /** The frame driver's frame the skulls were last read in ({@link #poseFrameSeconds}). */
    private static final String SKULL_FRAME = "es.ares.skull_frame";

    /**
     * How long the pose read now was advanced for since the one read at the last poll: the frame driver's frame —
     * {@code ESFrameDriver}'s, timed at {@code RenderFrameEvent.Pre}, which is what the pose was moved by — or -1 when
     * that is not exactly one frame. ⚠️ Not the gap between the two polls: a poll does not sit at the same point of
     * every frame, and under parallel clients one 3 ms after the last read a whole frame's movement in it (37.6 blocks
     * a second on a parry that runs at 7, 2026-10-28). And a poll that missed a frame would read two frames' movement
     * against one frame's time; one twice in a frame reads none.
     */
    private static float poseFrameSeconds(TestContext ctx, String lastFrameKey) {
        int frame = ESFrameDriver.frame();
        int last = ctx.<Integer>get(lastFrameKey);
        ctx.put(lastFrameKey, frame);
        return frame == last + 1 ? ESFrameDriver.frameSeconds() : -1f;
    }

    /** The two skulls' joints in the drawn pose, model space: x, y, z of each, or nothing. */
    private static float[] skulls(TestContext ctx) {
        var blueprint = blueprint(ctx);
        var skeleton = blueprint == null ? null : blueprint.poseSkeleton();
        var pose = blueprint == null ? null : blueprint.modelPose();
        if (skeleton == null || pose == null) {
            return new float[0];
        }
        float[] out = new float[6];
        int i = 0;
        for (String bone : List.of("Bone091", "Bone093")) {
            int joint = skeleton.indexOf(bone);
            if (joint < 0 || joint >= pose.size()) {
                return new float[0];
            }
            org.joml.Vector3f p = pose.matrix(joint).getTranslation(new org.joml.Vector3f());
            out[i++] = p.x;
            out[i++] = p.y;
            out[i++] = p.z;
        }
        return out;
    }

    private static float dist(float[] a, float[] b, int at) {
        float dx = a[at] - b[at], dy = a[at + 1] - b[at + 1], dz = a[at + 2] - b[at + 2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static void block(ScenarioBuilder s) {
        s.group("the block is up while right click is held, and holds her where she stands", g -> {
            startRecording(g);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(
                    g,
                    "the block goes up and holds",
                    ctx -> AresMoves.BLOCK_LOOP.equals(section(ctx, AresWitherQueenExample.BLOCK)));
            g.check("holding the blocking tag", ctx -> hasTag(ctx, AresMoves.BLOCKING));
            g.step("and push forward", ctx -> {
                remember(ctx);
                HeldKeys.forward(ctx.mc().player);
                ClientKeys.hold(BLOCK, 1f);
            });
            g.settleMs(1000);
            g.screenshot("78_ares_block");
            g.check("she stays put", ctx -> {
                double moved = moved(ctx);
                ctx.log("moved " + moved + " blocks while blocking");
                return moved < 0.3;
            });
            g.step("let go of everything", ctx -> release(ctx));
            watch(
                    g,
                    "the block comes down",
                    ctx -> AresMoves.BLOCK_END.equals(section(ctx, AresWitherQueenExample.BLOCK)));
            g.check("and lowering it is not blocking", ctx -> !hasTag(ctx, AresMoves.BLOCKING));
            settle(g);
            g.check("and is over", ctx -> !hasTag(ctx, AresMoves.BLOCKING) && !hasTag(ctx, AresMoves.ACTING));
        });
        s.group("the block cuts an attack", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            watch(g, "the first stage swings", ctx -> position(ctx, "Light1") > 0.3f);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(g, "the block goes up", ctx -> started(ctx, AresWitherQueenExample.BLOCK));
            settle(g);
            g.check("the swing, then the block", ctx -> started(ctx, List.of("Light1", AresWitherQueenExample.BLOCK)));
            g.check("inside the swing's committed part", ctx -> cutBefore(ctx, AresWitherQueenExample.BLOCK, 1.05f));
        });
        s.group("but waits for a skill, and is not blocking while it waits", g -> {
            startRecording(g);
            tap(g, "tap G", SKILL);
            watch(g, "skill A plays", ctx -> position(ctx, "SkillA") > 0.5f);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(g, "the block is waiting", ctx -> hasTag(ctx, AresMoves.REACTION_WAITING));
            g.check("and is not up", ctx -> !hasTag(ctx, AresMoves.BLOCKING));
            watch(g, "the block goes up after it", ctx -> started(ctx, AresWitherQueenExample.BLOCK), 10_000);
            g.check("and is up", ctx -> hasTag(ctx, AresMoves.BLOCKING));
            settle(g);
            g.check("the skill, then the block", ctx -> started(ctx, List.of("SkillA", AresWitherQueenExample.BLOCK)));
            g.check("only once the skill was over", ctx -> waitedFor(ctx, AresWitherQueenExample.BLOCK, 4.3f));
        });
        s.group("a swing out of a held block, and the block comes back up after it", g -> {
            startRecording(g);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(
                    g,
                    "the block goes up",
                    ctx -> AresMoves.BLOCK_LOOP.equals(section(ctx, AresWitherQueenExample.BLOCK)));
            tap(g, "tap, the block still held", ATTACK);
            watch(g, "the swing cuts it", ctx -> position(ctx, "Light1") > 0f);
            g.step("keep holding right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(
                    g,
                    "and when the swing is over the block is up again",
                    ctx -> {
                        Recorder client = ctx.get(CLIENT);
                        return client.starts.equals(
                                List.of(AresWitherQueenExample.BLOCK, "Light1", AresWitherQueenExample.BLOCK));
                    },
                    10_000);
            settle(g);
            g.check(
                    "block, swing, block, on both sides",
                    ctx -> started(ctx, List.of(AresWitherQueenExample.BLOCK, "Light1", AresWitherQueenExample.BLOCK)));
        });
        s.group("pressed again while it comes down, it goes up again — parry and all", g -> {
            startRecording(g);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(
                    g,
                    "the block goes up",
                    ctx -> AresMoves.BLOCK_LOOP.equals(section(ctx, AresWitherQueenExample.BLOCK)));
            g.step("let go", ctx -> ClientKeys.hold(BLOCK, 0f));
            watch(g, "it comes down", ctx -> AresMoves.BLOCK_END.equals(section(ctx, AresWitherQueenExample.BLOCK)));
            g.step("press again", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(g, "a new block opens", ctx -> {
                Recorder client = ctx.get(CLIENT);
                return client.starts.size() == 2
                        && AresMoves.BLOCK_START.equals(section(ctx, AresWitherQueenExample.BLOCK));
            });
            // its window opens at the first update after the play, so watched for
            watch(g, "with its parry", ctx -> hasTag(ctx, AresMoves.PARRY));
            settle(g);
            g.check(
                    "two blocks, on both sides",
                    ctx -> started(ctx, List.of(AresWitherQueenExample.BLOCK, AresWitherQueenExample.BLOCK)));
        });
    }

    // ---- the parry ----

    /**
     * ⭐ <b>Right click with a side held is a parry that way</b>, and held on, the block comes up after
     * it. The side reaches the server only as the event's magnitude, as the dodge's direction does — so
     * the section is checked on both sides.
     */
    private static void parries(ScenarioBuilder s) {
        parry(s, "left", 1f, "L", false);
        parry(s, "right", -1f, "R", true);
    }

    private static void parry(ScenarioBuilder s, String label, float strafe, String section, boolean heldOn) {
        String title = "right click with " + label + " held parries in the " + section + " section"
                + (heldOn ? ", and held on, the block comes up after" : "");
        s.group(title, g -> {
            startRecording(g);
            g.settleMs(200).step("hold the side", ctx -> HeldKeys.hold(ctx.mc().player, 0f, strafe, false));
            if (heldOn) {
                g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            } else {
                // a click: held past the parry's quarter of a second, the block comes up after it
                tap(g, "click right", BLOCK);
            }
            // ⚠️ no settle before these: the whole parry is over in 0.27 s
            g.settleMs(0);
            watch(g, "the parry plays", ctx -> started(ctx, AresWitherQueenExample.PARRY));
            // its window opens at the first update after the play, so watched for
            g.settleMs(0);
            watch(g, "a blow landing now would be parried", ctx -> hasTag(ctx, AresMoves.PARRY));
            if (heldOn) {
                g.step("let go of the side, not of the button", ctx -> {
                    release(ctx);
                    ClientKeys.hold(BLOCK, 1f);
                });
                watch(g, "and when it is over the block is up", ctx -> {
                    Recorder client = ctx.get(CLIENT);
                    return client.starts.equals(List.of(AresWitherQueenExample.PARRY, AresWitherQueenExample.BLOCK))
                            && AresMoves.BLOCK_LOOP.equals(section(ctx, AresWitherQueenExample.BLOCK));
                });
                g.check("holding the blocking tag", ctx -> hasTag(ctx, AresMoves.BLOCKING));
            }
            g.step("let go", ctx -> release(ctx));
            settle(g);
            List<String> wanted = heldOn
                    ? List.of(AresWitherQueenExample.PARRY, AresWitherQueenExample.BLOCK)
                    : List.of(AresWitherQueenExample.PARRY);
            g.check(
                    heldOn ? "the parry, then the block, on both sides" : "the parry, and nothing else, on both sides",
                    ctx -> started(ctx, wanted));
            g.check(
                    "in the " + section + " section, on both sides",
                    ctx -> sections(ctx, AresWitherQueenExample.PARRY, section));
            if (heldOn) {
                // the parry's own end is what lets the block up, not something cutting it partway
                g.check("and the block came up only once the parry had played out, on both sides", ctx -> {
                    Montage montage = AssetLookup.findByRef(
                            MontageResource.INSTANCE, built(ctx).montages().get(AresWitherQueenExample.PARRY));
                    float end = montage.sectionEnd(montage.sectionIndex(section));
                    boolean ok = true;
                    for (Recorder side : sides(ctx)) {
                        Float at = side.handovers.get(AresWitherQueenExample.BLOCK);
                        ctx.log(side.side + ": the block took over from the parry at " + at + ", its end " + end);
                        ok &= at == null || at >= end - 0.02f;
                    }
                    return ok;
                });
            }
        });
    }

    // ---- struck: her guard, and what gets past it ----

    /** What one {@link #strike} did, read on the server the moment it landed. */
    private record Struck(float health, float stamina, double pushed) {}

    /**
     * ⭐⭐⭐ <b>Blows on her</b> — each dealt on the server by a pig standing exactly where the group says, as a
     * zombie's swing is (a mob's melee, blamed on the pig): what her guard script does with it is read on the
     * server the moment it lands, and what she plays about it off both sides.
     *
     * <p>⚠️⚠️ On normal: the test world is peaceful, and on peaceful Minecraft zeroes a mob's blow on a player
     * before any of this hears of it ({@code Player.hurt}) — put back straight after, and on teardown.
     */
    private static void struck(ScenarioBuilder s) {
        // what her client's sound engine is asked to play: the guard's sounds are the server's, and reaching
        // her ears is the whole of what they are for
        List<String> heard = new CopyOnWriteArrayList<>();
        java.util.function.Consumer<PlaySoundEvent> ear = event -> {
            if (event.getSound() != null) {
                heard.add(event.getSound().getLocation().toString());
            }
        };
        s.step("listen to her client's sound engine", ctx -> NeoForge.EVENT_BUS.addListener(PlaySoundEvent.class, ear));
        s.teardown("stop listening to it", ctx -> NeoForge.EVENT_BUS.unregister(ear));
        s.server("make the world able to hurt her — and nothing else able to", sc -> {
            sc.put(DIFFICULTY, sc.level().getDifficulty());
            sc.server().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
            // a zombie wandering in would be a blow nobody here struck
            sc.put(SPAWNING, sc.level().getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING));
            sc.level().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, sc.server());
        });

        s.group(
                "a blow from the front on the raised block is blocked: her guard pays it, the block reels, the striker is pushed back",
                g -> {
                    startRecording(g);
                    heal(g);
                    raiseTheBlock(g);
                    g.step("nothing heard yet", ctx -> heard.clear());
                    strike(g, "a pig in front strikes her", 0, 2, BLOW);
                    g.check("none of it reached her health, all of it her guard", ctx -> {
                        Struck struck = ctx.get(STRUCK);
                        ctx.log("health lost " + struck.health() + ", stamina lost " + struck.stamina());
                        return Math.abs(struck.health()) < 1e-3f && Math.abs(struck.stamina() - BLOW) < 1e-3f;
                    });
                    g.check("and the pig was pushed away from her as a raised shield pushes", ctx -> {
                        double pushed = ctx.<Struck>get(STRUCK).pushed();
                        ctx.log("pushed away at " + pushed + " a tick");
                        return pushed > 0.3 && pushed < 0.8;
                    });
                    watch(
                            g,
                            "her client hears the shield take it",
                            ctx -> heard.contains(AresWitherQueenExample.BLOCK_SOUND));
                    watch(
                            g,
                            "the block reels, on her client",
                            ctx -> AresMoves.BLOCK_HIT.equals(section(ctx, AresWitherQueenExample.BLOCK)));
                    // the spark, by the hit section's burst cue
                    watch(g, "and sparks, on her client", ctx -> {
                        PrefabInstance tree = clientTree(ctx);
                        return tree != null
                                && FxPlaybacks.ofTag(tree.root(), AresMoves.BLOCK_HIT_CUE).stream()
                                        .anyMatch(spark -> spark.isAlive());
                    });
                    watch(g, "and on the server", ctx -> ctx.<Recorder>get(SERVER)
                            .entered
                            .contains(AresWitherQueenExample.BLOCK + "/" + AresMoves.BLOCK_HIT));
                    watch(
                            g,
                            "and holds again after it",
                            ctx -> AresMoves.BLOCK_LOOP.equals(section(ctx, AresWitherQueenExample.BLOCK)));
                    g.check("blocking all along", ctx -> hasTag(ctx, AresMoves.BLOCKING));
                    // her guard's bar over her head, on her own screen while she blocks: the fill as wide as what is
                    // left
                    g.timeoutMs(3_000).waitUntil("her guard's bar is up, filled to what is left of it", ctx -> {
                        float filled = guardBarFill(ctx);
                        ctx.log("guard bar " + filled);
                        return Math.abs(filled - (20f - BLOW) / 20f) < 0.03f;
                    });
                    g.screenshot("80_ares_guard_bar");
                    // ⚠️ Not while the block is up — not even once the blow is long past: a guard comes back lowered
                    g.timeoutMs(5_000)
                            .waitUntilServer("the blow's pause is over", sc -> !serverHas(sc, AresMoves.GUARD_SHAKEN));
                    g.settleMs(1000).step("keep the block up a second more", ctx -> ClientKeys.hold(BLOCK, 1f));
                    g.checkServer("her guard has not come back while it is up", sc -> {
                        float stamina = stamina(sc);
                        sc.log("stamina " + stamina);
                        return stamina < 20f - BLOW + 1e-3f && serverHas(sc, AresMoves.BLOCKING);
                    });
                    g.step("let go", ctx -> release(ctx));
                    g.timeoutMs(5_000).waitUntilServer("lowered, it comes back", sc -> stamina(sc) >= 20f - 1e-3f);
                    g.timeoutMs(3_000).waitUntil("and her guard's bar is down", ctx -> guardBarFill(ctx) < 0f);
                    settle(g);
                    g.check(
                            "the block, and nothing else, on both sides",
                            ctx -> started(ctx, List.of(AresWitherQueenExample.BLOCK)));
                });

        s.group(
                "a blow landing in the block's opening is parried: nothing lost, the striker thrown back twice as far",
                g -> {
                    startRecording(g);
                    heal(g);
                    g.step("nothing heard yet", ctx -> heard.clear());
                    g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
                    // ⚠️ the server's own parry: it alone decides, and it plays the block a moment after her client
                    g.timeoutMs(5_000)
                            .waitUntilServer(
                                    "a blow landing now would be parried", sc -> serverHas(sc, AresMoves.PARRY));
                    strike(g, "a pig in front strikes her", 0, 2, BLOW);
                    g.check("nothing lost, health or guard", ctx -> {
                        Struck struck = ctx.get(STRUCK);
                        ctx.log("health lost " + struck.health() + ", stamina lost " + struck.stamina());
                        return Math.abs(struck.health()) < 1e-3f && Math.abs(struck.stamina()) < 1e-3f;
                    });
                    g.check("and the pig thrown back twice as far as a block throws it", ctx -> {
                        double pushed = ctx.<Struck>get(STRUCK).pushed();
                        ctx.log("pushed away at " + pushed + " a tick");
                        return pushed > 0.8;
                    });
                    watch(
                            g,
                            "her client hears the parry ring",
                            ctx -> heard.contains(AresWitherQueenExample.PARRY_SOUND));
                    g.check(
                            "and not the shield taking a blow",
                            ctx -> !heard.contains(AresWitherQueenExample.BLOCK_SOUND));
                    g.step("let go", ctx -> release(ctx));
                    settle(g);
                    g.check(
                            "no reel: the block and nothing else, on both sides",
                            ctx -> started(ctx, List.of(AresWitherQueenExample.BLOCK))
                                    && sides(ctx).stream()
                                            .noneMatch(side -> side.entered.contains(
                                                    AresWitherQueenExample.BLOCK + "/" + AresMoves.BLOCK_HIT)));
                });

        s.group("a blow landing in a parry's swing is parried", g -> {
            startRecording(g);
            heal(g);
            g.step("nothing heard yet", ctx -> heard.clear());
            g.settleMs(200).step("hold the side", ctx -> HeldKeys.hold(ctx.mc().player, 0f, -1f, false));
            g.settleMs(0).step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            g.timeoutMs(5_000)
                    .waitUntilServer(
                            "the server's parry swings",
                            sc -> serverHas(sc, AresMoves.PARRY_SWING) && serverHas(sc, AresMoves.PARRY));
            strike(g, "a pig in front strikes her", 0, 2, BLOW);
            g.check("nothing lost, health or guard", ctx -> {
                Struck struck = ctx.get(STRUCK);
                ctx.log("health lost " + struck.health() + ", stamina lost " + struck.stamina());
                return Math.abs(struck.health()) < 1e-3f && Math.abs(struck.stamina()) < 1e-3f;
            });
            g.check(
                    "and the pig thrown back twice as far",
                    ctx -> ctx.<Struck>get(STRUCK).pushed() > 0.8);
            watch(g, "her client hears the parry ring", ctx -> heard.contains(AresWitherQueenExample.PARRY_SOUND));
            g.step("let go", ctx -> release(ctx));
            settle(g);
        });

        s.group("a blow from behind is blocked as well: her guard is all the way round", g -> {
            startRecording(g);
            heal(g);
            raiseTheBlock(g);
            strike(g, "a pig behind strikes her", 0, -2, BLOW);
            g.check("none of it reached her health, all of it her guard", ctx -> {
                Struck struck = ctx.get(STRUCK);
                ctx.log("health lost " + struck.health() + ", stamina lost " + struck.stamina());
                return Math.abs(struck.health()) < 1e-3f && Math.abs(struck.stamina() - BLOW) < 1e-3f;
            });
            watch(g, "the block reels", ctx -> AresMoves.BLOCK_HIT.equals(section(ctx, AresWitherQueenExample.BLOCK)));
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(8_000).waitUntilServer("and her guard comes back", sc -> stamina(sc) >= 20f - 1e-3f);
            settle(g);
            g.check(
                    "the block, and no stagger, on both sides",
                    ctx -> started(ctx, List.of(AresWitherQueenExample.BLOCK)));
        });

        s.group("a blow staggers her out of an attack", g -> {
            startRecording(g);
            heal(g);
            tap(g, "tap", ATTACK);
            watch(g, "the first stage swings", ctx -> position(ctx, "Light1") > 0.3f);
            g.timeoutMs(5_000)
                    .waitUntilServer(
                            "on the server too",
                            sc -> serverHas(sc, AresMoves.MOVES.getFirst().committedTag()));
            strike(g, "a pig behind strikes her", 0, -2, BLOW);
            g.check("the blow landed", ctx -> Math.abs(ctx.<Struck>get(STRUCK).health() - BLOW) < 1e-3f);
            watch(g, "she staggers", ctx -> started(ctx, AresWitherQueenExample.HIT_REACT));
            settle(g);
            g.check(
                    "the swing, then the stagger, on both sides",
                    ctx -> started(ctx, List.of("Light1", AresWitherQueenExample.HIT_REACT)));
            g.check(
                    "cutting the swing inside its committed part",
                    ctx -> cutBefore(ctx, AresWitherQueenExample.HIT_REACT, 1.05f));
        });

        s.group("but a skill plays on through a blow", g -> {
            startRecording(g);
            heal(g);
            tap(g, "tap G", SKILL);
            watch(g, "skill A plays", ctx -> position(ctx, "SkillA") > 0.5f);
            g.timeoutMs(5_000).waitUntilServer("on the server too", sc -> serverHas(sc, AresMoves.SKILL_COMMITTED));
            strike(g, "a pig behind strikes her", 0, -2, BLOW);
            g.check("the blow landed", ctx -> Math.abs(ctx.<Struck>get(STRUCK).health() - BLOW) < 1e-3f);
            settle(g, 15_000);
            g.check("the skill, and no stagger, on both sides", ctx -> started(ctx, List.of("SkillA")));
        });

        s.group(
                "the blow that empties her guard is still blocked, and cracks it: the next lands through the block and staggers her",
                g -> {
                    startRecording(g);
                    heal(g);
                    raiseTheBlock(g);
                    g.step("nothing heard yet", ctx -> heard.clear());
                    strike(g, "a heavy blow from in front", 0, 2, 25f);
                    g.check("blocked all the same, and her guard emptied", ctx -> {
                        Struck struck = ctx.get(STRUCK);
                        ctx.log("health lost " + struck.health() + ", stamina lost " + struck.stamina());
                        return Math.abs(struck.health()) < 1e-3f && Math.abs(struck.stamina() - 20f) < 1e-3f;
                    });
                    watch(g, "her client hears it crack", ctx -> heard.contains(AresWitherQueenExample.BREAK_SOUND));
                    watch(
                            g,
                            "the block reels, and holds again after it",
                            ctx -> AresMoves.BLOCK_LOOP.equals(section(ctx, AresWitherQueenExample.BLOCK))
                                    && ctx.<Recorder>get(CLIENT)
                                            .entered
                                            .contains(AresWitherQueenExample.BLOCK + "/" + AresMoves.BLOCK_HIT));
                    g.timeoutMs(3_000).waitUntil("her guard's bar is up, and empty", ctx -> {
                        float filled = guardBarFill(ctx);
                        ctx.log("guard bar " + filled);
                        return filled >= 0f && filled < 0.03f;
                    });
                    strike(g, "a blow from in front on the empty guard", 0, 2, BLOW);
                    g.check("lands, all of it", ctx -> {
                        Struck struck = ctx.get(STRUCK);
                        ctx.log("health lost " + struck.health() + ", stamina lost " + struck.stamina());
                        return Math.abs(struck.health() - BLOW) < 1e-3f && Math.abs(struck.stamina()) < 1e-3f;
                    });
                    watch(g, "she staggers", ctx -> started(ctx, AresWitherQueenExample.HIT_REACT));
                    g.step("keep holding right click", ctx -> ClientKeys.hold(BLOCK, 1f));
                    watch(g, "and once the stagger is over the block is up again", ctx -> ctx.<Recorder>get(CLIENT)
                            .starts
                            .equals(List.of(
                                    AresWitherQueenExample.BLOCK,
                                    AresWitherQueenExample.HIT_REACT,
                                    AresWitherQueenExample.BLOCK)));
                    g.step("let go", ctx -> release(ctx));
                    g.timeoutMs(10_000)
                            .waitUntilServer("lowered, her guard comes back whole", sc -> stamina(sc) >= 20f - 1e-3f);
                    settle(g);
                    g.check(
                            "block, stagger, block, on both sides",
                            ctx -> started(
                                    ctx,
                                    List.of(
                                            AresWitherQueenExample.BLOCK,
                                            AresWitherQueenExample.HIT_REACT,
                                            AresWitherQueenExample.BLOCK)));
                    g.check(
                            "the block came back only once the stagger was over",
                            ctx -> waitedFor(ctx, AresWitherQueenExample.BLOCK, AresMoves.HIT_STAGGER_SECONDS));
                });

        // ⭐⭐ A real skeleton, drawing its own bow: its arrows are Minecraft's, blamed on it, flying and
        // landing by themselves — every one that arrives while the block is up is counted, and refused. Four of
        // them are four blows her guard pays, well inside the twenty it has
        s.group("a skeleton's arrows land nothing on the raised block", g -> {
            startRecording(g);
            heal(g);
            raiseTheBlock(g);
            g.server("a skeleton ten blocks in front of her, with a bow and a helmet, drawing on her", sc -> {
                net.minecraft.server.level.ServerPlayer player = sc.player();
                List<String> arrows = new CopyOnWriteArrayList<>();
                java.util.function.Consumer<net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent>
                        counter = event -> {
                            if (event.getEntity() == player
                                    && event.getSource().is(net.minecraft.world.damagesource.DamageTypes.ARROW)) {
                                arrows.add((event.isCanceled() ? "refused" : "landed " + event.getAmount()) + " ("
                                        + guardSaw(player, event.getSource()) + ")");
                            }
                        };
                // last, and told of a refusal, so what it counts is how each one ended
                NeoForge.EVENT_BUS.addListener(
                        net.neoforged.bus.api.EventPriority.LOWEST,
                        true,
                        net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent.class,
                        counter);
                sc.put(ARROWS, arrows);
                sc.put(ARROW_COUNTER, counter);
                MovementComponent mover = ESEntityRuntime.drivingMover(player);
                double yaw = Math.toRadians(mover == null ? player.yBodyRot : mover.yaw());
                var skeleton = net.minecraft.world.entity.EntityType.SKELETON.create(sc.level());
                if (skeleton == null) {
                    throw new IllegalStateException("no skeleton");
                }
                // on the ground, wherever she has got to by now: the world here is not flat
                double x = player.getX() - Math.sin(yaw) * 10, z = player.getZ() + Math.cos(yaw) * 10;
                int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                sc.level().getChunk(bx >> 4, bz >> 4);
                int y = sc.level()
                        .getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz);
                skeleton.moveTo(x, y, z, (float) Math.toDegrees(yaw) + 180f, 0f);
                skeleton.setItemSlot(
                        net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BOW));
                // the sun would send it looking for shade instead of shooting
                skeleton.setItemSlot(
                        net.minecraft.world.entity.EquipmentSlot.HEAD,
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LEATHER_HELMET));
                // ⚠️ and kept where it stands: a skeleton circles what it shoots at while it draws — one went from
                // 14° to 78° off her front in seven seconds — and these are arrows from in front. Too slow to take
                // a step, it still turns, draws and shoots
                skeleton.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN,
                        net.minecraft.world.effect.MobEffectInstance.INFINITE_DURATION,
                        9,
                        false,
                        false));
                skeleton.reassessWeaponGoal();
                sc.level().addFreshEntity(skeleton);
                skeleton.setTarget(player);
                sc.put(SKELETON, skeleton.getId());
                sc.put(HEALTH_BEFORE, player.getHealth());
                sc.put(ARROWS_FROM, sc.level().getGameTime());
            });
            g.step("keep the block up", ctx -> ClientKeys.hold(BLOCK, 1f));
            // watched from her client, which traces what it holds meanwhile — the arrows each say what the server's did
            // ⚠️ Given the server's ticks, not seconds: the skeleton draws and shoots on its own ticks, and some
            // miss — four took 16 to 19 s in the sweeps around it, and once, under three shards at once, not in
            // 40 (2026-10-05). The seconds are only there for a server that has stopped
            watch(
                    g,
                    "four of its arrows have reached her",
                    ctx -> ctx.<List<String>>get(ARROWS).size() >= 4
                            || serverTicksSince(ctx, ARROWS_FROM) > ARROW_TICKS,
                    120_000);
            g.server("take the skeleton away, and stop counting", sc -> {
                var skeleton = sc.level().getEntity(sc.<Integer>get(SKELETON));
                if (skeleton != null) {
                    skeleton.discard();
                }
                NeoForge.EVENT_BUS.unregister(sc.<Object>get(ARROW_COUNTER));
                sc.put(HEALTH_AFTER, sc.player().getHealth());
                sc.put(ARROWS_TOOK, sc.level().getGameTime() - sc.<Long>get(ARROWS_FROM));
            });
            g.check("every arrow that reached her was refused, and her health is untouched", ctx -> {
                List<String> arrows = ctx.get(ARROWS);
                float before = ctx.get(HEALTH_BEFORE);
                float after = ctx.get(HEALTH_AFTER);
                ctx.log("arrows " + arrows + " in " + ctx.get(ARROWS_TOOK) + " ticks, health " + before + " → "
                        + after);
                return arrows.size() >= 4
                        && arrows.stream().allMatch(arrow -> arrow.startsWith("refused"))
                        && Math.abs(before - after) < 1e-3f;
            });
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntilServer("and her guard comes back", sc -> stamina(sc) >= 20f - 1e-3f);
            settle(g);
        });

        s.group("the summon gives her ten health back, and her ghost trail for half a minute", g -> {
            startRecording(g);
            g.check("no trail before it", ctx -> trailsPlaying(ctx) == 0);
            // nothing else giving her any back meanwhile: below eighteen food she does not regenerate
            g.server("hurt her down to five, and hungry enough not to heal", sc -> {
                sc.player().getFoodData().setFoodLevel(17);
                sc.player().setHealth(5f);
            });
            g.step("hold ctrl", ctx -> Modifier.SPRINT.hold(true));
            tap(g, "tap G", SKILL);
            g.step("let go of ctrl", ctx -> Modifier.SPRINT.hold(false));
            watch(g, "the summon plays past its swipe", ctx -> position(ctx, "SkillB") > 1.0f);
            g.timeoutMs(5_000)
                    .waitUntil(
                            "and she has ten more health, here too",
                            ctx -> ctx.mc().player.getHealth() >= 15f - 0.01f);
            g.checkServer("exactly ten, on the server", sc -> {
                sc.log("health " + sc.player().getHealth());
                return Math.abs(sc.player().getHealth() - 15f) < 0.01f;
            });
            g.timeoutMs(3_000)
                    .waitUntil(
                            "her ghost trail streams from both bones",
                            ctx -> trailsPlaying(ctx) == AresMoves.GHOST_TRAIL_BONES.size());
            g.screenshot("81_ares_ghost_trail");
            g.checkServer("for half a minute", sc -> {
                var time = trailTime(sc);
                sc.log("the trail has " + time.remaining() + " of " + time.duration() + " s");
                return Math.abs(time.duration() - AresMoves.GHOST_TRAIL_SECONDS) < 1e-3f
                        && time.remaining() > AresMoves.GHOST_TRAIL_SECONDS - 3f;
            });
            settle(g, 12_000);
            g.check("the summon, and nothing else", ctx -> started(ctx, List.of("SkillB")));
            // cast again while it streams: its time starts over, and it is still the one trail. Given as the
            // summon gives it — one more summon would be seconds more for the same application
            g.server("the trail given again, a while into it", sc -> {
                AbilitySystemComponent system = AbilitySystems.of(sc.player());
                sc.put(TRAIL_BEFORE, trailTime(sc).remaining());
                var trail = AssetPickers.find(
                        ESAssetKinds.EFFECT,
                        ((AresWitherQueenExample.Installed) sc.get(BUILT))
                                .effects()
                                .get(AresWitherQueenExample.GHOST_TRAIL_EFFECT));
                if (system == null || trail == null || !system.applyEffectToSelf(trail)) {
                    throw new IllegalStateException("the trail could not be given again");
                }
            });
            g.checkServer("its time started over, and it is still one", sc -> {
                float before = sc.get(TRAIL_BEFORE);
                float after = trailTime(sc).remaining();
                long trails = trails(sc).size();
                sc.log("the trail had " + before + " s left, " + after + " after; " + trails + " of it");
                return before < AresMoves.GHOST_TRAIL_SECONDS - 1f
                        && after > AresMoves.GHOST_TRAIL_SECONDS - 0.5f
                        && trails == 1;
            });
            g.server("its half minute up: taken off", sc -> {
                AbilitySystemComponent system = AbilitySystems.of(sc.player());
                for (int handle : trails(sc)) {
                    system.removeEffect(handle);
                }
            });
            g.timeoutMs(3_000).waitUntil("and her trail stops on both bones", ctx -> trailsPlaying(ctx) == 0);
            g.server("fed and whole again", sc -> {
                sc.player().getFoodData().setFoodLevel(20);
                sc.player().setHealth(sc.player().getMaxHealth());
            });
        });

        s.group("the big laser strikes what stays in its beam, again and again", g -> {
            startRecording(g);
            g.server("a hardy pig four blocks in front of her", sc -> {
                net.minecraft.server.level.ServerPlayer player = sc.player();
                MovementComponent mover = ESEntityRuntime.drivingMover(player);
                double yaw = Math.toRadians(mover == null ? player.yBodyRot : mover.yaw());
                var pig = net.minecraft.world.entity.EntityType.PIG.create(sc.level());
                if (pig == null) {
                    throw new IllegalStateException("no pig");
                }
                pig.goalSelector.removeAllGoals(goal -> true);
                var maxHealth = pig.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
                if (maxHealth != null) {
                    maxHealth.setBaseValue(60d);
                }
                pig.setHealth(60f);
                pig.moveTo(player.getX() - Math.sin(yaw) * 4, player.getY(), player.getZ() + Math.cos(yaw) * 4, 0f, 0f);
                sc.level().addFreshEntity(pig);
                sc.put(PIG, pig.getId());
                sc.put(PIG_HEALTH, pig.getHealth());
            });
            g.timeoutMs(10_000).waitUntil("the pig reaches this client", ctx -> pig(ctx) != null);
            g.step("hold shift", ctx -> Modifier.CROUCH.hold(true));
            hold(g, "hold the attack", ATTACK);
            g.step("let go of shift", ctx -> Modifier.CROUCH.hold(false));
            watch(g, "the big laser plays past its beam", ctx -> position(ctx, "BigLaser") > 4.3f, 15_000);
            g.server("read what the beam did to it, and take it away", sc -> {
                var entity = sc.level().getEntity(sc.<Integer>get(PIG));
                if (!(entity instanceof net.minecraft.world.entity.LivingEntity pig)) {
                    throw new IllegalStateException("the pig is gone");
                }
                sc.put(PIG_LOST, sc.<Float>get(PIG_HEALTH) - pig.getHealth());
                pig.discard();
            });
            settle(g, 15_000);
            // the window is 2.47 s long and strikes again every fifth of a second: thirteen strikes for one that
            // stays in it all along. Each strike pushes it down the beam, so it may leave by the far end
            // before the window closes — but not before most of them, and never more than the thirteen
            g.check("struck again and again, five times a second, and never faster", ctx -> {
                float lost = ctx.get(PIG_LOST);
                ctx.log("the pig lost " + lost + " = " + lost / AresMoves.BEAM_DAMAGE + " strikes of "
                        + AresMoves.BEAM_DAMAGE);
                return lost >= 9 * AresMoves.BEAM_DAMAGE - 0.01f && lost <= 13 * AresMoves.BEAM_DAMAGE + 0.01f;
            });
            g.check("the big laser, and nothing else", ctx -> started(ctx, List.of("BigLaser")));
        });

        s.server("the world back as it was, and her healed", sc -> {
            worldBack(sc);
            sc.player().setHealth(sc.player().getMaxHealth());
        });
        s.step("stop listening to her client's sound engine", ctx -> NeoForge.EVENT_BUS.unregister(ear));
    }

    /** The difficulty and the mob spawning {@link #struck} changed, as they were. */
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

    /** Right click held until the block is well into its loop, on both sides — past its parry, able to reel. */
    private static void raiseTheBlock(ScenarioBuilder g) {
        g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
        watch(
                g,
                "the block holds",
                ctx -> AresMoves.BLOCK_LOOP.equals(section(ctx, AresWitherQueenExample.BLOCK))
                        && position(ctx, AresWitherQueenExample.BLOCK) > 1.2f);
        g.timeoutMs(5_000).waitUntilServer("on the server too", sc -> {
            MontageInstance block = serverInstance(sc, AresWitherQueenExample.BLOCK);
            return block != null
                    && AresMoves.BLOCK_LOOP.equals(block.currentSection())
                    && !serverHas(sc, AresMoves.PARRY);
        });
    }

    private static void heal(ScenarioBuilder g) {
        g.server("at full health", sc -> sc.player().setHealth(sc.player().getMaxHealth()));
    }

    /**
     * <b>A pig strikes her</b> — {@code amount} of a mob's melee, dealt on the server by a pig standing
     * {@code ahead} blocks in front of her body and {@code right} to its right. Read at once: the health and the
     * stamina she lost, and how fast the pig was sent away from her along the ground, blocks a tick. The pig goes
     * with it.
     */
    private static void strike(ScenarioBuilder g, String label, double right, double ahead, float amount) {
        g.server(label, sc -> {
            net.minecraft.server.level.ServerPlayer player = sc.player();
            MovementComponent mover = ESEntityRuntime.drivingMover(player);
            double yaw = Math.toRadians(mover == null ? player.yBodyRot : mover.yaw());
            // her forward, and her right — facing +Z it is −X
            double fx = -Math.sin(yaw), fz = Math.cos(yaw);
            double rx = -fz, rz = fx;
            var pig = net.minecraft.world.entity.EntityType.PIG.create(sc.level());
            if (pig == null) {
                throw new IllegalStateException("no pig");
            }
            pig.goalSelector.removeAllGoals(goal -> true);
            pig.moveTo(
                    player.getX() + fx * ahead + rx * right,
                    player.getY(),
                    player.getZ() + fz * ahead + rz * right,
                    0f,
                    0f);
            sc.level().addFreshEntity(pig);
            float health = player.getHealth();
            float stamina = stamina(sc);
            player.invulnerableTime = 0;
            EsDamage.apply(player, amount, pig, null, "");
            double dx = pig.getX() - player.getX(), dz = pig.getZ() - player.getZ();
            double length = Math.max(1e-6, Math.hypot(dx, dz));
            var push = pig.getDeltaMovement();
            Struck struck = new Struck(
                    health - player.getHealth(), stamina - stamina(sc), (push.x * dx + push.z * dz) / length);
            sc.put(STRUCK, struck);
            sc.log(label + ": " + struck + ", from " + String.format(java.util.Locale.ROOT, "%.2f, %.2f", dx, dz)
                    + " of her, facing " + String.format(java.util.Locale.ROOT, "%.1f", Math.toDegrees(yaw)));
            pig.discard();
        });
    }

    private static float stamina(ServerContext sc) {
        AbilitySystemComponent system = AbilitySystems.of(sc.player());
        return system == null ? Float.NaN : system.attribute(AttributeSets.STAMINA);
    }

    /** Her tree on this client, or null before it is built. */
    @Nullable
    private static PrefabInstance clientTree(TestContext ctx) {
        return ctx.mc().player == null ? null : ESEntityRuntime.instance(ctx.mc().player, MOUNT);
    }

    /**
     * How full her guard's bar is on her own screen, as its fill's width over its track's; -1 while it is off. Read
     * off the laid-out interface, which is what is drawn.
     */
    private static float guardBarFill(TestContext ctx) {
        PrefabInstance tree = clientTree(ctx);
        ESObject bar = tree == null ? null : tree.root().findByName(AresWitherQueenExample.GUARD_BAR);
        WorldUIComponent ui = bar == null ? null : bar.getComponent(WorldUIComponent.class);
        var widget = ui == null || !ui.isActive() ? null : ui.userWidget();
        if (widget == null) {
            return -1f;
        }
        var track = widget.ui.rootElement;
        var fill = track.selectId(AresWitherQueenExample.GUARD_BAR_FILL)
                .findFirst()
                .orElse(null);
        return fill == null || track.getSizeWidth() <= 0f ? -1f : fill.getSizeWidth() / track.getSizeWidth();
    }

    /**
     * How many streaks of her ghost trail are streaming on this client: the FX its cue spawned, while the cue's loop is
     * on her — 0 once the loop has come off, whatever is still draining in the air.
     */
    private static int trailsPlaying(TestContext ctx) {
        PrefabInstance tree = clientTree(ctx);
        AbilitySystemComponent system = tree == null ? null : AbilitySystems.of(ctx.mc().player);
        if (system == null || GameplayCueManager.runningOn(system.owner()) == 0) {
            return 0;
        }
        int playing = 0;
        for (var streak : FxPlaybacks.ofTag(tree.root(), AresMoves.GHOST_TRAIL_CUE)) {
            if (streak.isAlive()) {
                playing++;
            }
        }
        return playing;
    }

    /** How long her ghost trail has left, and was given for — the server's. */
    private static AbilitySystemComponent.EffectTime trailTime(ServerContext sc) {
        AbilitySystemComponent system = AbilitySystems.of(sc.player());
        return system == null
                ? AbilitySystemComponent.EffectTime.NONE
                : system.longestEffectTime(GameplayTagContainer.parse(AresMoves.GHOST_TRAIL));
    }

    /** The handles of the ghost trail effects on her server copy. */
    private static List<Integer> trails(ServerContext sc) {
        AbilitySystemComponent system = AbilitySystems.of(sc.player());
        String id = EffectDef.idOf(((AresWitherQueenExample.Installed) sc.get(BUILT))
                .effects()
                .get(AresWitherQueenExample.GHOST_TRAIL_EFFECT));
        List<Integer> handles = new ArrayList<>();
        if (system != null) {
            for (var effect : system.effects().list()) {
                if (effect.def().id().equals(id)) {
                    handles.add(effect.handle());
                }
            }
        }
        return handles;
    }

    /** Whether her server copy holds {@code tag} — the server's thread only. */
    private static boolean serverHas(ServerContext sc, String tag) {
        AbilitySystemComponent system = AbilitySystems.of(sc.player());
        return system != null && system.hasTag(GameplayTag.of(tag));
    }

    /**
     * What her guard had to go on as a blow arrived — where it came from off her body's facing, what her
     * server copy held, where her block was — so a blow that landed says which of them let it.
     */
    private static String guardSaw(
            net.minecraft.server.level.ServerPlayer player, net.minecraft.world.damagesource.DamageSource source) {
        AbilitySystemComponent system = AbilitySystems.of(player);
        MovementComponent mover = ESEntityRuntime.drivingMover(player);
        MontageInstance block = serverInstance(player, AresWitherQueenExample.BLOCK);
        var from = EsDamage.sourcePosition(source);
        StringBuilder running = new StringBuilder();
        if (system != null) {
            for (var spec : system.abilities()) {
                if (spec.isActive()) {
                    String id = spec.def().id();
                    running.append(' ').append(id.substring(Math.max(id.lastIndexOf('/'), id.lastIndexOf(':')) + 1));
                }
            }
        }
        return String.format(
                java.util.Locale.ROOT,
                "angle %.1f from %s, body %.1f, mover %.1f, head %.1f, look %.1f, blocking %s, parry %s, block %s,"
                        + " stamina %.1f, running%s",
                EsDamage.angleFrom(source, player),
                from == null ? "nowhere" : from.subtract(player.position()),
                player.yBodyRot,
                mover == null ? Float.NaN : mover.yaw(),
                player.getYHeadRot(),
                player.getYRot(),
                system != null && system.hasTag(GameplayTag.of(AresMoves.BLOCKING)),
                system != null && system.hasTag(GameplayTag.of(AresMoves.PARRY)),
                block == null ? "not playing" : block.currentSection() + " @ " + block.position(),
                system == null ? Float.NaN : system.attribute(AttributeSets.STAMINA),
                running);
    }

    /** Her server copy's playing instance of {@code move}'s montage — the server's thread only. */
    @Nullable
    private static MontageInstance serverInstance(ServerContext sc, String move) {
        return serverInstance(sc.player(), move);
    }

    @Nullable
    private static MontageInstance serverInstance(net.minecraft.server.level.ServerPlayer player, String move) {
        var blueprint = EsUiTest.blueprintOf(player);
        if (blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if ((AresWitherQueenExample.PREFIX + move).equals(instance.montage().name()) && instance.isActive()) {
                return instance;
            }
        }
        return null;
    }

    private static void walkOutOfTheRecovery(ScenarioBuilder s) {
        s.group("moving walks out of a swing's recovery", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            watch(g, "the swing is past its blow and its chain window", ctx -> position(ctx, "Light1") > 1.35f);
            g.step("push forward", ctx -> {
                ctx.put(STOPPED_AT, -1f);
                HeldKeys.forward(ctx.mc().player);
            });
            watch(g, "the swing lets go", ctx -> {
                // any instance, fading or not: the one being let go is the one no longer active
                MontageInstance swing = null;
                var blueprint = blueprint(ctx);
                for (MontageInstance each : blueprint == null
                        ? List.<MontageInstance>of()
                        : blueprint.montages().instances()) {
                    if ((AresWitherQueenExample.PREFIX + "Light1")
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
                return at > 0f && at < 3f;
            });
            g.step("let go", ctx -> release(ctx));
            settle(g);
        });
    }

    /**
     * ⚠️ Vanilla's Sprint set to Toggle: one press of ctrl leaves {@code key.sprint} saying "held" until
     * the next. The rows are chorded on the key itself, so a tap afterwards is still the first attack —
     * chorded on vanilla's mapping, as they were first, it was the dash from then on. Last, because it
     * changes an option; put back at the end.
     */
    private static void toggledSprint(ScenarioBuilder s) {
        s.group("with vanilla's sprint on toggle, one press of ctrl does not make every tap a dash", g -> {
            startRecording(g);
            g.step("sprint on toggle, and pressed once", ctx -> {
                ctx.mc().options.toggleSprint().set(true);
                ctx.mc().options.keySprint.setDown(true);
                ctx.mc().options.keySprint.setDown(false);
            });
            g.check(
                    "so vanilla says it is held",
                    ctx -> ctx.mc().options.keySprint.isDown());
            tap(g, "tap", ATTACK);
            watch(g, "a swing plays", ctx -> position(ctx, "Light1") > 0f || position(ctx, "Dash") > 0f);
            g.step("put sprint back", ctx -> {
                ctx.mc().options.keySprint.setDown(true);
                ctx.mc().options.toggleSprint().set(false);
                ctx.mc().options.keySprint.setDown(false);
            });
            settle(g);
            g.check("the first attack, not the dash", ctx -> started(ctx, List.of("Light1")));
        });
    }

    // ---- the record ----

    /**
     * <b>What one side played, written down on that side's own thread</b> — a montage listener on its
     * player and a tag listener on its ability system, read from the test's thread through structures
     * made for it.
     *
     * <p>⚠️⚠️ The server's copy is only ever walked on the server's thread. This scenario first polled
     * the server's montage list and tag counts from the test's thread every frame, which iterates
     * collections the server is changing that same moment — a ConcurrentModificationException or a torn
     * read, and a flaky red. The hand-over is now also read at the very moment the next move starts,
     * rather than at the last frame the test happened to look.
     */
    static final class Recorder implements MontageListener {
        final String side;

        @Nullable
        private final MovementComponent mover;
        /** Every move's montage, in the order they started. */
        final List<String> starts = new CopyOnWriteArrayList<>();
        /** Where the montage before had got to when each one started — the hand-over. */
        final Map<String, Float> handovers = new ConcurrentHashMap<>();
        /** The section each was in as it finished blending in. */
        final Map<String, String> sections = new ConcurrentHashMap<>();
        /** Her movement mode as each finished blending in — by then the mode it asked for is in. */
        final Map<String, String> modes = new ConcurrentHashMap<>();
        /** Every section a montage went into, crossed or jumped to — {@code Block/hit} — its own loops left out. */
        final List<String> entered = new CopyOnWriteArrayList<>();

        final List<String> log = new CopyOnWriteArrayList<>();
        final AtomicInteger playing = new AtomicInteger();
        volatile boolean acting;
        /** This side's thread only. */
        @Nullable
        private MontageInstance latest;

        private Recorder(String side, @Nullable MovementComponent mover) {
            this.side = side;
            this.mover = mover;
        }

        /** Listens to {@code blueprint}'s montages and {@code system}'s acting tag — call on the thread that owns them. */
        static Recorder on(
                String side,
                AnimationBlueprintComponent blueprint,
                AbilitySystemComponent system,
                @Nullable MovementComponent mover) {
            Recorder recorder = new Recorder(side, mover);
            recorder.playing.set(blueprint.montages().instances().size());
            blueprint.montages().addListener(recorder);
            GameplayTag acting = GameplayTag.of(AresMoves.ACTING);
            recorder.acting = system.hasTag(acting);
            system.addTagListener(acting, EventType.NEW_OR_REMOVED, (tag, now, was) -> recorder.acting = now > 0);
            // when the committed part of a move let go, against the playhead — what a queued move waits on
            system.addTagListener(GameplayTag.of(AresMoves.COMMITTED), EventType.NEW_OR_REMOVED, (tag, now, was) -> {
                MontageInstance at = recorder.latest;
                recorder.log.add("committed " + (now > 0 ? "held" : "let go")
                        + (at == null ? "" : " in " + move(at) + " at " + String.format("%.3f", at.position())));
            });
            if (mover != null) {
                // in the same list as the starts, so a mode that changes mid-chain says where
                mover.addMovementModeChangedListener((changed, previous, next) -> {
                    MontageInstance at = recorder.latest;
                    recorder.log.add("mode " + previous + " -> " + next
                            + (at == null ? "" : " in " + move(at) + " at " + String.format("%.3f", at.position())));
                });
            }
            return recorder;
        }

        void clear() {
            starts.clear();
            handovers.clear();
            sections.clear();
            modes.clear();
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
            // the key says who started it: this side's own play, or (0) a record of the authority's played here
            log.add(move + (handing ? " from " + move(before) + " at " + String.format("%.3f", before.position()) : "")
                    + " key " + instance.predictionKey());
            latest = instance;
        }

        @Override
        public void onMontageBlendedIn(MontageInstance instance) {
            String move = move(instance);
            if (move == null) {
                return;
            }
            sections.put(move, instance.currentSection());
            if (mover != null) {
                modes.put(move, mover.modeId());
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
            return name.startsWith(AresWitherQueenExample.PREFIX)
                    ? name.substring(AresWitherQueenExample.PREFIX.length())
                    : null;
        }
    }

    private static void startRecording(ScenarioBuilder g) {
        g.step("start recording", ctx -> {
            ctx.<Recorder>get(CLIENT).clear();
            ctx.<Recorder>get(SERVER).clear();
            ctx.put(LONGEST_FRAME, 0f);
        });
    }

    /** The longest frame the group watched, seconds. */
    private static final String LONGEST_FRAME = "es.ares.longest_frame";

    /** The frame just drawn, by the client's own clock — one frame, not the gap between two polls. */
    private static void timeFrame(TestContext ctx) {
        Float longest = ctx.get(LONGEST_FRAME);
        if (longest != null) {
            float frame = ctx.mc().getTimer().getRealtimeDeltaTicks() / 20f;
            ctx.put(LONGEST_FRAME, Math.max(longest, frame));
        }
    }

    /**
     * ⚠️ How much later than its frame a hand-over may read and still be the frame's: a playhead moves a whole frame
     * at a time, so the frame that crosses a window's end can land anywhere up to a frame past it. A frame of the
     * group that stalled (0.16 s under four shards at once, 2026-10-02: Light1's committed part let go at 1.209 for a
     * window ending at 1.05) is a frame the hand-over may land at the end of.
     */
    private static float lateBy(TestContext ctx) {
        Float longest = ctx.get(LONGEST_FRAME);
        return 0.15f + (longest == null ? 0f : longest);
    }

    private static List<Recorder> sides(TestContext ctx) {
        return List.of(ctx.get(CLIENT), ctx.get(SERVER));
    }

    private static final List<String> TRACED = List.of(
            AresMoves.ACTING,
            AresMoves.COMMITTED,
            AresMoves.REACTION_WAITING,
            AresMoves.FLYING,
            AresMoves.BLOCKING,
            AresMoves.PARRY);

    /**
     * One line per change in what the client holds and runs — the tags the table is made of, the moves
     * running, the montages playing — so a chain that stops says where it stopped. The client only: it
     * is read on this thread.
     */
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
                        .append(tag.substring("state.ares.".length()))
                        .append('=')
                        .append(count);
            }
        }
        state.append(" | running");
        for (var spec : system.abilities()) {
            if (spec.isActive()) {
                String id = spec.def().id();
                state.append(' ').append(id.substring(Math.max(id.lastIndexOf('/'), id.lastIndexOf(':')) + 1));
                var combo = system.goingCombo(spec);
                if (combo != null) {
                    state.append('[')
                            .append(combo.move() == null ? "-" : combo.move().name())
                            .append(
                                    combo.pendingMove() == null
                                            ? ""
                                            : "→" + combo.pendingMove().name())
                            .append(']');
                }
            }
        }
        state.append(" | playing");
        StringBuilder positions = new StringBuilder();
        for (MontageInstance instance : blueprint.montages().instances()) {
            state.append(' ').append(instance.montage().name()).append(instance.isActive() ? "" : "(out)");
            positions.append(' ').append(String.format("%.2f", instance.position()));
        }
        String key = "es.ares.trace";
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
            timeFrame(ctx);
            return until.test(ctx);
        });
    }

    private static void settle(ScenarioBuilder g) {
        settle(g, 12_000);
    }

    /**
     * Everything played out, nothing held, no move running — on <b>both</b> sides, so the next group
     * starts from rest. ⚠️ The server's copy trails the client's, and a montage still fading out there
     * was counted as the next group's first move.
     */
    private static void settle(ScenarioBuilder g, int timeoutMs) {
        g.step("let go of every key", ctx -> release(ctx));
        watch(
                g,
                "and she is at rest",
                ctx -> nothingPlaying(ctx)
                        && !hasTag(ctx, AresMoves.ACTING)
                        && ctx.<Recorder>get(SERVER).atRest(),
                timeoutMs);
    }

    /** Whether {@code move} has started on this client since recording began. */
    private static boolean started(TestContext ctx, String move) {
        return ctx.<Recorder>get(CLIENT).starts.contains(move);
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
    private static boolean handedOver(TestContext ctx, String move, float frame) {
        float late = lateBy(ctx);
        return handovers(
                ctx,
                move,
                (side, at) -> at >= frame - 0.02f && at <= frame + late,
                "at " + frame + " (up to " + String.format("%.3f", late) + " after, the longest frame included)");
    }

    /**
     * Whether the move before {@code move} had reached at least {@code frame}, on both sides, when it took over.
     *
     * <p>⚠️ With the same reading's slack as {@link #handedOver}: the client's position is read on the frame the next
     * move starts, and came back 5.5992 for a window that ends at 5.6 — one run in four red for eight tenths of a
     * millisecond. What this tells apart is a move that waited from one that cut in seconds early.
     */
    private static boolean waitedFor(TestContext ctx, String move, float frame) {
        return handovers(ctx, move, (side, at) -> at >= frame - 0.02f, "no earlier than " + frame);
    }

    /** Whether {@code move} cut the move before it short of {@code frame}, on both sides. */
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
                // what that side played, in order, with who started each — a hand-over is two sides' clocks
                ctx.log(side.side + " played " + side.log);
            }
            ok &= fine;
        }
        return ok;
    }

    /** Every one of {@code moves} that flies was in flying as it finished blending in, on both sides. */
    private static boolean flew(TestContext ctx, List<String> moves) {
        boolean ok = true;
        for (Recorder side : sides(ctx)) {
            for (String move : moves) {
                boolean flies = AresMoves.MOVES.stream().anyMatch(m -> m.name().equals(move) && m.flies());
                String mode = side.modes.get(move);
                if (flies && !MovementModes.FLYING.equals(mode)) {
                    ctx.log(side.side + ": " + move + " came in " + mode + ", not flying");
                    ok = false;
                }
            }
        }
        return ok;
    }

    /** Walking on both sides — the last flier out landed her. Read at rest, so the server has no writer. */
    private static boolean onFoot(TestContext ctx) {
        MovementComponent client = EsUiTest.playerMover(ctx);
        Entity player = serverPlayer(ctx);
        MovementComponent server = player == null ? null : ESEntityRuntime.drivingMover(player);
        String clientMode = client == null ? null : client.modeId();
        String serverMode = server == null ? null : server.modeId();
        ctx.log("client " + clientMode + ", server " + serverMode);
        return MovementModes.WALKING.equals(clientMode) && MovementModes.WALKING.equals(serverMode);
    }

    /** Whether {@code move} was in {@code section} as it came in, on both sides. */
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

    /**
     * Down for one frame and up. ⚠️ Counted in frames, not slept for: the triggers time a press in real
     * frame time, and a settle of 100 ms that spans a slow frame or two under load had become a hold
     * of more than {@value AresWitherQueenInput#HOLD_SECONDS} s — a hold event, and the wrong move.
     */
    private static void tap(ScenarioBuilder g, String label, KeySpec key) {
        pressFor(g, label, key, 0);
    }

    private static void hold(ScenarioBuilder g, String label, KeySpec key) {
        pressFor(g, label, key, HOLD_MS);
    }

    /**
     * Pressed the frame {@code when} first holds — inside that wait, not a step later, for a press timed against a play
     * — then let go as {@link #tap}.
     */
    private static void tapWhen(ScenarioBuilder g, String label, KeySpec key, Predicate<TestContext> when) {
        g.timeoutMs(10_000).waitUntil(label, ctx -> {
            trace(ctx);
            timeFrame(ctx);
            if (!when.test(ctx)) {
                return false;
            }
            ClientKeys.hold(key, 1f);
            ctx.put(PRESSED_FRAMES, 0);
            return true;
        });
        g.timeoutMs(10_000).waitUntil(label + " :held", ctx -> {
            trace(ctx);
            int frames = ctx.<Integer>get(PRESSED_FRAMES) + 1;
            ctx.put(PRESSED_FRAMES, frames);
            return frames >= 2;
        });
        g.step(label + " :let go", ctx -> ClientKeys.hold(key, 0f));
    }

    /** Pressed, watched every frame until {@code ms} have passed and at least one frame has, released. */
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
    }

    // ---- reading her ----

    private static AresWitherQueenExample.Installed built(TestContext ctx) {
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

    @Nullable
    private static Entity serverPlayer(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        var player = ctx.mc().player;
        return server == null || player == null ? null : server.getPlayerList().getPlayer(player.getUUID());
    }

    /** How many ticks her server level has run since the game time a server step put under {@code key}. */
    private static long serverTicksSince(TestContext ctx, String key) {
        Entity player = serverPlayer(ctx);
        Long from = ctx.get(key);
        return player == null || from == null ? 0L : player.level().getGameTime() - from;
    }

    private static boolean hasTag(TestContext ctx, String tag) {
        AbilitySystemComponent system = clientSystem(ctx);
        return system != null && system.hasTag(GameplayTag.of(tag));
    }

    /** Whether a combo on her client has {@code move} waiting for its cancel point. */
    private static boolean waiting(TestContext ctx, String move) {
        AbilitySystemComponent system = clientSystem(ctx);
        if (system == null) {
            return false;
        }
        for (var spec : system.abilities()) {
            var combo = system.goingCombo(spec);
            if (combo != null
                    && combo.pendingMove() != null
                    && move.equals(combo.pendingMove().name())) {
                return true;
            }
        }
        return false;
    }

    /** Whether the press waiting for a window on her client starts the ability carrying {@code abilityTag}. */
    private static boolean waitsForAWindow(TestContext ctx, String abilityTag) {
        AbilitySystemComponent system = clientSystem(ctx);
        if (system == null || !system.hasBufferedStart()) {
            return false;
        }
        var spec = system.ability(system.bufferedStartHandle());
        return spec != null && spec.def().settings().assetTags().hasTagExact(GameplayTag.of(abilityTag));
    }

    @Nullable
    private static MontageInstance instance(TestContext ctx, String move) {
        var blueprint = blueprint(ctx);
        if (blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if ((AresWitherQueenExample.PREFIX + move).equals(instance.montage().name()) && instance.isActive()) {
                return instance;
            }
        }
        return null;
    }

    /** How far into its montage {@code move} is, or −1 while it is not playing. */
    private static float position(TestContext ctx, String move) {
        MontageInstance instance = instance(ctx, move);
        return instance == null ? -1f : instance.position();
    }

    /** The same on the server's copy of her, which plays a tick or two behind the client's. */
    private static float serverPosition(TestContext ctx, String move) {
        var blueprint = EsUiTest.blueprintOf(serverPlayer(ctx));
        if (blueprint != null) {
            for (MontageInstance instance : blueprint.montages().instances()) {
                if ((AresWitherQueenExample.PREFIX + move)
                                .equals(instance.montage().name())
                        && instance.isActive()) {
                    return instance.position();
                }
            }
        }
        return -1f;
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

    private static boolean standing(TestContext ctx) {
        String state = activeState(ctx);
        return AresWitherQueenExample.IDLE.equals(state) || AresWitherQueenExample.IDLE_SPECIAL.equals(state);
    }

    /** Notes the state the machine is in, if it changed, and whether it is {@code wanted}. */
    private static boolean reached(TestContext ctx, String wanted) {
        String state = activeState(ctx);
        List<String> states = states(ctx);
        if (!state.isEmpty() && (states.isEmpty() || !states.getLast().equals(state))) {
            states.add(state);
        }
        return wanted.equals(state);
    }

    private static List<String> states(TestContext ctx) {
        List<String> states = ctx.get(STATES);
        return states;
    }

    /**
     * The states seen, from the first that was not standing — the machine can still be in the idle on
     * the frame a key goes down, and that frame says nothing about what the key started.
     */
    private static List<String> moving(TestContext ctx) {
        List<String> states = states(ctx);
        int first = 0;
        while (first < states.size()
                && (AresWitherQueenExample.IDLE.equals(states.get(first))
                        || AresWitherQueenExample.IDLE_SPECIAL.equals(states.get(first)))) {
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

    // ---- the montages as built ----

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
