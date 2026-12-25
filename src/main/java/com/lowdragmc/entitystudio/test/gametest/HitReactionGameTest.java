package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.tick;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.combat.HitReaction;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.preload.PreloadContext;
import com.lowdragmc.entitystudio.runtime.preload.Preloaded;
import com.lowdragmc.entitystudio.runtime.preload.Preloads;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * What the server has a body play while a state holds it ({@link HitReactionComponent}): the montage of the built-in
 * player's rows started, held and ended by the tag alone. What is seen of it, and the flinches, which only a client
 * plays, are the uitest's ({@code es_hit_reactions}).
 */
@GameTestHolder(EntityStudio.MODID)
@PrefixGameTestTemplate(false)
public final class HitReactionGameTest {

    private static final String DOWN = "es_player_knocked_down/";
    private static final String THROWN = "es_player_airborne/";
    private static final String STAGGERED = "es_player_staggered/";

    private HitReactionGameTest() {}

    /** Held for as long as the effect lasts, and on its feet as it ends: not before, and not after. */
    @GameTest(template = "empty")
    public static void aKnockdownIsHeldAndGotUpFromWithinItsTime(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        assertEq(helper, "nothing to play", "", playing(body));
        put(helper, body, StandardEffects.KNOCKDOWN, 3f);
        List<String> seen = ticks(body, 70);
        assertEq(helper, "⭐ it falls at once", DOWN + "Fall", seen.get(1));
        assertEq(helper, "⭐ a second later it lies", DOWN + "Held", seen.get(20));
        int up = seen.indexOf(DOWN + "End");
        assertTrue(helper, "⭐ it gets up before the 60 ticks are over: from " + up, up > 40 && up < 52);
        assertEq(helper, "⭐ until it fades out, a quarter of a second before the end", DOWN + "End", seen.get(53));
        assertEq(helper, "⭐ up as it can act again", "", seen.get(62));

        put(helper, body, StandardEffects.KNOCKDOWN, null);
        seen = ticks(body, 40);
        assertTrue(
                helper, "the built-in one's time is enough to fall and get up: " + seen, seen.contains(DOWN + "End"));
        assertEq(helper, "in its 30 ticks", "", seen.get(32));
        done(helper, body);
    }

    @GameTest(template = "empty")
    public static void aThrowIsLandedFromOnlyOnceItIsOver(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        put(helper, body, StandardEffects.KNOCKUP, null);
        List<String> seen = new ArrayList<>();
        int held = 0;
        for (int i = 0; i < 60; i++) {
            tick(body);
            seen.add(playing(body));
            if (AbilitySystems.of(body).hasTag(EsGameplayTags.STATE_CC_AIRBORNE)) {
                held = i;
                assertTrue(
                        helper,
                        "⭐ still in the air at " + i + ": " + playing(body),
                        i == 0
                                || playing(body).startsWith(THROWN)
                                        && !playing(body).endsWith("End"));
            }
        }
        assertTrue(helper, "it was thrown for a while: " + held, held > 5);
        assertEq(helper, "⭐ then it lands and gets up", THROWN + "End", seen.get(held + 2));
        assertEq(helper, "and is done", "", seen.get(59));
        done(helper, body);
    }

    @GameTest(template = "empty")
    public static void aStaggerIsHeldAndLetGoOf(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        put(helper, body, StandardEffects.STAGGER, 2f);
        List<String> seen = ticks(body, 45);
        assertEq(helper, "⭐ it reels", STAGGERED + "Reel", seen.get(1));
        assertEq(helper, "⭐ and is held", STAGGERED + "Held", seen.get(20));
        assertEq(helper, "to the end", STAGGERED + "Held", seen.get(37));
        assertEq(helper, "⭐ let go of with it", "", seen.get(42));
        done(helper, body);
    }

