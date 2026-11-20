package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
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
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * What a hit does, once it has landed — the actions on an attack (doc 41 §7.5), run on the side that has authority,
 * after both sides of the hit have been told ({@link HitEvents}).
 *
 * <ul>
 *   <li>Effects — applied to what was hit, each spec carrying this hit in its context (Unreal: an ability's
 *       {@code ApplyGameplayEffectToTarget(TargetData)}), each with the numbers only it gets ({@link EffectEntry});</li>
 *   <li>Set By Caller — tag → number, written into every one of those specs (Unreal's
 *       {@code AssignTagSetByCallerMagnitude}, the tag version being the usual one), and what a graph reads off the
 *       hit;</li>
 *   <li>Attack Tags — what this blow is ({@code attack.heavy}, {@code attack.knockdown}): the specs' dynamic asset
 *       tags, and the events' instigator tags;</li>
 *   <li>Event To Instigator / Event To Target — a gameplay event to the attacker's ability system and to the one hit
 *       (Unreal: {@code SendGameplayEventToActor}; an ability waits for it with {@code Wait Gameplay Event}, a hit
 *       reaction is triggered by it);</li>
 *   <li>More Actions — actions of the kinds Java registered ({@link AttackActionTypes}), run after all of the above
 *       (doc 41 §14);</li>
 *   <li>Also When Blocked — whether any of that happens for a hit a shield stopped.</li>
 * </ul>
 *
 * <p>These replace the window's old payload, string keys to string values that only a graph could read. Unreal has no
 * "parameters handed down from a notify": numbers go by Set By Caller and categories by tag, and every consumer — an
 * execution, a calculation graph, an ability — already reads those two.
 *
 * <p>No Cue row yet (doc 41 §7.5 lists one). Meanwhile an effect's cue plays at the hit its spec's context carries only
 * when that hit blocked (a shield, a crate), as Unreal's {@code FindSpawnTransform} does; an ordinary blow's plays on
 * the body.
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

    /**
     * One effect a hit applies, and the numbers only it gets — written after the hit's own ({@link #setByCaller}), so
     * one under the same tag wins for this effect alone. A poison on a blade then reads its own {@code data.damage}
     * per tick while the blow's damage effect reads the hit's (doc 71 §5). Unreal has no window; its ability makes
     * each spec and gives each its own numbers, which this is the window's form of.
     */
    public static final class EffectEntry {
        public AssetRef effect;
        public List<SetByCaller> setByCaller = new ArrayList<>();

        public EffectEntry(@Nullable AssetRef effect) {
            this.effect = effect == null ? AssetRef.EMPTY : effect;
        }
    }

    /** Drawn and saved by hand: each entry is a picker and a list of tag-and-number rows. */
    public List<EffectEntry> effects = new ArrayList<>();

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
     * Whether a hit a shield stopped runs these too — off, so a blocked blow does nothing but tell both sides: the
     * defender's parry and the attacker's recoil are the whole of it. On for a guard break, a blow that goes through a
     * shield.
     *
     * <p>Unreal has nothing to copy here — it has no attack actions, and a project's ability decides in code what a
     * blocked hit does. Without the switch a guard would take the full damage of every blow it blocked.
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
        effects.add(new EffectEntry(AssetRef.of(ref)));
        return this;
    }

    /** Adds or replaces one Set By Caller row of the hit's — every effect gets it. */
    public AttackActions setByCaller(GameplayTag tag, float value) {
        put(setByCaller, tag, value);
        return this;
    }

    /**
     * Adds or replaces one Set By Caller row of the effect added last — only it gets it, over the hit's own. Nothing
     * without an effect to give it to.
     */
    public AttackActions effectSetByCaller(GameplayTag tag, float value) {
        if (!effects.isEmpty()) {
            put(effects.getLast().setByCaller, tag, value);
        }
        return this;
    }

    private static void put(List<SetByCaller> rows, GameplayTag tag, float value) {
        for (SetByCaller row : rows) {
            if (row.tag == tag) {
                row.value = value;
                return;
            }
        }
        rows.add(new SetByCaller(tag, value));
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
            for (EffectEntry effect : effects) {
                CompoundTag entry = new CompoundTag();
                entry.putString("effect", effect.effect.ref());
                if (!effect.setByCaller.isEmpty()) {
                    entry.put("setByCaller", saveRows(effect.setByCaller));
                }
                list.add(entry);
            }
            tag.put("effects", list);
        }
        if (!setByCaller.isEmpty()) {
            tag.put("setByCaller", saveRows(setByCaller));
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
        for (Tag row : tag.getList("effects", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) row;
            EffectEntry effect = new EffectEntry(AssetRef.of(entry.getString("effect")));
            effect.setByCaller = loadRows(entry);
            effects.add(effect);
        }
        setByCaller = loadRows(tag);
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

    private static ListTag saveRows(List<SetByCaller> rows) {
        ListTag list = new ListTag();
        for (SetByCaller row : rows) {
            CompoundTag entry = new CompoundTag();
            entry.putString("tag", row.tag.name());
            entry.putFloat("value", row.value);
            list.add(entry);
        }
        return list;
    }

    private static List<SetByCaller> loadRows(CompoundTag tag) {
        List<SetByCaller> rows = new ArrayList<>();
        for (Tag row : tag.getList("setByCaller", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) row;
            rows.add(new SetByCaller(GameplayTag.tryOf(entry.getString("tag")), entry.getFloat("value")));
        }
        return rows;
    }

    // ---- inspector ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurator(effectRows());
        ConfiguratorParser.createConfigurators(father, this);
        father.addConfigurator(setByCallerRows(
                "es.notify.attack.set_by_caller",
                "es.notify.attack.set_by_caller.tips",
                () -> setByCaller,
                list -> setByCaller = list,
                "es_attack_set_by_caller"));
        // with no kind registered there is nothing to add: the list shows only for what a file carried
        if (!AttackActionTypes.all().isEmpty() || !more.isEmpty()) {
            father.addConfigurator(moreRows());
        }
    }

    /** The effects, each a picker and the numbers only it gets. */
    private Configurator effectRows() {
        ArrayConfiguratorGroup<EffectEntry> rows = new ArrayConfiguratorGroup<>(
                "es.notify.attack.effects", false, () -> effects, AttackActions::effectRow, true);
        rows.setTips("es.notify.attack.effects.tips");
        rows.setAddDefault(() -> new EffectEntry(AssetRef.EMPTY));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        // written back on every change, or a row added, removed or reordered is lost at save
        rows.setOnUpdate(list -> effects = new ArrayList<>(list));
        rows.addButton.setId("es_attack_effect_add");
        rows.removeButton.setId("es_attack_effect_remove");
        return rows;
    }

    private static Configurator effectRow(Supplier<EffectEntry> get, Consumer<EffectEntry> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);
        row.addConfigurators(InspectorFields.assetRef(
                        "es.notify.attack.effect",
                        ESAssetKinds.EFFECT,
                        () -> get.get().effect.ref(),
                        ref -> {
                            get.get().effect = AssetRef.of(ref);
                            set.accept(get.get());
                        })
                .setTips("es.notify.attack.effect.tips"));
        row.addConfigurators(setByCallerRows(
                "es.notify.attack.effect_set_by_caller",
                "es.notify.attack.effect_set_by_caller.tips",
                () -> get.get().setByCaller,
                list -> {
                    get.get().setByCaller = list;
                    set.accept(get.get());
                },
                "es_attack_effect_set_by_caller"));
        return row;
    }

    /** A list of tag-and-number rows — the hit's, or one effect's. */
    private static Configurator setByCallerRows(
            String key, String tipKey, Supplier<List<SetByCaller>> get, Consumer<List<SetByCaller>> set, String id) {
        ArrayConfiguratorGroup<SetByCaller> rows =
                new ArrayConfiguratorGroup<>(key, false, get, AttackActions::setByCallerRow, true);
        rows.setTips(tipKey);
        rows.setAddDefault(() -> new SetByCaller(GameplayTag.NONE, 0f));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> set.accept(new ArrayList<>(list)));
        rows.addButton.setId(id + "_add");
        rows.removeButton.setId(id + "_remove");
        return rows;
    }

    /** One row: the entry's own two fields, drawn by the walk — the tag by the tag picker. */
    private static Configurator setByCallerRow(Supplier<SetByCaller> get, Consumer<SetByCaller> set) {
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
