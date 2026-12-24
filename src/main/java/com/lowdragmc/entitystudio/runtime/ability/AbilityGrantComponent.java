package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * While this component runs, the entity's Ability System Component has these attribute sets, ability sets and
 * abilities; they are taken back when it stops — a weapon or a skill worn as its own prefab beside the body.
 *
 * <p>The component given to is the one an ability on this entity finds ({@link AbilitySystems#of}): this prefab's own,
 * else the entity's. Watched, not found once: the body may arrive after this prefab, or be replaced while it is worn,
 * and the grants follow it.
 *
 * <p>Everything is given by the server, as every grant is, and the clients are sent it by the ability system: the
 * attribute sets to every client, the abilities to the owner's. Changed while it runs, it gives again.
 *
 * @implNote Lyra's equipment granting its ability sets on equip, and {@code GameFeatureAction_AddAbilities} (abilities,
 *           attribute sets, ability sets), as a component of the prefab that is the equipment. Attributes go first,
 *           so what the abilities and effects read is there when they start.
 */
public class AbilityGrantComponent extends ESComponent {

    public static final String TYPE = "ability_grant";

    /** Ticks between looks for a component to give to while there is none. */
    private static final int SEARCH_TICKS = 20;

    @Configurable(name = "es.ability_grant.attribute_sets", tips = "es.ability_grant.attribute_sets.tip")
    @ConfigList(canReorder = false)
    @ESAssetRef(ESAssetKinds.ATTRIBUTE_SET_ID)
    private List<AssetRef> attributeSets = new ArrayList<>();

    @Configurable(name = "es.ability_grant.ability_sets", tips = "es.ability_grant.ability_sets.tip")
    @ConfigList(canReorder = false)
    @ESAssetRef(ESAssetKinds.ABILITY_SET_ID)
    private List<AssetRef> abilitySetRefs = new ArrayList<>();

    @Configurable(name = "es.ability_grant.abilities", tips = "es.ability_grant.abilities.tip")
    @ConfigList(configuratorMethod = "grantRow", addDefaultMethod = "newGrantRow", canReorder = false)
    private List<AbilityGrantRow> abilityRows = new ArrayList<>();

    /** The component everything below is for, null while there is none; on a client nothing is given to it. */
    @Nullable
    private transient AbilitySystemComponent target;

    private final transient List<AbilitySystemComponent.AttributeGrant> grantedAttributes = new ArrayList<>(0);
    private final transient List<AbilitySystemComponent.AbilitySetHandles> grantedSets = new ArrayList<>(0);
    private final transient List<Integer> grantedAbilities = new ArrayList<>(0);

    /** The shape of the entity when the target was last looked for; a mount coming or going changes it. */
    private transient int searchedShape = Integer.MIN_VALUE;

    private transient int ticksToSearch;

    @Override
    public String type() {
        return TYPE;
    }

    public List<String> attributeSetRefs() {
        return refs(attributeSets);
    }

    public void setAttributeSetRefs(List<String> refs) {
        attributeSets = wrap(refs);
        grantAgain();
    }

    public List<String> abilitySetRefs() {
        return refs(abilitySetRefs);
    }

    public void setAbilitySetRefs(List<String> refs) {
        abilitySetRefs = wrap(refs);
        grantAgain();
    }

    public List<AbilitySetDef.Entry> abilityEntries() {
        List<AbilitySetDef.Entry> entries = new ArrayList<>(abilityRows.size());
        for (AbilityGrantRow row : abilityRows) {
            if (row != null) {
                entries.add(row.toEntry());
            }
        }
        return entries;
    }

    public void setAbilityEntries(List<AbilitySetDef.Entry> entries) {
        abilityRows = new ArrayList<>(entries.size());
        for (AbilitySetDef.Entry entry : entries) {
            abilityRows.add(AbilityGrantRow.of(entry));
        }
        grantAgain();
    }

    /** What is given changed while it is: taken back and given again, so the old rows do not stay behind. */
    private void grantAgain() {
        AbilitySystemComponent system = target;
        if (system != null && !system.isDestroyed()) {
            revoke();
            grant(system);
        }
    }

    /** The component these grants are for now, or null — given to on the authority alone. */
    @Nullable
    public AbilitySystemComponent grantedTo() {
        return target;
    }

    private Configurator grantRow(Supplier<AbilityGrantRow> getter, Consumer<AbilityGrantRow> setter) {
        return AbilityGrantRow.configurator(getter);
    }

    private AbilityGrantRow newGrantRow() {
        return new AbilityGrantRow();
    }

    @Override
    public void onEnable() {
        searchedShape = Integer.MIN_VALUE;
        follow();
    }

    /** Looked for again once every mount of the entity is built: one built after this one has it, maybe. */
    @Override
    public void onBeginPlay() {
        follow();
    }

    @Override
    public void updateTick(float deltaSeconds) {
        follow();
    }

    @Override
    public void onDisable() {
        revoke();
    }

    @Override
    public void onDestroy() {
        revoke();
    }

    /**
     * Keeps the grants on the component they belong on. Cheap when nothing changed — one number per mount, the
     * entity's shape; the search itself only when that moves, when what it gave to stops or leaves the body to another,
     * or now and then while there is nothing to give to (a body switched back on does not change the shape).
     */
    private void follow() {
        PrefabInstance tree = owner() == null ? null : owner().tree();
        if (tree == null || tree.isEditor()) {
            return;
        }
        ESEntityRuntime entity = tree.entity();
        int shape = entity != null ? entity.shapeEpoch() : tree.root().structureEpoch();
        if (shape == searchedShape) {
            if (target != null ? target.isActive() && !target.isStandingAside() : --ticksToSearch > 0) {
                return;
            }
        }
        searchedShape = shape;
        ticksToSearch = SEARCH_TICKS;
        AbilitySystemComponent found = AbilitySystems.of(owner());
        if (found != null && !found.isActive()) {
            found = null;
        }
        if (found == target) {
            return;
        }
        revoke();
        if (found != null) {
            grant(found);
        }
    }

    private void grant(AbilitySystemComponent system) {
        target = system;
        if (!system.isAuthority()) {
            return;
        }
        for (String ref : attributeSetRefs()) {
            AttributeSetDef set = assets().get(ESAssetKinds.ATTRIBUTE_SET, ref);
            if (set == null) {
                WarnOnce.warn(
                        "ability-grant-attributes-" + ref,
                        "no attribute set called '%s' — the ability grant did not give it",
                        ref);
                continue;
            }
            grantedAttributes.add(system.grantAttributeSet(set));
        }
        for (String ref : abilitySetRefs()) {
            AbilitySetDef set = assets().get(ESAssetKinds.ABILITY_SET, ref);
            if (set == null) {
                WarnOnce.warn(
                        "ability-grant-set-" + ref,
                        "no ability set called '%s' — the ability grant did not give it",
                        ref);
                continue;
            }
            grantedSets.add(system.giveAbilities(set));
        }
        for (AbilitySetDef.Entry entry : abilityEntries()) {
            if (entry.ability().isEmpty()) {
                continue;
            }
            AbilityDef ability = system.resolveAbility(entry.ability());
            if (ability == null) {
                WarnOnce.warn(
                        "ability-grant-row-" + entry.ability(),
                        "no ability called '%s' — the ability grant did not give it",
                        entry.ability());
                continue;
            }
            // the source object is this component, as Lyra's is the equipment instance: what the ability can ask
            // about where it came from
            int handle = system.grantAbility(AbilitySpec.Grant.of(ability)
                    .withLevel(1)
                    .withInputId(entry.inputId())
                    .withDynamicSpecSourceTags(entry.inputTags())
                    .withSourceObject(this));
            if (handle > 0) {
                grantedAbilities.add(handle);
            }
        }
    }

    private void revoke() {
        AbilitySystemComponent system = target;
        if (system == null) {
            return;
        }
        target = null;
        // a body taken away takes everything on it: a destroyed component no longer knows its side, and taking an
        // effect off it would still run the effect's removal (cues, events) on a body that is going. Given in reverse,
        // so an ability ending can still reach the attributes it was given with
        if (!goesToo(system)) {
            for (int handle : grantedAbilities) {
                system.clearAbility(handle);
            }
            for (AbilitySystemComponent.AbilitySetHandles handles : grantedSets) {
                system.takeAbilitySet(handles);
            }
            for (AbilitySystemComponent.AttributeGrant grant : grantedAttributes) {
                system.removeAttributeSet(grant);
            }
        }
        grantedSets.clear();
        grantedAbilities.clear();
        grantedAttributes.clear();
    }

    /** Whether {@code system} is being torn down too: its own tree, or the whole entity. */
    private static boolean goesToo(AbilitySystemComponent system) {
        if (system.isDestroyed()) {
            return true;
        }
        PrefabInstance tree = system.owner() == null ? null : system.owner().tree();
        if (tree == null || tree.isDestroyed()) {
            return true;
        }
        ESEntityRuntime entity = tree.entity();
        return entity != null && entity.isReleasingAll();
    }

    private static List<String> refs(List<AssetRef> refs) {
        List<String> out = new ArrayList<>(refs.size());
        for (AssetRef ref : refs) {
            if (ref != null && !ref.isEmpty()) {
                out.add(ref.ref());
            }
        }
        return out;
    }

    private static List<AssetRef> wrap(List<String> refs) {
        List<AssetRef> out = new ArrayList<>(refs.size());
        for (String ref : refs) {
            out.add(AssetRef.of(ref));
        }
        return out;
    }
}
