package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * A sequence player's playback, told to whoever listens (doc 90 §7): started, held, stopped, played out, and what its
 * sequence says as it plays. The server's, as the player is.
 *
 * <p>A player set to play several rounds plays them as one: started once, stopped and finished once after the last.
 *
 * @implNote Unreal's {@code UMovieSceneSequencePlayer} delegates on a level sequence actor's player — {@code OnPlay}
 *     (also for a resume), {@code OnPause}, {@code OnStop} (also at the natural end, before {@code OnFinished}),
 *     {@code OnFinished}; its event track's events are its director blueprint's, here also an event. Never backwards,
 *     so no {@code OnPlayReverse}.
 */
public final class SequencePlayerEvents {

    private SequencePlayerEvents() {}

    /** One moment of a player's playback: {@code playback} is what plays — or played, for a stop. */
    public record Playback(SequencePlayerComponent player, SequencePlayer playback) {}

    /** Something the sequence said at a moment: its name, and the body it was said about, if any. */
    public record Said(SequencePlayerComponent player, SequencePlayer playback, String name, @Nullable Entity entity) {}

    /** The player started its sequence, or it was let go on after being held. */
    public static final ESEvent<SequencePlayerComponent, Playback> ON_PLAY = playbackEvent(
                    "es:sequence_player/play", "es.event.sequence_player.play")
            .subscriber((player, listener) -> player.onPlay(listener))
            .build();

    /** What the player plays was held where it is. */
    public static final ESEvent<SequencePlayerComponent, Playback> ON_PAUSE = playbackEvent(
                    "es:sequence_player/pause", "es.event.sequence_player.pause")
            .subscriber((player, listener) -> player.onPause(listener))
            .build();

    /** What the player played is over: stopped, or its last round played to its end (then also On Finished). */
    public static final ESEvent<SequencePlayerComponent, Playback> ON_STOP = playbackEvent(
                    "es:sequence_player/stop", "es.event.sequence_player.stop")
            .subscriber((player, listener) -> player.onStop(listener))
            .build();

    /** What the player played was played to its end, every round of it. Told right after On Stop. */
    public static final ESEvent<SequencePlayerComponent, Playback> ON_FINISHED = playbackEvent(
                    "es:sequence_player/finished", "es.event.sequence_player.finished")
            .subscriber((player, listener) -> player.onFinished(listener))
            .build();

    /** The sequence the player plays said something from an event track. */
    public static final ESEvent<SequencePlayerComponent, Said> ON_EVENT = ESEvent.builder(
                    "es:sequence_player/event",
                    "es.event.sequence_player.event",
                    SequencePlayerComponent.class,
                    Said.class)
            .docs("es.event.sequence_player.event")
            .category("es.event.category.sequence")
            .providedBy("es.event.provider.sequence_player")
            .side(ESEvent.Side.SERVER)
            .subscriber((player, listener) -> player.onSequenceEvent(listener))
            .locator(ESEventLocators.onObject(SequencePlayerComponent.class))
            .param("player", SequencePlayerComponent.class, "es.event.param.sequence_player", Said::player)
            .param("playback", SequencePlayer.class, "es.event.param.playback", Said::playback)
            .param("name", String.class, "es.event.param.event_name", Said::name)
            .param("entity", Entity.class, "es.event.param.entity", Said::entity)
            .filter("name", "es.event.filter.event_name", TypeHandles.STRING, (name, said) -> name.equals(said.name()))
            .build();

    private static ESEvent.Builder<SequencePlayerComponent, Playback> playbackEvent(String id, String key) {
        return ESEvent.builder(id, key, SequencePlayerComponent.class, Playback.class)
                .docs(key)
                .category("es.event.category.sequence")
                .providedBy("es.event.provider.sequence_player")
                .side(ESEvent.Side.SERVER)
                .locator(ESEventLocators.onObject(SequencePlayerComponent.class))
                .param("player", SequencePlayerComponent.class, "es.event.param.sequence_player", Playback::player)
                .param("playback", SequencePlayer.class, "es.event.param.playback", Playback::playback);
    }
}
