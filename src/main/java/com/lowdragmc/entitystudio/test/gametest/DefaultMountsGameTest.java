package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.ability.VanillaAttributeBridge;
import com.lowdragmc.entitystudio.runtime.combat.BodyPresets;
import com.lowdragmc.entitystudio.runtime.entity.DefaultMounts;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneRecovery;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.simulation.PlayerTrips;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.registries.datamaps.DataMapsUpdatedEvent;
import org.jetbrains.annotations.Nullable;

/**
 * What a kind of entity wears by the data map {@link DefaultMounts}, the built-in bodies it is for
 * ({@link BodyPresets}), and what it takes for one to go under whatever else the entity wears
 * ({@link ESMountFlags#FALLBACK}).
 */
@GameTestHolder(EntityStudio.MODID)
@PrefixGameTestTemplate(false)
public final class DefaultMountsGameTest {

    private static final float EPS = 1e-3f;
    private static final String BY_TYPE = DefaultMounts.DEFAULT_ID;
    private static final ResourceLocation HAT = ResourceLocation.fromNamespaceAndPath("estest", "default_hat");
    private static final ResourceLocation COAT = ResourceLocation.fromNamespaceAndPath("estest", "default_coat");
    /** A character with an ability system of its own, four hundred health. */
    private static final ResourceLocation CHARACTER =
            ResourceLocation.fromNamespaceAndPath("estest", "default_character");

    private static final String CHARACTER_VITALS = "estest:default_character_vitals";
    /** Worn in the entity's place, with an animation blueprint. */
    private static final ResourceLocation DOLL = ResourceLocation.fromNamespaceAndPath("estest", "default_doll");
    /** An ability system on the body's numbers whose set doubles its attack for good. */
    private static final ResourceLocation DOUBLED = ResourceLocation.fromNamespaceAndPath("estest", "default_doubled");

    private static final String DOUBLE_ATTACK = "estest:default_double_attack";
    /** Gives an attribute set, and has an ability system of its own for a body without one. */
    private static final ResourceLocation KIT = ResourceLocation.fromNamespaceAndPath("estest", "default_kit");

    private static final String KIT_SET = "estest:default_kit_set";

    private DefaultMountsGameTest() {}

    // ---- the bosses ----