    /** The effect taken off, cured say: it gets up then, and does not lie out the time there would have been. */
    @GameTest(template = "empty")
    public static void takenOffEarlyItGetsUpThen(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        put(helper, body, StandardEffects.KNOCKDOWN, 30f);
        List<String> seen = ticks(body, 30);
        assertEq(helper, "lying", DOWN + "Held", seen.getLast());
        AbilitySystems.of(body).removeMatching(EffectQuery.ofDefinition(StandardEffects.KNOCKDOWN), null);
        seen = ticks(body, 25);
        assertEq(helper, "⭐ it gets up at once", DOWN + "End", seen.get(1));
        assertEq(helper, "and is up", "", seen.getLast());

        // as it falls: it goes on to get up from where it lands
        put(helper, body, StandardEffects.KNOCKDOWN, 30f);
        ticks(body, 3);
        AbilitySystems.of(body).removeMatching(EffectQuery.ofDefinition(StandardEffects.KNOCKDOWN), null);
        seen = ticks(body, 40);
        assertEq(helper, "it falls to the ground first", DOWN + "Fall", seen.get(1));
        assertTrue(helper, "⭐ and is not held there: " + seen, !seen.contains(DOWN + "Held"));
        assertTrue(helper, "⭐ but gets up", seen.contains(DOWN + "End"));
        assertEq(helper, "and is up", "", seen.getLast());
        done(helper, body);
    }

    @GameTest(template = "empty")
    public static void knockedDownAgainAsItGetsUpItFallsAgain(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        put(helper, body, StandardEffects.KNOCKDOWN, 2f);
        List<String> seen = ticks(body, 34);
        assertEq(helper, "getting up", DOWN + "End", seen.getLast());
        put(helper, body, StandardEffects.KNOCKDOWN, 3f);
        seen = ticks(body, 30);
        assertEq(helper, "⭐ down again", DOWN + "Fall", seen.get(1));
        assertEq(helper, "⭐ and held", DOWN + "Held", seen.getLast());
        done(helper, body);

        // in the last moments of it, the montage fading out already
        LivingEntity late = playerLike(helper);
        put(helper, late, StandardEffects.KNOCKDOWN, 2f);
        seen = ticks(late, 38);
        assertEq(helper, "nearly up", "", seen.getLast());
        put(helper, late, StandardEffects.KNOCKDOWN, 3f);
        assertEq(helper, "⭐ down again", DOWN + "Fall", ticks(late, 3).getLast());
        done(helper, late);
    }

    /** The Animation Blueprint's own speed is the montage's too: getting up starts as much earlier. */
    @GameTest(template = "empty")
    public static void aSlowBodyStartsToGetUpEarlier(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        CompoundTag slow = new CompoundTag();
        AnimationBlueprintComponent blueprint = ESEntityRuntime.of(body).find(AnimationBlueprintComponent.class);
        slow.merge(blueprint.serialize());
        slow.putFloat("speed", 0.5f);
        blueprint.deserialize(slow);
        assertEq(helper, "at half the speed", 0.5f, blueprint.playbackSpeed(), 0f);
        put(helper, body, StandardEffects.KNOCKDOWN, 5f);
        List<String> seen = ticks(body, 105);
        int up = seen.indexOf(DOWN + "End");
        assertTrue(helper, "⭐ half again as early: from " + up, up > 60 && up < 85);
        assertEq(helper, "⭐ up as it can act again", "", seen.get(102));
        done(helper, body);
    }

    /** A montage stopped for a moment, as a hit stop does, goes on from there: its ending is not taken for due. */
    @GameTest(template = "empty")
    public static void aHitStopDoesNotEndIt(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        put(helper, body, StandardEffects.KNOCKDOWN, 4f);
        ticks(body, 4);
        var montages =
                ESEntityRuntime.of(body).find(AnimationBlueprintComponent.class).montages();
        montages.setPlayRate(0f, null);
        List<String> seen = ticks(body, 8);
        assertTrue(helper, "⭐ still falling: " + seen, seen.stream().allMatch((DOWN + "Fall")::equals));
        montages.setPlayRate(1f, null);
        seen = ticks(body, 30);
        assertEq(helper, "⭐ then it lies", DOWN + "Held", seen.getLast());
        assertTrue(helper, "and has not got up in between: " + seen, !seen.contains(DOWN + "End"));
        assertTrue(
                helper, "⭐ nor fallen twice: " + seen, seen.lastIndexOf(DOWN + "Fall") < seen.indexOf(DOWN + "Held"));
        done(helper, body);
    }

