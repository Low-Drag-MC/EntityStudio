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
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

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
 *   <li><b>More Actions</b> — actions of the kinds Java registered ({@link AttackActionTypes}), run
 *       after all of the above (doc 41 §14);</li>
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

    /** Drawn and saved by hand: each is its kind's id and its own fields. Run by {@link HitEvents}. */
    public List<AttackAction> more = new ArrayList<>();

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

    /** Adds one of {@link #more}. */
    public AttackActions add(AttackAction action) {
        more.add(action);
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
        if (!more.isEmpty()) {
            ListTag list = new ListTag();
            for (AttackAction action : more) {
                CompoundTag entry = new CompoundTag();
                entry.putString("type", action.type().id());
                entry.put("data", action.save());
                list.add(entry);
            }
            tag.put("more", list);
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
        more = new ArrayList<>();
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
        for (Tag row : tag.getList("more", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) row;
            more.add(AttackActionTypes.load(entry.getString("type"), entry.getCompound("data")));
        }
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
        // with no kind registered there is nothing to add: the list shows only for what a file carried
        if (!AttackActionTypes.all().isEmpty() || !more.isEmpty()) {
            father.addConfigurator(moreRows());
        }
    }

    private Configurator setByCallerRows() {
        ArrayConfiguratorGroup<SetByCaller> rows = new ArrayConfiguratorGroup<>(
                "es.notify.attack.set_by_caller", false, () -> setByCaller, this::setByCallerRow, true);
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

    private Configurator moreRows() {
        MoreRows rows = new MoreRows(() -> more);
        rows.setTips("es.notify.attack.more.tips");
        rows.setCanAdd(!AttackActionTypes.all().isEmpty());
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> more = new ArrayList<>(list));
        rows.addButton.setId("es_attack_more_add");
        rows.removeButton.setId("es_attack_more_remove");
        return rows;
    }

    /** One action: its own fields under its kind's name — for a kind this build has not got, nothing to edit. */
    private static Configurator moreRow(Supplier<AttackAction> get, Consumer<AttackAction> set) {
        AttackAction action = get.get();
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setLabel(action.type().displayName());
        row.setCanCollapse(false);
        if (action instanceof UnknownAttackAction) {
            row.setTips("es.notify.attack.more.unknown.tips");
        } else {
            action.buildConfigurator(row);
        }
        return row;
    }

    /** The More Actions list, whose add button first asks which kind. */
    private static final class MoreRows extends ArrayConfiguratorGroup<AttackAction> {

        @Nullable
        private AttackActionTypes.Type<?> picked;

        private MoreRows(Supplier<List<AttackAction>> source) {
            super("es.notify.attack.more", false, source, AttackActions::moreRow, true);
            setAddDefault(() -> picked.create());
        }

        @Override
        protected void onAdd(UIEvent event) {
            var mui = getModularUI();
            if (mui == null) {
                return;
            }
            TreeBuilder.Menu menu = TreeBuilder.Menu.start();
            for (AttackActionTypes.Type<?> type : AttackActionTypes.all()) {
                menu.leaf(type.displayName(), () -> {
                    picked = type;
                    try {
                        super.onAdd(event);
                    } finally {
                        picked = null;
                    }
                });
            }
            var offset = mui.ui.rootElement.worldToLocalLayoutOffset(new Vector2f(event.x, event.y));
            var kinds = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                    .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                    .setOnNodeClicked(TreeBuilder.Menu::handle);
            kinds.addClass("__node-graph-view_context-menu__");
            Style.importantPipeline(kinds.getLayout(), l -> l.left(offset.x).top(offset.y));
            mui.ui.rootElement.addChild(kinds);
        }
    }
}
