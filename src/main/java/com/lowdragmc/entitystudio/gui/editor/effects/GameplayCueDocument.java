package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.notify.PlaySoundNotify;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConditionalRowsConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.runtime.audio.SoundPickers;
import com.lowdragmc.entitystudio.runtime.cue.CueEffects;
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.CueSound;
import com.lowdragmc.entitystudio.runtime.cue.CueSpawnCondition;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.fx.FirstPersonEffect;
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
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import org.joml.Vector3f;

/**
 * An {@code es_gameplay_cue} while an author is editing it — the mutable half of {@link GameplayCueNotifyDef},
 * as {@link EffectDocument} is an effect's.
 *
 * <p>Laid out as Unreal's two notify Blueprints are: the tag, which kind, and the moments — the burst one for a
 * {@link GameplayCueNotifyDef.Style#BURST}, the four for a {@link GameplayCueNotifyDef.Style#LOOPING}, each with its
 * FX and its sounds. Only the chosen kind's are shown; the other's lines are kept, for switching back.
 */
public class GameplayCueDocument implements IConfigurable {

    /** One FX line. Its settings are its fields, as a notify's are; the FX itself is a search. */
    public static class ParticleRow implements IConfigurable {
        public String fx = "";

        @Configurable(name = "es.cue.placement", tips = "es.cue.placement.tips")
        public CueParticle.Placement placement = CueParticle.Placement.HIT_OR_BODY;

        @Configurable(name = "es.cue.bone", tips = "es.cue.bone.tips")
        public String bone = "";

        @Configurable(name = "es.cue.attached", tips = "es.cue.attached.tips")
        public boolean attached;

        @Configurable(name = "es.fx.forced_death", tips = "es.fx.forced_death.tips")
        public boolean forcedDeath;

        @Configurable(name = "es.cue.offset", tips = "es.cue.offset.tips")
        public Vector3f offset = new Vector3f();

        @Configurable(name = "es.cue.rotation", tips = "es.cue.rotation.tips")
        public Vector3f rotation = new Vector3f();

        @Configurable(name = "es.cue.scale", tips = "es.cue.scale.tips")
        public Vector3f scale = new Vector3f(1f);

        @Configurable(name = "es.perspective.first_person", tips = "es.cue.first_person.tips")
        public FirstPersonEffect firstPerson = FirstPersonEffect.WORLD;

        @Configurable(name = "es.cue.chance_to_play", tips = "es.cue.chance_to_play.tips")
        @ConfigNumber(range = {0, 1})
        public float chanceToPlay = 1f;

        @Configurable(name = "es.cue.locally_controlled_source", tips = "es.cue.locally_controlled_source.tips")
        public CueSpawnCondition.LocallyControlledSource locallyControlledSource =
                CueSpawnCondition.LocallyControlledSource.INSTIGATOR;

        @Configurable(name = "es.cue.locally_controlled_policy", tips = "es.cue.locally_controlled_policy.tips")
        public CueSpawnCondition.LocallyControlledPolicy locallyControlledPolicy =
                CueSpawnCondition.LocallyControlledPolicy.ALWAYS;

        @Configurable(
                name = "es.cue.source_tag_requirements",
                tips = "es.cue.source_tag_requirements.tips",
                subConfigurable = true)
        public GameplayTagRequirements sourceTagRequirements = new GameplayTagRequirements();

        @Configurable(
                name = "es.cue.target_tag_requirements",
                tips = "es.cue.target_tag_requirements.tips",
                subConfigurable = true)
        public GameplayTagRequirements targetTagRequirements = new GameplayTagRequirements();

        public ParticleRow() {}

        public ParticleRow(CueParticle particle) {
            this.fx = particle.fx();
            this.placement = particle.placement();
            this.bone = particle.bone();
            this.attached = particle.attached();
            this.forcedDeath = particle.forcedDeath();
            this.offset = new Vector3f(particle.offset());
            this.rotation = new Vector3f(particle.rotation());
            this.scale = new Vector3f(particle.scale());
            this.firstPerson = particle.firstPerson();
            CueSpawnCondition condition = particle.condition();
            this.chanceToPlay = condition.chanceToPlay();
            this.locallyControlledSource = condition.locallyControlledSource();
            this.locallyControlledPolicy = condition.locallyControlledPolicy();
            this.sourceTagRequirements = condition.sourceTagRequirements();
            this.targetTagRequirements = condition.targetTagRequirements();
        }

        public CueParticle toParticle() {
            return new CueParticle(
                    fx,
                    placement,
                    bone,
                    attached,
                    forcedDeath,
                    offset,
                    rotation,
                    scale,
                    firstPerson,
                    new CueSpawnCondition(
                            chanceToPlay,
                            locallyControlledSource,
                            locallyControlledPolicy,
                            sourceTagRequirements,
                            targetTagRequirements));
        }