    /** Held down by more than the effect, which alone says how long it has: it does not get up to fall again. */
    @GameTest(template = "empty")
    public static void heldByMoreThanItsEffectItGoesOnLying(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        AbilitySystemComponent system = AbilitySystems.of(body);
        put(helper, body, StandardEffects.KNOCKDOWN, 2f);
        system.addLooseTag(EsGameplayTags.STATE_CC_KNOCKED_DOWN);
        List<String> seen = ticks(body, 60);
        assertEq(helper, "⭐ lying still, its effect over", DOWN + "Held", seen.getLast());
        assertTrue(helper, "⭐ and never up in between: " + seen, !seen.contains(DOWN + "End"));
        system.removeLooseTag(EsGameplayTags.STATE_CC_KNOCKED_DOWN);
        seen = ticks(body, 25);
        assertEq(helper, "⭐ let go of, it gets up", DOWN + "End", seen.get(1));
        assertEq(helper, "and is up", "", seen.getLast());
        done(helper, body);
    }

    /** A flinch over an attack is not the montage a graph that names none steers. */
    @GameTest(template = "empty")
    public static void steeringTheMontageOfTheMomentPassesTheFlinchBy(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        HitReactionComponent hit = component(body);
        Montage flinch = ESAssets.server()
                .get(
                        ESAssetKinds.MONTAGE,
                        hit.flinch(HitReactionComponent.Side.FRONT).ref());
        Montage fall = ESAssets.server()
                .get(
                        ESAssetKinds.MONTAGE,
                        montageOf(body, EsGameplayTags.STATE_CC_KNOCKED_DOWN).ref());
        hit.setEnabled(false);
        AnimationBlueprintComponent blueprint = ESEntityRuntime.of(body).find(AnimationBlueprintComponent.class);
        // whichever of the two was there first
        blueprint.montages().setAside(blueprint.montages().play(flinch));
        MontageInstance falling =
                blueprint.montages().instance(blueprint.montages().play(fall));
        int from = fall.sectionIndex("Fall");
        blueprint.montageSetNextSection("Fall", "End", "");
        assertEq(helper, "⭐ steered past an older flinch", fall.sectionIndex("End"), falling.nextSectionIndex(from));
        blueprint.montages().setAside(blueprint.montages().play(flinch));
        blueprint.montageSetNextSection("Fall", "Held", "");
        assertEq(helper, "⭐ and a newer one", fall.sectionIndex("Held"), falling.nextSectionIndex(from));
        done(helper, body);
    }

    /** The topmost row held is played, and the one under it once that is over. */
    @GameTest(template = "empty")
    public static void theFirstRowHeldIsPlayedOverTheOthers(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        put(helper, body, StandardEffects.STAGGER, 5f);
        ticks(body, 10);
        put(helper, body, StandardEffects.KNOCKDOWN, 1.5f);
        List<String> seen = ticks(body, 50);
        assertEq(helper, "⭐ knocked down out of a stagger", DOWN + "Fall", seen.get(1));
        assertTrue(
                helper,
                "⭐ staggering still once up: " + seen.getLast(),
                seen.getLast().startsWith(STAGGERED));

        HitReactionComponent hit = component(body);
        List<HitReaction> rows = new ArrayList<>(hit.reactions());
        rows.replaceAll(row -> row.tag().equals(EsGameplayTags.STATE_CC_KNOCKED_DOWN)
                ? new HitReaction(row.tag(), AssetRef.EMPTY, false)
                : row);
        hit.setReactions(rows);
        ticks(body, 5);
        assertEq(helper, "staggering still", STAGGERED + "Held", playing(body));
        put(helper, body, StandardEffects.KNOCKDOWN, 6f);
        seen = ticks(body, 130);
        assertEq(helper, "⭐ an empty row plays nothing, and what it is over has stopped", "", seen.get(1));
        assertTrue(
                helper,
                "⭐ nor is that left playing once both are gone: " + seen,
                seen.stream().allMatch(String::isEmpty));
        done(helper, body);
    }

