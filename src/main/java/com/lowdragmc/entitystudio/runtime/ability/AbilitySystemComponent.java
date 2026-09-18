package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.ActiveEffects;
import com.lowdragmc.entitystudio.core.effects.EffectComponent;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.tags.TagWire;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>The one place gameplay state lives on a body</b> — Unreal's {@code UAbilitySystemComponent}.
 *
 * <p>Deliberately one component and not four services, for the reason Unreal's README gives
 * ({@code GameplayAbilities/README.md:27}): "by funneling all of the functionality through the ASC,
 * we are able to better encapsulate and enforce the rules about activation, replication, prediction,
 * and side-effects". Tags, attributes, effects and abilities each have their own layer beneath this
 * class; what they share is the owner, the wire and the rules, and those are here.
 *
 * <h2>This round: the tag layer</h2>
 *
 * <p>Two counted tag sets, and the questions every gate asks of their union:
 *
 * <ul>
 *   <li><b>Local</b> tags — {@link #addLooseTag}. Held by <i>this copy</i> of the body because
 *       something on this side put them there: a montage window that opened, a predicted ability
 *       that started. Every side that plays the montage opens the window itself, so the tag is never
 *       sent; sending it would add a round trip's lag and a second copy on the side that already has
 *       it. Unreal's loose tags are local for the same reason.</li>
 *   <li><b>Replicated</b> tags — {@link #addReplicatedTag}. Decided by the authority and told to every
 *       watcher: a phase a boss entered, a status a server-side script set. A client cannot add one;
 *       it sees the server's.</li>
 * </ul>
 *
 * <p>{@link #hasTag} is true when either holds it, {@link #tagCount} is the sum, and a listener
 * hears the combined count — so nothing above this class knows there are two, which is the point:
 * an ability blocked by {@code state.stunned} does not care whether the stun came over the wire.
 *
 * <p>⚠️ Unreal's 5.7 answer is per-tag replication <i>state</i> on one container
 * ({@code EGameplayTagReplicationState}); the two-container form is the same idea with the state
 * decided at the call rather than carried on every entry, and it fits a wire that is one
 * {@code custom} field per component.
 */
public class AbilitySystemComponent extends ESComponent implements EffectComponent.EffectTarget {

    public static final String TYPE = "ability_system";

    /** A registration on {@link #addTagListener}, for removal. */
    public record TagRegistration(GameplayTag tag, EventType type, GameplayTagCountContainer.Listener listener) {
    }

    /**
     * Which attribute sets this body is given when it loads — Unreal's {@code DefaultStartingData}
     * ({@code AbilitySystemComponent.h:208}), except that a set is a name rather than a C++ class.
     *
     * <p>⚠️ Granting the same attribute twice does nothing, by design: sets overlap (everything that
     * fights has health), and a second grant that quietly restored a boss to full health would be a
     * bug that only appears in a boss fight. See {@link AttributeContainer#grant}.
     */
    @Configurable(name = "es.ability_system.attribute_sets", tips = "es.ability_system.attribute_sets.tips")
    @ConfigList
    private List<String> attributeSets = new ArrayList<>(List.of(AttributeSets.VITALS, AttributeSets.COMBAT));

    private final AttributeContainer attributes = new AttributeContainer();
    private final ActiveEffects effects = new ActiveEffects(this);
    /** For a chance-to-apply. ⚠️ Rolled on the authority only, which is where {@code canApply} runs. */
    private static final java.util.Random RANDOM = new java.util.Random();

    /**
     * Which abilities this body is granted when it loads — Unreal's {@code DefaultStartingData}
     * again, and the thing an {@code es_ability_set} will replace when M4 brings one.
     */
    @Configurable(name = "es.ability_system.abilities", tips = "es.ability_system.abilities.tips")
    @ConfigList
    private List<String> abilityRefs = new ArrayList<>();

    private final List<AbilitySpec> abilities = new ArrayList<>(0);
    private int nextHandle = 1;

    private final GameplayTagCountContainer localTags = new GameplayTagCountContainer();
    private final GameplayTagCountContainer replicatedTags = new GameplayTagCountContainer();

    /** Outer listeners, per tag; only tags something listens on have an entry. */
    private final Map<GameplayTag, List<TagRegistration>> tagListeners = new HashMap<>(0);
    private final List<TagRegistration> anyTagListeners = new ArrayList<>(0);
    /** The hooks on the two containers, made when the first outer listener arrives. */
    @Nullable
    private GameplayTagCountContainer.Registration localHook;
    @Nullable
    private GameplayTagCountContainer.Registration replicatedHook;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- reading: the union of both layers ----

    /** <b>Hierarchical</b>: the body holds {@code tag} or anything under it, from either layer. */
    public boolean hasTag(@Nullable GameplayTag tag) {
        return localTags.hasTag(tag) || replicatedTags.hasTag(tag);
    }

    public boolean hasTagExact(@Nullable GameplayTag tag) {
        return localTags.hasTagExact(tag) || replicatedTags.hasTagExact(tag);
    }

    /** Hierarchical; false for an empty argument. */
    public boolean hasAny(@Nullable GameplayTagContainer tags) {
        return localTags.hasAny(tags) || replicatedTags.hasAny(tags);
    }

    /** Hierarchical; true for an empty argument. */
    public boolean hasAll(@Nullable GameplayTagContainer tags) {
        if (tags == null) {
            return true;
        }
        for (GameplayTag tag : tags.explicit()) {
            if (!hasTag(tag)) {
                return false;
            }
        }
        return true;
    }

    public boolean hasAnyExact(@Nullable GameplayTagContainer tags) {
        return localTags.hasAnyExact(tags) || replicatedTags.hasAnyExact(tags);
    }

    public boolean hasAllExact(@Nullable GameplayTagContainer tags) {
        if (tags == null) {
            return true;
        }
        for (GameplayTag tag : tags.explicit()) {
            if (!hasTagExact(tag)) {
                return false;
            }
        }
        return true;
    }

    /** The count of {@code tag} and everything under it, both layers together. */
    public int tagCount(@Nullable GameplayTag tag) {
        return localTags.count(tag) + replicatedTags.count(tag);
    }

    /**
     * Every tag held, as one container — what a {@link GameplayTagQuery} is asked about.
     * Built on request: a query is rare next to a {@link #hasTag}.
     */
    public GameplayTagContainer ownedTags() {
        GameplayTagContainer owned = new GameplayTagContainer();
        owned.addAll(localTags.explicitTags());
        owned.addAll(replicatedTags.explicitTags());
        return owned;
    }

    public boolean matches(GameplayTagQuery query) {
        return query.matches(ownedTags());
    }

    public boolean meets(GameplayTagRequirements requirements) {
        if (requirements.isEmpty()) {
            return true;
        }
        return requirements.met(ownedTags());
    }

    /** The local layer — for tests and debug views; write through {@link #addLooseTag}. */
    public GameplayTagCountContainer localTags() {
        return localTags;
    }

    /** The replicated layer — for tests and debug views; write through {@link #addReplicatedTag}. */
    public GameplayTagCountContainer replicatedTags() {
        return replicatedTags;
    }

    // ---- writing ----

    /** Holds {@code tag} on this copy, {@code count} more times. Unreal's {@code AddLooseGameplayTag}. */
    public void addLooseTag(@Nullable GameplayTag tag, int count) {
        localTags.updateCount(tag, Math.max(0, count));
    }

    public void addLooseTag(@Nullable GameplayTag tag) {
        addLooseTag(tag, 1);
    }

    /** Lets go of {@code tag} on this copy, {@code count} times; never below zero. */
    public void removeLooseTag(@Nullable GameplayTag tag, int count) {
        localTags.updateCount(tag, -Math.max(0, count));
    }

    public void removeLooseTag(@Nullable GameplayTag tag) {
        removeLooseTag(tag, 1);
    }

    /** Sets the local count outright — Unreal's {@code SetLooseGameplayTagCount}. */
    public void setLooseTagCount(@Nullable GameplayTag tag, int count) {
        localTags.setCount(tag, count);
    }

    /**
     * Holds {@code tag} for every watcher — the authority's decision, replicated.
     *
     * @return false on a client, where the call is refused: the server's copy is what this side
     *         will be shown, and a local change here would be overwritten by the next update
     */
    public boolean addReplicatedTag(@Nullable GameplayTag tag, int count) {
        if (!isAuthority()) {
            refuse("add");
            return false;
        }
        replicatedTags.updateCount(tag, Math.max(0, count));
        markStateDirty();
        return true;
    }

    public boolean addReplicatedTag(@Nullable GameplayTag tag) {
        return addReplicatedTag(tag, 1);
    }

    public boolean removeReplicatedTag(@Nullable GameplayTag tag, int count) {
        if (!isAuthority()) {
            refuse("remove");
            return false;
        }
        replicatedTags.updateCount(tag, -Math.max(0, count));
        markStateDirty();
        return true;
    }

    public boolean removeReplicatedTag(@Nullable GameplayTag tag) {
        return removeReplicatedTag(tag, 1);
    }

    public boolean setReplicatedTagCount(@Nullable GameplayTag tag, int count) {
        if (!isAuthority()) {
            refuse("set");
            return false;
        }
        replicatedTags.setCount(tag, count);
        markStateDirty();
        return true;
    }

    private void refuse(String what) {
        ESRpc.warnOnce("asc-replicated-tag-client:" + what,
                "a client asked to {} a replicated tag; only the server holds those — use a loose tag "
                        + "for this copy, or make the change on the authority", what);
    }

    /**
     * Whether this copy decides. A tree on no entity — the editor, a fixture — is its own
     * authority, the same answer {@code ScriptContext} gives a tree with no host.
     */
    public boolean isAuthority() {
        PrefabInstance tree = owner() == null ? null : owner().tree();
        Entity host = tree == null ? null : tree.host();
        return host == null || !host.level().isClientSide();
    }

    // ---- listening: the combined count ----

    /**
     * Hears changes to a tag's combined count. Unreal's {@code RegisterGameplayTagEvent}; the
     * two flavours are {@link EventType}'s.
     */
    public TagRegistration addTagListener(GameplayTag tag, EventType type, GameplayTagCountContainer.Listener listener) {
        ensureHooks();
        TagRegistration registration = new TagRegistration(tag, type, listener);
        tagListeners.computeIfAbsent(tag, t -> new ArrayList<>(2)).add(registration);
        return registration;
    }

    /** Hears every tag — Unreal's {@code RegisterGenericGameplayTagEvent}. */
    public TagRegistration addTagListener(EventType type, GameplayTagCountContainer.Listener listener) {
        ensureHooks();
        TagRegistration registration = new TagRegistration(GameplayTag.NONE, type, listener);
        anyTagListeners.add(registration);
        return registration;
    }

    public void removeTagListener(@Nullable TagRegistration registration) {
        if (registration == null) {
            return;
        }
        if (registration.tag.isNone()) {
            anyTagListeners.remove(registration);
            return;
        }
        List<TagRegistration> on = tagListeners.get(registration.tag);
        if (on != null && on.remove(registration) && on.isEmpty()) {
            tagListeners.remove(registration.tag);
        }
    }

    private void ensureHooks() {
        if (localHook != null) {
            return;
        }
        localHook = localTags.addListener(EventType.ANY_COUNT_CHANGE,
                (tag, now, was) -> onLayerChanged(tag, now, was, replicatedTags));
        replicatedHook = replicatedTags.addListener(EventType.ANY_COUNT_CHANGE,
                (tag, now, was) -> onLayerChanged(tag, now, was, localTags));
    }

    /** One layer moved; the count the outside sees is that plus the other layer, before and after. */
    private void onLayerChanged(GameplayTag tag, int now, int was, GameplayTagCountContainer other) {
        int otherCount = other.count(tag);
        int newCombined = now + otherCount;
        int oldCombined = was + otherCount;
        boolean significant = (oldCombined == 0) != (newCombined == 0);
        List<TagRegistration> on = tagListeners.get(tag);
        if (on != null) {
            for (TagRegistration registration : on.toArray(new TagRegistration[0])) {
                if (registration.type == EventType.ANY_COUNT_CHANGE || significant) {
                    registration.listener.onTagCountChanged(tag, newCombined, oldCombined);
                }
            }
        }
        if (!anyTagListeners.isEmpty()) {
            for (TagRegistration registration : anyTagListeners.toArray(new TagRegistration[0])) {
                if (registration.type == EventType.ANY_COUNT_CHANGE || significant) {
                    registration.listener.onTagCountChanged(tag, newCombined, oldCombined);
                }
            }
        }
    }

    // ---- the attribute layer ----

    /**
     * Grants the configured sets. Structural rather than per-tick, so the numbers exist before the
     * first thing that reads them — an ability gate on the first frame included.
     */
    @Override
    public void onLoaded() {
        super.onLoaded();
        for (String id : attributeSets) {
            // ⚠️ Both routes, in the order doc 33 §8 Q2 settled: the registry first, because that is
            // where the sets the framework itself reasons about live and a game must not be able to
            // shadow es:vitals with a file; then the library, which is where a game's own numbers are
            AttributeSetDef set = AttributeSets.get(id);
            if (set == null) {
                set = resolveAttributeSet(id);
            }
            if (set == null) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("attribute-set-" + id,
                        "[es] no attribute set called '%s', in the registry or the library — "
                                + "this body has none of its attributes", id);
                continue;
            }
            attributes.grant(set);
        }
        // ⚠️ After every grant, not per set: health's ceiling is max health, and the two can arrive
        // from different sets.
        AttributeSets.installVitalsClamps(attributes);
        // how an additional or overflow effect turns a reference into an effect — the container
        // itself never looks an asset up, so that all of it stays testable without a library
        effects.setResolver(this::resolveEffect);

        for (String ref : abilityRefs) {
            AbilityDef ability = resolveAbility(ref);
            if (ability == null) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-ref-" + ref,
                        "[es] no ability asset called '%s' — this body was not granted it", ref);
                continue;
            }
            grantAbility(ability, 1);
        }
    }

    // ---- the ability layer ----

    /** Which abilities this body will be granted when it loads — for a prefab built in code. */
    public void setAbilityRefs(List<String> refs) {
        abilityRefs = new ArrayList<>(refs == null ? List.of() : refs);
    }

    public List<String> abilityRefs() {
        return List.copyOf(abilityRefs);
    }

    /** Which attribute sets this body will be given — same, for a prefab built in code. */
    public void setAttributeSets(List<String> sets) {
        attributeSets = new ArrayList<>(sets == null ? List.of() : sets);
    }

    @Nullable
    private AbilityDef resolveAbility(String ref) {
        PrefabInstance tree = owner() == null ? null : owner().tree();
        return tree == null ? null : tree.assets().ability(ref);
    }

    @Nullable
    private EffectDef resolveEffect(String ref) {
        PrefabInstance tree = owner() == null ? null : owner().tree();
        return tree == null ? null : tree.assets().effect(ref);
    }

    @Nullable
    private AttributeSetDef resolveAttributeSet(String ref) {
        PrefabInstance tree = owner() == null ? null : owner().tree();
        return tree == null ? null : tree.assets().attributeSet(ref);
    }

    /**
     * Gives this body an ability and hands back the handle that names the grant.
     *
     * <p>⚠️ Granting the same ability twice gives <b>two</b> grants with two handles, on purpose: a
     * weapon and a trinket may both grant it, and revoking one must not take the other's away. The
     * same reason a modifier is removed by source rather than by value.
     */
    public int grantAbility(AbilityDef ability, int level) {
        AbilitySpec spec = new AbilitySpec(nextHandle++, ability, level);
        abilities.add(spec);
        return spec.handle();
    }

    /** @return true if a grant with that handle was there to take away */
    public boolean revokeAbility(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        // ⚠️ Ended first: an ability revoked while running would otherwise leave whatever it had
        // claimed — in M4, its blocked tags — held by a spec nothing can reach any more.
        if (spec.isActive()) {
            endAbility(handle);
        }
        return abilities.remove(spec);
    }

    /** Every grant on this body, in the order they were given. */
    public List<AbilitySpec> abilities() {
        return List.copyOf(abilities);
    }

    /** The grant with this handle, or null. */
    @Nullable
    public AbilitySpec ability(int handle) {
        for (AbilitySpec spec : abilities) {
            if (spec.handle() == handle) {
                return spec;
            }
        }
        return null;
    }

    /** The first grant of the ability with this id, or null — what a script node's name resolves to. */
    @Nullable
    public AbilitySpec abilityNamed(String id) {
        String wanted = AbilityDef.idOf(id);
        for (AbilitySpec spec : abilities) {
            if (spec.def().id().equals(wanted)) {
                return spec;
            }
        }
        return null;
    }

    /**
     * The first active effect this reference names, or null — the effect half of
     * {@link #abilityNamed}, and for the same reason: a reference an author typed is not an id until
     * it has been through {@link EffectDef#idOf}.
     */
    @Nullable
    public ActiveEffect effectNamed(String ref) {
        String wanted = EffectDef.idOf(ref);
        for (ActiveEffect effect : effects.list()) {
            if (effect.def().id().equals(wanted)) {
                return effect;
            }
        }
        return null;
    }

    /**
     * How many stacks of this effect the body is carrying, {@code 0} for none — Unreal's
     * {@code GetGameplayEffectCount}.
     *
     * <p>⚠️ Summed over every entry, not "the first one's": two casters of the same effect under
     * {@code AGGREGATE_BY_SOURCE} are two entries, and "how many stacks am I carrying" is one number
     * to the body wearing them.
     */
    public int effectStacks(String ref) {
        String wanted = EffectDef.idOf(ref);
        int stacks = 0;
        for (ActiveEffect effect : effects.list()) {
            if (effect.def().id().equals(wanted)) {
                stacks += effect.stacks();
            }
        }
        return stacks;
    }

    /**
     * Runs a granted ability.
     *
     * <p>M1's gates are the two that need nothing else to exist: the handle has to name a grant, and
     * the ability must not already be running. Unreal's other six — cooldown, cost, the tag sets,
     * input blocking, the author's own override — are M4, and each is a check in this method when
     * the thing it checks exists.
     *
     * <p>⚠️ Refusing a re-activation is Unreal's default too ({@code retriggerInstancedAbility} is
     * off): an ability that restarts itself on every press is a specific thing a designer asks for,
     * not what a mashed key should do.
     *
     * <p>⚠️⚠️ <b>Activation does not end it.</b> The body must call {@code End Ability}, as Unreal's
     * must — an ability that ended when its flow returned could not wait for anything, and waiting
     * is what most of them do.
     *
     * @return true if it started
     */
    public boolean tryActivateAbility(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null || spec.isActive()) {
            return false;
        }
        spec.setActive(true);
        String event = spec.def().event();
        if (!event.isEmpty()) {
            ScriptComponent script = owner() == null ? null : owner().getComponent(ScriptComponent.class);
            if (script == null) {
                // ⚠️ Said out loud: an ability whose body names an event on a script that is not
                // there does nothing at all, and looks exactly like one that was never activated.
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-no-script-" + spec.def().id(),
                        "[es] the ability '%s' runs the event '%s', but its body has no Script "
                                + "component to run it on", spec.def().id(), event);
            } else {
                script.callEvent(event);
            }
        }
        return true;
    }

    /** Ends a running ability. @return true if it was running */
    public boolean endAbility(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null || !spec.isActive()) {
            return false;
        }
        spec.setActive(false);
        return true;
    }

    /** Every attribute this body has, with its base and current values. */
    public AttributeContainer attributes() {
        return attributes;
    }

    /** Every effect currently on this body. */
    public ActiveEffects effects() {
        return effects;
    }

    /**
     * ⚠️⚠️ <b>Both sides tick, and only the authority's does anything.</b> A client running the
     * clock would expire its own copy of a buff a fraction before or after the server did, and every
     * difference between the two would show as a number that flickers. The client's list is what the
     * authority last told it.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        super.updateTick(deltaSeconds);
        if (isAuthority() && effects.tick(deltaSeconds)) {
            // ⚠️ A periodic effect moves a base value with nobody calling anything on this
            // component, so this is the only announcement a damage-over-time ever gets.
            markStateDirty();
        }
    }

    /**
     * Applies an effect to this body, at a level, from a context.
     *
     * <p>⚠️ <b>Authority only</b> — see {@link #applyEffectToSelf(EffectDef)}.
     *
     * @return the active effect's handle, {@code 0} for an instant one, {@code -1} when refused
     */
    public int applyEffect(EffectSpec spec, int sourceId) {
        if (!isAuthority()) {
            return -1;
        }
        int handle = effects.apply(spec, sourceId);
        if (handle >= 0) {
            markStateDirty();
        }
        return handle;
    }

    /** Takes an effect off by handle. */
    public boolean removeEffect(int handle) {
        if (!isAuthority()) {
            return false;
        }
        boolean removed = effects.remove(handle);
        if (removed) {
            markStateDirty();
        }
        return removed;
    }

    // ---- what a component acts through (EffectComponent.EffectTarget) ------------------------

    // ⚠️ ownedTags() is already what this component answers — the union of its local and replicated
    // tags — so EffectTarget's is satisfied by the method that was already here.

    @Override
    public void addTag(GameplayTag tag, int count) {
        // ⚠️⚠️ A loose tag, not a replicated one — Unreal's arrangement, where a tag an effect
        // grants is re-derived on each side from the replicated effect list rather than sent
        // separately, because sending both would put the same tag on the body twice.
        // ⚠️ <b>Our effect list is not on the wire yet</b> (M4), so until it is, a tag an effect
        // grants lives on the authority alone: /es attr reads it, a client-side gate cannot. Left
        // this way on purpose — the alternative is a second source of truth to unpick later.
        addLooseTag(tag, count);
    }

    @Override
    public void removeTag(GameplayTag tag, int count) {
        removeLooseTag(tag, count);
    }

    @Override
    public boolean apply(EffectSpec spec) {
        return effects.apply(spec, 0) >= 0;
    }

    @Override
    public int removeMatching(GameplayTagQuery query) {
        return effects.removeMatching(query);
    }

    @Override
    public int cancelAbilities(GameplayTagContainer tags) {
        if (tags == null || tags.isEmpty()) {
            return 0;
        }
        int cancelled = 0;
        for (AbilitySpec spec : List.copyOf(abilities)) {
            // ⚠️ By the ability's id read as a tag, until M4 gives an ability its own asset tags:
            // the shape is right and the set it matches against will widen.
            GameplayTag asTag = GameplayTag.tryOf(spec.def().id());
            if (spec.isActive() && asTag != null && tags.hasTag(asTag) && endAbility(spec.handle())) {
                cancelled++;
            }
        }
        return cancelled;
    }

    @Override
    public float random() {
        return RANDOM.nextFloat();
    }

    @Override
    public List<ActiveEffect> active() {
        return effects.list();
    }

    @Override
    @Nullable
    public net.minecraft.world.level.Level level() {
        PrefabInstance tree = owner() == null ? null : owner().tree();
        Entity host = tree == null ? null : tree.host();
        return host == null ? null : host.level();
    }

    /** What gameplay reads — the base seen through every modifier currently on it. */
    public float attribute(String id) {
        return attributes.current(id);
    }

    /**
     * Puts {@code effect} on this body.
     *
     * <p>⚠️ <b>Authority only.</b> An attribute is the authority's answer and arrives at every other
     * copy over the wire; a client that applied its own would be overwritten on the next update and
     * would have shown a wrong number in between. Prediction is a different mechanism with its own
     * rollback, and is M4.
     *
     * @return true if it applied
     */
    public boolean applyEffectToSelf(EffectDef effect) {
        return effect != null && applyEffect(new EffectSpec(effect, 1, EffectContext.NONE, attributes), 0) >= 0;
    }

    // ---- replication: the replicated layer, as one field ----

    /**
     * The replicated tags travel as one {@code custom} field: {@code count}, then per tag its wire
     * form ({@link TagWire}) and its explicit count. NET only — a tag is a decision the world made
     * <i>now</i>, not one it reloads; Unreal saves none of this either.
     */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(AbilitySystemComponent.class)
                .custom("tags", ESStateField.NET, AbilitySystemComponent::writeTags,
                        AbilitySystemComponent::readTags)
                .custom("attributes", ESStateField.NET, AbilitySystemComponent::writeAttributes,
                        AbilitySystemComponent::readAttributes);
    }

    /**
     * Every replicated attribute, as {@code id} and <b>base</b> value.
     *
     * <p>⚠️⚠️ <b>The base, not the current.</b> A receiver re-evaluates the current from the base it
     * was told and the modifiers it knows about, which is how Unreal does it
     * ({@code GAMEPLAYATTRIBUTE_REPNOTIFY}) and the only form that survives the day a client holds
     * modifiers of its own: sending the current instead would mean a locally-predicted buff either
     * got counted twice or was wiped by every update.
     *
     * <p>⚠️ Meta attributes are never here — {@link AttributeDef#meta()} forces
     * {@link AttributeDef#replicate()} false, because a meta attribute is a scratchpad that exists
     * only inside one execution and has no meaning to anybody else.
     */
    private void writeAttributes(ESStateOut out) {
        int count = 0;
        for (String id : attributes.ids()) {
            AttributeDef def = attributes.def(id);
            if (def != null && def.replicate()) {
                count++;
            }
        }
        out.varInt(count);
        for (String id : attributes.ids()) {
            AttributeDef def = attributes.def(id);
            if (def != null && def.replicate()) {
                out.utf(id);
                out.f32(attributes.base(id));
            }
        }
    }

    /**
     * Takes the authority's bases.
     *
     * <p>⚠️ An attribute this copy has not got is skipped rather than created: the sets are
     * authored on the prefab and both sides load the same one, so an id we do not know means the two
     * sides disagree about the asset — and inventing an attribute with no definition would hide that
     * behind a number with no bounds and no clamp.
     */
    private void readAttributes(ESStateIn in) {
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            String id = in.utf();
            float base = in.f32();
            if (attributes.has(id)) {
                attributes.setBase(id, base);
            }
        }
    }

    private void writeTags(ESStateOut out) {
        out.varInt(replicatedTags.size());
        replicatedTags.forEachExplicit((tag, count) -> {
            TagWire.write(out, tag);
            out.varInt(count);
        });
    }

    /**
     * Takes the authority's set as this copy's replicated layer: what it holds that we do not is
     * added, what we hold that it does not is dropped, and every difference goes through the
     * container so a listener hears it as the change it is.
     */
    private void readTags(ESStateIn in) {
        int count = in.varInt();
        Object2IntOpenHashMap<GameplayTag> incoming = new Object2IntOpenHashMap<>(Math.max(1, count));
        incoming.defaultReturnValue(0);
        for (int i = 0; i < count; i++) {
            GameplayTag tag = TagWire.read(in);
            int held = in.varInt();
            if (!tag.isNone() && held > 0) {
                incoming.put(tag, held);
            }
        }
        List<GameplayTag> gone = new ArrayList<>(0);
        replicatedTags.forEachExplicit((tag, held) -> {
            if (!incoming.containsKey(tag)) {
                gone.add(tag);
            }
        });
        for (GameplayTag tag : gone) {
            replicatedTags.setCount(tag, 0);
        }
        for (var entry : incoming.object2IntEntrySet()) {
            replicatedTags.setCount(entry.getKey(), entry.getIntValue());
        }
    }

    @Override
    public String toString() {
        return "AbilitySystemComponent{local=" + localTags + ", replicated=" + replicatedTags + "}";
    }
}
