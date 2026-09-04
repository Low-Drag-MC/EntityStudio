package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlerType;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlers;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredNotifyHandler;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link NotifyCodec}: every field round-trips, defaults are omitted, an old file's {@code events}
 * list reads as what it meant, and a handler kind this build lacks degrades to a named notify with
 * the author's data intact.
 */
class NotifyCodecTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    /** A kind with one setting, registered the way a mod's would be. */
    public static final class Volume extends ConfiguredNotifyHandler {
        static final NotifyHandlerType<Volume> TYPE = NotifyHandlers.register("es_test:volume", Volume::new);

        @Configurable(name = "speed")
        public float volume = 1f;

        @Override
        public NotifyHandlerType<?> type() {
            return TYPE;
        }

        @Override
        public void notify(NotifyContext ctx) {
        }
    }

    @Test
    void aDefaultPointIsJustTimeAndName() {
        CompoundTag tag = NotifyCodec.write(NotifyEvent.point(0.5f, "footstep"));
        assertEquals(java.util.Set.of("time", "name"), tag.getAllKeys());
        assertEquals(NotifyEvent.point(0.5f, "footstep"), NotifyCodec.read(tag));
    }

    @Test
    void everyFieldRoundTrips() {
        CompoundTag args = new CompoundTag();
        args.putString("surface", "stone");
        Volume volume = new Volume();
        volume.volume = 0.25f;
        NotifyEvent full = NotifyEvent.state(0.3f, 0.2f, "window")
                .withTrack(2)
                .withArgs(args)
                .withHandler(volume)
                .withTriggerWeightThreshold(0.5f)
                .withTriggerChance(0.75f)
                .withTriggerOnDedicatedServer(false)
                .withTriggerOnFollower(true)
                .withTickType(NotifyTickType.BRANCHING_POINT);

        NotifyEvent back = NotifyCodec.read(NotifyCodec.write(full));

        assertEquals(0.3f, back.time(), 1e-6f);
        assertEquals(0.2f, back.duration(), 1e-6f);
        assertEquals(2, back.track());
        assertEquals("window", back.name());
        assertEquals("stone", back.args().getString("surface"));
        assertNotNull(back.handler());
        assertEquals(Volume.TYPE, back.handler().type());
        assertEquals(0.25f, ((Volume) back.handler()).volume, 1e-6f, "the kind's own setting came back");
        assertEquals(0.5f, back.triggerWeightThreshold(), 1e-6f);
        assertEquals(0.75f, back.triggerChance(), 1e-6f);
        assertFalse(back.triggerOnDedicatedServer());
        assertTrue(back.triggerOnFollower());
        assertEquals(NotifyTickType.BRANCHING_POINT, back.tickType());
    }

    /** A kind that is not registered here is dropped with a warning; the notify is otherwise intact. */
    @Test
    void anUnknownHandlerKindLoadsAsANamedNotify() {
        CompoundTag tag = NotifyCodec.write(NotifyEvent.point(0.5f, "hit"));
        CompoundTag handler = new CompoundTag();
        handler.putString("type", "somebody_else:their_kind");
        handler.put("data", new CompoundTag());
        tag.put("handler", handler);

        NotifyEvent back = NotifyCodec.read(tag);
        assertNull(back.handler());
        assertEquals("hit", back.name());
        assertEquals(0.5f, back.time(), 1e-6f);
    }

    /**
     * ⚠️ <b>The clamps in {@code read} are the whole reason a corrupt file is openable at all.</b>
     * {@link NotifyEvent}'s compact constructor <i>throws</i> on a negative duration, a negative
     * track and a chance outside {@code [0, 1]} — and it is right to; a notify cannot mean those
     * things. So a file carrying any of them arrives here and either loads as something playable
     * or takes the whole clip down with it, and nothing said which.
     */
    @Test
    void aCorruptFileReadsAsSomethingPlayable() {
        CompoundTag tag = NotifyCodec.write(NotifyEvent.point(0.5f, "hit"));
        tag.putFloat("duration", -1f);
        tag.putInt("track", -3);
        tag.putFloat("chance", 7f);
        tag.putString("tickType", "SOMETHING_ELSE");

        NotifyEvent back = NotifyCodec.read(tag);

        assertEquals(0f, back.duration(), 0f, "a negative duration is a point, not an exception");
        assertFalse(back.isState());
        assertEquals(0, back.track(), "and a negative lane is the first one");
        assertEquals(1f, back.triggerChance(), 0f, "a chance above one is certainty");
        assertEquals(NotifyTickType.QUEUED, back.tickType(),
                "and a tick type this build does not have is the safe reading");
        assertEquals("hit", back.name(), "everything else about it survived");
        assertEquals(0.5f, back.time(), 1e-6f);

        // the other end of the chance range, which a `max` on its own would let straight through
        tag.putFloat("chance", -2f);
        assertEquals(0f, NotifyCodec.read(tag).triggerChance(), 0f);
    }

    /** The clip codec writes the new list and still reads the old one. */
    @Test
    void anOldClipsEventsListReadsAsPoints() {
        Track track = new Track("Root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0, 0, 0, 1, 0, 0});
        CompoundTag clipTag = ClipCodec.write(new Clip("legacy", 1f, false, new Track[]{track}, Clip.NO_NOTIFIES, null));
        assertTrue(clipTag.contains("notifies", Tag.TAG_LIST), "the new key");
        clipTag.remove("notifies");
        // the shape before: {time, id, args}
        ListTag events = new ListTag();
        CompoundTag compound = new CompoundTag();
        compound.putFloat("time", 0.5f);
        compound.putString("id", "footstep");
        CompoundTag args = new CompoundTag();
        args.putString("surface", "stone");
        compound.put("args", args);
        events.add(compound);
        CompoundTag stringy = new CompoundTag();
        stringy.putFloat("time", 0.75f);
        stringy.putString("id", "old");
        stringy.putString("args", "left");   // older still: a plain string
        events.add(stringy);
        clipTag.put("events", events);

        Clip back = ClipCodec.read(clipTag);
        assertEquals(2, back.notifyCount());
        assertEquals("footstep", back.notify(0).name());
        assertFalse(back.notify(0).isState());
        assertEquals("stone", back.notify(0).args().getString("surface"));
        assertEquals("left", back.notify(1).args().getString(NotifyCodec.LEGACY_ARGS),
                "an argument string written before args became a compound is kept, not dropped");
    }
}
