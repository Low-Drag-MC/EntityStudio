package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayAnimAndWaitTask;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>A clip played as a montage</b> — doc 33 §37.9 (37a3): the montage a library makes of a clip, the ability system
 * playing one ({@code PlaySlotAnimationAsDynamicMontage}), every other copy making the same montage of its own clip, the
 * client's requests naming it by the clip, and Play Anim And Wait on top — each against Unreal 5.8's
 * {@code AbilitySystemComponent_Abilities.cpp}, {@code AnimMontage.cpp} and {@code AbilityTask_PlayAnimAndWait.cpp}.
 *
 * <p>On ability systems in trees of their own, an animation blueprint beside each: no entity, no world, and the
 * montages advanced by hand.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilityPlayAnimGameTest {

    private static final float EPS = 1e-4f;
    private static final float STEP = 0.05f;
    private static final String SLOT = MontageSlotTrack.DEFAULT_SLOT;

    /** A second. */
    private static final String SWING = "estest:anim_swing";
    /** Half a second. */
    private static final String KICK = "estest:anim_kick";
    /** A montage asset in the default group: it cuts a clip played as a montage off. */
    private static final String SWAP = "estest:anim_swap";
    /** A montage asset in a group of its own: it plays beside one. */
    private static final String UPPER = "estest:anim_upper";

    // ⚠️ one instance each, as a library hands back the same one until it changes: a montage made of a clip is made
    // once per instance of the clip
    private static final Clip SWING_CLIP = constX(SWING, "spine", 1f, 1f, false);
    private static final Clip KICK_CLIP = constX(KICK, "spine", 2f, 0.5f, false);
    private static final Montage SWAP_MONTAGE = montage("swap", Montage.DEFAULT_GROUP);
    private static final Montage UPPER_MONTAGE = montage("upper", "upper");

    private static final ESAssets LIBRARY = library();

    private AbilityPlayAnimGameTest() {}

    /** What a test graph calls to write down what reached it. Read and cleared by one test at a time. */
    public static final class Probes {
        static final List<String> seen = new ArrayList<>();

        private Probes() {}

        /** Writes down {@code label}. */
        @ScriptCallable
        public static void see(String label) {
            seen.add(label);
        }
    }

    // ---- fixtures ----

    private static Montage montage(String name, String group) {
        return new Montage(
                name,
                group,
                List.of(new MontageSlotTrack(SLOT, List.of(new MontageSegment(SWING, 0f, 1f)))),
                Montage.defaultSections(),
                ESGameTestHelpers.noBlend(),
                new MontageBlend(0.2f, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0]);
    }

    /** A library of the two clips and the two montages — a side's own. */
    private static ESAssets library() {
        return clipLibrary(
                ref -> switch (ref) {
                    case SWING -> SWING_CLIP;
                    case KICK -> KICK_CLIP;
                    default -> null;
                },
                ref -> null,
                ref -> switch (ref) {
                    case SWAP -> SWAP_MONTAGE;
                    case UPPER -> UPPER_MONTAGE;
                    default -> null;
                });
    }

    /** {@code system} in a tree of its own over {@code library}, with an animation blueprint beside it. */
    private static <T extends AbilitySystemComponent> T body(T system, ESAssets library) {
        ESObject root = new ESObject();
        root.addComponent(system);
        root.addComponent(new AnimationBlueprintComponent());
        PrefabInstance.in(library).editor(true).adopt(root);
        return system;
    }

    private static AbilitySystemComponent server() {
        return body(new AbilitySystemComponent(), LIBRARY);
    }

    /** A copy nobody here steers — a watcher: Unreal's simulated proxy. */
    private static final class Watching extends AbilityCopies.Copy {
        Watching() {
            super(false);
        }

        @Override
        public boolean isLocallyControlled() {
            return false;
        }
    }

    private static AnimationBlueprintComponent blueprint(AbilitySystemComponent system) {
        return system.owner().getComponent(AnimationBlueprintComponent.class);
    }

    private static MontagePlayer montages(AbilitySystemComponent system) {
        return blueprint(system).montages();
    }

    /** {@code seconds} of the montages' own time, a tick at a time. */
    private static void advance(AbilitySystemComponent system, float seconds) {
        for (float done = 0f; done < seconds - EPS; done += STEP) {
            montages(system).advance(STEP);
        }
    }

    /** What the server's blueprint sends every client of the body, read by {@code to}'s. */
    private static void sendBlueprint(AbilitySystemComponent from, AbilitySystemComponent to) {
        var schema = blueprint(from).stateSchema();
        ESStateBytes bytes = new ESStateBytes();
        schema.write(blueprint(from), schema.netMask(), bytes);
        schema.read(blueprint(to), schema.netMask(), ESStateBytes.reading(bytes.toByteArray()));
    }

    /** An ability that runs until something ends it — what the tests play for, from outside. */
    private static AbilityDef idle(String name) {
        return GameplayAbilities.define("estest:anim_" + name, AbilitySettings.NONE, () -> run -> {});
    }

    private static AbilityActivation start(AbilitySystemComponent system, AbilityDef ability) {
        int handle = system.grantAbility(ability, 1);
        if (!system.tryActivateAbility(handle)) {
            throw new IllegalStateException(ability.id() + " did not start");
        }
        return system.activation(handle);
    }

    /** Play Anim And Wait begun on {@code run} as an ability's graph begins it, writing down what it says. */
    private static PlayAnimAndWaitTask playAnimAndWait(
            AbilityActivation run,
            String name,
            String clip,
            String slot,
            float blendIn,
            float blendOut,
            boolean stopWhenAbilityEnds,
            float playCount,
            List<String> heard) {
        return playAnimAndWait(run, name, clip, slot, blendIn, blendOut, 1f, 0f, stopWhenAbilityEnds, playCount, heard);
    }

    private static PlayAnimAndWaitTask playAnimAndWait(
            AbilityActivation run,
            String name,
            String clip,
            String slot,
            float blendIn,
            float blendOut,
            float rate,
            float startTime,
            boolean stopWhenAbilityEnds,
            float playCount,
            List<String> heard) {
        PlayAnimAndWaitTask task = PlayAnimAndWaitTask.playAnimAndWait(
                run, name, clip, slot, blendIn, blendOut, rate, startTime, stopWhenAbilityEnds, playCount);
        task.onBlendIn.add(nothing -> heard.add("blendIn"));
        task.onBlendOut.add(nothing -> heard.add("blendOut"));
        task.onCompleted.add(nothing -> heard.add("completed"));
        task.onInterrupted.add(nothing -> heard.add("interrupted"));
        task.onCancelled.add(nothing -> heard.add("cancelled"));
        run.beginTask(task);
        return task;
    }

    // ---- the montage a library makes of a clip ----

    /**
     * ⭐⭐ <b>A library makes the montage a clip played as one names, once</b> — the same one asked again, made again only
     * once the clip has changed, and another side's library makes its own; nothing of a clip it has not got, of a
     * reference that is no recipe, or of a recipe spelled as nobody writes one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLibraryMakesTheMontageAClipPlayedAsOneNamesOnce(GameTestHelper helper) {
        DynamicMontage recipe = new DynamicMontage(SWING, SLOT, 0.1f, 0.2f, 1.5f);
        Montage made = LIBRARY.get(ESAssetKinds.MONTAGE, recipe.ref());
        assertTrue(
                helper,
                "⭐ made of the clip: one and a half seconds on its slot",
                made != null
                        && Math.abs(made.length() - 1.5f) < EPS
                        && made.slotTrack(0).slot().equals(SLOT));
        assertTrue(helper, "⭐ the same one asked again", LIBRARY.get(ESAssetKinds.MONTAGE, recipe.ref()) == made);
        Montage theirs = library().get(ESAssetKinds.MONTAGE, recipe.ref());
        assertTrue(
                helper,
                "⭐ another side's library makes its own of its own clip",
                theirs != null
                        && theirs != made
                        && theirs.name().equals(made.name())
                        && Math.abs(theirs.length() - made.length()) < EPS);

        Clip[] current = {SWING_CLIP};
        ESAssets changing = clipLibrary(ref -> SWING.equals(ref) ? current[0] : null, ref -> null, ref -> null);
        Montage before = changing.get(ESAssetKinds.MONTAGE, recipe.ref());
        current[0] = constX(SWING, "spine", 1f, 2f, false);
        Montage after = changing.get(ESAssetKinds.MONTAGE, recipe.ref());
        assertTrue(
                helper,
                "⭐ the clip changed: made again of it",
                before != null && after != null && after != before && Math.abs(after.length() - 3f) < EPS);

        assertTrue(
                helper,
                "no such clip, no montage",
                LIBRARY.get(ESAssetKinds.MONTAGE, new DynamicMontage("estest:anim_nowhere", SLOT, 0f, 0f, 1f).ref())
                        == null);
        assertTrue(
                helper,
                "a recipe nothing can be made of, none",
                LIBRARY.get(ESAssetKinds.MONTAGE, new DynamicMontage(SWING, "", 0f, 0f, 1f).ref()) == null);
        assertTrue(helper, "a clip's own reference names no montage", LIBRARY.get(ESAssetKinds.MONTAGE, SWING) == null);
        assertTrue(helper, "a montage asset is still one", LIBRARY.get(ESAssetKinds.MONTAGE, SWAP) == SWAP_MONTAGE);
        assertTrue(
                helper,
                "and a recipe spelled another way names nothing",
                LIBRARY.get(ESAssetKinds.MONTAGE, recipe.ref().replace(";0.1;", ";0.10;")) == null);
        helper.succeed();
    }

    // ---- the ability system playing one ----

    /**
     * ⭐⭐ <b>An ability plays a clip as the body's current montage</b> — Unreal's {@code PlaySlotAnimationAsDynamicMontage}
     * and its {@code _WithFractionalLoops} ({@code AbilitySystemComponent_Abilities.cpp:3741-3770}): the montage's
     * reference back, the ability the one animating, as fast and from where it was told, a fraction of a play included;
     * in the default group, so a montage of the default group cuts it off and one of its own plays beside it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityPlaysAClipAsTheBodysCurrentMontage(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("current"));
        String ref = system.playSlotAnimationAsDynamicMontage(run, SWING, SLOT, 0.1f, 0.2f, 1f, 0f);
        assertEq(helper, "⭐ the montage's reference back", new DynamicMontage(SWING, SLOT, 0.1f, 0.2f, 1f).ref(), ref);
        assertEq(helper, "the current montage", ref, system.getCurrentMontage());
        assertTrue(helper, "⭐ its ability the one animating", system.getAnimatingAbility() == run);
        assertEq(helper, "and the ability's own current montage", ref, run.getCurrentMontage());
        MontageInstance swing = run.currentMontagePlay();
        assertTrue(
                helper,
                "⭐ the montage the library makes of the clip",
                swing != null && swing.montage() == LIBRARY.get(ESAssetKinds.MONTAGE, ref));

        String kickRef =
                system.playSlotAnimationAsDynamicMontageWithFractionalLoops(run, KICK, SLOT, 0f, 0f, 2f, 0.3f, 2.5f);
        MontageInstance kick = run.currentMontagePlay();
        assertTrue(
                helper,
                "it plays",
                kickRef != null && kick != null && system.getCurrentMontage().equals(kickRef));
        assertEq(
                helper,
                "⭐ two and a half plays of a half-second clip",
                1.25f,
                kick.montage().length(),
                EPS);
        assertEq(helper, "from where it was told", 0.3f, kick.position(), EPS);
        assertEq(helper, "as fast as it was told", 2f, kick.playRate(), EPS);
        assertTrue(helper, "⭐ the first cut off: one montage at a time in the default group", swing.isStopped());

        system.playMontage(run, UPPER, 1f, "", 0f);
        assertTrue(helper, "a montage of a group of its own plays beside it", kick.isActive());
        montages(system).play(SWAP_MONTAGE, SWAP, 1f, 0f, true);
        assertTrue(helper, "⭐ one of the default group cuts it off", kick.isStopped());

        String again = system.playSlotAnimationAsDynamicMontage(run, SWING, SLOT, 0.1f, 0.2f, 1f, 0f);
        system.stopMontageIfCurrent(again, 0f);
        assertTrue(
                helper,
                "Stop Montage If Current names it by its reference",
                run.currentMontagePlay() != null && run.currentMontagePlay().isStopped());
        helper.succeed();
    }

    /**
     * ⭐ <b>What no montage can be made of plays nothing, and says why</b> — Unreal makes none without a slot named, for a
     * play count of 0 or less, or of no animation ({@code AnimMontage.cpp:3169-3172, 3222-3235}); and none of a clip this
     * side has not got. The current montage and the ability animating are left as they were.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatNoMontageCanBeMadeOfPlaysNothingAndSaysWhy(GameTestHelper helper) {
        WarnOnce.forget();
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("nothing"));
        assertTrue(
                helper,
                "⭐ no slot: nothing",
                system.playSlotAnimationAsDynamicMontage(run, SWING, "", 0f, 0f, 1f, 0f) == null);
        assertTrue(
                helper,
                "said",
                WarnOnce.said("dynamic-montage-invalid:Play Slot Animation As Dynamic Montage:"
                        + new DynamicMontage(SWING, "", 0f, 0f, 1f).ref()));
        assertTrue(
                helper,
                "no times: nothing",
                system.playSlotAnimationAsDynamicMontageWithFractionalLoops(run, SWING, SLOT, 0f, 0f, 1f, 0f, 0f)
                        == null);
        assertTrue(
                helper,
                "⭐ said why, rather than that the clip is missing",
                WarnOnce.said("dynamic-montage-invalid:Play Slot Animation As Dynamic Montage:"
                        + new DynamicMontage(SWING, SLOT, 0f, 0f, 0f).ref()));
        assertTrue(
                helper,
                "no clip: nothing",
                system.playSlotAnimationAsDynamicMontage(run, "", SLOT, 0f, 0f, 1f, 0f) == null);
        String nowhere = new DynamicMontage("estest:anim_nowhere", SLOT, 0f, 0f, 1f).ref();
        assertTrue(
                helper,
                "⭐ a clip this side has not got: nothing",
                system.playSlotAnimationAsDynamicMontage(run, "estest:anim_nowhere", SLOT, 0f, 0f, 1f, 0f) == null);
        assertTrue(helper, "said so in its own words", WarnOnce.said("play-montage-clip-missing:" + nowhere));
        assertEq(helper, "nothing current", "", system.getCurrentMontage());
        assertTrue(helper, "nobody animating", system.getAnimatingAbility() == null);
        helper.succeed();
    }

    // ---- another copy ----

    /**
     * ⭐⭐⭐ <b>Every copy that watches the body makes the same montage of its own clip</b> — what Unreal sends of a dynamic
     * montage is what to make it of ({@code GameplayAbilityRepAnimMontage.h:27-53}), and a simulated proxy makes it
     * ({@code AbilitySystemComponent_Abilities.cpp:3343-3361}): here the blueprint's records name it by its reference,
     * and the watcher's library makes it. Its ability system answers for it as the current montage.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyCopyThatWatchesTheBodyMakesTheSameMontageOfItsOwnClip(GameTestHelper helper) {
        AbilitySystemComponent server = server();
        AbilityActivation run = start(server, idle("watched"));
        String ref =
                server.playSlotAnimationAsDynamicMontageWithFractionalLoops(run, SWING, SLOT, 0f, 0.2f, 1f, 0f, 1.5f);
        advance(server, 0.2f);

        ESAssets theirs = library();
        Watching watcher = body(new Watching(), theirs);
        tell(server, watcher);
        sendBlueprint(server, watcher);
        MontageInstance there = null;
        for (MontageInstance instance : montages(watcher).instances()) {
            if (instance.assetRef().equals(ref)) {
                there = instance;
            }
        }
        assertTrue(helper, "⭐ it plays there", there != null && there.isActive());
        assertTrue(
                helper,
                "⭐ made by that side's library, of its own clip",
                there.montage() == theirs.get(ESAssetKinds.MONTAGE, ref)
                        && there.montage() != run.currentMontagePlay().montage());
        assertEq(helper, "the same montage", 1.5f, there.montage().length(), EPS);
        assertEq(helper, "where the server's is", 0.2f, there.position(), 0.051f);
        assertEq(
                helper, "⭐ its ability system answers for it as the current montage", ref, watcher.getCurrentMontage());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A client's request names a clip played as a montage by the clip</b> — Unreal sends a dynamic montage's first
     * animation ({@code AbilitySystemComponent_Abilities.cpp:3570, 3592, 3628}) and the server compares that
     * ({@code :3644-3645}): another recipe of the same clip, or the clip itself, names the current one; another clip, or a
     * montage asset, does not. The client asks with what it plays.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientsRequestNamesAClipPlayedAsAMontageByTheClip(GameTestHelper helper) {
        AbilitySystemComponent server = server();
        AbilityActivation run = start(server, idle("served"));
        server.playSlotAnimationAsDynamicMontage(run, SWING, SLOT, 0f, 0f, 1f, 0f);
        MontageInstance swing = run.currentMontagePlay();
        server.serverCurrentMontageSetPlayRate(
                new DynamicMontage(SWING, SLOT, 0.3f, 0.3f, 2f).ref(),
                0.5f,
                PredictionKey.createNewPredictionKey(false));
        assertEq(helper, "⭐ another recipe of the same clip names it", 0.5f, swing.playRate(), EPS);
        server.serverCurrentMontageSetPlayRate(SWING, 0.75f, PredictionKey.createNewPredictionKey(false));
        assertEq(helper, "⭐ and so does the clip itself", 0.75f, swing.playRate(), EPS);
        server.serverCurrentMontageSetPlayRate(
                new DynamicMontage(KICK, SLOT, 0f, 0f, 1f).ref(), 3f, PredictionKey.createNewPredictionKey(false));
        server.serverCurrentMontageSetPlayRate(SWAP, 3f, PredictionKey.createNewPredictionKey(false));
        assertEq(helper, "another clip's does not, nor a montage asset's", 0.75f, swing.playRate(), EPS);
        advance(server, 0.4f);
        server.serverCurrentMontageJumpToSectionName(
                new DynamicMontage(SWING, "Other", 0f, 0f, 1f).ref(), Montage.DEFAULT_SECTION);
        assertEq(helper, "⭐ the jump too: back to its one section's start", 0f, swing.position(), EPS);
        server.serverCurrentMontageSetNextSectionName(
                new DynamicMontage(SWING, SLOT, 0f, 0f, 3f).ref(),
                swing.position(),
                Montage.DEFAULT_SECTION,
                Montage.DEFAULT_SECTION,
                PredictionKey.createNewPredictionKey(false));
        assertEq(
                helper, "⭐ and the relink: its one section now plays again after itself", 0, swing.nextSectionIndex(0));

        AbilityDef plays = GameplayAbilities.define(
                "estest:anim_owner_plays",
                AbilitySettings.NONE,
                () -> owned -> owned.system().playSlotAnimationAsDynamicMontage(owned, SWING, SLOT, 0f, 0f, 1f, 0f));
        int handle = server.grantAbility(plays, 1);
        AbilityCopies.Telling owner = body(new AbilityCopies.Telling(), library());
        tell(server, owner);
        assertTrue(helper, "it starts here, predicted", owner.tryActivateAbility(handle));
        owner.told.clear();
        owner.currentMontageSetPlayRate(2f);
        assertTrue(
                helper,
                "⭐ the client asks with the montage it plays: " + owner.told,
                owner.told.size() == 1
                        && owner.told
                                .getFirst()
                                .startsWith("rate " + new DynamicMontage(SWING, SLOT, 0f, 0f, 1f).ref() + " "));
        helper.succeed();
    }

    // ---- Play Anim And Wait ----

    /**
     * ⭐⭐⭐ <b>Play Anim And Wait says its montage blended in, began blending out and played to its end</b> — Unreal's
     * {@code OnMontageBlendedIn}, {@code OnMontageBlendingOut} and {@code OnMontageEnded}
     * ({@code AbilityTask_PlayAnimAndWait.cpp:13-82}): the ability let go of as the one animating as it blends out, the
     * task waiting on for the end, then gone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void playAnimAndWaitSaysItsMontageBlendedInBlendedOutAndEnded(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("completes"));
        List<String> heard = new ArrayList<>();
        PlayAnimAndWaitTask task = playAnimAndWait(run, "anim", SWING, SLOT, 0.1f, 0.2f, true, 1f, heard);
        assertEq(
                helper,
                "⭐ playing as the current montage",
                new DynamicMontage(SWING, SLOT, 0.1f, 0.2f, 1f).ref(),
                system.getCurrentMontage());
        assertTrue(helper, "its ability the one animating", system.getAnimatingAbility() == run);
        advance(system, 0.15f);
        assertEq(helper, "⭐ blended in", List.of("blendIn"), heard);
        advance(system, 0.7f);
        assertEq(helper, "⭐ began blending out as it neared its end", List.of("blendIn", "blendOut"), heard);
        assertTrue(helper, "⭐ and let go of its ability as the one animating", system.getAnimatingAbility() == null);
        assertTrue(helper, "the task waiting on for the end", run.hasTask(task));
        advance(system, 0.3f);
        assertEq(helper, "⭐ played to its end", List.of("blendIn", "blendOut", "completed"), heard);
        assertTrue(helper, "and the task gone", !run.hasTask(task));
        helper.succeed();
    }

    /** ⭐ <b>It plays as fast and from where it is told</b> — the factory's rate and start time, Unreal's {@code :126}. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void playAnimAndWaitPlaysAsFastAndFromWhereItIsTold(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("rate"));
        playAnimAndWait(run, "anim", SWING, SLOT, 0f, 0.2f, 2f, 0.3f, true, 1f, new ArrayList<>());
        MontageInstance play = run.currentMontagePlay();
        assertTrue(helper, "it plays", play != null);
        assertEq(helper, "⭐ as fast as it was told", 2f, play.playRate(), EPS);
        assertEq(helper, "⭐ from where it was told", 0.3f, play.position(), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>It hears its own play and no other</b> — Unreal binds its delegates to the montage it made
     * ({@code :138-145}): another montage beside it blending out and ending is not this one's, nor lets the ability go.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void playAnimAndWaitHearsItsOwnPlayAndNoOther(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("own_play"));
        int beside = montages(system).play(UPPER_MONTAGE, UPPER, 1f, 0f, true);
        advance(system, 0.5f);
        List<String> heard = new ArrayList<>();
        PlayAnimAndWaitTask task = playAnimAndWait(run, "anim", SWING, SLOT, 0.1f, 0.2f, true, 1f, heard);
        advance(system, 0.6f);
        MontageInstance other = montages(system).instance(beside);
        assertTrue(helper, "the montage beside it has ended", other == null || !other.isActive());
        assertEq(helper, "⭐ only its own blend-in heard", List.of("blendIn"), heard);
        assertTrue(
                helper,
                "⭐ still waiting, its ability still the one animating",
                run.hasTask(task) && system.getAnimatingAbility() == run);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Its blend-out lets the ability go only while its montage is the ability's current one</b> — Unreal's
     * {@code Ability->GetCurrentMontage() == Montage} ({@code :15}): once the ability has played another after it, that
     * one keeps the ability animating.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itsBlendOutLetsGoOfTheAbilityOnlyWhileItsMontageIsTheAbilitys(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("keeps"));
        List<String> heard = new ArrayList<>();
        playAnimAndWait(run, "anim", SWING, SLOT, 0f, 0.2f, true, 1f, heard);
        advance(system, 0.2f);
        system.playMontage(run, UPPER, 1f, "", 0f);
        MontageInstance upper = run.currentMontagePlay();
        advance(system, 0.7f);
        assertTrue(helper, "its montage began blending out: " + heard, heard.contains("blendOut"));
        assertTrue(
                helper,
                "⭐ and the ability is still the one animating the montage it played after",
                system.getAnimatingAbility() == run && run.currentMontagePlay() == upper && upper.isActive());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Its montage is its own while its ability animates it, and is made of its clip</b> — Unreal's
     * {@code StopPlayingMontage} ({@code :231-232}): another ability playing the same clip is not its to stop; and an older
     * task of its own ability, ending with it, stops a newer play of the same clip, as Unreal knows its own by the clip.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itsMontageIsItsOwnWhileItsAbilityAnimatesOneMadeOfItsClip(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation first = start(system, idle("same_clip_first"));
        List<String> heard = new ArrayList<>();
        playAnimAndWait(first, "anim", SWING, SLOT, 0f, 0.2f, true, 1f, heard);
        AbilityActivation second = start(system, idle("same_clip_second"));
        system.playSlotAnimationAsDynamicMontage(second, SWING, SLOT, 0f, 0.2f, 1f, 0f);
        MontageInstance theirs = second.currentMontagePlay();
        first.cancelAbility();
        assertTrue(helper, "⭐ another ability's play of the same clip is not its to stop", theirs.isActive());
        second.end(false);

        AbilityActivation run = start(system, idle("same_clip_twice"));
        playAnimAndWait(run, "older", SWING, SLOT, 0f, 0.2f, true, 1f, new ArrayList<>());
        playAnimAndWait(run, "newer", SWING, SLOT, 0f, 0.2f, false, 1f, new ArrayList<>());
        MontageInstance newest = run.currentMontagePlay();
        run.end(false);
        assertTrue(
                helper,
                "⭐ the older task's stop as its ability ends reaches the newer play of the same clip, which "
                        + "was told to play on",
                newest.isStopped());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Cut off by another montage it says so, and goes when its montage has ended</b> — {@code OnInterrupted} from
     * the blend-out, no {@code OnCompleted} from the end ({@code :35-41, 71-82}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void cutOffByAnotherMontageItSaysSoAndGoesWithItsEnd(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("cut"));
        List<String> heard = new ArrayList<>();
        PlayAnimAndWaitTask task = playAnimAndWait(run, "anim", SWING, SLOT, 0f, 0.2f, true, 1f, heard);
        advance(system, 0.2f);
        heard.clear();
        montages(system).play(SWAP_MONTAGE, SWAP, 1f, 0f, true);
        advance(system, STEP);
        assertEq(helper, "⭐ interrupted", List.of("interrupted"), heard);
        advance(system, 0.3f);
        assertEq(helper, "⭐ and nothing more as its montage ended", List.of("interrupted"), heard);
        assertTrue(helper, "the task gone with it", !run.hasTask(task));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A cancel stops its montage and says it was interrupted; an ability that ends stops it only when told
     * to</b> — Unreal's {@code OnMontageInterrupted} on the ability's cancel ({@code :59-69}), whatever it was told for
     * an end ("It is always stopped when the ability is explicitly cancelled", {@code .h:51}), and {@code OnDestroy}'s
     * {@code bStopWhenAbilityEnds} ({@code :188-205}), which stops it saying nothing. Only a montage made of its clip is
     * its own to stop: once the ability plays a montage asset after it, neither touches that ({@code :231-232}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCancelStopsItsMontageAndAnEndOnlyWhenToldTo(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation cancelled = start(system, idle("cancelled"));
        List<String> heard = new ArrayList<>();
        playAnimAndWait(cancelled, "anim", SWING, SLOT, 0f, 0.2f, false, 1f, heard);
        MontageInstance first = cancelled.currentMontagePlay();
        advance(system, 0.2f);
        heard.clear();
        cancelled.cancelAbility();
        assertEq(helper, "⭐ the cancel said it was interrupted", List.of("interrupted"), heard);
        assertTrue(helper, "⭐ and stopped it, though told to leave it playing as the ability ends", first.isStopped());

        heard.clear();
        AbilityActivation overplayed = start(system, idle("overplayed"));
        playAnimAndWait(overplayed, "anim", KICK, SLOT, 0f, 0.2f, true, 1f, heard);
        MontageInstance kick = overplayed.currentMontagePlay();
        system.playMontage(overplayed, UPPER, 1f, "", 0f);
        MontageInstance upper = overplayed.currentMontagePlay();
        overplayed.cancelAbility();
        assertTrue(
                helper,
                "⭐ the ability's current montage a montage asset: not its own to stop, nor said",
                upper.isActive() && heard.isEmpty());
        assertTrue(helper, "and its own play no longer the current one, it stays", kick.isActive());

        heard.clear();
        AbilityActivation stops = start(system, idle("stops"));
        playAnimAndWait(stops, "anim", SWING, SLOT, 0f, 0.2f, true, 1f, heard);
        MontageInstance second = stops.currentMontagePlay();
        stops.end(false);
        assertTrue(helper, "⭐ ended, told to stop it: stopped", second.isStopped());
        assertEq(helper, "saying nothing", List.of(), heard);

        AbilityActivation leaves = start(system, idle("leaves"));
        playAnimAndWait(leaves, "anim", KICK, SLOT, 0f, 0.2f, false, 1f, heard);
        MontageInstance third = leaves.currentMontagePlay();
        leaves.end(false);
        assertTrue(helper, "⭐ told not to: it plays on", third.isActive());
        assertTrue(helper, "its ability let go of as the one animating", system.getAnimatingAbility() == null);
        assertEq(helper, "saying nothing", List.of(), heard);
        helper.succeed();
    }

    /**
     * ⭐ <b>Cancelled by name it says so and leaves its montage playing</b> — Unreal's {@code ExternalCancel}
     * ({@code :179-186}), which ends the task without stopping it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void cancelledByNameItSaysSoAndLeavesItsMontagePlaying(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("by_name"));
        List<String> heard = new ArrayList<>();
        PlayAnimAndWaitTask task = playAnimAndWait(run, "anim", SWING, SLOT, 0f, 0.2f, true, 1f, heard);
        MontageInstance play = run.currentMontagePlay();
        run.cancelTaskByInstanceName("anim");
        run.timers().tick(STEP);
        assertEq(helper, "⭐ cancelled", List.of("cancelled"), heard);
        assertTrue(helper, "the task gone", !run.hasTask(task));
        assertTrue(helper, "⭐ its montage playing on", play.isActive());
        advance(system, 1.2f);
        assertEq(helper, "and nothing more from it", List.of("cancelled"), heard);
        run.end(false);
        helper.succeed();
    }

    /**
     * ⭐ <b>One that cannot play says it was cancelled, and waits on</b> — Unreal's {@code Activate} with no montage
     * played ({@code :167-176}): {@code OnCancelled}, the task kept until the ability ends; for no slot named — the
     * node's own default — no clip this side has, or no plays.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneThatCannotPlaySaysItWasCancelledAndWaitsOn(GameTestHelper helper) {
        WarnOnce.forget();
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("cannot"));
        for (String why : List.of("no slot", "no clip", "no plays")) {
            List<String> heard = new ArrayList<>();
            PlayAnimAndWaitTask task =
                    switch (why) {
                        case "no slot" -> playAnimAndWait(run, why, SWING, "", 0f, 0f, true, 1f, heard);
                        case "no clip" ->
                            playAnimAndWait(run, why, "estest:anim_nowhere", SLOT, 0f, 0f, true, 1f, heard);
                        default -> playAnimAndWait(run, why, SWING, SLOT, 0f, 0f, true, 0f, heard);
                    };
            assertEq(helper, "⭐ " + why + ": cancelled", List.of("cancelled"), heard);
            assertTrue(helper, why + ": the task waiting on, as Unreal's", run.hasTask(task));
        }
        assertTrue(helper, "said", WarnOnce.saidAny("play-anim-and-wait-failed:"));
        assertEq(helper, "nothing current", "", system.getCurrentMontage());
        run.end(false);
        helper.succeed();
    }

    // ---- the node ----

    /**
     * <pre>
     *   [Activate] → Play Anim And Wait(swing, DefaultSlot) →On Blend Out→ see("blend out")
     *                                                       →On Completed→ see("completed") → End Ability
     * </pre>
     */
    private static CompoundTag playsGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel play =
                GraphAuthoring.addFunction(model, PlayAnimAndWaitTask.class, "playAnimAndWait", new Vector2f(200, 0));
        GraphAuthoring.setInputConstant(play, "animSequence", SWING);
        GraphAuthoring.setInputConstant(play, "slotName", SLOT);
        GraphAuthoring.wire(model, activate, "next", play, "trigger");
        NodeModel blendOut = GraphAuthoring.addFunction(model, Probes.class, "see", new Vector2f(400, -100));
        GraphAuthoring.setInputConstant(blendOut, "label", "blend out");
        GraphAuthoring.wire(model, play, "onBlendOut", blendOut, "trigger");
        NodeModel completed = GraphAuthoring.addFunction(model, Probes.class, "see", new Vector2f(400, 100));
        GraphAuthoring.setInputConstant(completed, "label", "completed");
        GraphAuthoring.wire(model, play, "onCompleted", completed, "trigger");
        NodeModel end = GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.class,
                "endAbility",
                new Vector2f(600, 100));
        GraphAuthoring.wire(model, completed, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐ <b>A graph plays a clip with the node's defaults and hears it through</b> — a quarter-second blend each way, at
     * its own rate, once (the factory's defaults, {@code AbilityTask_PlayAnimAndWait.h:66}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphPlaysAClipWithTheNodesDefaultsAndHearsItThrough(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        int handle = system.grantAbility(AbilityDef.of("estest:anim_graph", playsGraph(), AbilitySettings.NONE), 1);
        Probes.seen.clear();
        assertTrue(helper, "it starts", system.tryActivateAbility(handle));
        assertEq(
                helper,
                "⭐ the montage of the node's defaults",
                new DynamicMontage(SWING, SLOT, 0.25f, 0.25f, 1f).ref(),
                system.getCurrentMontage());
        MontageInstance play = system.activation(handle).currentMontagePlay();
        assertTrue(
                helper,
                "⭐ at its own rate, from its start",
                play != null && Math.abs(play.playRate() - 1f) < EPS && Math.abs(play.position()) < EPS);
        advance(system, 1.5f);
        assertEq(helper, "⭐ heard through", List.of("blend out", "completed"), List.copyOf(Probes.seen));
        assertTrue(
                helper,
                "and the ability ended itself",
                system.activations(handle).isEmpty());
        helper.succeed();
    }

    /**
     * ⭐ <b>A task node in an ability's graph and not a character script's</b> — an output per delegate, Unreal's pins
     * less {@code AnimRootMotionTranslationScale}, and no pin for the ability it plays in.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void playAnimAndWaitIsATaskNodeOfAnAbilitysGraph(GameTestHelper helper) {
        assertTrue(
                helper,
                "an ability's graph offers it",
                offered(EsAbilityGraph.class).contains("playAnimAndWait"));
        assertTrue(
                helper,
                "a character script's does not",
                !offered(EsScriptGraph.class).contains("playAnimAndWait"));
        NodeModel node = GraphAuthoring.addFunction(
                new EsAbilityGraph().graphModel, PlayAnimAndWaitTask.class, "playAnimAndWait", new Vector2f(0, 0));
        assertTrue(helper, "a task node", ((ICustomNodeModel) node).getNode() instanceof MemberNodes.CallTask);
        for (String output : List.of(
                "onCompleted", "onBlendOut", "onBlendIn", "onInterrupted", "onCancelled", "next", MemberNodes.RESULT)) {
            assertTrue(helper, "it has " + output, node.getOutputsById().containsKey(output));
        }
        assertEq(
                helper,
                "Unreal's pins, in its order",
                List.of(
                        "trigger",
                        "taskInstanceName",
                        "animSequence",
                        "slotName",
                        "blendInTime",
                        "blendOutTime",
                        "inPlayRate",
                        "startTimeSeconds",
                        "stopWhenAbilityEnds",
                        "inPlayCount"),
                ScriptMembersGameTest.inputs(node));
        helper.succeed();
    }

    private static List<String> offered(Class<?> graphType) {
        return ScriptMembers.byCategory(graphType).values().stream()
                .flatMap(List::stream)
                .map(Member::name)
                .toList();
    }
}
