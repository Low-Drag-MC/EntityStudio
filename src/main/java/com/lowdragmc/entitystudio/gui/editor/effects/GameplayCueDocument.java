package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>An {@code es_gameplay_cue} while an author is editing it</b> — the mutable half of {@link GameplayCueNotifyDef},
 * as {@link EffectDocument} is an effect's.
 *
 * <p>Laid out as Unreal's two notify Blueprints are: the tag, which kind, and the FX lists — the burst one for a
 * {@link GameplayCueNotifyDef.Style#BURST}, the four for a {@link GameplayCueNotifyDef.Style#LOOPING}. All five are
 * shown whichever kind it is; the tips say which plays.
 */
public class GameplayCueDocument implements IConfigurable {

    /** One FX line. Its settings are its fields, as a notify's are; the FX itself is a search. */
    public static class ParticleRow implements IConfigurable {
        public String fx = "";
        @Configurable(name = "es.cue.bone", tips = "es.cue.bone.tips")
        public String bone = "";
        @Configurable(name = "es.cue.attached", tips = "es.cue.attached.tips")
        public boolean attached;
        @Configurable(name = "es.cue.offset", tips = "es.cue.offset.tips")
        public Vector3f offset = new Vector3f();
        @Configurable(name = "es.cue.rotation", tips = "es.cue.rotation.tips")
        public Vector3f rotation = new Vector3f();
        @Configurable(name = "es.cue.scale")
        public Vector3f scale = new Vector3f(1f);
        @Configurable(name = "es.cue.chance_to_play", tips = "es.cue.chance_to_play.tips")
        @ConfigNumber(range = {0, 1})
        public float chanceToPlay = 1f;
        @Configurable(name = "es.cue.locally_controlled_source", tips = "es.cue.locally_controlled_source.tips")
        public CueParticle.LocallyControlledSource locallyControlledSource = CueParticle.LocallyControlledSource.INSTIGATOR;
        @Configurable(name = "es.cue.locally_controlled_policy", tips = "es.cue.locally_controlled_policy.tips")
        public CueParticle.LocallyControlledPolicy locallyControlledPolicy = CueParticle.LocallyControlledPolicy.ALWAYS;

        public ParticleRow() {
        }

        public ParticleRow(CueParticle particle) {
            this.fx = particle.fx();
            this.bone = particle.bone();
            this.attached = particle.attached();
            this.offset = new Vector3f(particle.offset());
            this.rotation = new Vector3f(particle.rotation());
            this.scale = new Vector3f(particle.scale());
            this.chanceToPlay = particle.chanceToPlay();
            this.locallyControlledSource = particle.locallyControlledSource();
            this.locallyControlledPolicy = particle.locallyControlledPolicy();
        }

        public CueParticle toParticle() {
            return new CueParticle(fx, bone, attached, offset, rotation, scale, chanceToPlay, locallyControlledSource,
                    locallyControlledPolicy);
        }

        @Override
        public void buildConfigurator(ConfiguratorGroup father) {
            FxPickers.addPhotonFxPicker(father, "es.cue.fx", () -> fx, chosen -> fx = chosen == null ? "" : chosen);
            ConfiguratorParser.createConfigurators(father, this);
        }
    }

    private String tag = "";
    private GameplayCueNotifyDef.Style style = GameplayCueNotifyDef.Style.BURST;
    private boolean isOverride = true;
    private final List<ParticleRow> burst = new ArrayList<>();
    private final List<ParticleRow> application = new ArrayList<>();
    private final List<ParticleRow> looping = new ArrayList<>();
    private final List<ParticleRow> recurring = new ArrayList<>();
    private final List<ParticleRow> removal = new ArrayList<>();

    public GameplayCueDocument() {
    }

    public static GameplayCueDocument of(GameplayCueNotifyDef def) {
        GameplayCueDocument document = new GameplayCueDocument();
        document.tag = def.cueTag().name();
        document.style = def.style();
        document.isOverride = def.isOverride();
        rowsOf(def.burst(), document.burst);
        rowsOf(def.application(), document.application);
        rowsOf(def.looping(), document.looping);
        rowsOf(def.recurring(), document.recurring);
        rowsOf(def.removal(), document.removal);
        return document;
    }

    private static void rowsOf(List<CueParticle> particles, List<ParticleRow> rows) {
        for (CueParticle particle : particles) {
            rows.add(new ParticleRow(particle));
        }
    }

    public GameplayCueDocument copy() {
        return of(toDef());
    }

    public void setTag(String tag) {
        this.tag = tag == null ? "" : tag;
    }

    public void setStyle(GameplayCueNotifyDef.Style style) {
        this.style = style == null ? GameplayCueNotifyDef.Style.BURST : style;
    }

    public List<ParticleRow> burst() {
        return burst;
    }

    public List<ParticleRow> application() {
        return application;
    }

    public List<ParticleRow> looping() {
        return looping;
    }

    public List<ParticleRow> recurring() {
        return recurring;
    }

    public List<ParticleRow> removal() {
        return removal;
    }

    public GameplayCueNotifyDef toDef() {
        GameplayTag cueTag = GameplayTag.tryOf(tag);
        return new GameplayCueNotifyDef(cueTag == null ? GameplayTag.NONE : cueTag, style, isOverride,
                particles(burst), particles(application), particles(looping), particles(recurring),
                particles(removal));
    }

    private static List<CueParticle> particles(List<ParticleRow> rows) {
        List<CueParticle> out = new ArrayList<>(rows.size());
        for (ParticleRow row : rows) {
            out.add(row.toParticle());   // one with no FX is dropped by the def, as an empty modifier is
        }
        return out;
    }

    // ---- the inspector ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurators(new GameplayTagConfigurator("es.cue.tag", () -> tag, this::setTag, true)
                .setTips("es.cue.tag.tips"));
        father.addConfigurators(new SelectorConfigurator<>("es.cue.style", () -> style, this::setStyle,
                GameplayCueNotifyDef.Style.BURST, true, List.of(GameplayCueNotifyDef.Style.values()),
                EnumAccessor::getEnumDisplayKey).setTips("es.cue.style.tips"));
        father.addConfigurators(new BooleanConfigurator("es.cue.override", () -> isOverride,
                value -> isOverride = value, true, true).setTips("es.cue.override.tips"));
        father.addConfigurators(particleList("es.cue.burst", "es.cue.burst.tips", "es_cue_burst", burst));
        father.addConfigurators(particleList("es.cue.application", "es.cue.application.tips", "es_cue_application",
                application));
        father.addConfigurators(particleList("es.cue.looping", "es.cue.looping.tips", "es_cue_looping", looping));
        father.addConfigurators(particleList("es.cue.recurring", "es.cue.recurring.tips", "es_cue_recurring",
                recurring));
        father.addConfigurators(particleList("es.cue.removal", "es.cue.removal.tips", "es_cue_removal", removal));
    }

    /**
     * One FX list.
     *
     * @param tipKey spelled out at the call site, for {@code LangCoverageTest} — as {@code EffectDocument.tipped}'s are
     */
    private static Configurator particleList(String nameKey, String tipKey, String idPrefix, List<ParticleRow> rows) {
        // open: the + is inside the fold, and the lists are this tab's whole content
        ArrayConfiguratorGroup<ParticleRow> list = new ArrayConfiguratorGroup<>(nameKey, false, () -> rows,
                GameplayCueDocument::particleRow, true);
        list.setTips(tipKey);
        list.setAddDefault(ParticleRow::new);
        list.setCanAdd(true);
        list.setCanRemove(true);
        list.setCanReorder(true);
        list.setOnUpdate(updated -> {
            rows.clear();
            rows.addAll(updated);
        });
        list.addButton.setId(idPrefix + "_add");
        list.removeButton.setId(idPrefix + "_remove");
        return list;
    }

    private static Configurator particleRow(Supplier<ParticleRow> get, Consumer<ParticleRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        get.get().buildConfigurator(row);
        return row;
    }
}