        @Override
        public void buildConfigurator(ConfiguratorGroup father) {
            FxPickers.addPhotonFxPicker(father, "es.cue.fx", () -> fx, chosen -> fx = chosen == null ? "" : chosen);
            ConfiguratorParser.createConfigurators(father, this);
        }
    }

    /**
     * One sound line — where on the body, the FX line's condition, and how loud and how it fades. A fresh one plays the
     * Play Sound notify's first sound: what its picker shows is what is saved.
     */
    public static class SoundRow implements IConfigurable {
        public String sound = PlaySoundNotify.DEFAULT_SOUND;

        @Configurable(name = "es.cue.bone", tips = "es.cue.bone.tips")
        public String bone = "";

        @Configurable(name = "es.cue.sound_attached", tips = "es.cue.sound_attached.tips")
        public boolean attached;

        @Configurable(name = "es.cue.volume", tips = "es.cue.volume.tips")
        @ConfigNumber(range = {0, 4})
        public float volume = 1f;

        @Configurable(name = "es.cue.pitch", tips = "es.cue.pitch.tips")
        @ConfigNumber(range = {0.5, 2})
        public float pitch = 1f;

        @Configurable(name = "es.cue.looping_fade_out_duration", tips = "es.cue.looping_fade_out_duration.tips")
        @ConfigNumber(range = {0, 10})
        public float loopingFadeOutDuration = CueSound.DEFAULT_FADE_OUT;

        @Configurable(name = "es.cue.looping_fade_volume_level", tips = "es.cue.looping_fade_volume_level.tips")
        @ConfigNumber(range = {0, 1})
        public float loopingFadeVolumeLevel;

        @Configurable(name = "es.cue.chance_to_play", tips = "es.cue.chance_to_play.tips")
        @ConfigNumber(range = {0, 1})
        public float chanceToPlay = 1f;

        @Configurable(name = "es.cue.locally_controlled_source", tips = "es.cue.locally_controlled_source.tips")
        public CueSpawnCondition.LocallyControlledSource locallyControlledSource =
                CueSpawnCondition.LocallyControlledSource.INSTIGATOR;

        @Configurable(name = "es.cue.locally_controlled_policy", tips = "es.cue.locally_controlled_policy.tips")
        public CueSpawnCondition.LocallyControlledPolicy locallyControlledPolicy =
                CueSpawnCondition.LocallyControlledPolicy.ALWAYS;

        @Configurable(
                name = "es.cue.source_tag_requirements",
                tips = "es.cue.source_tag_requirements.tips",
                subConfigurable = true)
        public GameplayTagRequirements sourceTagRequirements = new GameplayTagRequirements();

        @Configurable(
                name = "es.cue.target_tag_requirements",
                tips = "es.cue.target_tag_requirements.tips",
                subConfigurable = true)
        public GameplayTagRequirements targetTagRequirements = new GameplayTagRequirements();

        public SoundRow() {}

        public SoundRow(CueSound sound) {
            this.sound = sound.sound();
            this.bone = sound.bone();
            this.attached = sound.attached();
            this.volume = sound.volume();
            this.pitch = sound.pitch();
            this.loopingFadeOutDuration = sound.loopingFadeOutDuration();
            this.loopingFadeVolumeLevel = sound.loopingFadeVolumeLevel();
            CueSpawnCondition condition = sound.condition();
            this.chanceToPlay = condition.chanceToPlay();
            this.locallyControlledSource = condition.locallyControlledSource();
            this.locallyControlledPolicy = condition.locallyControlledPolicy();
            this.sourceTagRequirements = condition.sourceTagRequirements();
            this.targetTagRequirements = condition.targetTagRequirements();
        }

        public CueSound toSound() {
            return new CueSound(
                    sound,
                    bone,
                    attached,
                    volume,
                    pitch,
                    loopingFadeOutDuration,
                    loopingFadeVolumeLevel,
                    new CueSpawnCondition(
                            chanceToPlay,
                            locallyControlledSource,
                            locallyControlledPolicy,
                            sourceTagRequirements,
                            targetTagRequirements));
        }

        @Override
        public void buildConfigurator(ConfiguratorGroup father) {
            // the Play button hears it flat, at the camera, at this row's volume and pitch
            SoundPickers.addSoundPicker(
                    father,
                    "es.cue.sound",
                    "es.cue.sound.tips",
                    () -> sound,
                    chosen -> sound = chosen == null ? "" : chosen,
                    event -> Minecraft.getInstance()
                            .getSoundManager()
                            .play(SimpleSoundInstance.forUI(event, pitch, volume)));
            ConfiguratorParser.createConfigurators(father, this);
        }
    }

    /** One moment's FX and sounds — what {@link CueEffects} is while it is edited. */
    public static final class Moment {
        private final List<ParticleRow> particles = new ArrayList<>();
        private final List<SoundRow> sounds = new ArrayList<>();

        public List<ParticleRow> particles() {
            return particles;
        }

        public List<SoundRow> sounds() {
            return sounds;
        }

