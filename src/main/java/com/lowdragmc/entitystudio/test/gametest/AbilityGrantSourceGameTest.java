package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.state.ESStateShadow;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagAssetInterface;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataTypes;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.NetObjects;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.lowdraglib2.Platform;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>What an ability puts into the effects it makes, from its grant</b> — doc 33 §36.1 (36a): its asset tags, its grant's
 * dynamic source tags, set-by-caller numbers and source object, what an effect's grant carries over from the effect, and
 * how much of it reaches the owner's client. Each against Unreal 5.8's {@code MakeOutgoingGameplayEffectSpec},
 * {@code ApplyAbilityTagsToGameplayEffectSpec}, {@code MakeEffectContext}, {@code FGameplayAbilitySpec} and
 * {@code UAbilitiesGameplayEffectComponent}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilityGrantSourceGameTest {

    private static final GameplayTag ASSET = GameplayTag.of("test.source.asset");
    private static final GameplayTag DYNAMIC = GameplayTag.of("test.source.dynamic");
    private static final GameplayTag OWNED = GameplayTag.of("test.source.owned");
    private static final GameplayTag EXTRA = GameplayTag.of("test.source.extra");
    private static final GameplayTag NUMBER = GameplayTag.of("test.source.number");
    private static final GameplayTag OTHER_NUMBER = GameplayTag.of("test.source.other_number");

    /** Lasting, and changing nothing: there to be looked at, context and all. */
    private static final EffectDef STAIN = GameplayEffects.define(
            EffectDef.builder("estest:source_stain").lasting(30f).build());

    private AbilityGrantSourceGameTest() {}

    /** Something a grant came from that owns tags — Unreal's object implementing {@code IGameplayTagAssetInterface}. */
    private record Tagged(GameplayTag owned) implements GameplayTagAssetInterface {
        @Override
        public void getOwnedGameplayTags(GameplayTagContainer into) {
            into.add(owned);
        }
    }

    private static AbilitySystemComponent body() {
        return loaded(new AbilitySystemComponent());
    }

    private static AbilityDef ability(String name, AbilitySettings settings, Supplier<GameplayAbility> body) {
        return GameplayAbilities.define("estest:source_" + name, settings, body);
    }

    private static AbilitySettings tagged(GameplayTag tag) {
        return AbilitySettings.of(GameplayTagContainer.of(tag), null, null, null, null, "", "");
    }

    /**
     * ⭐⭐⭐ <b>A spec an ability makes carries its asset tags and its grant's dynamic source tags, source object's tags and
     * numbers, and says where it came from</b> — Unreal's {@code ApplyAbilityTagsToGameplayEffectSpec}
     * ({@code GameplayAbility.cpp:1381-1403}) into the spec's source tags, its set-by-caller copy ({@code :1372-1375}) and
     * {@code MakeEffectContext}'s source object ({@code :1922}) — all in place before Edit Spec Values ({@code :1376}).
     * With the grant gone, only the ability's own tags.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpecCarriesTheAbilitysTagsAndItsGrants(GameTestHelper helper) {
        List<String> editing = new ArrayList<>();
        AbilityDef def = ability("carries", tagged(ASSET), () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {}

            @Override
            public void editSpecValues(AbilityActivation run, EffectSpec spec) {
                editing.add(spec.sourceSpecTags().hasTagExact(ASSET) + " "
                        + spec.callerMagnitudes().get(NUMBER));
            }
        });
        Tagged source = new Tagged(OWNED);
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(AbilitySpec.Grant.of(def)
                .withLevel(2)
                .withSourceObject(source)
                .withDynamicSpecSourceTags(GameplayTagContainer.of(DYNAMIC))
                .withSetByCallerTagMagnitudes(Map.of(NUMBER, 7f)));
        assertTrue(helper, "it starts", system.tryActivateAbility(handle));
        AbilityActivation run = system.activation(handle);

        EffectSpec made = run.makeOutgoingGameplayEffectSpec(STAIN, 1, run.makeEffectContext());
        assertTrue(
                helper,
                "⭐ the ability's asset tags, as its source's",
                made.sourceSpecTags().hasTagExact(ASSET));
        assertTrue(
                helper,
                "⭐ the grant's dynamic source tags",
                made.sourceSpecTags().hasTagExact(DYNAMIC));
        assertTrue(
                helper, "⭐ the source object's own tags", made.sourceSpecTags().hasTagExact(OWNED));
        assertTrue(
                helper,
                "what a requirement on the source reads",
                made.aggregatedSourceTags().hasTagExact(DYNAMIC));
        assertEq(helper, "⭐ the grant's numbers", 7f, made.callerMagnitudes().get(NUMBER));
        assertTrue(helper, "⭐ and where it came from", made.context().sourceObject() == source);
        assertEq(helper, "⭐ all of it already there for Edit Spec Values", List.of("true 7.0"), editing);
        assertTrue(
                helper,
                "the ability's own context says so too",
                run.makeEffectContext().sourceObject() == source
                        && run.getContextFromOwner(null).sourceObject() == source);
        assertTrue(
                helper,
                "and its graph's",
                system.scriptEffectContext(ScriptContext.of(system.owner(), system, 0f, null, run))
                                .sourceObject()
                        == source);

        system.clearAbility(handle);
        EffectSpec orphaned = run.makeOutgoingGameplayEffectSpec(STAIN, 1, run.makeEffectContext());
        assertTrue(
                helper,
                "⭐ its grant gone: the ability's own tags only",
                orphaned.sourceSpecTags().hasTagExact(ASSET)
                        && !orphaned.sourceSpecTags().hasTagExact(DYNAMIC)
                        && !orphaned.sourceSpecTags().hasTagExact(OWNED));
        assertTrue(
                helper,
                "no numbers, no source",
                orphaned.callerMagnitudes().get(NUMBER) == null
                        && orphaned.context().sourceObject() == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A Java ability may add to what its specs carry, and the grant's numbers still replace the spec's</b> —
     * Unreal's virtual {@code ApplyAbilityTagsToGameplayEffectSpec} ("likely to be overridden per project",
     * {@code GameplayAbility.h:212-213}), followed by the set-by-caller copy that overwrites what it merged
     * ({@code GameplayAbility.cpp:1372-1375}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aJavaAbilityAddsToWhatItsSpecsCarry(GameTestHelper helper) {
        AbilityDef def = ability("overrides", tagged(ASSET), () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {}

            @Override
            public void applyAbilityTagsToGameplayEffectSpec(
                    AbilityActivation run, EffectSpec spec, @Nullable AbilitySpec grant) {
                GameplayAbility.super.applyAbilityTagsToGameplayEffectSpec(run, spec, grant);
                spec.sourceSpecTags().add(EXTRA);
                spec.setByCaller(OTHER_NUMBER, 3f);
                spec.setByCallerName("kept", 5f);
            }
        });
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(AbilitySpec.Grant.of(def).withSetByCallerTagMagnitudes(Map.of(NUMBER, 7f)));
        system.tryActivateAbility(handle);
        AbilityActivation run = system.activation(handle);
        EffectSpec made = run.makeOutgoingGameplayEffectSpec(STAIN, 1, run.makeEffectContext());
        assertTrue(
                helper,
                "⭐ what it adds",
                made.sourceSpecTags().hasTagExact(EXTRA)
                        && made.sourceSpecTags().hasTagExact(ASSET));
        assertEq(helper, "the grant's numbers", 7f, made.callerMagnitudes().get(NUMBER));
        assertTrue(
                helper,
                "⭐ and a number it put in is replaced, as Unreal's is",
                made.callerMagnitudes().get(OTHER_NUMBER) == null);
        assertEq(
                helper,
                "⭐ but not a named one: Unreal replaces the tag numbers only",
                5f,
                made.callerMagnitudes().getByName("kept"));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>An ability an effect grants comes from what the effect came from, with the numbers it was given</b> — Unreal's
     * {@code GrantAbilities} ({@code AbilitiesGameplayEffectComponent.cpp:93-96}): the effect context's source object and
     * the effect spec's tag set-by-callers — not its named ones.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectsGrantComesFromWhatTheEffectCameFrom(GameTestHelper helper) {
        AbilityDef granted = ability("from_effect", AbilitySettings.NONE, () -> run -> {});
        EffectDef granting = GameplayEffects.define(EffectDef.builder("estest:source_granting")
                .lasting(30f)
                .component(new EffectComponents.GrantAbilities(
                        List.of(EffectComponents.GrantAbilities.AbilityGrant.of(granted.id()))))
                .build());
        Tagged source = new Tagged(OWNED);
        AbilitySystemComponent system = body();
        system.applyEffect(
                new EffectSpec(granting, 1, EffectContext.NONE.withSourceObject(source), null)
                        .setByCaller(NUMBER, 3f)
                        .setByCallerName("named", 4f),
                0);
        AbilitySpec grant = system.abilityNamed(granted.id());
        assertTrue(helper, "the effect granted it", grant != null);
        assertTrue(helper, "⭐ from the effect's source", grant.sourceObject() == source);
        assertEq(
                helper,
                "⭐ with its tag numbers, not its named ones",
                Map.of(NUMBER, 3f),
                Map.copyOf(grant.setByCallerTagMagnitudes()));
        system.tryActivateAbility(grant.handle());
        AbilityActivation run = system.activation(grant.handle());
        assertTrue(helper, "⭐ Get Current Source Object", run.getCurrentSourceObject() == source);
        assertTrue(
                helper,
                "⭐ Get Source Object Non Instanced, through the actor info",
                run.getSourceObjectNonInstanced(grant.handle(), run.getActorInfo()) == source);
        assertTrue(
                helper,
                "nothing for a grant it has not got, or no actor info",
                run.getSourceObjectNonInstanced(9999, run.getActorInfo()) == null
                        && run.getSourceObjectNonInstanced(grant.handle(), null) == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The owner's client is told a grant's source object and dynamic source tags, and their changes — not its
     * numbers</b> — Unreal replicates {@code SourceObject} and the dynamic source tags ({@code GameplayAbilitySpec.h:209-211,
     * 241-249}) and not {@code SetByCallerTagMagnitudes} ({@code :271-272}); and an effect's context carries its source
     * object across ({@code GameplayEffectTypes.h:334-337}). What cannot cross arrives as nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theOwnersClientIsToldTheGrantsSource(GameTestHelper helper) {
        AbilityDef def = ability("told", AbilitySettings.NONE, () -> run -> {});
        AbilitySystemComponent system = body();
        int sword = system.grantAbility(AbilitySpec.Grant.of(def)
                .withSourceObject(Items.DIAMOND_SWORD)
                .withDynamicSpecSourceTags(GameplayTagContainer.of(DYNAMIC))
                .withSetByCallerTagMagnitudes(Map.of(NUMBER, 7f)));
        int plain = system.grantAbility(AbilitySpec.Grant.of(def).withSourceObject(new Object()));
        AbilityCopies.Copy owner = loaded(new AbilityCopies.Copy(true));
        tell(system, owner);
        AbilitySpec told = owner.ability(sword);
        assertTrue(helper, "⭐ its source object", told.sourceObject() == Items.DIAMOND_SWORD);
        assertTrue(
                helper,
                "⭐ its dynamic source tags",
                told.dynamicSpecSourceTags().hasTagExact(DYNAMIC));
        assertTrue(
                helper,
                "⭐ not its numbers, as Unreal's are not sent",
                told.setByCallerTagMagnitudes().isEmpty());
        assertTrue(
                helper,
                "what cannot cross arrives as nothing",
                owner.ability(plain).sourceObject() == null);

        AbilitySpec spec = system.ability(sword);
        List<Integer> dirtied = new ArrayList<>();
        system.onAbilitySpecDirtied(changed -> dirtied.add(changed.handle()));
        system.clearStateDirty();
        spec.dynamicSpecSourceTags().add(EXTRA);
        spec.setSourceObject(Items.BOW);
        system.markAbilitySpecDirty(spec);
        assertTrue(helper, "⭐ marking it changed has the owner's client sent it", system.isStateDirty());
        assertEq(helper, "and is heard", List.of(sword), dirtied);
        tell(system, owner);
        assertTrue(
                helper,
                "⭐ a change to them is told too",
                owner.ability(sword).dynamicSpecSourceTags().hasTagExact(EXTRA)
                        && owner.ability(sword).sourceObject() == Items.BOW
                        && owner.ability(sword) == told);

        int stain =
                system.applyEffect(new EffectSpec(STAIN, 1, EffectContext.NONE.withSourceObject(Items.STICK), null), 0);
        tell(system, owner);
        ActiveEffect copy = null;
        for (ActiveEffect effect : owner.effects().list()) {
            if (effect.isMirror() && effect.def().id().equals(STAIN.id())) {
                copy = effect;
            }
        }
        assertTrue(
                helper,
                "⭐ an effect's context brings its source object across",
                stain > 0 && copy != null && copy.spec().context().sourceObject() == Items.STICK);
        helper.succeed();
    }

    /**
     * ⭐ <b>What can cross, and what it is found as</b> — {@link NetObjects}, Unreal's {@code IsSupportedForNetworking}: an
     * entity by its id, an item by its name, an object or a component of an entity's tree by the entity, the mount and its
     * ids there. Anything else — an item stack, which is a value with no identity to find again — does not cross. A cue's
     * parameters bring their context's source across with them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatCanCrossAndWhatItIsFoundAs(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        var blueprint = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), clipLibrary(), root -> {
            root.addChild(new ESObject("hand"));
        });
        frameThenTick(pig);
        var level = helper.getLevel();
        ESObject hand = blueprint.owner().findByPath("hand");
        ESComponent component = blueprint;

        assertTrue(helper, "⭐ an entity", NetObjects.read(NetObjects.write(pig), level) == pig);
        assertTrue(helper, "⭐ an item", NetObjects.read(NetObjects.write(Items.BOW), level) == Items.BOW);
        assertTrue(
                helper,
                "⭐ an object of an entity's tree",
                hand != null && NetObjects.read(NetObjects.write(hand), level) == hand);
        assertTrue(helper, "⭐ a component of one", NetObjects.read(NetObjects.write(component), level) == component);
        assertTrue(helper, "an item stack does not cross", NetObjects.write(new ItemStack(Items.BOW)) == null);
        assertTrue(helper, "nor anything else", NetObjects.write(new Object()) == null);
        GameplayCueParameters told = GameplayCueParameters.of(EffectContext.NONE.withSourceObject(Items.BOW));
        assertTrue(
                helper,
                "⭐ a cue's context brings its source across",
                GameplayCueParameters.read(told.write(level), level, null)
                                .effectContext()
                                .sourceObject()
                        == Items.BOW);
        CompoundTag gone = NetObjects.write(pig);
        pig.discard();
        assertTrue(helper, "an entity no longer there is found as nothing", NetObjects.read(gone, level) == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>One prefab mounted twice: each object is found in its own mount</b> — an instance keeps its prefab's ids, so
     * two mounts of one prefab have the same ones ({@code ESObject.copy}), and what names an object across the wire names
     * its mount too, as {@code ComponentAddress} does. Unreal's object crosses as itself
     * ({@code GameplayAbilitySpec.h:209-211}): the right hand's sword was found as the left's — as a source object, as the
     * volume a hit met, as a place to aim from and as what a cue plays on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPrefabMountedTwiceIsFoundInItsOwnMount(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        // one template, as a library hands one out: both mounts are copies of it
        ESObject template = new ESObject("weapon");
        ESObject blade = new ESObject("blade");
        blade.addComponent(new ColliderComponent());
        template.addChild(blade);
        PrefabInstance left = MoverPrefabs.giveBody(pig, ESMountFlags.ADDITIVE, () -> template);
        IESEntity.of(pig).addESMount(new ESMount("second", MoverPrefabs.REF, ESMountFlags.ADDITIVE));
        ESLevelRuntime.tick(pig);
        PrefabInstance right = ESEntityRuntime.instance(pig, "second");
        ESObject leftBlade = left == null ? null : left.root().findByPath("blade");
        ESObject rightBlade = right == null ? null : right.root().findByPath("blade");
        assertTrue(
                helper,
                "both mounted, with the same ids",
                leftBlade != null
                        && rightBlade != null
                        && leftBlade != rightBlade
                        && leftBlade.uuid().equals(rightBlade.uuid()));
        var level = helper.getLevel();
        assertTrue(
                helper,
                "⭐ each object is found in its own mount",
                NetObjects.read(NetObjects.write(rightBlade), level) == rightBlade
                        && NetObjects.read(NetObjects.write(leftBlade), level) == leftBlade);
        ColliderComponent leftEdge = leftBlade.getComponent(ColliderComponent.class);
        ColliderComponent rightEdge = rightBlade.getComponent(ColliderComponent.class);
        assertTrue(
                helper,
                "⭐ and each component",
                rightEdge != null
                        && leftEdge != null
                        && NetObjects.read(NetObjects.write(rightEdge), level) == rightEdge
                        && NetObjects.read(NetObjects.write(leftEdge), level) == leftEdge);

        CompoundTag hit = new CompoundTag();
        TargetDataTypes.writeHit(HitResult.found(pig, rightEdge, Vec3.ZERO, null, true), hit);
        assertTrue(
                helper,
                "⭐ the volume a hit met",
                TargetDataTypes.readHit(hit, level).volume() == rightEdge);
        CompoundTag aim = new CompoundTag();
        TargetDataTypes.writeLocation(TargetingLocation.of(rightBlade), aim);
        assertTrue(
                helper,
                "⭐ a place aimed from",
                TargetDataTypes.readLocation(aim, level).object() == rightBlade);
        CompoundTag cue =
                GameplayCueParameters.NONE.withTargetAttachComponent(rightBlade).write(level);
        assertTrue(
                helper,
                "⭐ and what a cue plays on, read by the other mount's body",
                GameplayCueParameters.read(cue, level, leftBlade).targetAttachComponent() == rightBlade);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A source that goes is gone at once, and what was sent of it does not change</b> — Unreal's weak pointer reads
     * null as soon as its actor is destroyed ({@code LevelActor.cpp:1055}, {@code WeakObjectPtr.h:215-218}); and a grant and
     * a held cue are sent as they are added ({@code MarkItemDirty}), so a source destroyed afterwards is no change to them.
     * Here every audit compares the bytes, and a change nobody declared is an error in the log.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSourceThatGoesIsGoneAndWhatWasSentStays(GameTestHelper helper) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(1, 2, 1));
        AbilityDef def = ability("goes", AbilitySettings.NONE, () -> run -> {});
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(def, 1, AbilitySpec.NO_INPUT, pig);
        EffectContext context = EffectContext.NONE.withSourceObject(pig);
        system.addGameplayCue(GameplayTag.of("gameplaycue.test.source.goes"), context);
        ESStateSchema<ESComponent> schema = system.stateSchema();
        ESStateShadow shadow = system.stateShadow(schema);
        long fields = schema.netMask() | schema.ownerMask();
        system.settleState();
        schema.capture(system, fields, shadow, new ESStateBytes());
        assertTrue(
                helper,
                "the source, while it is there",
                system.ability(handle).sourceObject() == pig && context.sourceObject() == pig);

        pig.discard();
        assertTrue(
                helper,
                "⭐ gone as it is removed, not when it is collected",
                system.ability(handle).sourceObject() == null && context.sourceObject() == null);
        system.settleState();
        assertEq(
                helper,
                "⭐ and nothing sent of it changed",
                0L,
                schema.capture(system, fields, shadow, new ESStateBytes()));

        // another body's ability system, and the object it sits on: gone as their tree is thrown away
        AbilitySystemComponent wearer = body();
        int fromComponent = system.grantAbility(def, 1, AbilitySpec.NO_INPUT, wearer);
        int fromObject = system.grantAbility(def, 1, AbilitySpec.NO_INPUT, wearer.owner());
        assertTrue(
                helper,
                "a component and an object, while their tree is there",
                system.ability(fromComponent).sourceObject() == wearer
                        && system.ability(fromObject).sourceObject() == wearer.owner());
        wearer.owner().tree().destroy();
        assertTrue(
                helper,
                "⭐ a component or an object is gone as its tree is destroyed, as Unreal's actor's components are",
                system.ability(fromComponent).sourceObject() == null
                        && system.ability(fromObject).sourceObject() == null);
        helper.succeed();
    }

    /**
     * ⭐ <b>Give Ability And Activate Once takes a grant built in full</b> — Unreal's {@code GiveAbilityAndActivateOnce}
     * takes its caller's whole spec ({@code AbilitySystemComponent_Abilities.cpp:333}): the one run makes what its source
     * object, dynamic source tags and numbers say.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void giveAndActivateOnceTakesAGrantInFull(GameTestHelper helper) {
        List<EffectSpec> made = new ArrayList<>();
        AbilityDef def = ability(
                "once",
                tagged(ASSET),
                () -> run -> made.add(run.makeOutgoingGameplayEffectSpec(STAIN, 1, run.makeEffectContext())));
        Tagged source = new Tagged(OWNED);
        AbilitySystemComponent system = body();
        int handle = system.grantAbilityAndActivateOnce(
                AbilitySpec.Grant.of(def)
                        .withSourceObject(source)
                        .withDynamicSpecSourceTags(GameplayTagContainer.of(DYNAMIC))
                        .withSetByCallerTagMagnitudes(Map.of(NUMBER, 7f)),
                null);
        assertTrue(helper, "it ran once", handle > 0 && made.size() == 1);
        EffectSpec spec = made.get(0);
        assertTrue(
                helper,
                "⭐ from its source, with its tags",
                spec.context().sourceObject() == source
                        && spec.sourceSpecTags().hasTagExact(OWNED)
                        && spec.sourceSpecTags().hasTagExact(DYNAMIC));
        assertEq(helper, "⭐ and its numbers", 7f, spec.callerMagnitudes().get(NUMBER));
        helper.succeed();
    }

    /**
     * ⭐ <b>Everything a grant starts with is there when its ability is told it was given</b> — Unreal's caller fills the
     * spec before {@code GiveAbility}, inside which {@code OnGiveAbility} runs ({@code AbilitySystemComponent_Abilities.cpp:317-326}):
     * a passive an item grants, starting itself as it is given, already makes what the item says.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPassiveStartedAsItIsGivenHasItsGrantAlready(GameTestHelper helper) {
        AbilityDef def = ability("passive", AbilitySettings.NONE, () -> new GameplayAbility() {
            @Override
            public void onAvatarSet(AbilityActivation instance) {
                instance.system().tryActivateAbility(instance.spec().handle());
            }

            @Override
            public void onActivate(AbilityActivation run) {
                run.applyGameplayEffectToOwner(STAIN, 1, 1);
            }
        });
        Tagged source = new Tagged(OWNED);
        AbilitySystemComponent system = body();
        system.grantAbility(AbilitySpec.Grant.of(def)
                .withSourceObject(source)
                .withDynamicSpecSourceTags(GameplayTagContainer.of(DYNAMIC))
                .withSetByCallerTagMagnitudes(Map.of(NUMBER, 7f)));
        ActiveEffect stained = effectOf(system, STAIN);
        assertTrue(helper, "it started as it was given", stained != null);
        assertTrue(
                helper,
                "⭐ and what it applied came from its source, with its tags and numbers",
                stained.spec().context().sourceObject() == source
                        && stained.spec().specTags().hasTagExact(OWNED)
                        && stained.spec().specTags().hasTagExact(DYNAMIC)
                        && Float.valueOf(7f)
                                .equals(stained.spec().callerMagnitudes().get(NUMBER)));
        helper.succeed();
    }

    /**
     * ⭐ <b>A graph ability's specs carry its grant as a Java ability's do</b> — the graph has no hook of its own here, as a
     * Blueprint has none ({@code ApplyAbilityTagsToGameplayEffectSpec} is not a Blueprint event), so it takes the built-in
     * one. And an ability system as the source gives its owned tags, as Unreal's does through
     * {@code IGameplayTagAssetInterface} ({@code GameplayAbility.cpp:1392-1399}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphAbilitysSpecsCarryItsGrantToo(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        GraphAuthoring.addNode(graph.graphModel, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        AbilityDef def = AbilityDef.of(
                "estest:source_graph", graph.graphModel.serializeNBT(Platform.getFrozenRegistry()), tagged(ASSET));
        AbilitySystemComponent wearer = body();
        wearer.addLooseTag(OWNED);
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(AbilitySpec.Grant.of(def)
                .withSourceObject(wearer)
                .withDynamicSpecSourceTags(GameplayTagContainer.of(DYNAMIC))
                .withSetByCallerTagMagnitudes(Map.of(NUMBER, 7f)));
        assertTrue(helper, "it starts", system.tryActivateAbility(handle));
        AbilityActivation run = system.activation(handle);
        EffectSpec made = run.makeOutgoingGameplayEffectSpec(STAIN, 1, run.makeEffectContext());
        assertTrue(
                helper,
                "⭐ its asset tags and its grant's",
                made.sourceSpecTags().hasTagExact(ASSET)
                        && made.sourceSpecTags().hasTagExact(DYNAMIC));
        assertTrue(
                helper,
                "⭐ and an ability system's owned tags, as the source's",
                made.sourceSpecTags().hasTagExact(OWNED) && made.context().sourceObject() == wearer);
        assertEq(helper, "its grant's numbers", 7f, made.callerMagnitudes().get(NUMBER));
        helper.succeed();
    }

    @Nullable
    private static ActiveEffect effectOf(AbilitySystemComponent system, EffectDef def) {
        for (ActiveEffect effect : system.effects().list()) {
            if (effect.def().id().equals(def.id())) {
                return effect;
            }
        }
        return null;
    }

    /**
     * ⭐⭐ <b>What a run applies, its cost and its cooldown included, says where its grant came from</b> — every effect the
     * ability makes starts from {@code MakeEffectContext} ({@code GameplayAbility.cpp:1907-1928}), the graph's Apply
     * nodes and the built-in cost and cooldown ({@code :1106-1145}) alike.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatARunAppliesSaysWhereItsGrantCameFrom(GameTestHelper helper) {
        EffectDef cooldown = GameplayEffects.define(EffectDef.builder("estest:source_cooldown")
                .lasting(5f)
                .component(new EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.of(GameplayTag.of("test.source.cooling"))))
                .build());
        // lasting, so what it was applied with can be looked at afterwards
        EffectDef cost = GameplayEffects.define(
                EffectDef.builder("estest:source_cost").lasting(5f).build());
        AbilityDef def = ability(
                "applies",
                AbilitySettings.of(null, null, null, null, null, cost.id(), cooldown.id()),
                () -> AbilityActivation::commitAbility);
        Tagged source = new Tagged(OWNED);
        AbilitySystemComponent system = body();
        int handle = system.grantAbility(def, 1, AbilitySpec.NO_INPUT, source);
        assertTrue(helper, "it starts and commits", system.tryActivateAbility(handle));
        AbilityActivation run = system.activation(handle);
        int applied = run.applyGameplayEffectToOwner(
                ScriptContext.of(system.owner(), system, 0f, null, run), STAIN.id(), 1, 1);
        ActiveEffect stained = system.effects().byHandle(applied);
        assertTrue(
                helper,
                "⭐ the graph's Apply Gameplay Effect To Owner",
                stained != null
                        && stained.spec().context().sourceObject() == source
                        && stained.spec().specTags().hasTagExact(OWNED));
        ActiveEffect cooling = effectOf(system, cooldown);
        assertTrue(
                helper,
                "⭐ and its cooldown",
                cooling != null && cooling.spec().context().sourceObject() == source);
        ActiveEffect paid = effectOf(system, cost);
        assertTrue(
                helper,
                "⭐ and its cost",
                paid != null
                        && paid.spec().context().sourceObject() == source
                        && paid.spec().specTags().hasTagExact(OWNED));
        helper.succeed();
    }
}
