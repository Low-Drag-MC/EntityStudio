package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Changing and finding the effects on a body</b> — Unreal's ability system's Blueprint surface for active effects
 * ({@code AbilitySystemComponent.h}, {@code AbilitySystemBlueprintLibrary.h}): stacks taken off, removal by source
 * effect and by the four tag lists, finding by query, a level and Set By Caller numbers set on one that is on, and the
 * library's readings of one — and what a client's copy is then sent (doc 33 §38b).
 */
@GameTestHolder(EntityStudio.MODID)
public final class EffectEditApiGameTest {

    private static final float EPS = 1e-3f;
    private static final GameplayTag MARKED = GameplayTag.of("effect.test.edit_marked");
    private static final GameplayTag HEXED = GameplayTag.of("state.test.edit_hexed");
    private static final GameplayTag SPELL = GameplayTag.of("source.test.edit_spell");
    private static final GameplayTag AMOUNT = GameplayTag.of("data.test.edit_amount");

    private EffectEditApiGameTest() {}

    /** +5 max health a stack for thirty seconds, stacking to four on the target — registered, so a copy finds it. */
    private static EffectDef might() {
        return GameplayEffects.define(EffectDef.builder("estest:edit_might")
                .lasting(30f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 4)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 5f))
                .build());
    }

    /** As much max health as the Set By Caller says, times the level's curve (1 at level 1, 3 at level 3). */
    private static EffectDef blessing() {
        ClipCurve byLevel = new ClipCurve("level", Interpolation.LINEAR, new float[] {1f, 3f}, new float[] {1f, 3f});
        return GameplayEffects.define(EffectDef.builder("estest:edit_blessing")
                .lasting(30f)
                .modifier(EffectModifier.of(
                        AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, EffectMagnitude.setByCaller(AMOUNT)))
                .modifier(new EffectModifier(
                        AttributeRef.of(AttributeSets.MAX_HEALTH),
                        ModOp.ADD_BASE,
                        EffectMagnitude.scalable(1f, byLevel),
                        null,
                        null))
                .build());
    }

    private static EffectDef plain(
            String id, EffectComponents.AssetTags assetTags, EffectComponents.GrantTagsToTarget granted) {
        EffectDef.Builder builder = EffectDef.builder(id).lasting(30f);
        if (assetTags != null) {
            builder.component(assetTags);
        }
        if (granted != null) {
            builder.component(granted);
        }
        return GameplayEffects.define(builder.build());
    }

    /**
     * ⭐⭐ <b>Taking stacks off is not taking the effect off</b> — Unreal's {@code RemoveActiveGameplayEffect(Handle,
     * StacksToRemove)}: one of three goes, the modifier worth two, nobody told it came off, and a client's copy sent the
     * new count; as many as it has, and it is gone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void takingStacksOffIsNotTakingTheEffectOff(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy client = loaded(new Copy(true));
        List<String> removed = new ArrayList<>();
        server.onAnyGameplayEffectRemoved().add(info -> removed.add(info.toString()));
        int handle = 0;
        for (int i = 0; i < 3; i++) {
            handle = server.applyEffect(EffectSpec.of(might()), 0);
        }
        assertTrue(
                helper,
                "⭐ one of three: found, as Unreal's says (GameplayEffect.cpp:4751-4754)",
                server.removeActiveGameplayEffect(handle, 1));
        assertTrue(
                helper,
                "⭐ but no removal: the effect still on",
                server.getActiveEffects(null).contains(handle));
        assertEq(helper, "two stacks left", 2, server.getActiveGameplayEffectStackCount(handle));
        assertEq(helper, "worth two", 30f, server.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertTrue(helper, "⭐ and nobody told it came off", removed.isEmpty());
        tell(server, client);
        assertEq(
                helper,
                "⭐ a client's copy is sent the new count",
                2,
                client.active().getFirst().stacks());
        assertEq(helper, "and works out the modifier at it", 30f, client.attribute(AttributeSets.MAX_HEALTH), EPS);

        assertTrue(helper, "as many as it has: the whole effect", server.removeActiveGameplayEffect(handle, 5));
        assertEq(helper, "gone", 0, server.getActiveGameplayEffectStackCount(handle));
        assertEq(helper, "and said so", 1, removed.size());
        helper.succeed();
    }

    /**
     * ⭐ <b>Removing by source effect takes off what that instigator applied</b> — Unreal's
     * {@code RemoveActiveGameplayEffectBySourceEffect} ({@code AbilitySystemComponent.cpp:1292-1318}); without one,
     * every application of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void removingBySourceEffectTakesOffWhatThatInstigatorApplied(GameTestHelper helper) {
        Entity caster = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent casterSystem = new Copy(false).hostedBy(caster);
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        EffectDef hex = plain("estest:edit_hex", null, null);
        server.applyEffect(
                new EffectSpec(
                        hex,
                        1,
                        new EffectContext(caster.getId(), caster.getId(), "", 1, null, null, List.of(), null),
                        null),
                caster.getId());
        server.applyEffect(
                new EffectSpec(
                        hex, 1, new EffectContext(caster.getId() + 1000, 0, "", 1, null, null, List.of(), null), null),
                0);
        server.applyEffect(EffectSpec.of(might()), 0);

        server.removeActiveGameplayEffectBySourceEffect(hex.id(), casterSystem, -1);
        assertEq(helper, "⭐ only the caster's hex came off", 2, server.active().size());
        server.removeActiveGameplayEffectBySourceEffect("ESTEST:Edit_Hex", null, -1);
        assertEq(
                helper,
                "⭐ without an instigator, every hex — named with capitals too",
                List.of(might().id()),
                server.active().stream().map(effect -> effect.def().id()).toList());
        caster.discard();
        helper.succeed();
    }

    /**
     * ⭐ <b>The four tag removals ask what Unreal's ask</b> ({@code AbilitySystemComponent.cpp:1796-1830}): With Tags its
     * asset tags; With Source Tags what its application said about itself; With Applied Tags and With Granted Tags, both,
     * its asset and granted tags.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFourTagRemovalsAskWhatUnrealsAsk(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        EffectDef marked =
                plain("estest:edit_marked", new EffectComponents.AssetTags(GameplayTagContainer.of(MARKED)), null);
        EffectDef hexing = plain(
                "estest:edit_hexing", null, new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(HEXED)));
        EffectDef cast = plain("estest:edit_cast", null, null);

        server.applyEffect(EffectSpec.of(marked), 0);
        server.applyEffect(EffectSpec.of(hexing), 0);
        // what a spell left behind as it came off: its application's tags carried over as where it came from, none of
        // them the follow-up's own asset tags (Unreal's InitializeFromLinkedSpec, GameplayEffect.cpp:1738-1763)
        EffectSpec spell = EffectSpec.of(plain("estest:edit_spell", null, null))
                .addDynamicAssetTags(GameplayTagContainer.of(SPELL));
        server.applyEffect(EffectSpec.of(cast).linkFrom(spell), 0);
        assertEq(
                helper,
                "With Tags: not what an effect grants",
                0,
                server.removeActiveEffectsWithTags(GameplayTagContainer.of(HEXED)));
        assertEq(
                helper,
                "⭐ With Tags: not where it came from either",
                0,
                server.removeActiveEffectsWithTags(GameplayTagContainer.of(SPELL)));
        assertEq(
                helper,
                "⭐ With Tags: its asset tags",
                1,
                server.removeActiveEffectsWithTags(GameplayTagContainer.of(MARKED)));
        assertEq(
                helper,
                "⭐ With Source Tags: what its application said about where it came from",
                1,
                server.removeActiveEffectsWithSourceTags(GameplayTagContainer.of(SPELL)));
        server.applyEffect(EffectSpec.of(marked), 0);
        assertEq(
                helper,
                "⭐ With Applied Tags: what it grants",
                1,
                server.removeActiveEffectsWithAppliedTags(GameplayTagContainer.of(HEXED)));
        assertEq(
                helper,
                "⭐ and its asset tags",
                1,
                server.removeActiveEffectsWithAppliedTags(GameplayTagContainer.of(MARKED)));
        server.applyEffect(EffectSpec.of(marked), 0);
        server.applyEffect(EffectSpec.of(hexing), 0);
        assertEq(
                helper,
                "⭐ With Granted Tags: its asset tags too, the same query as Unreal's",
                1,
                server.removeActiveEffectsWithGrantedTags(GameplayTagContainer.of(MARKED)));
        assertEq(
                helper,
                "⭐ and what it grants",
                1,
                server.removeActiveEffectsWithGrantedTags(GameplayTagContainer.of(HEXED)));
        assertTrue(helper, "nothing left", server.active().isEmpty());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>What comes on as an effect comes off sees its applier as it is then</b> — the ability system looks the
     * instigator up in the world and reads what it holds now, as Unreal's {@code RecaptureSourceActorTags} does for every
     * spec it makes: a body that froze itself calm and is hexed by the time the freeze is taken off gets the shatter's
     * bonus. Applied To Self, naming nobody, what the freeze captured stands.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatComesOnAsAnEffectComesOffSeesItsApplierAsItIsThen(GameTestHelper helper) {
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = MoverPrefabs.giveBody(pig, () -> {
                    var root = new ESObject();
                    AbilitySystemComponent fresh = new AbilitySystemComponent();
                    fresh.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT));
                    root.addComponent(fresh);
                    return root;
                })
                .root()
                .getComponent(AbilitySystemComponent.class);
        GameplayEffects.define(EffectDef.instant(
                "estest:edit_shatter",
                new EffectModifier(
                        AttributeRef.of(AttributeSets.ARMOR),
                        ModOp.ADD_BASE,
                        EffectMagnitude.constant(5f),
                        GameplayTagContainer.of(HEXED),
                        GameplayTagContainer.EMPTY)));
        EffectDef freeze = GameplayEffects.define(EffectDef.builder("estest:edit_freeze")
                .lasting(30f)
                .component(new EffectComponents.AdditionalEffects(List.of(), List.of("estest:edit_shatter")))
                .build());
        EffectQuery frozen = EffectQuery.ofDefinition(freeze.id());

        system.addLooseTag(HEXED);
        assertTrue(helper, "frozen To Self while hexed", system.applyEffectToSelf(freeze));
        system.removeLooseTag(HEXED);
        system.removeActiveEffects(frozen, -1);
        assertEq(
                helper,
                "⭐ naming nobody: hexed as it went on, its capture stands",
                5f,
                system.attribute(AttributeSets.ARMOR),
                EPS);

        system.applyEffect(system.makeOutgoingSpec(freeze, 1, EffectContext.from(pig, pig)), pig.getId());
        system.addLooseTag(HEXED);
        system.removeActiveEffects(frozen, -1);
        assertEq(
                helper,
                "⭐⭐ calm as it went on, hexed as it came off: the bonus",
                10f,
                system.attribute(AttributeSets.ARMOR),
                EPS);
        pig.discard();
        helper.succeed();
    }

    /** ⭐ <b>Found by query, and by all of their asset tags</b> — Unreal's {@code GetActiveEffects}, {@code GetActiveEffectsWithAllTags}. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void effectsAreFoundByQuery(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        int marked = server.applyEffect(
                EffectSpec.of(plain(
                        "estest:edit_found", new EffectComponents.AssetTags(GameplayTagContainer.of(MARKED)), null)),
                0);
        int might = server.applyEffect(EffectSpec.of(might()), 0);
        assertEq(helper, "the empty query: all of them", List.of(marked, might), server.getActiveEffects(null));
        assertEq(
                helper,
                "⭐ by what they change",
                List.of(might),
                server.getActiveEffects(new EffectQuery(
                        null, null, null, null, AttributeRef.of(AttributeSets.MAX_HEALTH), null, "", List.of(), null)));
        assertEq(
                helper,
                "⭐ by all of their asset tags",
                List.of(marked),
                server.getActiveEffectsWithAllTags(GameplayTagContainer.of(MARKED)));
        assertEq(
                helper,
                "and the times of what a query finds",
                List.of(30f),
                server.getActiveEffectsDuration(EffectQuery.ofDefinition(might().id())));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A level and Set By Caller numbers set on an effect that is on</b> — Unreal's
     * {@code SetActiveGameplayEffectLevel} (and with a query) and {@code UpdateActiveGameplayEffectSetByCallerMagnitude}:
     * the modifiers worked out again, one stack's worth read back by {@code GetGameplayEffectMagnitude}, and a client's
     * copy sent the new level and numbers.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLevelAndSetByCallerSetOnAnEffectThatIsOn(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy client = loaded(new Copy(false));
        int handle = server.applyEffect(EffectSpec.of(blessing()).setByCaller(AMOUNT, 2f), 0);
        assertEq(helper, "2 and 1 at level one", 23f, server.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(
                helper,
                "one stack's first modifier on max health",
                2f,
                server.getGameplayEffectMagnitude(handle, AttributeRef.of(AttributeSets.MAX_HEALTH)),
                EPS);
        assertEq(
                helper,
                "-1 for an attribute it does not change",
                -1f,
                server.getGameplayEffectMagnitude(handle, AttributeRef.of(AttributeSets.ARMOR)),
                EPS);

        server.setActiveGameplayEffectLevel(handle, 3);
        assertEq(helper, "⭐ at level three the curve's 3", 25f, server.attribute(AttributeSets.MAX_HEALTH), EPS);
        server.updateActiveGameplayEffectSetByCallerMagnitude(handle, AMOUNT, 6f);
        assertEq(helper, "⭐ and the Set By Caller's 6", 29f, server.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(
                helper,
                "read back",
                6f,
                server.getGameplayEffectMagnitude(handle, AttributeRef.of(AttributeSets.MAX_HEALTH)),
                EPS);
        tell(server, client);
        ActiveEffect copy = client.active().getFirst();
        assertEq(helper, "⭐ the copy is sent the level", 3, copy.spec().level());
        assertEq(helper, "and works out what the server did", 29f, client.attribute(AttributeSets.MAX_HEALTH), EPS);

        server.setActiveGameplayEffectLevelUsingQuery(
                EffectQuery.ofDefinition(blessing().id()), 1);
        assertEq(helper, "⭐ set by query, back to level one", 27f, server.attribute(AttributeSets.MAX_HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>The library's readings of an active effect</b> — Unreal's stack count and limit, start and expected end time,
     * debug string and the effect it is ({@code AbilitySystemBlueprintLibrary.cpp:1232-1346, 1454-1466}): -1 for an end
     * that never comes, nothing for no such effect.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLibrarysReadingsOfAnActiveEffect(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        int handle = server.applyEffect(EffectSpec.of(might()), 0);
        int forever = server.applyEffect(
                EffectSpec.of(GameplayEffects.define(
                        EffectDef.builder("estest:edit_forever").infinite().build())),
                0);
        assertEq(helper, "its limit", 4, server.getActiveGameplayEffectStackLimitCount(handle));
        float start = server.getActiveGameplayEffectStartTime(handle);
        assertEq(
                helper,
                "⭐ it ends thirty seconds after it started",
                start + 30f,
                server.getActiveGameplayEffectExpectedEndTime(handle),
                EPS);
        assertEq(helper, "⭐ one that never ends: -1", -1f, server.getActiveGameplayEffectExpectedEndTime(forever), EPS);
        assertEq(helper, "the effect it is", might().id(), server.getGameplayEffectFromActiveEffectHandle(handle));
        assertTrue(
                helper,
                "its debug string names it",
                server.getActiveGameplayEffectDebugString(handle).contains(might().id()));
        assertEq(helper, "no such effect: none of it", 0, server.getActiveGameplayEffectStackCount(999));
        assertEq(helper, "no such effect: no name", "", server.getGameplayEffectFromActiveEffectHandle(999));
        helper.succeed();
    }

    /**
     * ⭐ <b>A client's copy changes nothing</b> — the server's word on the effect is what it holds: stacks, level and
     * Set By Caller set on a client are refused, as every removal is there.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientsCopyChangesNothing(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy client = loaded(new Copy(true));
        server.applyEffect(EffectSpec.of(might()), 0);
        server.applyEffect(EffectSpec.of(might()), 0);
        server.applyEffect(EffectSpec.of(blessing()).setByCaller(AMOUNT, 2f), 0);
        server.applyEffect(
                EffectSpec.of(plain(
                        "estest:edit_copy_marked",
                        new EffectComponents.AssetTags(GameplayTagContainer.of(MARKED)),
                        null)),
                0);
        tell(server, client);
        float maxHealth = client.attribute(AttributeSets.MAX_HEALTH);
        int might = handleOf(client, might().id());
        int blessing = handleOf(client, blessing().id());
        assertTrue(
                helper,
                "⭐ no stacks off — where the server's would say it found the effect",
                !client.removeActiveGameplayEffect(might, 1) && client.getActiveGameplayEffectStackCount(might) == 2);
        client.setActiveGameplayEffectLevel(blessing, 3);
        assertEq(
                helper,
                "⭐ no level",
                1,
                client.active().stream()
                        .filter(effect -> effect.handle() == blessing)
                        .findFirst()
                        .map(effect -> effect.spec().level())
                        .orElse(-1));
        client.updateActiveGameplayEffectSetByCallerMagnitude(blessing, AMOUNT, 9f);
        assertEq(helper, "⭐ no Set By Caller", maxHealth, client.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(
                helper,
                "⭐ nothing by tags, though one carries them",
                0,
                client.removeActiveEffectsWithTags(GameplayTagContainer.of(MARKED)));
        assertEq(helper, "and all three are still there", 3, client.active().size());
        helper.succeed();
    }

    private static int handleOf(AbilitySystemComponent system, String id) {
        for (ActiveEffect effect : system.active()) {
            if (effect.def().id().equals(id)) {
                return effect.handle();
            }
        }
        return -1;
    }
}
