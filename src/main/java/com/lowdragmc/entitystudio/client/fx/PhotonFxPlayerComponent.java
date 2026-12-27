package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.fx.FirstPersonEffect;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayer;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXHelper;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Photon FX Player — plays one Photon FX at the object it sits on: Unity's {@code ParticleSystem} on a GameObject,
 * Unreal's {@code UNiagaraComponent} on an actor. The object's transform is the FX's; there is no offset here — move
 * the object.
 *
 * <p>Client only, and not because of where it is registered: a dedicated server never has the class, but an
 * integrated server shares the client's process and registry, so "only the client registers it" would leave a
 * single-player world building the real thing on the server thread. What keeps it off a server tree is
 * {@link ESComponentType#clientOnly()} on its registration plus {@code PrefabInstance.demoteClientOnly} /
 * {@code ESObject.addComponent}, which put an {@code UnknownComponent} in its slot, data intact, whenever the tree's
 * host is on a server level. Nothing on it replicates: a server-side script that wants an effect on a body asks a
 * client through {@code es_client_rpc}, and the client's script calls {@link #play()} — the split the notify types
 * keep too (doc 27 §9.5).
 *
 * <p>It owns at most one {@link PhotonFxInstance} at a time and is that instance's
 * {@link PhotonFxSource.Component source} in the tree's {@link LivePhotonFx}, so a script's Get Component FX finds
 * it and the tree's end ends it ({@link #setForcedDeath}). It plays where {@link FxSpawns#levelOf} says; a preview that bound no level
 * ({@link LivePhotonFx#bindLevel}) shows nothing, and says so once.
 */
public final class PhotonFxPlayerComponent extends ESComponent
        implements FxPlayer, BoundedRenderer, PerspectiveRenderer {

    public static final String TYPE = "fx_player";

    /**
     * The Photon FX id, {@code namespace:path} under {@code assets/<ns>/fx/}; drawn as a search, not a text field.
     *
     * <p>The key stays {@code "effect"} while the field is called {@code fx}: saved prefabs carry the key, and renaming
     * it would load those components with no FX at all — a silent blank, not an error. The two notify types are a
     * different case: their type ids changed with the rename ({@code es:timed_photon_fx}), so nothing of theirs loads
     * to be blanked.
     */
    @Persisted(key = "effect")
    private String fx = "";

    /** Unreal's {@code bAutoActivate}, Unity's Play On Awake: starts when the component starts. */
    @Configurable(name = "es.fx_player.play_on_enable", tips = "es.fx_player.play_on_enable.tips")
    private boolean playOnEnable = true;

    /** Starts the FX again each time it ends, for as long as the component means to be playing. */
    @Configurable(name = "es.fx_player.loop", tips = "es.fx_player.loop.tips")
    private boolean loop = false;

    /** Follows the object after spawning, or stays where it spawned. */
    @Configurable(name = "es.fx_player.attached", tips = "es.fx_player.attached.tips")
    private boolean attached = true;

    @Configurable(name = "es.fx.forced_death", tips = "es.fx.forced_death.tips")
    private boolean forcedDeath;

    /** With no custom box (Niagara's Fixed Bounds) an effect cannot say how far it reaches, and its prop is never culled. */
    @Configurable(name = "es.bounds", tips = "es.fx_player.bounds.tips", subConfigurable = true)
    private final BoundsSettings bounds = new BoundsSettings();

    @Configurable(name = "es.perspective", tips = "es.fx_player.perspective.tips", subConfigurable = true)
    private final EffectPerspectiveSettings perspective = new EffectPerspectiveSettings();

    @Override
    public BoundsSettings boundsSettings() {
        return bounds;
    }

    public EffectPerspectiveSettings perspectiveSettings() {
        return perspective;
    }

    @Override
    public ThirdPersonRender thirdPersonRender() {
        return perspective.thirdPerson;
    }

    /**
     * What it asks of the body from inside: shown in the world wants the body drawn there, or it would not be
     * animated and an effect on a bone would hang where the pose was last drawn.
     */
    @Override
    public FirstPersonRender firstPersonRender() {
        return perspective.firstPerson == FirstPersonEffect.WORLD ? FirstPersonRender.WORLD : FirstPersonRender.HIDE;
    }

    @Nullable
    private transient PhotonFxInstance instance;

    private transient boolean playing;
    /** Whether the last start found no level to play into; the next frame asks again. */
    private transient boolean waitingForLevel;

    private transient boolean warnedNoLevel;
    /** The last answer of {@link #isDrawn}. */
    private transient boolean drawn = true;
    /** What the last start played, and {@link FXHelper#generation} when that was last known to be current. */
    @Nullable
    private transient FX played;

    private transient int seenFx;
    /** Whether the last start found no FX to play: a save may bring it. */
    private transient boolean missing;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- what it plays

    @Override
    public String fx() {
        return fx;
    }

    /**
     * Unreal's {@code UNiagaraComponent::SetAsset}: the same FX changes nothing; another one takes what was showing
     * down at once, and starts if the old one was playing or the component plays on enable — from the Inspector as
     * from a script. No FX starts nothing.
     */
    @Override
    public void setFx(String fx) {
        String next = fx == null ? "" : fx;
        if (next.equals(this.fx)) {
            return;
        }
        boolean wasPlaying = playing;
        stop(true);
        this.fx = next;
        if (isActive() && (playOnEnable || wasPlaying)) {
            play();
        }
    }

    @Override
    public boolean playOnEnable() {
        return playOnEnable;
    }

    @Override
    public void setPlayOnEnable(boolean playOnEnable) {
        this.playOnEnable = playOnEnable;
    }

    @Override
    public boolean loop() {
        return loop;
    }

    @Override
    public void setLoop(boolean loop) {
        this.loop = loop;
    }

    @Override
    public boolean attached() {
        return attached;
    }

    @Override
    public void setAttached(boolean attached) {
        this.attached = attached;
    }

    public boolean forcedDeath() {
        return forcedDeath;
    }

    public void setForcedDeath(boolean forcedDeath) {
        this.forcedDeath = forcedDeath;
        if (instance != null) {
            instance.setForcedDeath(forcedDeath);
        }
    }

    // ---- FxPlayer

    @Override
    public void play() {
        // no FX, nothing to play — Unreal's Activate on a component with no asset leaves it inactive
        playing = !fx.isEmpty();
        if (playing) {
            spawn();
        }
    }

    @Override
    public void stop(boolean force) {
        playing = false;
        waitingForLevel = false;
        missing = false;
        played = null;
        PhotonFxInstance current = instance;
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
    public PhotonFxInstance fxInstance() {
        return instance;
    }

    // ---- lifecycle: play with the component, stop with it — but end as the FX says when the whole body goes

    @Override
    public void onEnable() {
        if (playOnEnable) {
            play();
        }
    }

    @Override
    public void onDisable() {
        PrefabInstance tree = owner() == null ? null : owner().tree();
        EndPlayReason ending = tree == null ? null : tree.endingFor();
        if (instance != null && ending != null && ending != EndPlayReason.REPLACED) {
            instance.bodyGone();
            instance = null;
        }
        stop(true);
    }

    /**
     * Keeps the playback the component means to have: a looped FX that ended is started again, an
     * unlooped one that ended is let go, and one whose FX was saved since is started over. The following itself costs
     * nothing here — the anchor is read by the executor on Photon's own frame callback.
     */
    @Override
    public void updateFrame(float deltaSeconds) {
        if (showSavedFx() || !playing) {
            return;
        }
        PhotonFxInstance current = instance;
        if (current != null && current.isAlive()) {
            return;
        }
        if (loop || waitingForLevel) {
            spawn();
        } else if (current != null) {
            instance = null;
            playing = false;
        }
    }

    /**
     * Starts over what plays an FX that has been saved since, and starts what found none to play. In an editor's
     * document one that had ended too: its author has just changed it and is looking for the difference.
     *
     * @return whether it did
     */
    private boolean showSavedFx() {
        int now = FXHelper.generation();
        if (seenFx == now || (played == null && !missing)) {
            return false;
        }
        seenFx = now;
        if (!missing) {
            ESObject object = owner();
            PrefabInstance tree = object == null ? null : object.tree();
            boolean shown = playing || (playOnEnable && isActive() && tree != null && tree.level() == null);
            if (!shown || !PhotonFxInstance.isSuperseded(played)) {
                return false;
            }
        }
        play();
        return true;
    }

    private void spawn() {
        PhotonFxInstance previous = instance;
        instance = null;
        missing = false;
        if (previous != null) {
            previous.stop(true);
        }
        ESObject object = owner();
        PrefabInstance tree = object == null ? null : object.tree();
        if (tree == null || fx.isEmpty()) {
            return;
        }
        Level level = FxSpawns.levelOf(tree);
        if (level == null) {
            // an editor's document starts its components before a view shows it and binds the level
            boolean asked = waitingForLevel;
            waitingForLevel = true;
            if (asked && !warnedNoLevel) {
                warnedNoLevel = true;
                EntityStudio.LOGGER.warn(
                        "FX Player on '{}' has no level to play into: the tree rides no entity, stands in no level and no preview bound one",
                        object.name());
            }
            return;
        }
        waitingForLevel = false;
        // The level is asked before Photon is. A server tree never carries this component (a client-only kind is
        // demoted), so this is a second lock on the same door: Photon loading an FX compiles shaders, and off the
        // render thread that poisons every material it has. An editor preview's dummy level counts as the client.
        if (!level.isClientSide()) {
            return;
        }
        instance =
                FxSpawns.spawn(level, fx, new ObjectAnchor(object), attached, new PhotonFxSource.Component(this), tree);
        if (instance == null) {
            // an FX this client cannot make (a mistyped id, a pack it lacks) is not retried every frame: Photon would
            // open the resource and log again each time. Set FX Asset starts over, and so does an FX being saved
            playing = false;
            missing = true;
            seenFx = FXHelper.generation();
        } else {
            played = instance.fx();
            seenFx = FXHelper.generation();
            instance.setForcedDeath(forcedDeath);
            instance.setDrawDistances(bounds, object);
            instance.setPerspective(perspective, hostEntity());
            instance.setShownWhile(this::isDrawn);
        }
    }

    /** What the render walk asks of a renderer's object, which an effect is never walked for. */
    private boolean isDrawn() {
        ESObject object = owner();
        PrefabInstance tree = object == null ? null : object.tree();
        // out of the tree what is left of the effect drains as it was
        if (tree != null) {
            LivePhotonFx effects = LivePhotonFx.existing(tree);
            drawn = object.isVisibleInTree() && (effects == null || !effects.isHiddenInEditor(object));
        }
        return drawn;
    }

    // ---- inspector

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        FxPickers.addPhotonFxPicker(father, "es.fx_player.fx", () -> fx, this::setFx);
        ConfiguratorParser.createConfigurators(father, this);
    }
}
