package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.notify.UnknownNotify;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredInstantNotify;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotify;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotify;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotifyState;
import com.lowdragmc.entitystudio.runtime.notify.RuntimeNotifyTypes;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@link NotifyCodec}: every field round-trips, defaults are omitted, a type this build lacks
 * survives as an unknown notify with its bytes intact, and ids come out unique.
 */
class NotifyCodecTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
        RuntimeNotifyTypes.bootstrap();
    }

    /** A type with one setting, registered the way a mod's would be. */
    public static final class Volume extends ConfiguredInstantNotify {
        static final NotifyType<Volume> TYPE =
                NotifyTypes.register(NotifyType.builder("es_test:volume", NotifyKind.INSTANT, Volume::new)
                        .build());

        @Configurable(name = "speed")
        public float volume = 1f;

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public void notify(NotifyContext ctx) {}
    }

    @Test
    void aDefaultNamedNotifyIsIdTimeTypeAndName() {
        CompoundTag tag = NotifyCodec.write(NotifyEvent.instant(4, 0.5f, 0, new NamedNotify("footstep")));
        assertEquals(Set.of("id", "time", "type", "data"), tag.getAllKeys());
        assertEquals("es:notify", tag.getString("type"));
        NotifyEvent back = NotifyCodec.read(tag, NotifySource.CLIP);
        assertEquals(4, back.id());
        assertEquals("footstep", back.label());
        assertTrue(back.instance() instanceof NamedNotify);
        assertFalse(back.isState());
    }

    @Test
    void everyFieldRoundTrips() {
        Volume volume = new Volume();
        volume.volume = 0.25f;
        NotifyEvent full = NotifyEvent.of(9, 0.3f, 0.2f, 2, volume)
                .withTriggerWeightThreshold(0.5f)
                .withTriggerChance(0.75f)
                .withTriggerOnDedicatedServer(false)
                .withTriggerOnFollower(true)
                .withTickType(NotifyTickType.BRANCHING_POINT)
                .withFireInEditor(false)
                .withColor(0xFF336699);
        NotifyEvent back = NotifyCodec.read(NotifyCodec.write(full), NotifySource.MONTAGE);
        assertEquals(9, back.id());
        assertEquals(0.3f, back.time(), 1e-6f);
        assertEquals(0f, back.duration(), "an instant type has no width");
        assertEquals(2, back.track());
        assertEquals(Volume.TYPE, back.type());
        assertEquals(0.25f, ((Volume) back.instance()).volume, 1e-6f, "the type's own setting came back");
        assertEquals(0.5f, back.triggerWeightThreshold(), 1e-6f);
        assertEquals(0.75f, back.triggerChance(), 1e-6f);
        assertFalse(back.triggerOnDedicatedServer());
        assertTrue(back.triggerOnFollower());
        assertEquals(NotifyTickType.BRANCHING_POINT, back.tickType());
        assertFalse(back.fireInEditor());
        assertEquals(0xFF336699, back.color(), "the author's colour");
        assertEquals(0xFF336699, back.effectiveColor());
    }

    @Test
    void aWindowRoundTripsWithItsDuration() {
        NotifyEvent window = NotifyEvent.state(2, 0.3f, 0.2f, 1, new NamedNotifyState("w"));
        NotifyEvent back = NotifyCodec.read(NotifyCodec.write(window), NotifySource.CLIP);
        assertTrue(back.isState());
        assertEquals(0.2f, back.duration(), 1e-6f);
        assertEquals("w", back.label());
    }

    /** A type that is not registered here is kept, bytes and all, and writes back byte-identical. */
    @Test
    void anUnknownTypeIsKeptAndWritesBackUnchanged() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("id", 3);
        tag.putFloat("time", 0.5f);
        tag.putFloat("duration", 0.4f);
        tag.putString("type", "somebody_else:their_kind");
        CompoundTag data = new CompoundTag();
        data.putString("their", "setting");
        tag.put("data", data);
        NotifyEvent back = NotifyCodec.read(tag, NotifySource.CLIP);
        assertTrue(back.instance() instanceof UnknownNotify);
        assertTrue(back.type().isUnknown());
        assertTrue(back.isState(), "a window, because it came with a duration");
        assertEquals(0.4f, back.duration(), 1e-6f);
        assertEquals("somebody_else:their_kind", back.label());
        assertEquals(tag, NotifyCodec.write(back), "byte-identical on the way out");
    }

    /**
     * ⚠️ <b>The clamps in {@code read} are the whole reason a corrupt file is openable at all.</b>
     * {@link NotifyEvent}'s compact constructor <i>throws</i> on a negative id, a negative track and
     * a chance outside {@code [0, 1]} — and it is right to. So a file carrying any of them arrives
     * here and either loads as something playable or takes the whole clip down with it.
     */
    @Test
    void aCorruptFileReadsAsSomethingPlayable() {
        CompoundTag tag = NotifyCodec.write(NotifyEvent.instant(1, 0.5f, 0, new NamedNotify("hit")));
        tag.putInt("id", -4);
        tag.putFloat("duration", -1f);
        tag.putInt("track", -3);
        tag.putFloat("chance", 7f);
        tag.putString("tickType", "SOMETHING_ELSE");
        NotifyEvent back = NotifyCodec.read(tag, NotifySource.CLIP);
        assertEquals(0, back.id(), "a negative id is 0 — and readAll renumbers those");
        assertEquals(0f, back.duration(), 0f, "an instant whatever the file said");
        assertEquals(0, back.track(), "and a negative track is the first one");
        assertEquals(1f, back.triggerChance(), 0f, "a chance above one is certainty");
        assertEquals(
                NotifyTickType.QUEUED, back.tickType(), "and a tick type this build does not have is the safe reading");
        assertEquals("hit", back.label(), "everything else about it survived");
        tag.putFloat("chance", -2f);
        assertEquals(0f, NotifyCodec.read(tag, NotifySource.CLIP).triggerChance(), 0f);
    }

    /** Duplicate or missing ids come out unique — two windows the dispatcher cannot tell apart is worse than a renumbering. */
    @Test
    void readAllMakesIdsUnique() {
        ListTag list = new ListTag();
        list.add(NotifyCodec.write(NotifyEvent.instant(2, 0.1f, 0, new NamedNotify("a"))));
        list.add(NotifyCodec.write(NotifyEvent.instant(2, 0.2f, 0, new NamedNotify("b"))));
        list.add(NotifyCodec.write(NotifyEvent.instant(0, 0.3f, 0, new NamedNotify("c"))));
        NotifyEvent[] events = NotifyCodec.readAll(list, NotifySource.CLIP);
        assertEquals(3, events.length);
        assertEquals(
                3,
                java.util.Arrays.stream(events)
                        .mapToInt(NotifyEvent::id)
                        .distinct()
                        .count());
        assertEquals(2, events[0].id(), "the first keeps its id");
        assertTrue(events[1].id() > 0 && events[2].id() > 0);
    }

    /** A montage-only type on a clip loads (and warns); it is the editor that refuses to place it. */
    @Test
    void aMontageOnlyTypeOnAClipStillLoads() {
        CompoundTag tag = NotifyCodec.write(NotifyEvent.instant(1, 0.5f, 0, new MontageNotify("Combo")));
        NotifyEvent back = NotifyCodec.read(tag, NotifySource.CLIP);
        assertTrue(back.instance() instanceof MontageNotify);
        assertEquals("Combo", back.label());
    }

    @Test
    void tracksRoundTrip() {
        NotifyTrack[] tracks = {new NotifyTrack("Feet"), new NotifyTrack("Hands")};
        NotifyTrack[] back = NotifyCodec.readTracks(NotifyCodec.writeTracks(tracks));
        assertEquals(2, back.length);
        assertEquals("Feet", back[0].name());
        assertEquals("Hands", back[1].name());
    }

    /** The clip codec carries the tracks, and fills in names for a clip that names fewer than it uses. */
    @Test
    void aClipCarriesItsNotifyTracks() {
        Track track = new Track(
                "Root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {0, 0, 0, 1, 0, 0
                });
        Clip clip = new Clip(
                "named",
                1f,
                false,
                new Track[] {track},
                new NotifyEvent[] {TestNotifies.point(0.5f, "a").withTrack(2)},
                new NotifyTrack[] {new NotifyTrack("Feet")},
                new com.lowdragmc.entitystudio.core.clip.ClipCurve[0],
                new com.lowdragmc.entitystudio.core.clip.SyncMarker[0],
                null);
        assertEquals(3, clip.notifyTrackCount(), "grown to cover track 2");
        assertEquals("Feet", clip.notifyTrack(0).name());
        assertEquals("3", clip.notifyTrack(2).name(), "Persona's default name is the one-based index");
        CompoundTag tag = ClipCodec.write(clip);
        assertTrue(tag.contains("notifyTracks", Tag.TAG_LIST));
        assertFalse(tag.contains("events", Tag.TAG_LIST), "the old list is gone");
        // the test type is not in the runtime registry? It is — registration is global — so it reads back
        Clip back = ClipCodec.read(tag);
        assertEquals(3, back.notifyTrackCount());
        assertEquals("Feet", back.notifyTrack(0).name());
        assertEquals(1, back.notifyCount());
        assertEquals("a", back.notify(0).label());
    }
}