    /** What the mod ships: a dragon and a wither no control lands on, with every number they had. */
    @GameTest(template = "empty")
    public static void bossesRefuseEveryControl(GameTestHelper helper) {
        for (EntityType<? extends Mob> type : List.of(EntityType.ENDER_DRAGON, EntityType.WITHER)) {
            Mob boss = helper.spawn(type, new BlockPos(4, 4, 4));
            boss.setNoAi(true);
            String name = type.toShortString();
            float health = type == EntityType.WITHER ? 300f : 200f;
            ESMount worn = IESEntity.of(boss).esMount(BY_TYPE);
            assertTrue(helper, "⭐ " + name + " wears it as it comes into the world", worn != null);
            assertEq(helper, "the built-in one", BodyPresets.CC_IMMUNE, worn.prefab());
            assertTrue(helper, "and gives way", worn.givesWay() && !worn.hidesHostRender() && !worn.controls());
            float armour = boss.getArmorValue();
            ESLevelRuntime.tick(boss);
            AbilitySystemComponent system = AbilitySystems.of(boss);
            assertTrue(helper, "an ability system of it", system != null);
            assertVitals(helper, "⭐ " + name + "'s own health", boss, health, health);
            assertEq(helper, "⭐ which is the system's too", health, system.attribute(AttributeSets.MAX_HEALTH), EPS);
            for (String control : List.of(
                    StandardEffects.STAGGER,
                    StandardEffects.STUN,
                    StandardEffects.KNOCKDOWN,
                    StandardEffects.KNOCKUP,
                    StandardEffects.ROOT,
                    StandardEffects.SILENCE,
                    StandardEffects.DISARM)) {
                assertTrue(helper, "⭐ " + control + " refused by " + name, apply(system, control) < 0);
            }
            assertTrue(helper, "and none of their tags", !system.hasTag(EsGameplayTags.STATE_CC));
            assertTrue(helper, "a poison lands all the same", apply(system, StandardEffects.POISON) >= 0);
            assertEq(helper, "its armour as it was", armour, (float) boss.getArmorValue(), EPS);
            for (int i = 0; i < 5; i++) {
                ESLevelRuntime.tick(boss);
            }
            assertTrue(helper, "it is immune still", system.hasTag(EsGameplayTags.STATE_CC_IMMUNE));
            boss.discard();
        }
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 1));
        assertTrue(
                helper,
                "a zombie wears nothing",
                IESEntity.of(zombie).esMounts().isEmpty() && !zombie.hasData(ESAttachments.DEFAULT_MOUNTS_GIVEN));
        zombie.discard();
        helper.succeed();
    }

    /** {@code /reload}: one in the world already is brought in line. */
    @GameTest(template = "empty")
    public static void aReloadReachesWhoIsThereAlready(GameTestHelper helper) {
        Mob boss = helper.spawn(EntityType.WITHER, new BlockPos(4, 4, 4));
        boss.setNoAi(true);
        // as if the pack had not been there when it came
        IESEntity.of(boss).removeESMount(BY_TYPE);
        boss.removeData(ESAttachments.DEFAULT_MOUNTS_GIVEN);
        var registries = helper.getLevel().registryAccess();
        NeoForge.EVENT_BUS.post(new DataMapsUpdatedEvent(
                registries,
                registries.registryOrThrow(Registries.ENTITY_TYPE),
                DataMapsUpdatedEvent.UpdateCause.SERVER_RELOAD));
        assertTrue(helper, "⭐ given it now", IESEntity.of(boss).esMount(BY_TYPE) != null);
        boss.discard();
        helper.succeed();
    }

    // ---- keeping up with the packs ----

    @GameTest(template = "empty")
    public static void whatIsGivenFollowsThePackAndLeavesWhatWasChangedByHand(GameTestHelper helper) {
        register();
        LivingEntity body = golem(helper);
        IESEntity worn = IESEntity.of(body);
        DefaultMounts.settle(body, List.of(entry("hat", HAT, null), entry("coat", COAT, ESMountFlags.SKIN)));
        assertEq(helper, "⭐ both on", 2, worn.esMounts().size());
        assertEq(
                helper,
                "⭐ worn as the prefab says, giving way",
                ESMountFlags.HIDE_SELF_RENDER | ESMountFlags.FALLBACK,
                worn.esMount("hat").flags());
        assertEq(
                helper,
                "⭐ or as the pack says",
                ESMountFlags.SKIN | ESMountFlags.FALLBACK,
                worn.esMount("coat").flags());

        // the same again, and after a save: nothing happens
        ESMounts before = body.getData(ESAttachments.MOUNTS);
        DefaultMounts.settle(body, List.of(entry("hat", HAT, null), entry("coat", COAT, ESMountFlags.SKIN)));
        assertTrue(helper, "⭐ nothing is touched", body.getData(ESAttachments.MOUNTS) == before);

        // changed by the pack: the coat is another prefab, the hat is worn otherwise
        DefaultMounts.settle(body, List.of(entry("hat", HAT, ESMountFlags.NONE), entry("coat", HAT, null)));
        assertEq(
                helper,
                "⭐ the hat follows",
                ESMountFlags.FALLBACK,
                worn.esMount("hat").flags());
        assertEq(helper, "⭐ the coat too", HAT, worn.esMount("coat").prefab());

        // taken off by hand, and put on otherwise by hand
        worn.removeESMount("hat");
        worn.addESMount(new ESMount("coat", COAT, ESMountFlags.NONE));
        DefaultMounts.settle(body, List.of(entry("hat", COAT, null), entry("coat", HAT, ESMountFlags.SKIN)));
        assertTrue(helper, "⭐ off stays off", worn.esMount("hat") == null);
        assertEq(
                helper,
                "⭐ and another prefab under the id stays",
                COAT,
                worn.esMount("coat").prefab());

        // no longer given: only what it was given goes
        DefaultMounts.settle(body, List.of());
        assertTrue(helper, "⭐ what somebody put on is theirs", worn.esMount("coat") != null);
        worn.removeESMount("coat");
        DefaultMounts.settle(body, List.of(entry("hat", HAT, null)));
        assertTrue(helper, "given again after a time without: on", worn.esMount("hat") != null);
        DefaultMounts.settle(body, List.of());
        assertTrue(helper, "⭐ and off with the pack", worn.esMounts().isEmpty());

        // something under the id before it is given
        worn.addESMount(new ESMount("hat", COAT, ESMountFlags.NONE));
        DefaultMounts.settle(body, List.of(entry("hat", HAT, null)));
        assertEq(
                helper,
                "⭐ what is worn already is left",
                COAT,
                worn.esMount("hat").prefab());
        worn.removeESMount("hat");
        DefaultMounts.settle(body, List.of());

        // the very prefab that is given, put on by hand in its place
        DefaultMounts.settle(body, List.of(entry("hat", HAT, null)));
        worn.addESMount(new ESMount("hat", HAT, ESMountFlags.NONE));
        DefaultMounts.settle(body, List.of(entry("hat", HAT, null)));
        assertEq(
                helper,
                "⭐ worn as it was put on",
                ESMountFlags.NONE,
                worn.esMount("hat").flags());
        DefaultMounts.settle(body, List.of());
        assertTrue(helper, "⭐ and not taken for the pack's", worn.esMount("hat") != null);
        body.discard();
        helper.succeed();
    }

    /** A mob that turns into another keeps what it wore and has what its new kind gives, not its old one's. */
    @GameTest(template = "empty")
    public static void aMobThatTurnsIntoAnotherWearsItsNewKinds(GameTestHelper helper) {
        register();
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 1));
        DefaultMounts.settle(zombie, List.of(entry("hat", HAT, null)));
        IESEntity.of(zombie).addESMount(new ESMount("own", COAT, ESMountFlags.NONE));
        Drowned drowned = zombie.convertTo(EntityType.DROWNED, true);
        EventHooks.onLivingConvert(zombie, drowned);
        assertTrue(
                helper,
                "⭐ the zombies' hat is gone, its own coat is not",
                IESEntity.of(drowned).esMount("hat") == null
                        && IESEntity.of(drowned).esMount("own") != null);

        // what the new kind had been given as it came in is there still, after the old one's was copied over it
        Zombie other = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 1));
        IESEntity.of(other).addESMount(new ESMount("own", COAT, ESMountFlags.NONE));
        Mob boss = other.convertTo(EntityType.WITHER, true);
        assertTrue(helper, "given it as it comes in", IESEntity.of(boss).esMount(BY_TYPE) != null);
        EventHooks.onLivingConvert(other, boss);
        assertTrue(
                helper,
                "⭐ and wears it with what the old one wore",
                IESEntity.of(boss).esMount(BY_TYPE) != null
                        && IESEntity.of(boss).esMount("own") != null);
        drowned.discard();
        boss.discard();

        // one that wears nothing has nothing copied over what the new one was given
        Zombie bare = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        DefaultMounts.settle(bare, List.of(entry(BY_TYPE, HAT, null)));
        IESEntity.of(bare).removeESMount(BY_TYPE);
        boss = bare.convertTo(EntityType.WITHER, true);
        EventHooks.onLivingConvert(bare, boss);
        assertTrue(
                helper, "⭐ taken off by hand, it stays off", IESEntity.of(boss).esMount(BY_TYPE) == null);
        boss.discard();
        helper.succeed();
    }

    /** A player set down in a sandbox and brought back is given there and here, rather than taken for one who took it off. */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    public static void aPlayerUndressedForATripIsGivenItWhereItGoes(GameTestHelper helper) {
        register();
        ServerPlayer player = SceneGameTest.player(helper);
        try {
            List<DefaultMounts.Entry> gives = List.of(entry("hat", HAT, null));
            DefaultMounts.settle(player, gives);
            PlayerTrips.unmountNow(player);
            assertTrue(helper, "undressed", IESEntity.of(player).esMounts().isEmpty());
            DefaultMounts.settle(player, gives);
            assertTrue(helper, "⭐ given again", IESEntity.of(player).esMount("hat") != null);
        } finally {
            SceneGameTest.leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_default_mounts_scene", timeoutTicks = SceneGameTest.CLOSE_TICKS)
    public static void inAScenesEditLevelNothingIsGiven(GameTestHelper helper) {
        ServerPlayer player = SceneGameTest.player(helper);
        SandboxLevel level = SceneGameTest.open(
                player,
                new SceneSettings(SceneBackground.FLAT, new BoundingBox(-16, 0, -16, 15, 31, 15), 6000),
                SceneTerrain.EMPTY);
        assertTrue(helper, "an edit level", level != null);
        var key = level.dimension();
        Mob boss = EntityType.WITHER.create(level);
        boss.setPos(0.5, 5, 0.5);
        level.addFreshEntity(boss);
        assertTrue(
                helper,
                "⭐ an object of a scene is as it was put down",
                IESEntity.of(boss).esMounts().isEmpty());
        helper.startSequence()
                .thenExecute(() -> SceneGameTest.leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(SceneGameTest.keptFor(player)))
                .thenWaitUntil(() -> SceneGameTest.assertGone(helper, key))
                .thenSucceed();
    }

    // ---- an ability system on the body's own numbers ----

    @GameTest(template = "empty")
    public static void theSystemStartsAtTheBodysNumbersAndFollowsThem(GameTestHelper helper) {
        LivingEntity golem = golem(helper);
        float attack = (float) golem.getAttributeValue(Attributes.ATTACK_DAMAGE);
        golem.setHealth(60f);
        AbilitySystemComponent system = poise(golem);
        assertVitals(helper, "⭐ as it was", golem, 60f, 100f);
        assertEq(helper, "⭐ its attack is the system's", attack, system.attribute(AttributeSets.ATTACK_POWER), EPS);
        assertEq(
                helper,
                "⭐ its knockback resistance too",
                1f,
                system.attribute(AttributeSets.KNOCKBACK_RESISTANCE),
                EPS);
        assertEq(helper, "and nothing of ours on it", attack, value(golem, Attributes.ATTACK_DAMAGE), EPS);

        int stronger = system.applyEffect(
                new EffectSpec(
                        EffectDef.builder("estest:default_stronger")
                                .infinite()
                                .modifier(EffectModifier.of(AttributeSets.ATTACK_POWER, ModOp.ADD_BASE, 5f))
                                .build(),
                        1,
                        EffectContext.NONE,
                        null),
                0);
        assertEq(helper, "⭐ five more from an effect", attack + 5f, value(golem, Attributes.ATTACK_DAMAGE), EPS);
        golem.getAttribute(Attributes.ATTACK_DAMAGE)
                .addTransientModifier(new AttributeModifier(
                        ResourceLocation.fromNamespaceAndPath("estest", "sword"),
                        4d,
                        AttributeModifier.Operation.ADD_VALUE));
        ESLevelRuntime.tick(golem);
        assertEq(helper, "⭐ a sword's four in the system", attack + 9f, power(system), EPS);
        assertEq(helper, "and once in Minecraft's", attack + 9f, value(golem, Attributes.ATTACK_DAMAGE), EPS);
        system.effects().remove(stronger);
        golem.getAttribute(Attributes.ATTACK_DAMAGE)
                .removeModifier(ResourceLocation.fromNamespaceAndPath("estest", "sword"));
        ESLevelRuntime.tick(golem);
        assertEq(helper, "⭐ all of it gone", attack, power(system), EPS);
        assertEq(helper, "on both sides", attack, value(golem, Attributes.ATTACK_DAMAGE), EPS);

        // past what the system's own goes to, and back: netherite on what stands firm already
        ResourceLocation plate = ResourceLocation.fromNamespaceAndPath("estest", "plate");
        golem.getAttribute(Attributes.KNOCKBACK_RESISTANCE)
                .addTransientModifier(new AttributeModifier(plate, 0.4d, AttributeModifier.Operation.ADD_VALUE));
        ESLevelRuntime.tick(golem);
        golem.getAttribute(Attributes.KNOCKBACK_RESISTANCE).removeModifier(plate);
        ESLevelRuntime.tick(golem);
        assertEq(helper, "⭐ as firm as before it", 1f, system.attribute(AttributeSets.KNOCKBACK_RESISTANCE), EPS);
        assertEq(helper, "⭐ and the golem", 1f, value(golem, Attributes.KNOCKBACK_RESISTANCE), EPS);

        golem.getAttribute(Attributes.MAX_HEALTH).setBaseValue(150d);
        ESLevelRuntime.tick(golem);
        assertVitals(helper, "⭐ made bigger by somebody else", golem, 60f, 150f);
        assertEq(helper, "and the system with it", 150f, system.attribute(AttributeSets.MAX_HEALTH), EPS);
        golem.discard();
        helper.succeed();
    }

    /** What its sets do to it at once is worked out on the body's numbers, not on the sets' own. */
    @GameTest(template = "empty")
    public static void anEffectOfItsSetsWorksOnTheBodysNumbers(GameTestHelper helper) {
        register();
        LivingEntity golem = golem(helper);
        float attack = (float) golem.getAttributeValue(Attributes.ATTACK_DAMAGE);
        IESEntity.of(golem).addESMount(new ESMount(BY_TYPE, DOUBLED, ESMountFlags.FALLBACK));
        ESLevelRuntime.tick(golem);
        AbilitySystemComponent system = AbilitySystems.of(golem);
        assertEq(helper, "⭐ twice the golem's attack", 2f * attack, power(system), EPS);
        ESLevelRuntime.tick(golem);
        assertEq(helper, "still", 2f * attack, power(system), EPS);
        assertVitals(helper, "its health as it was", golem, 100f, 100f);
        golem.discard();
        helper.succeed();
    }

    // ---- the poise body ----

    @GameTest(template = "empty")
    public static void aPoiseBodyIsStaggeredOnceItsPoiseIsWornOut(GameTestHelper helper) {
        LivingEntity golem = golem(helper);
        AbilitySystemComponent system = poise(golem);
        ESLevelRuntime.tick(golem);
        assertTrue(helper, "in super armour", system.hasTag(EsGameplayTags.STATE_SUPER_ARMOR));
        assertTrue(helper, "⭐ a stagger refused", apply(system, StandardEffects.STAGGER) < 0);
        for (int i = 0; i < 9; i++) {
            apply(system, StandardEffects.POISE_DAMAGE);
        }
        assertEq(helper, "nearly worn out", 10f, system.attribute(AttributeSets.POISE), EPS);
        assertTrue(helper, "and no control yet", apply(system, StandardEffects.STUN) < 0);
        apply(system, StandardEffects.POISE_DAMAGE);
        assertTrue(
                helper,
                "⭐ broken, it staggers",
                system.hasTag(EsGameplayTags.STATE_POISE_BROKEN)
                        && system.hasTag(EsGameplayTags.STATE_CC_STAGGERED)
                        && system.hasTag(EsGameplayTags.STATE_MOVEMENT_STOPPED));
        assertTrue(helper, "⭐ out of its super armour", !system.hasTag(EsGameplayTags.STATE_SUPER_ARMOR));
        assertTrue(helper, "⭐ and open to the others", apply(system, StandardEffects.STUN) >= 0);
        for (int i = 0; i < 38; i++) {
            ESLevelRuntime.tick(golem);
        }
        assertTrue(helper, "for nearly two seconds", system.hasTag(EsGameplayTags.STATE_CC_STAGGERED));
        for (int i = 0; i < 4; i++) {
            ESLevelRuntime.tick(golem);
        }
        assertTrue(helper, "⭐ then it stands again", !system.hasTag(EsGameplayTags.STATE_CC));
        assertTrue(helper, "⭐ in its super armour", system.hasTag(EsGameplayTags.STATE_SUPER_ARMOR));
        assertEq(helper, "⭐ its poise full", 100f, system.attribute(AttributeSets.POISE), EPS);
        assertTrue(helper, "⭐ and refuses the next", apply(system, StandardEffects.STAGGER) < 0);

        apply(system, StandardEffects.POISE_DAMAGE);
        for (int i = 0; i < 100; i++) {
            ESLevelRuntime.tick(golem);
        }
        assertEq(helper, "left alone it comes back", 100f, system.attribute(AttributeSets.POISE), EPS);
        system.removeActiveEffectsWithTags(GameplayTagContainer.of(EsGameplayTags.EFFECT_BUFF));
        assertTrue(helper, "nothing that takes buffs takes it", system.hasTag(EsGameplayTags.STATE_SUPER_ARMOR));
        golem.discard();
        helper.succeed();
    }

    // ---- giving way ----

    /** A character put on a mob whose kind has an ability system of its own is that character, and back when it goes. */
    @GameTest(template = "empty")
    public static void anAbilitySystemThatGivesWayLeavesTheBodyToTheOther(GameTestHelper helper) {
        register();
        LivingEntity golem = golem(helper);
        // by hand, worn as one its kind gives: that would go as it is loaded below, no pack giving a golem any
        IESEntity.of(golem).addESMount(new ESMount(BY_TYPE, BodyPresets.POISE, ESMountFlags.FALLBACK));
        ESLevelRuntime.tick(golem);
        AbilitySystemComponent under = AbilitySystems.of(golem);
        double firm = golem.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE);
        assertEq(helper, "its own", 1d, firm, EPS);

        IESEntity.of(golem).addESMount(new ESMount("character", CHARACTER, ESMountFlags.NONE));
        ESLevelRuntime.tick(golem);
        AbilitySystemComponent over = AbilitySystems.of(golem);
        assertTrue(helper, "⭐ the character's is the body's", over != null && over != under);
        assertVitals(helper, "⭐ and its health the body's", golem, 400f, 400f);
        assertEq(helper, "⭐ its armour on the body", 7f, value(golem, Attributes.ARMOR), EPS);
        assertTrue(helper, "a stagger lands on it", apply(over, StandardEffects.STAGGER) >= 0);
        for (int i = 0; i < 5; i++) {
            ESLevelRuntime.tick(golem);
        }
        assertEq(helper, "⭐ still, tick after tick", 7f, value(golem, Attributes.ARMOR), EPS);
        assertVitals(helper, "and its health", golem, 400f, 400f);
        assertTrue(
                helper,
                "nothing of the other's super armour",
                golem.getAttribute(Attributes.KNOCKBACK_RESISTANCE).getModifier(VanillaAttributeBridge.SUPER_ARMOR_ID)
                        == null);

        // both built in one pass, the one that gives way first
        golem.setHealth(350f);
        CompoundTag saved = golem.saveWithoutId(new CompoundTag());
        golem.discard();
        IronGolem loaded = EntityType.IRON_GOLEM.create(helper.getLevel());
        loaded.load(saved);
        helper.getLevel().addFreshEntity(loaded);
        ESLevelRuntime.tick(loaded);
        assertVitals(helper, "⭐ loaded, as it was saved", loaded, 350f, 400f);
        assertEq(helper, "with its armour", 7f, value(loaded, Attributes.ARMOR), EPS);

        IESEntity.of(loaded).removeESMount("character");
        ESLevelRuntime.tick(loaded);
        ESLevelRuntime.tick(loaded);
        AbilitySystemComponent back = AbilitySystems.of(loaded);
        assertTrue(helper, "⭐ the character gone, its kind's again", back != null);
        assertTrue(helper, "in super armour", back.hasTag(EsGameplayTags.STATE_SUPER_ARMOR));
        assertTrue(
                helper,
                "⭐ on Minecraft's side too",
                loaded.getAttribute(Attributes.KNOCKBACK_RESISTANCE).getModifier(VanillaAttributeBridge.SUPER_ARMOR_ID)
                        != null);
        assertEq(helper, "the character's armour gone", 0f, value(loaded, Attributes.ARMOR), EPS);
        assertVitals(
                helper,
                "⭐ and both sides agree",
                loaded,
                back.attribute(AttributeSets.HEALTH),
                back.attribute(AttributeSets.MAX_HEALTH));
        assertTrue(helper, "it is as alive as it was: " + loaded.getHealth(), loaded.getHealth() >= 100f);
        loaded.discard();
        helper.succeed();
    }

    /** The one that leaves the body to another does nothing to it, and is told of nothing the other is. */
    @GameTest(template = "empty")
    public static void anAbilitySystemThatStandsAsideKeepsToItself(GameTestHelper helper) {
        register();
        LivingEntity golem = golem(helper);
        IESEntity.of(golem).addESMount(new ESMount(BY_TYPE, BodyPresets.POISE, ESMountFlags.FALLBACK));
        ESLevelRuntime.tick(golem);
        AbilitySystemComponent under = AbilitySystems.of(golem);
        IESEntity.of(golem).addESMount(new ESMount("character", CHARACTER, ESMountFlags.NONE));
        ESLevelRuntime.tick(golem);
        AbilitySystemComponent over = AbilitySystems.of(golem);
        assertTrue(helper, "it stands aside", under.isStandingAside() && !over.isStandingAside());

        under.applyEffect(
                new EffectSpec(
                        EffectDef.builder("estest:default_drain")
                                .infinite()
                                .every(0.05f, true)
                                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -30f))
                                .build(),
                        1,
                        EffectContext.NONE,
                        null),
                0);
        for (int i = 0; i < 5; i++) {
            ESLevelRuntime.tick(golem);
        }
        assertVitals(helper, "⭐ a drain on it is not the body's", golem, 400f, 400f);

        // the character's switched off and on again
        ESEntityRuntime runtime = ESEntityRuntime.of(golem);
        over.setEnabled(false);
        assertTrue(
                helper,
                "⭐ switched off, the other is the body's",
                runtime.findCached(AbilitySystemComponent.class) == under);
        ESLevelRuntime.tick(golem);
        assertTrue(helper, "and knows it", !under.isStandingAside());
        over.setEnabled(true);
        assertTrue(helper, "⭐ on again, it is not", runtime.findCached(AbilitySystemComponent.class) == over);
        ESLevelRuntime.tick(golem);
        assertTrue(helper, "and knows that", under.isStandingAside());
        assertEq(helper, "the character's armour back", 7f, value(golem, Attributes.ARMOR), EPS);

        Zombie killer = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(4, 2, 4));
        IESEntity.of(killer).addESMount(new ESMount("character", CHARACTER, ESMountFlags.NONE));
        ESLevelRuntime.tick(killer);
        List<GameplayEventData> kills = new ArrayList<>();
        AbilitySystems.of(killer).addEventListener(EsGameplayTags.EVENT_KILL, kills::add);
        List<GameplayEventData> deaths = new ArrayList<>();
        under.addEventListener(EsGameplayTags.EVENT_DEATH, deaths::add);
        over.addEventListener(EsGameplayTags.EVENT_DEATH, deaths::add);
        golem.hurt(golem.damageSources().mobAttack(killer), 100_000f);
        assertTrue(helper, "it is dead", golem.isDeadOrDying());
        assertEq(helper, "⭐ one kill", 1, kills.size());
        assertEq(helper, "⭐ and one death", 1, deaths.size());
        assertTrue(helper, "both know they are dead", under.hasTag(EsGameplayTags.STATE_DEAD));
        killer.discard();
        golem.discard();
        helper.succeed();
    }

    /** What a prefab with an ability system of its own gives goes to the body's where there is one, and to its own else. */
    @GameTest(template = "empty")
    public static void whatOneThatStandsAsideGivesIsTheBodys(GameTestHelper helper) {
        register();
        LivingEntity golem = golem(helper);
        IESEntity.of(golem).addESMount(new ESMount("kit", KIT, ESMountFlags.ADDITIVE | ESMountFlags.FALLBACK));
        ESLevelRuntime.tick(golem);
        AbilitySystemComponent own = AbilitySystems.of(golem);
        assertTrue(
                helper, "alone, it gives to its own", own.grantedAttributeSets().contains(KIT_SET));

        IESEntity.of(golem).addESMount(new ESMount("character", CHARACTER, ESMountFlags.NONE));
        ESLevelRuntime.tick(golem);
        ESLevelRuntime.tick(golem);
        AbilitySystemComponent bodys = AbilitySystems.of(golem);
        assertTrue(helper, "another is the body's", bodys != own && own.isStandingAside());
        assertTrue(helper, "⭐ given to that", bodys.grantedAttributeSets().contains(KIT_SET));
        assertTrue(
                helper, "⭐ and taken from its own", !own.grantedAttributeSets().contains(KIT_SET));
        assertTrue(helper, "⭐ which its objects find too", AbilitySystems.of(own.owner()) == bodys);

        IESEntity.of(golem).removeESMount("character");
        ESLevelRuntime.tick(golem);
        ESLevelRuntime.tick(golem);
        assertTrue(
                helper,
                "⭐ the body's gone, its own again",
                AbilitySystems.of(golem) == own && own.grantedAttributeSets().contains(KIT_SET));
        golem.discard();

        LivingEntity second = golem(helper);
        IESEntity.of(second).addESMount(new ESMount("character", CHARACTER, ESMountFlags.NONE));
        ESLevelRuntime.tick(second);
        IESEntity.of(second).addESMount(new ESMount("kit", KIT, ESMountFlags.ADDITIVE | ESMountFlags.FALLBACK));
        ESLevelRuntime.tick(second);
        ESLevelRuntime.tick(second);
        assertTrue(
                helper,
                "⭐ put on beside one",
                AbilitySystems.of(second).grantedAttributeSets().contains(KIT_SET));
        second.discard();
        helper.succeed();
    }

    /** A character given to a whole kind is that kind's body whatever it holds, until another character is put on it. */
    @GameTest(template = "empty")
    public static void aCharacterOfItsKindIsTheBodyUntilAnotherIsPutOn(GameTestHelper helper) {
        register();
        LivingEntity golem = golem(helper);
        IESEntity worn = IESEntity.of(golem);
        worn.addESMount(new ESMount("sword", DOLL, ESMountFlags.NONE));
        ESLevelRuntime.tick(golem);
        ESEntityRuntime runtime = ESEntityRuntime.of(golem);
        assertTrue(helper, "alone, the sword's blueprint", isBlueprintOf(runtime.instance("sword"), runtime));

        DefaultMounts.settle(golem, List.of(entry("look", DOLL, null)));
        ESLevelRuntime.tick(golem);
        PrefabInstance look = runtime.instance("look");
        assertTrue(helper, "given it", look != null && worn.esMount("look").givesWay());
        assertTrue(helper, "⭐ drawn as it", runtime.bodyTree() == look);
        assertTrue(helper, "⭐ and its blueprint the body's, not the sword's", isBlueprintOf(look, runtime));
        assertTrue(helper, "its AI the character's", ESMounts.of(golem).suppressesHostAi());

        worn.addESMount(new ESMount(ESMount.BODY, DOLL, ESMountFlags.SKIN));
        ESLevelRuntime.tick(golem);
        PrefabInstance body = runtime.instance(ESMount.BODY);
        assertTrue(helper, "⭐ the other put on: drawn as that", runtime.bodyTree() == body);
        assertTrue(helper, "⭐ and its blueprint", isBlueprintOf(body, runtime));
        assertTrue(helper, "⭐ nothing left of the first", runtime.instance("look") == null && look.isDestroyed());
        assertTrue(helper, "which is worn all the same", worn.esMount("look") != null);
        assertTrue(helper, "nor holding the golem's own AI", !ESMounts.of(golem).suppressesHostAi());

        // both there from the start
        CompoundTag saved = golem.saveWithoutId(new CompoundTag());
        IronGolem loaded = EntityType.IRON_GOLEM.create(helper.getLevel());
        loaded.load(saved);
        ESLevelRuntime.tick(loaded);
        ESEntityRuntime again = ESEntityRuntime.of(loaded);
        assertTrue(
                helper,
                "⭐ loaded, it is not built either",
                again.instance("look") == null && again.bodyTree() == again.instance(ESMount.BODY));
        loaded.discard();

        worn.removeESMount(ESMount.BODY);
        ESLevelRuntime.tick(golem);
        look = runtime.instance("look");
        assertTrue(helper, "⭐ and back", look != null && runtime.bodyTree() == look);
        assertTrue(helper, "⭐ with its blueprint", isBlueprintOf(look, runtime));
        golem.discard();
        helper.succeed();
    }

    // ---- helpers ----

    private static void register() {
        Prefabs.register(HAT, () -> {
            ESObject root = new ESObject("Hat");
            root.setWornAs(ESMountFlags.HIDE_SELF_RENDER);
            return root;
        });
        Prefabs.register(COAT, () -> new ESObject("Coat"));
        Prefabs.register(DOLL, () -> {
            ESObject root = new ESObject("Doll");
            root.setWornAs(ESMountFlags.REPLACE);
            root.addComponent(new AnimationBlueprintComponent());
            return root;
        });
        GameplayEffects.register(EffectDef.builder(DOUBLE_ATTACK)
                .modifier(EffectModifier.of(AttributeSets.ATTACK_POWER, ModOp.MULTIPLY_ADDITIVE, 2f))
                .build());
        AbilitySets.register(
                DOUBLED.toString(),
                new AbilitySetDef(DOUBLED.toString(), List.of(), EffectEntry.of(List.of(DOUBLE_ATTACK)), List.of()));
        Prefabs.register(DOUBLED, () -> {
            ESObject root = new ESObject("Doubled");
            AbilitySystemComponent system = root.addComponent(new AbilitySystemComponent());
            system.setKeepsBodyNumbers(true);
            system.setAbilitySetRefs(List.of(DOUBLED.toString()));
            return root;
        });
        AttributeSets.register(AttributeSetDef.of(
                CHARACTER_VITALS,
                AttributeDef.atLeast(AttributeSets.MAX_HEALTH, 400f, 1f),
                AttributeDef.atLeast(AttributeSets.HEALTH, 400f, 0f).withMaxAttribute(AttributeSets.MAX_HEALTH),
                AttributeDef.atLeast(AttributeSets.ARMOR, 7f, 0f)));
        AttributeSets.register(AttributeSetDef.of(KIT_SET, AttributeDef.atLeast("estest:default_grip", 10f, 0f)));
        Prefabs.register(KIT, () -> {
            ESObject root = new ESObject("Kit");
            root.addComponent(new AbilitySystemComponent()).setKeepsBodyNumbers(true);
            root.addComponent(new AbilityGrantComponent()).setAttributeSetRefs(List.of(KIT_SET));
            return root;
        });
        Prefabs.register(CHARACTER, () -> {
            ESObject root = new ESObject("Character");
            AbilitySystemComponent system = root.addComponent(new AbilitySystemComponent());
            system.setAttributeSets(List.of(CHARACTER_VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA));
            return root;
        });
    }

    private static DefaultMounts.Entry entry(String id, ResourceLocation prefab, @Nullable Integer flags) {
        return new DefaultMounts.Entry(id, prefab, flags);
    }

    private static LivingEntity golem(GameTestHelper helper) {
        buildFloor(helper);
        return helper.spawnWithNoFreeWill(EntityType.IRON_GOLEM, new BlockPos(2, 2, 2));
    }

    /** The built-in poise body put on it as its kind's. */
    private static AbilitySystemComponent poise(Entity body) {
        DefaultMounts.settle(body, List.of(entry(BY_TYPE, BodyPresets.POISE, null)));
        ESLevelRuntime.tick(body);
        return AbilitySystems.of(body);
    }

    private static int apply(AbilitySystemComponent system, String effect) {
        return system.applyEffect(new EffectSpec(GameplayEffects.def(effect), 1, EffectContext.NONE, null), 0);
    }

    private static boolean isBlueprintOf(PrefabInstance tree, ESEntityRuntime entity) {
        AnimationBlueprintComponent found = entity.find(AnimationBlueprintComponent.class);
        return found.owner().tree() == tree && entity.findCached(AnimationBlueprintComponent.class) == found;
    }

    private static float power(AbilitySystemComponent system) {
        return system.attribute(AttributeSets.ATTACK_POWER);
    }

    private static float value(LivingEntity body, Holder<Attribute> attribute) {
        return (float) body.getAttributeValue(attribute);
    }

    private static void assertVitals(
            GameTestHelper helper, String label, LivingEntity body, float health, float maxHealth) {
        assertEq(helper, label + ": health", health, body.getHealth(), EPS);
        assertEq(helper, label + ": max health", maxHealth, body.getMaxHealth(), EPS);
    }
}
