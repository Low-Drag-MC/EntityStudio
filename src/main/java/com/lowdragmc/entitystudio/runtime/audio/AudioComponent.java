package com.lowdragmc.entitystudio.runtime.audio;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A sound that plays where its object is, for as long as it is meant to: an engine, a fire, a machine's hum. Heard on
 * each client only; a server keeps the fields and plays nothing.
 *
 * <p>Set every frame from its fields, as {@code LightComponent} is, so a script, an animation of its object or a
 * sequence's property track changes the sound while it plays by changing them: an engine's pitch following its revs.
 * Nothing about it is sent: a script changing it runs on every copy, as it does for a light, and one that only the
 * server runs is heard by nobody.
 *
 * <p>A loop the client's sound engine drops — its sounds reloaded, its volume slider pulled to 0, no channel free — is
 * started again while the component still means to play it, at most once a second; a sound played once that is not
 * heard when it starts is done. Minecraft cannot pause one sound
 * or start one part-way through, so there is no {@code SetPaused} and {@code Play} always starts from the beginning.
 *
 * @implNote Unreal's {@code UAudioComponent}: {@code bAutoActivate}, {@code VolumeMultiplier},
 *     {@code PitchMultiplier}, {@code Play}, {@code Stop}, {@code FadeIn}, {@code FadeOut}, {@code AdjustVolume},
 *     {@code IsPlaying}, with linear fades only. Whether it loops is the sound's in Unreal; a Minecraft sound event does
 *     not say, so it is a field here. Played through {@link SoundPlayback}, so that a server can load this class.
 */
@ScriptClass(category = "es_audio")
public class AudioComponent extends ESComponent {

    public static final String TYPE = "audio";

    /** Seconds between tries at starting a loop that is meant to play and is not. */
    private static final float RETRY_SECONDS = 1f;

    /** The sound event's id, {@code namespace:path}: a registry search in the Inspector, not a text field. */
    @Persisted
    @ScriptProperty(keywords = {"sound event", "clip"})
    public String sound = "";

    /**
     * The volume slider it answers to in the player's sound options. Neutral, as an entity's own sounds are; Blocks
     * for a machine standing in the world.
     */
    @Configurable(name = "es.audio.category", tips = "es.audio.category.tips")
    @ScriptProperty(keywords = {"sound source", "volume slider", "sound class"})
    public SoundSource category = SoundSource.NEUTRAL;

    /**
     * How loud, 1 being the sound as it was recorded. Above 1 it is no louder, only heard farther off, and as far as it
     * was when it started.
     */
    @Configurable(name = "es.audio.volume", tips = "es.audio.volume.tips")
    @ConfigNumber(
            range = {0f, 4f},
            wheel = 0.05f)
    @ScriptProperty(keywords = {"loudness", "gain", "volume multiplier"})
    public float volume = 1f;

    /** How high, 1 being as recorded. Minecraft plays 0.5 to 2, and holds anything else to that. */
    @Configurable(name = "es.audio.pitch", tips = "es.audio.pitch.tips")
    @ConfigNumber(
            range = {0.5f, 2f},
            wheel = 0.05f)
    @ScriptProperty(keywords = {"speed", "pitch multiplier", "revs"})
    public float pitch = 1f;

    /** Play it again each time it ends, until stopped. Off: it plays once and is done. */
    @Configurable(name = "es.audio.looping", tips = "es.audio.looping.tips")
    @ScriptProperty(keywords = "loop")
    public boolean looping = true;

    /** Start playing each time the component starts running; off, it waits for {@link #play}. */
    @Configurable(name = "es.audio.auto_play", tips = "es.audio.auto_play.tips")
    @ScriptProperty(keywords = {"auto activate", "autoplay"})
    public boolean autoPlay = true;

    /** Whether it means to be playing: set by starting, cleared by stopping and by a sound played once ending. */
    private boolean wanted;
    /** Start the sound from its beginning on the next frame, even one playing now. */
    private boolean restart;

    @Nullable
    private SoundPlayback.SoundHandle playing;
    /** The id {@link #playing} was started with, so changing {@link #sound} changes what plays. */
    private String playingSound = "";

    private float retryIn;

    /** The fade's share of {@link #volume}, and where it is going: Unreal's fader. */
    private float fade = 1f;

    private float fadeFrom = 1f;
    private float fadeTo = 1f;
    private float fadeSeconds;
    private float fadeElapsed;
    /** Stop once the fade has got where it is going: a fade out. */
    private boolean stopAfterFade;

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void onEnable() {
        if (autoPlay) {
            startFresh(0f, 1f);
        }
    }

    @Override
    public void onDisable() {
        wanted = false;
        release();
    }

    // ---- what scripts call ----

    /** Plays it from the beginning at full volume, stopping it first if it plays — Unreal's {@code Play}. */
    @ScriptCallable(
            side = ScriptSide.COSMETIC,
            keywords = {"start", "sound"})
    public void play() {
        startFresh(0f, 1f);
    }

    /** Stops it at once — Unreal's {@code Stop}. */
    @ScriptCallable(
            side = ScriptSide.COSMETIC,
            keywords = {"sound", "silence"})
    public void stop() {
        wanted = false;
        release();
    }