    /** One dying on the ground stays there; one on its feet has the death animation, which nothing is over. */
    @GameTest(template = "empty")
    public static void aBodyThatDiesDownStaysDown(GameTestHelper helper) {
        LivingEntity down = playerLike(helper);
        put(helper, down, StandardEffects.KNOCKDOWN, 3f);
        ticks(down, 20);
        down.kill();
        List<String> seen = ticks(down, 15);
        assertTrue(helper, "it is dying", down.isDeadOrDying());
        assertTrue(helper, "⭐ and lies: " + seen, seen.stream().allMatch((DOWN + "Held")::equals));
        done(helper, down);

        LivingEntity reeling = playerLike(helper);
        put(helper, reeling, StandardEffects.STAGGER, 3f);
        ticks(reeling, 20);
        reeling.kill();
        assertEq(helper, "⭐ a stagger is over with death", "", ticks(reeling, 3).getLast());
        done(helper, reeling);

        LivingEntity thrown = playerLike(helper);
        put(helper, thrown, StandardEffects.KNOCKUP, 3f);
        assertTrue(helper, "in the air", ticks(thrown, 12).getLast().startsWith(THROWN));
        thrown.kill();
        assertEq(
                helper,
                "⭐ killed in the air, it does not lie as it hung there",
                "",
                ticks(thrown, 3).getLast());
        done(helper, thrown);

        LivingEntity rising = playerLike(helper);
        put(helper, rising, StandardEffects.KNOCKDOWN, 1.5f);
        List<String> rise = ticks(rising, 24);
        assertEq(helper, "getting up", DOWN + "End", rise.getLast());
        rising.kill();
        assertEq(
                helper,
                "⭐ killed as it gets up, it falls as the dead do",
                "",
                ticks(rising, 3).getLast());
        done(helper, rising);
    }

    @GameTest(template = "empty")
    public static void superArmourLeavesNothingToPlay(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        put(helper, body, StandardEffects.SUPER_ARMOR, 5f);
        AbilitySystems.of(body).applyEffect(spec(StandardEffects.KNOCKDOWN, 2f), 0);
        assertTrue(helper, "refused", ticks(body, 10).stream().allMatch(String::isEmpty));
        done(helper, body);
    }

    /** What a weapon fills in is played instead of the body's, and what it leaves empty stays the body's. */
    @GameTest(template = "empty")
    public static void aWeaponsCellsArePlayedInPlaceOfTheBodys(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        wield(body, "sword", ESMountFlags.ADDITIVE, sword(body));
        put(helper, body, StandardEffects.STAGGER, 1f);
        List<String> seen = ticks(body, 25);
        assertTrue(helper, "⭐ the weapon's stagger: " + seen, seen.get(1).startsWith(THROWN));
        assertTrue(
                helper, "⭐ and never the body's: " + seen, seen.stream().noneMatch(each -> each.startsWith(STAGGERED)));

        ticks(body, 30);
        put(helper, body, StandardEffects.KNOCKDOWN, 1f);
        assertTrue(
                helper,
                "⭐ its empty row leaves the body's: " + playing(body),
                ticks(body, 2).getLast().startsWith(DOWN));

        // a state the body has no row for, over one it has
        put(helper, body, StandardEffects.STUN, 1f);
        assertTrue(
                helper,
                "⭐ a row of the weapon's own comes first: " + playing(body),
                ticks(body, 2).getLast().startsWith(STAGGERED));
        ticks(body, 60);

        IESEntity.of(body).removeESMount("sword");
        put(helper, body, StandardEffects.STAGGER, 1f);
        assertTrue(
                helper,
                "⭐ put away, the body's again: " + playing(body),
                ticks(body, 2).getLast().startsWith(STAGGERED));
        done(helper, body);
    }

    /** The body does not fall again for a weapon put on or away while it is held. */
    @GameTest(template = "empty")
    public static void aWeaponPutOnOrAwayMeanwhileStartsNothingAgain(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        HitReactionComponent sword = sword(body);
        put(helper, body, StandardEffects.STAGGER, 2f);
        ticks(body, 12);
        assertEq(helper, "held", STAGGERED + "Held", playing(body));
        wield(body, "sword", ESMountFlags.ADDITIVE, sword);
        List<String> seen = ticks(body, 20);
        assertTrue(helper, "⭐ put on, held still: " + seen, seen.stream().allMatch((STAGGERED + "Held")::equals));
        seen = ticks(body, 30);
        assertEq(helper, "over with the stagger", "", seen.getLast());

        put(helper, body, StandardEffects.STAGGER, 2f);
        String held = ticks(body, 25).getLast();
        assertTrue(helper, "the weapon's: " + held, held.startsWith(THROWN));
        IESEntity.of(body).removeESMount("sword");
        seen = ticks(body, 8);
        assertTrue(helper, "⭐ put away, held still: " + seen, seen.stream().allMatch(held::equals));
        done(helper, body);
    }

