package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.asset.EffectEntryNbt;
import com.lowdragmc.entitystudio.runtime.prefab.EffectEntryRows;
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
 *       {@code ApplyGameplayEffectToTarget(TargetData)}), each with its parameters — the Set By Caller numbers only it
 *       gets ({@link EffectEntry});</li>
 *   <li>Hit Parameters — tag → number, for a graph answering the hit to read; no effect reads them, so each number
 *       has one owner and there is no rule for which of two wins (es-builtin-res sheet);</li>
 *   <li>Attack Tags — what this blow is ({@code attack.heavy}, {@code attack.knockdown}): the specs' dynamic asset
 *       tags, and the events' instigator tags;</li>
 *   <li>Event To Instigator / Event To Target — a gameplay event to the attacker's ability system and to the one hit
 *       (Unreal: {@code SendGameplayEventToActor}; an ability waits for it with {@code Wait Gameplay Event}, a hit
 *       reaction is triggered by it);</li>
 *   <li>Cues — executed on the attacker at the hit's point (Unreal: {@code ExecuteGameplayCueWithParams On Owner} with
 *       {@code MakeGameplayCueParametersFromHitResult}, as Lyra plays its impacts);</li>
 *   <li>More Actions — actions of the kinds Java registered ({@link AttackActionTypes}), run after all of the above
 *       (doc 41 §14);</li>
 *   <li>Also When Blocked — whether any of that happens for a hit a shield stopped.</li>
 * </ul>
 *
 * <p>These replace the window's old payload, string keys to string values that only a graph could read. Unreal has no
 * "parameters handed down from a notify": numbers go by Set By Caller and categories by tag, and every consumer — an
 * execution, a calculation graph, an ability — already reads those two.
 *
 * <p>An effect's own cue plays at the hit its spec's context carries only when that hit blocked (a shield, a crate), as
 * Unreal's {@code FindSpawnTransform} does, unless the effect's cue row is set to play at the hit
 * ({@code EffectCue.atHit}). The Cues row here is for what belongs to the blow rather than to an effect — a spark, a
 * clang — and plays whether or not anything was applied: what only a blow that was taken shows is its damage effect's
 * cue. It is the server's, as every action here is: the attacker's own screen sees it a round trip after the swing.
 */
public final class AttackActions implements IConfigurable {

    /**
     * The effects a hit applies, each with its parameters — the numbers its spec is given, and the only ones it gets:
     * what an effect reads is written beside it, so a poison on a blade reads its own {@code data.damage} per tick and
     * the blow's damage effect its own (es-builtin-res sheet). Drawn and saved by hand ({@link EffectEntryRows}).
     */
    public List<EffectEntry> effects = new ArrayList<>();

    /**
     * The hit's parameters: numbers the hit carries for whoever answers it — a graph's {@code On Hit} reading
     * {@code Get Hit Parameter} ("this blow launches its victim eight blocks"). No effect reads them; an effect's own
     * numbers are its entry's. Drawn and saved by hand: the walk has no shape for a list of tag-and-number rows.
     */
    public List<EffectEntry.Parameter> hitParameters = new ArrayList<>();

    @Configurable(name = "es.notify.attack.attack_tags", tips = "es.notify.attack.attack_tags.tips")
    public GameplayTagContainer attackTags = new GameplayTagContainer();

    @Configurable(name = "es.notify.attack.event_to_instigator", tips = "es.notify.attack.event_to_instigator.tips")
    public GameplayTag eventToInstigator = GameplayTag.NONE;

    @Configurable(name = "es.notify.attack.event_to_target", tips = "es.notify.attack.event_to_target.tips")
    public GameplayTag eventToTarget = GameplayTag.NONE;

    /**
     * Cues played where the hit landed — each executed once on the attacker, told the hit's point and the surface's
     * normal there as its location, and the hit in its context.
     */
    @Configurable(name = "es.notify.attack.cues", tips = "es.notify.attack.cues.tips")
    public GameplayTagContainer cues = new GameplayTagContainer();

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

