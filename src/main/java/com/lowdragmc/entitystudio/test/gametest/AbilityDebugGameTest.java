package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemReading;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReadings;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReport;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>The debugger's ability-system reading</b> — {@link AbilitySystemReading} and {@link AbilityDebugSnapshot}.
 *
 * <p>⚠️⚠️ <b>A GameTest and not a unit test, because the whole point is what only the server has.</b>
 * The three things the debugger exists to show — the terms in an aggregator, an effect's clock, a
 * tag in the local layer — are exactly the three a client is never told, so a test that could run
 * without a world would be testing the half that was never the problem.
 */
@GameTestHolder(EntityStudio.MODID)
public class AbilityDebugGameTest {

    private static final float EPS = 1e-4f;
    private static final String BUFF_REF = "estest:debug_buff";
    private static final String POISON_REF = "estest:debug_poison";
    private static final String BURNING = "state.burning";

    /** A lasting buff: +5 max health, and a tag, so the reading has something in every panel. */
    private static EffectDef buff() {
        return EffectDef.builder(BUFF_REF).lasting(30f)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 5f))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(BURNING)))
                .build();
    }

    private static AbilitySystemComponent body(GameTestHelper helper, BlockPos at) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, at));
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        return component.owner().getComponent(AbilitySystemComponent.class);
    }

    // ---- what only the server has ------------------------------------------------------------

    /**
     * ⭐ <b>The headline.</b> An attribute whose current is not its base, with the term that made it
     * so, naming the effect it came from — the question "why is this number 25" answered end to end.
     *
     * <p>⚠️ None of this crosses the wire on its own: the aggregator is not replicated at all, so on
     * a client {@code current} equals {@code base} for every attribute in the game.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingExplainsWhyANumberIsWhatItIs(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.applyEffect(EffectSpec.of(buff()), 0);

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        AbilityDebugSnapshot.Attribute maxHealth = attribute(snapshot, AttributeSets.MAX_HEALTH);

        assertTrue(helper, "max health is there", maxHealth != null);
        assertEq(helper, "its base did not move", 20f, maxHealth.base(), EPS);
        assertEq(helper, "but its current did", 25f, maxHealth.current(), EPS);
        assertTrue(helper, "and the reading says it is modified", maxHealth.isModified());
        assertEq(helper, "by exactly one term", 1, maxHealth.modifiers().size());

        AbilityDebugSnapshot.Modifier term = maxHealth.modifiers().getFirst();
        assertEq(helper, "which adds five", 5f, term.magnitude(), EPS);
        assertEq(helper, "additively", ModOp.ADD_BASE, term.op());

        AbilityDebugSnapshot.Effect from = snapshot.effectOf(term);
        assertTrue(helper, "and names the effect that added it", from != null);
        assertEq(helper, "which is the buff", BUFF_REF, from.id());
        helper.succeed();
    }

    /**
     * ⚠️ The effect's clock, which is the other half of "what is happening to this body" and is also
     * not replicated — a client's effect list is empty, always.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingCarriesTheEffectsClock(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.applyEffect(EffectSpec.of(buff()), 0);

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        assertEq(helper, "one effect", 1, snapshot.effects().size());
        AbilityDebugSnapshot.Effect effect = snapshot.effects().getFirst();
        assertEq(helper, "named", BUFF_REF, effect.id());
        assertEq(helper, "lasting thirty seconds", 30f, effect.duration(), EPS);
        assertTrue(helper, "with its clock running", effect.remaining() > 0f && effect.remaining() <= 30f);
        assertEq(helper, "one stack", 1, effect.stacks());
        assertTrue(helper, "and awake", !effect.inhibited());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The marker that keeps the panel honest.</b> An effect grants into the <b>local</b> tag
     * layer, which is not replicated — so this is a tag the body really has and no client has ever
     * heard of. A debugger that showed it without saying so would be claiming the client knew.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagAnEffectGrantedIsMarkedAsOneNoClientWasTold(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.applyEffect(EffectSpec.of(buff()), 0);

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        AbilityDebugSnapshot.Tag burning = null;
        for (AbilityDebugSnapshot.Tag tag : snapshot.tags()) {
            if (tag.name().equals(BURNING)) {
                burning = tag;
            }
        }
        assertTrue(helper, "the tag the effect granted is in the reading", burning != null);
        assertTrue(helper, "marked as one the client was not told about", !burning.replicated());
        helper.succeed();
    }

    /** And the other layer is marked the other way, or the marker means nothing. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReplicatedTagIsMarkedAsOneTheClientHas(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.addReplicatedTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of("state.stunned"), 1);

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        AbilityDebugSnapshot.Tag stunned = null;
        for (AbilityDebugSnapshot.Tag tag : snapshot.tags()) {
            if (tag.name().equals("state.stunned")) {
                stunned = tag;
            }
        }
        assertTrue(helper, "the tag is there", stunned != null);
        assertTrue(helper, "and marked as replicated", stunned.replicated());
        helper.succeed();
    }

    /**
     * ⚠️ A meta attribute is marked, because a non-zero one <b>between</b> executions is a bug and
     * the panel is where it would be seen.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void metaAndReplicationAreBothOnTheReading(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));

        AbilityDebugSnapshot snapshot = AbilitySystemReading.of(system);
        AbilityDebugSnapshot.Attribute damage = attribute(snapshot, AttributeSets.DAMAGE);
        AbilityDebugSnapshot.Attribute health = attribute(snapshot, AttributeSets.HEALTH);

        assertTrue(helper, "the meta attribute is in the reading", damage != null);
        assertTrue(helper, "marked meta", damage.meta());
        assertTrue(helper, "and never replicated", !damage.replicated());
        assertTrue(helper, "health is not meta", !health.meta());
        assertTrue(helper, "and is replicated", health.replicated());
        helper.succeed();
    }

    /**
     * ⭐ <b>A reading is of the component it addresses</b>: the ability system's reading comes off the
     * ability system and nothing else on the body — the blueprint beside it on the same object gets no
     * ability reading, however ability-shaped its body is. The old debugger read "the body's ability
     * system", and a second one could never be shown.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityReadingIsOfTheAbilitySystemItAddresses(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.applyEffect(EffectSpec.of(buff()), 0);
        PoseSourceComponent neighbour = system.owner().getComponent(PoseSourceComponent.class);
        assertTrue(helper, "the blueprint is on the same object", neighbour != null);

        ComponentAddress address = ComponentAddress.of(system);
        assertTrue(helper, "the system has an address", address != null);
        assertTrue(helper, "which names it back", address.resolve(helper.getLevel()) == system);
        ComponentReport readings = ComponentReadings.collect(address, system);
        assertTrue(helper, "found", readings.found());
        AbilityDebugSnapshot snapshot = readings.get(AbilitySystemReading.INSTANCE);
        assertTrue(helper, "its reading is there, with the effect on it",
                snapshot != null && snapshot.effects().size() == 1);

        ComponentAddress beside = ComponentAddress.of(neighbour);
        ComponentReport other = ComponentReadings.collect(beside, neighbour);
        assertTrue(helper, "the blueprint's readings have no ability system in them: " + other.readings().keySet(),
                other.get(AbilitySystemReading.INSTANCE) == null);
        helper.succeed();
    }

    // ---- the wire ----------------------------------------------------------------------------

    /**
     * ⚠️⚠️ <b>The codec is written by hand and nothing checks the field order at compile time.</b>
     * {@code StreamCodec.composite} stops at six fields; the attribute record has eight and the
     * effect record ten, so both are read and written by hand — and two lists in the wrong order
     * decode into a reading that is <i>plausible</i> rather than one that throws.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingSurvivesTheWire(GameTestHelper helper) {
        AbilitySystemComponent system = body(helper, new BlockPos(1, 2, 1));
        system.applyEffect(EffectSpec.of(buff()), 0);
        system.addReplicatedTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of("state.stunned"), 2);

        AbilityDebugSnapshot sent = AbilitySystemReading.of(system);
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),
                helper.getLevel().registryAccess());
        AbilityDebugSnapshot.STREAM_CODEC.encode(buffer, sent);
        AbilityDebugSnapshot back = AbilityDebugSnapshot.STREAM_CODEC.decode(buffer);

        assertEq(helper, "the whole reading came back", sent, back);
        assertEq(helper, "and nothing was left in the buffer", 0, buffer.readableBytes());
        helper.succeed();
    }

    private static AbilityDebugSnapshot.Attribute attribute(AbilityDebugSnapshot snapshot, String id) {
        for (AbilityDebugSnapshot.Attribute attribute : snapshot.attributes()) {
            if (attribute.id().equals(id)) {
                return attribute;
            }
        }
        return null;
    }
}