    /** Of two, the one put on last; and none of one that gives way to the others. */
    @GameTest(template = "empty")
    public static void theLastWeaponPutOnIsPlayed(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        AssetRef down = montageOf(body, EsGameplayTags.STATE_CC_KNOCKED_DOWN);
        HitReactionComponent falls = new HitReactionComponent();
        falls.setReactions(List.of(new HitReaction(EsGameplayTags.STATE_CC_STAGGERED, down, false)));
        wield(body, "sword", ESMountFlags.ADDITIVE, sword(body));
        wield(body, "axe", ESMountFlags.ADDITIVE, falls);
        put(helper, body, StandardEffects.STAGGER, 1f);
        assertTrue(
                helper,
                "⭐ the axe, put on after: " + playing(body),
                ticks(body, 2).getLast().startsWith(DOWN));
        ticks(body, 60);

        // the same trees, the other way round
        IESEntity.of(body).addESMount(IESEntity.of(body).esMount("sword"));
        put(helper, body, StandardEffects.STAGGER, 1f);
        assertTrue(
                helper,
                "⭐ the sword, put on again: " + playing(body),
                ticks(body, 2).getLast().startsWith(THROWN));
        ticks(body, 60);

        IESEntity.of(body).removeESMount("sword");
        IESEntity.of(body)
                .updateESMount(
                        new ESMount("axe", IESEntity.of(body).esMount("axe").prefab(), ESMountFlags.FALLBACK));
        put(helper, body, StandardEffects.STAGGER, 1f);
        assertTrue(
                helper,
                "⭐ one that gives way changes nothing: " + playing(body),
                ticks(body, 2).getLast().startsWith(STAGGERED));
        done(helper, body);
    }

    /** With none on the body, a weapon's is played by the body's blueprint and not by the weapon's own. */
    @GameTest(template = "empty")
    public static void aWeaponsAloneIsPlayedOnTheBody(GameTestHelper helper) {
        LivingEntity body = playerLike(helper);
        HitReactionComponent sword = sword(body);
        component(body).setEnabled(false);
        wield(body, "sword", ESMountFlags.ADDITIVE, sword, new AnimationBlueprintComponent());
        put(helper, body, StandardEffects.STAGGER, 1f);
        assertTrue(
                helper,
                "⭐ on the body: " + playing(body),
                ticks(body, 2).getLast().startsWith(THROWN));
        IESEntity.of(body).removeESMount("sword");
        assertEq(helper, "⭐ and off with the weapon", "", ticks(body, 2).getLast());
        done(helper, body);
    }

    @GameTest(template = "empty")
    public static void whatIsSetIsKeptAndPreloaded(GameTestHelper helper) {
        HitReactionComponent from = new HitReactionComponent();
        assertEq(helper, "a new one has the three states", 3, from.reactions().size());
        assertTrue(helper, "with nothing to play", from.reactions().stream().allMatch(row -> row.montage()
                .isEmpty()));
        from.setFlinch(HitReactionComponent.Side.BACK, AssetRef.of("estest:back"));
        from.setReactions(List.of(
                new HitReaction(EsGameplayTags.STATE_CC_STUNNED, AssetRef.of("estest:stunned"), true),
                new HitReaction()));
        HitReactionComponent kept = new HitReactionComponent();
        kept.deserialize(from.serialize());
        assertEq(
                helper,
                "⭐ the flinch",
                "estest:back",
                kept.flinch(HitReactionComponent.Side.BACK).ref());
        assertEq(helper, "⭐ the rows", 2, kept.reactions().size());
        HitReaction row = kept.reactions().getFirst();
        assertEq(helper, "⭐ its tag", EsGameplayTags.STATE_CC_STUNNED, row.tag());
        assertEq(helper, "⭐ its montage", "estest:stunned", row.montage().ref());
        assertTrue(helper, "⭐ when it ends", row.endsAfterTag());
        assertTrue(
                helper,
                "an empty row stays empty",
                !kept.reactions().get(1).tag().isValid());

        List<String> walked = new ArrayList<>();
        Preloads.walkObject(from, new MontagesAsked(walked));
        assertTrue(helper, "⭐ all are preloaded: " + walked, walked.contains("estest:back"));
        assertTrue(helper, "⭐ the rows' too: " + walked, walked.contains("estest:stunned"));
        helper.succeed();
    }

    // ---- helpers ----

