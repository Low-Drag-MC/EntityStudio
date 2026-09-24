package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>What a hit does, once it has landed</b> — the actions on an attack (doc 41 §7.5), run on the
 * side that has authority, after both sides of the hit have been told ({@link HitEvents}).
 *
 * <ul>
 *   <li><b>Effects</b> — applied to what was hit, each spec carrying this hit in its context (Unreal:
 *       an ability's {@code ApplyGameplayEffectToTarget(TargetData)});</li>
 *   <li><b>Set By Caller</b> — tag → number, written into every one of those specs (Unreal's
 *       {@code AssignTagSetByCallerMagnitude}, the tag version being the usual one,
 *       {@code AbilitySystemBlueprintLibrary.h:421–427});</li>
 *   <li><b>Attack Tags</b> — what this blow is ({@code attack.heavy}, {@code attack.knockdown}): the
 *       specs' dynamic asset tags, and the events' instigator tags;</li>
 *   <li><b>Event To Instigator</b> / <b>Event To Target</b> — a gameplay event to the attacker's
 *       ability system and to the one hit (Unreal: {@code SendGameplayEventToActor}; an ability waits
 *       for it with {@code Wait Gameplay Event}, a hit reaction is triggered by it);</li>
 *   <li><b>Also When Blocked</b> — whether any of that happens for a hit a shield stopped.</li>
 * </ul>
 *
 * <p>⚠️ In place of the window's old payload — string keys to string values that only a graph could
 * read. Unreal has no "parameters handed down from a notify": numbers go by Set By Caller and
 * categories by tag, and every consumer — an execution, a calculation graph, an ability — already
 * reads those two.
 *
 * <p>⚠️ No cue yet: gameplay cues arrive with GAS M5, and an action that did nothing until then would
 * be a row that reads like a feature.
 */
public final class AttackActions implements IConfigurable {

    /** One Set By Caller row: a tag and the number written under it — drawn by the walk, row by row. */
    public static final class SetByCaller {
        @Configurable(name = "es.notify.attack.set_by_caller_tag", tips = "es.notify.attack.set_by_caller_tag.tips")
        public GameplayTag tag;
        @Configurable(name = "es.notify.attack.set_by_caller_value", tips = "es.notify.attack.set_by_caller_value.tips")
        public float value;

        public SetByCaller(@Nullable GameplayTag tag, float value) {
            this.tag = tag == null ? GameplayTag.NONE : tag;
            this.value = value;
        }
    }

    @Configurable(name = "es.notify.attack.effects", tips = "es.notify.attack.effects.tips")
    @ConfigList(canReorder = true)
    @ESAssetRef(ESAssetKinds.EFFECT_ID)
    public List<AssetRef> effects = new ArrayList<>();

    /** Drawn and saved by hand: the walk has no shape for a list of tag-and-number rows. */
    public List<SetByCaller> setByCaller = new ArrayList<>();

    @Configurable(name = "es.notify.attack.attack_tags", tips = "es.notify.attack.attack_tags.tips")
    public GameplayTagContainer attackTags = new GameplayTagContainer();

    @Configurable(name = "es.notify.attack.event_to_instigator", tips = "es.notify.attack.event_to_instigator.tips")
    public GameplayTag eventToInstigator = GameplayTag.NONE;

    @Configurable(name = "es.notify.attack.event_to_target", tips = "es.notify.attack.event_to_target.tips")
    public GameplayTag eventToTarget = GameplayTag.NONE;

    /**
     * <b>Whether a hit a shield stopped runs these too</b> — off, so a blocked blow does nothing but
     * tell both sides: the defender's parry and the attacker's recoil are the whole of it. On for a guard
     * break, a blow that goes through a shield.
     *
     * <p>⚠️ Unreal has nothing to copy here — it has no attack actions at all, and a project's ability
     * decides what a blocked hit does in code. Without the switch a guard would take the full damage of
     * every blow it blocked.
     */
    @Configurable(name = "es.notify.attack.when_blocked", tips = "es.notify.attack.when_blocked.tips")
    public boolean whenBlocked = false;

    /** Nothing to do: no effect, no event — a hit that only its listeners answer. */
    public boolean isEmpty() {
        return effects.stream().allMatch(AssetRef::isEmpty) && !eventToInstigator.isValid()
                && !eventToTarget.isValid();
    }

    /**
     * The number written under {@code tag}, or {@code fallback} when there is none — Unreal's
     * {@code GetSetByCallerMagnitude}.
     */
    public float setByCallerMagnitude(GameplayTag tag, float fallback) {
        for (int i = setByCaller.size() - 1; i >= 0; i--) {
            SetByCaller row = setByCaller.get(i);
            if (row.tag == tag) {
                return row.value;
            }
        }
        return fallback;
    }

    /** Whether a Set By Caller row names {@code tag}. */
    public boolean hasSetByCaller(GameplayTag tag) {
        for (SetByCaller row : setByCaller) {
            if (row.tag == tag) {
                return true;
            }
        }
        return false;
    }

    // ---- Java ----

    public AttackActions effect(String ref) {
        effects.add(AssetRef.of(ref));
        return this;
    }

    /** Adds or replaces one Set By Caller row. */
    public AttackActions setByCaller(GameplayTag tag, float value) {
        for (SetByCaller row : setByCaller) {
            if (row.tag == tag) {
                row.value = value;
                return this;
            }
        }
        setByCaller.add(new SetByCaller(tag, value));
        return this;
    }

    public AttackActions attackTag(GameplayTag tag) {
        attackTags.add(tag);
        return this;
    }

    public AttackActions eventToInstigator(GameplayTag tag) {
        eventToInstigator = tag == null ? GameplayTag.NONE : tag;
        return this;
    }

    public AttackActions eventToTarget(GameplayTag tag) {
        eventToTarget = tag == null ? GameplayTag.NONE : tag;
        return this;
    }

    /** See {@link #whenBlocked}. */
    public AttackActions whenBlocked(boolean runsWhenBlocked) {
        whenBlocked = runsWhenBlocked;
        return this;
    }

    /** Whether these run for {@code hit} — every hit, except one a shield stopped unless {@link #whenBlocked}. */
    public boolean runFor(Hit hit) {
        return whenBlocked || !hit.blocked();
    }

    public AttackActions copy() {
        AttackActions copy = new AttackActions();
        copy.load(save());
        return copy;
    }

    // ---- persistence ----

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        if (!effects.isEmpty()) {
            ListTag list = new ListTag();
            for (AssetRef ref : effects) {
                list.add(StringTag.valueOf(ref.ref()));
            }
            tag.put("effects", list);
        }
        if (!setByCaller.isEmpty()) {
            ListTag rows = new ListTag();
            for (SetByCaller row : setByCaller) {
                CompoundTag entry = new CompoundTag();
                entry.putString("tag", row.tag.name());
                entry.putFloat("value", row.value);
                rows.add(entry);
            }
            tag.put("setByCaller", rows);
        }
        if (!attackTags.isEmpty()) {
            tag.putString("attackTags", attackTags.write());
        }
        if (eventToInstigator.isValid()) {
            tag.putString("eventToInstigator", eventToInstigator.name());
        }
        if (eventToTarget.isValid()) {
            tag.putString("eventToTarget", eventToTarget.name());
        }
        if (whenBlocked) {
            tag.putBoolean("whenBlocked", true);
        }
        return tag;
    }

    public void load(@Nullable CompoundTag tag) {
        effects = new ArrayList<>();
        setByCaller = new ArrayList<>();
        attackTags = new GameplayTagContainer();
        eventToInstigator = GameplayTag.NONE;
        eventToTarget = GameplayTag.NONE;
        whenBlocked = false;
        if (tag == null) {
            return;
        }
        for (Tag ref : tag.getList("effects", Tag.TAG_STRING)) {
            effects.add(AssetRef.of(ref.getAsString()));
        }
        for (Tag row : tag.getList("setByCaller", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) row;
            setByCaller.add(new SetByCaller(GameplayTag.tryOf(entry.getString("tag")), entry.getFloat("value")));
        }
        attackTags = GameplayTagContainer.parse(tag.getString("attackTags"));
        eventToInstigator = tagOf(tag.getString("eventToInstigator"));
        eventToTarget = tagOf(tag.getString("eventToTarget"));
        whenBlocked = tag.getBoolean("whenBlocked");
    }

    private static GameplayTag tagOf(String name) {
        GameplayTag tag = GameplayTag.tryOf(name);
        return tag == null ? GameplayTag.NONE : tag;
    }

    // ---- inspector ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ConfiguratorParser.createConfigurators(father, this);
        father.addConfigurator(setByCallerRows());
    }

    private Configurator setByCallerRows() {
        ArrayConfiguratorGroup<SetByCaller> rows = new ArrayConfiguratorGroup<>("es.notify.attack.set_by_caller",
                false, () -> setByCaller, this::setByCallerRow, true);
        rows.setTips("es.notify.attack.set_by_caller.tips");
        rows.setAddDefault(() -> new SetByCaller(GameplayTag.NONE, 0f));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> setByCaller = new ArrayList<>(list));
        rows.addButton.setId("es_attack_set_by_caller_add");
        rows.removeButton.setId("es_attack_set_by_caller_remove");
        return rows;
    }

    /** One row: the entry's own two fields, drawn by the walk — the tag by the tag picker. */
    private Configurator setByCallerRow(Supplier<SetByCaller> get, Consumer<SetByCaller> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);
        ConfiguratorParser.createConfigurators(row, get.get());
        return row;
    }
}