        private void read(CueEffects effects) {
            effects.particles().forEach(particle -> particles.add(new ParticleRow(particle)));
            effects.sounds().forEach(sound -> sounds.add(new SoundRow(sound)));
        }

        private CueEffects toEffects() {
            // a row with nothing picked yet is dropped by CueEffects, as an empty modifier is
            List<CueParticle> fx = new ArrayList<>(particles.size());
            particles.forEach(row -> fx.add(row.toParticle()));
            List<CueSound> heard = new ArrayList<>(sounds.size());
            sounds.forEach(row -> heard.add(row.toSound()));
            return new CueEffects(fx, heard);
        }
    }

    private String tag = "";
    private GameplayCueNotifyDef.Style style = GameplayCueNotifyDef.Style.BURST;
    private boolean isOverride = true;
    private final Moment burst = new Moment();
    private final Moment application = new Moment();
    private final Moment looping = new Moment();
    private final Moment recurring = new Moment();
    private final Moment removal = new Moment();

    public GameplayCueDocument() {}

    public static GameplayCueDocument of(GameplayCueNotifyDef def) {
        GameplayCueDocument document = new GameplayCueDocument();
        document.tag = def.cueTag().name();
        document.style = def.style();
        document.isOverride = def.isOverride();
        document.burst.read(def.burst());
        document.application.read(def.application());
        document.looping.read(def.looping());
        document.recurring.read(def.recurring());
        document.removal.read(def.removal());
        return document;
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

    public Moment burst() {
        return burst;
    }

    public Moment application() {
        return application;
    }

    public Moment looping() {
        return looping;
    }

    public Moment recurring() {
        return recurring;
    }

    public Moment removal() {
        return removal;
    }

    public GameplayCueNotifyDef toDef() {
        GameplayTag cueTag = GameplayTag.tryOf(tag);
        return new GameplayCueNotifyDef(
                cueTag == null ? GameplayTag.NONE : cueTag,
                style,
                isOverride,
                burst.toEffects(),
                application.toEffects(),
                looping.toEffects(),
                recurring.toEffects(),
                removal.toEffects());
    }

    // ---- the inspector ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurators(
                new GameplayTagConfigurator("es.cue.tag", () -> tag, this::setTag, true).setTips("es.cue.tag.tips"));
        father.addConfigurators(new SelectorConfigurator<>(
                        "es.cue.style",
                        () -> style,
                        this::setStyle,
                        GameplayCueNotifyDef.Style.BURST,
                        true,
                        List.of(GameplayCueNotifyDef.Style.values()),
                        EnumAccessor::getEnumDisplayKey)
                .setTips("es.cue.style.tips"));
        father.addConfigurators(
                new BooleanConfigurator("es.cue.override", () -> isOverride, value -> isOverride = value, true, true)
                        .setTips("es.cue.override.tips"));
        // only the moments the chosen kind plays: the other's would be saved and never heard from
        father.addConfigurators(new ConditionalRowsConfigurator(
                () -> style == GameplayCueNotifyDef.Style.BURST,
                rows -> rows.addConfigurators(moment("es.cue.burst", "es.cue.burst.tips", "es_cue_burst", burst))));
        father.addConfigurators(new ConditionalRowsConfigurator(
                () -> style == GameplayCueNotifyDef.Style.LOOPING,
                rows -> rows.addConfigurators(
                        moment("es.cue.application", "es.cue.application.tips", "es_cue_application", application),
                        moment("es.cue.looping", "es.cue.looping.tips", "es_cue_looping", looping),
                        moment("es.cue.recurring", "es.cue.recurring.tips", "es_cue_recurring", recurring),
                        moment("es.cue.removal", "es.cue.removal.tips", "es_cue_removal", removal))));
    }

    /**
     * One moment: its FX list and its sound list.
     *
     * @param tipKey spelled out at the call site, for {@code LangCoverageTest} — as {@code EffectDocument.tipped}'s are
     */
    private static Configurator moment(String nameKey, String tipKey, String idPrefix, Moment moment) {
        // open: the + is inside the fold, and the moments are this tab's whole content
        ConfiguratorGroup group = new ConfiguratorGroup(nameKey, false);
        group.setTips(tipKey);
        group.addConfigurators(list("es.cue.particles", idPrefix, moment.particles, ParticleRow::new));
        group.addConfigurators(list("es.cue.sounds", idPrefix + "_sound", moment.sounds, SoundRow::new));
        return group;
    }

    private static <T extends IConfigurable> Configurator list(
            String nameKey, String idPrefix, List<T> rows, Supplier<T> fresh) {
        ArrayConfiguratorGroup<T> list =
                new ArrayConfiguratorGroup<>(nameKey, false, () -> rows, GameplayCueDocument::row, true);
        list.setAddDefault(fresh::get);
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

    private static <T extends IConfigurable> Configurator row(Supplier<T> get, Consumer<T> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        get.get().buildConfigurator(row);
        return row;
    }
}