    /** A pig wearing the built-in player. */
    private static LivingEntity playerLike(GameTestHelper helper) {
        buildFloor(helper);
        LivingEntity body = pig(helper, new BlockPos(3, 2, 3));
        IESEntity.of(body).addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
        tick(body);
        assertTrue(helper, "it has the component", component(body) != null);
        assertTrue(helper, "and an ability system", AbilitySystems.of(body) != null);
        return body;
    }

    /** Staggered it hangs as if thrown, stunned it reels, and it has nothing for a knock-down. */
    private static HitReactionComponent sword(LivingEntity body) {
        HitReactionComponent sword = new HitReactionComponent();
        sword.setReactions(List.of(
                new HitReaction(
                        EsGameplayTags.STATE_CC_STAGGERED, montageOf(body, EsGameplayTags.STATE_CC_AIRBORNE), false),
                new HitReaction(EsGameplayTags.STATE_CC_KNOCKED_DOWN, AssetRef.EMPTY, false),
                new HitReaction(
                        EsGameplayTags.STATE_CC_STUNNED, montageOf(body, EsGameplayTags.STATE_CC_STAGGERED), false)));
        return sword;
    }

    private static AssetRef montageOf(LivingEntity body, GameplayTag tag) {
        return component(body).reactions().stream()
                .filter(row -> row.tag() == tag)
                .findFirst()
                .orElseThrow()
                .montage();
    }

    /** Mounts a prefab of its own holding {@code components}, copied as they are now. */
    private static void wield(LivingEntity body, String id, int flags, ESComponent... components) {
        ResourceLocation prefab = ResourceLocation.fromNamespaceAndPath("estest", "wielded_" + WIELDED++);
        List<ESComponent> parts = List.of(components);
        Prefabs.register(prefab, () -> {
            ESObject root = new ESObject(id);
            for (ESComponent part : parts) {
                ESComponent copy = part instanceof HitReactionComponent
                        ? new HitReactionComponent()
                        : new AnimationBlueprintComponent();
                copy.deserialize(part.serialize());
                root.addComponent(copy);
            }
            return root;
        });
        IESEntity.of(body).addESMount(new ESMount(id, prefab, flags));
    }

    private static int WIELDED;

    private static void done(GameTestHelper helper, LivingEntity body) {
        body.discard();
        helper.succeed();
    }

    private static HitReactionComponent component(LivingEntity body) {
        return ESEntityRuntime.of(body).find(HitReactionComponent.class);
    }

    private static EffectSpec spec(String effect, @Nullable Float seconds) {
        EffectSpec spec = new EffectSpec(GameplayEffects.def(effect), 1, EffectContext.NONE, null);
        return seconds == null ? spec : spec.setByCaller(EsGameplayTags.DATA_DURATION, seconds);
    }

    private static void put(GameTestHelper helper, LivingEntity body, String effect, @Nullable Float seconds) {
        AbilitySystemComponent system = AbilitySystems.of(body);
        assertTrue(helper, effect + " landed", system.applyEffect(spec(effect, seconds), 0) >= 0);
    }

    /** What is played after each of the next ticks. */
    private static List<String> ticks(LivingEntity body, int count) {
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            tick(body);
            seen.add(playing(body));
        }
        return seen;
    }

    /** {@code montage/section} of what is played and not on its way out; empty for nothing. */
    private static String playing(LivingEntity body) {
        var montages =
                ESEntityRuntime.of(body).find(AnimationBlueprintComponent.class).montages();
        for (MontageInstance instance : montages.instances()) {
            if (instance.isActive()) {
                return instance.montage().name() + "/" + instance.currentSection();
            }
        }
        return "";
    }

    private record MontagesAsked(List<String> asked) implements PreloadContext {
        @Override
        public ESAssets library() {
            return ESAssets.server();
        }

        @Override
        public boolean clientSide() {
            return false;
        }

        @Override
        public void asset(ESAssetKind<?> kind, @Nullable String ref) {
            if (kind == ESAssetKinds.MONTAGE) {
                asked.add(ref);
            }
        }

        @Override
        public void prefab(@Nullable ResourceLocation prefab) {}

        @Override
        public void fx(@Nullable String fx) {}

        @Override
        public void script(@Nullable CompoundTag graph, Supplier<? extends EsScriptGraph> type) {}

        @Override
        public void onGameThread(Runnable job, Runnable dropped) {}

        @Override
        public void loaded(Preloaded preloaded) {}
    }
}