    /** The hit's parameter under {@code tag}, or {@code fallback} when it carries none. */
    public float getHitParameter(GameplayTag tag, float fallback) {
        for (int i = hitParameters.size() - 1; i >= 0; i--) {
            EffectEntry.Parameter row = hitParameters.get(i);
            if (row.tag() == tag) {
                return row.value();
            }
        }
        return fallback;
    }

    /** Whether the hit carries a parameter under {@code tag}. */
    public boolean hasHitParameter(GameplayTag tag) {
        for (EffectEntry.Parameter row : hitParameters) {
            if (row.tag() == tag) {
                return true;
            }
        }
        return false;
    }

    // ---- Java ----

    public AttackActions effect(String ref) {
        effects.add(EffectEntry.of(ref));
        return this;
    }

    /**
     * Adds or replaces one parameter of the effect added last — what that effect's spec is given, under {@code tag}
     * (Unreal's {@code AssignTagSetByCallerMagnitude}). Nothing without an effect to give it to.
     */
    public AttackActions setByCaller(GameplayTag tag, float value) {
        if (!effects.isEmpty()) {
            effects.set(effects.size() - 1, effects.getLast().with(tag, value));
        }
        return this;
    }

    /** Adds or replaces one of the hit's parameters — for a graph answering the hit, read by no effect. */
    public AttackActions hitParameter(GameplayTag tag, float value) {
        hitParameters = new ArrayList<>(EffectEntry.put(hitParameters, tag, value));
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

    /** Adds one of {@link #cues}. */
    public AttackActions cue(GameplayTag tag) {
        if (tag != null && tag.isValid()) {
            cues.add(tag);
        }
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

    private static final String HIT_PARAMETERS = "hitParameters";

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        if (!effects.isEmpty()) {
            tag.put("effects", EffectEntryNbt.writeList(effects));
        }
        if (!hitParameters.isEmpty()) {
            tag.put(HIT_PARAMETERS, EffectEntryNbt.writeParameters(hitParameters));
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
        if (!cues.isEmpty()) {
            tag.putString("cues", cues.write());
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
        hitParameters = new ArrayList<>();
        attackTags = new GameplayTagContainer();
        eventToInstigator = GameplayTag.NONE;
        eventToTarget = GameplayTag.NONE;
        cues = new GameplayTagContainer();
        more = new ArrayList<>();
        whenBlocked = false;
        if (tag == null) {
            return;
        }
        effects = EffectEntryNbt.readList(tag.getList("effects", Tag.TAG_COMPOUND));
        hitParameters = EffectEntryNbt.readParameters(tag.getList(HIT_PARAMETERS, Tag.TAG_COMPOUND));
        attackTags = GameplayTagContainer.parse(tag.getString("attackTags"));
        eventToInstigator = tagOf(tag.getString("eventToInstigator"));
        eventToTarget = tagOf(tag.getString("eventToTarget"));
        cues = GameplayTagContainer.parse(tag.getString("cues"));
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
        // the effects, each a picker and the numbers only it gets
        father.addConfigurator(EffectEntryRows.list(
                "es.notify.attack.effects",
                "es.notify.attack.effects.tips",
                "es.notify.attack.effect",
                "es.notify.attack.effect.tips",
                () -> effects,
                list -> effects = list,
                "es_attack_effect"));
        ConfiguratorParser.createConfigurators(father, this);
        father.addConfigurator(EffectEntryRows.parameters(
                "es.notify.attack.hit_parameters",
                "es.notify.attack.hit_parameters.tips",
                () -> hitParameters,
                list -> hitParameters = list,
                "es_attack_hit_parameters"));
        // with no kind registered there is nothing to add: the list shows only for what a file carried
        if (!AttackActionTypes.all().isEmpty() || !more.isEmpty()) {
            father.addConfigurator(moreRows());
        }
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