    /**
     * Plays it from the beginning, rising from silence — Unreal's {@code FadeIn}.
     *
     * @param seconds how long it takes to get to {@code level}
     * @param level   the share of {@link #volume} it rises to
     */
    @ScriptCallable(
            side = ScriptSide.COSMETIC,
            keywords = {"start", "sound", "fade"})
    public void fadeIn(float seconds, float level) {
        startFresh(seconds, level);
    }

    /**
     * Fades it, then stops it — Unreal's {@code FadeOut}. Stops it at once for 0 seconds.
     *
     * @param seconds how long the fade takes
     * @param level   the share of {@link #volume} it falls to before it stops
     */
    @ScriptCallable(
            side = ScriptSide.COSMETIC,
            keywords = {"stop", "sound", "fade"})
    public void fadeOut(float seconds, float level) {
        if (seconds <= 0f) {
            stop();
            return;
        }
        fadeTowards(seconds, level);
        stopAfterFade = true;
    }

    /**
     * Fades it to a new share of {@link #volume} and keeps it playing there — Unreal's {@code AdjustVolume}.
     *
     * @param seconds how long the fade takes; 0 is at once
     * @param level   the share of {@link #volume} it plays at afterwards
     */
    @ScriptCallable(
            side = ScriptSide.COSMETIC,
            keywords = {"sound", "fade", "volume"})
    public void adjustVolume(float seconds, float level) {
        fadeTowards(seconds, level);
        stopAfterFade = false;
    }

    /**
     * Whether it is meant to be playing here: started, and neither stopped nor, played once, ended. A loop waiting to
     * be started again counts. Always false on a server, which plays nothing.
     */
    @ScriptCallable(pure = true, keywords = "sound")
    public boolean isPlaying() {
        return wanted && level() != null && level().isClientSide();
    }

    // ---- the frame ----

    /**
     * Only a client has a frame clock: the sound is started, set and placed here for the frame about to be heard. Not
     * in a tree being edited or previewed, as its scripts do not run there: the Inspector's Play button is the preview.
     */
    @Override
    public void updateFrame(float deltaSeconds) {
        ESObject object = owner();
        SoundPlayback playback = SoundPlaybacks.current();
        if (object == null || playback == null || !isActive()) {
            return;
        }
        if (isEditorTree()) {
            release();
            return;
        }
        advanceFade(deltaSeconds);
        if (!wanted) {
            release();
            return;
        }
        if (restart || (playing != null && !playingSound.equals(sound))) {
            restart = false;
            release();
            retryIn = 0f;
        }
        if (playing != null && !playing.isPlaying()) {
            playing = null;
            if (!looping) {
                // played once and done: Unreal's OnAudioFinished
                wanted = false;
                return;
            }
        }
        Vec3 at = object.levelPosition(FrameTime.partialTicks());
        if (playing == null) {
            retryIn -= deltaSeconds;
            if (retryIn > 0f) {
                return;
            }
            retryIn = RETRY_SECONDS;
            playing = playback.play(object, sound, category, volume * fade, pitch, "", at, false, looping);
            playingSound = sound;
            if (playing == null && !looping) {
                // not heard now (its slider at 0, no such sound): a sound played once is not heard late either
                wanted = false;
            }
            return;
        }
        playing.setVolume(volume * fade);
        playing.setPitch(pitch);
        playing.setPosition(at.x, at.y, at.z);
    }

    private void startFresh(float seconds, float level) {
        wanted = true;
        restart = true;
        fade = seconds > 0f ? 0f : level;
        fadeTowards(seconds, level);
        stopAfterFade = false;
    }

    private void fadeTowards(float seconds, float level) {
        fadeFrom = fade;
        fadeTo = Math.max(0f, level);
        fadeSeconds = Math.max(0f, seconds);
        fadeElapsed = 0f;
        if (fadeSeconds == 0f) {
            fade = fadeTo;
        }
    }

    /** By time, not by how far the volume has to go: a fade out to the level it already plays at still takes its time. */
    private void advanceFade(float deltaSeconds) {
        if (fadeElapsed < fadeSeconds) {
            fadeElapsed = Math.min(fadeSeconds, fadeElapsed + deltaSeconds);
            fade = fadeFrom + (fadeTo - fadeFrom) * (fadeElapsed / fadeSeconds);
            return;
        }
        fade = fadeTo;
        if (stopAfterFade) {
            stopAfterFade = false;
            wanted = false;
        }
    }

    private void release() {
        if (playing != null) {
            playing.stop(0f, 0f);
            playing = null;
        }
    }

    // ---- the rows ----

    /** The sound as a registry search with a Play button, then the plain fields. */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        SoundPickers.addSoundPicker(
                father, "es.audio.sound", "es.audio.sound.tips", () -> sound, chosen -> sound = chosen, event -> {
                    SoundPlayback playback = SoundPlaybacks.current();
                    if (playback != null) {
                        playback.preview(event, volume, pitch);
                    }
                });
        super.buildConfigurator(father);
    }
}
