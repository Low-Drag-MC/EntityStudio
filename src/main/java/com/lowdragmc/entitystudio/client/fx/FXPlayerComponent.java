package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayer;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * <b>FX Player</b> — plays one Photon FX at the object it sits on: Unity's {@code ParticleSystem}
 * on a GameObject, Unreal's {@code UNiagaraComponent} on an actor. The object's transform is the
 * effect's; there is no offset here because there is no need for one — move the object.
 *
 * <p><b>Client only</b>, and <b>not because of where it is registered</b>. A dedicated server never
 * has the class, but an integrated server shares the client's process and the client's registry,
 * so "only the client registers it" would leave a single-player world building the real thing on
 * the server thread. What keeps it off a server tree is
 * {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponentType#clientOnly()} on its
 * registration plus {@code PrefabInstance.demoteClientOnly} / {@code ESObject.addComponent}, which
 * put an {@code UnknownComponent} in its slot — data intact — whenever the tree's host is on a
 * server level. Nothing on it replicates: a server-side script that wants an effect on a body asks
 * a client through {@code es_client_rpc}, and the client's script calls {@link #play()}. That is
 * the split the notify types keep too (doc 27 §9.5).
 *
 * <p>The component owns at most one {@link FxInstance} at a time and is that instance's
 * {@link EffectSource.Component source} in the tree's {@link LiveEffects}, so a script's
 * <i>Get Component FX</i> finds it and the tree's end stops it. Where it plays: the host entity's
 * level in a world, the level a preview bound to the tree ({@link LiveEffects#bindLevel}) in an
 * editor — a preview that bound none shows nothing, and says so once.
 */
public final class FXPlayerComponent extends ESComponent implements FxPlayer {

    public static final String TYPE = "fx_player";

    /** The Photon FX id, {@code namespace:path} under {@code assets/<ns>/fx/}; drawn as a search, not a text field. */
    @Persisted
    private String effect = "";

    /** Unreal's {@code bAutoActivate}, Unity's Play On Awake: starts when the component starts. */
    @Configurable(name = "es.fx_player.play_on_enable", tips = "es.fx_player.play_on_enable.tips")
    private boolean playOnEnable = true;

    /** Starts the FX again each time it ends, for as long as the component means to be playing. */
    @Configurable(name = "es.fx_player.loop", tips = "es.fx_player.loop.tips")
    private boolean loop = false;

    /** Follows the object after spawning, or stays where it spawned. */
    @Configurable(name = "es.fx_player.attached", tips = "es.fx_player.attached.tips")
    private boolean attached = true;

    @Nullable
    private transient FxInstance instance;
    private transient boolean playing;
    private transient boolean warnedNoLevel;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- what it plays

    public String effect() {
        return effect;
    }

    public void setEffect(String effect) {
        this.effect = effect == null ? "" : effect;
    }

    public boolean playOnEnable() {
        return playOnEnable;
    }

    public void setPlayOnEnable(boolean playOnEnable) {
        this.playOnEnable = playOnEnable;
    }

    public boolean loop() {
        return loop;
    }

    public void setLoop(boolean loop) {
        this.loop = loop;
    }

    public boolean attached() {
        return attached;
    }

    public void setAttached(boolean attached) {
        this.attached = attached;
    }

    // ---- FxPlayer

    @Override
    public void play() {
        playing = true;
        spawn();
    }

    @Override
    public void stop(boolean force) {
        playing = false;
        FxInstance current = instance;
        instance = null;
        if (current != null) {
            current.stop(force);
        }
    }

    @Override
    public boolean isPlaying() {
        return playing;
    }

    @Override
    @Nullable
    public FxHandle instance() {
        return instance;
    }

    /** The live instance, for a test or an owner that wants Photon's own object. */
    @Nullable
    public FxInstance fxInstance() {
        return instance;
    }

    // ---- lifecycle: play with the component, stop with it

    @Override
    public void onEnable() {
        if (playOnEnable) {
            play();
        }
    }

    @Override
    public void onDisable() {
        stop(true);
    }

    /**
     * Keeps the playback the component means to have: a looped FX that ended is started again, an
     * unlooped one that ended is let go. The following itself costs nothing here — the anchor is
     * read by the executor on Photon's own frame callback.
     */
    @Override
    public void updateFrame(float deltaSeconds) {
        if (!playing) {
            return;
        }
        FxInstance current = instance;
        if (current != null && current.isAlive()) {
            return;
        }
        if (loop) {
            spawn();
        } else if (current != null) {
            instance = null;
            playing = false;
        }
    }

    private void spawn() {
        FxInstance previous = instance;
        instance = null;
        if (previous != null) {
            previous.stop(true);
        }
        ESObject object = owner();
        PrefabInstance tree = object == null ? null : object.tree();
        if (tree == null || effect.isEmpty()) {
            return;
        }
        Level level = FxSpawns.levelOf(tree);
        if (level == null) {
            if (!warnedNoLevel) {
                warnedNoLevel = true;
                com.lowdragmc.entitystudio.EntityStudio.LOGGER.warn(
                        "FX Player on '{}' has no level to play into: the tree rides no entity and no preview bound one",
                        object.name());
            }
            return;
        }
        // ⚠️ The level is asked BEFORE Photon is: a server tree never carries this component
        // (a client-only kind is demoted to an UnknownComponent), and this is the second lock on
        // the same door — Photon loading an FX compiles shaders, and off the render thread that
        // poisons every material it has. An editor preview's dummy level counts as the client,
        // which it is.
        if (!level.isClientSide()) {
            return;
        }
        instance = FxSpawns.spawn(level, effect, new ObjectAnchor(object), attached,
                new EffectSource.Component(this), tree);
    }

    // ---- inspector

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        FxPickers.addEffectPicker(father, "es.fx_player.effect", () -> effect, this::setEffect);
        ConfiguratorParser.createConfigurators(father, this);
    }
}
