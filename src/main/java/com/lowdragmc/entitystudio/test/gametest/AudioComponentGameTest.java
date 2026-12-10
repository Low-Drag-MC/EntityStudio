package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.audio.AudioComponent;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlayback;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * The audio component against a playback that writes down what it is asked and plays nothing: it starts what its
 * fields say, follows them while the sound plays, fades by time, and starts a loop the sound engine dropped again no
 * more than once a second. A GameTest server hears nothing, so the frames are driven by hand here, as a client's frame
 * would drive them; what Minecraft's sound engine makes of the calls is vanilla's.
 */
@GameTestHolder(EntityStudio.MODID)
public class AudioComponentGameTest {

    private static final String HUM = "minecraft:block.beacon.ambient";
    private static final String BUZZ = "minecraft:block.beehive.work";
    private static final float FRAME = 0.05f;
    private static final float EPS = 1e-4f;

    private AudioComponentGameTest() {}

    /** One sound asked for, and what it was told since. */
    private static final class Heard implements SoundPlayback.SoundHandle {
        final String sound;
        final SoundSource category;
        final boolean looping;
        float volume;
        float pitch;
        Vec3 at;
        boolean playing = true;

        Heard(String sound, SoundSource category, float volume, float pitch, Vec3 at, boolean looping) {
            this.sound = sound;
            this.category = category;
            this.volume = volume;
            this.pitch = pitch;
            this.at = at;
            this.looping = looping;
        }

        @Override
        public boolean isPlaying() {
            return playing;
        }

        @Override
        public void stop(float fadeSeconds, float fadeVolume) {
            playing = false;
        }

        @Override
        public void setVolume(float volume) {
            this.volume = volume;
        }

        @Override
        public void setPitch(float pitch) {
            this.pitch = pitch;
        }

        @Override
        public void setPosition(double x, double y, double z) {
            at = new Vec3(x, y, z);
        }
    }

    private static final class Recorder implements SoundPlayback {
        final List<Heard> started = new ArrayList<>();
        /** How many times a sound was asked for, started or not. */
        int asked;
        /** Starts nothing while set: a muted slider, no channel free. */
        boolean refuse;

        @Nullable
        @Override
        public SoundHandle play(
                ESObject body,
                String sound,
                SoundSource category,
                float volume,
                float pitch,
                String bone,
                @Nullable Vec3 at,
                boolean follow,
                boolean looping) {
            asked++;
            if (refuse) {
                return null;
            }
            Heard heard = new Heard(sound, category, volume, pitch, at, looping);
            started.add(heard);
            return heard;
        }

        @Override
        public void preview(SoundEvent sound, float volume, float pitch) {}

        Heard last() {
            return started.getLast();
        }
    }

    /** A component on a tree of its own, started — as a body's copy on a client is. */
    private static AudioComponent running(AudioComponent audio) {
        return adopted(audio, false);
    }

    private static AudioComponent adopted(AudioComponent audio, boolean editor) {
        ESObject root = new ESObject();
        root.addComponent(audio);
        PrefabInstance.in(ESGameTestHelpers.clipLibrary()).editor(editor).adopt(root);
        return audio;
    }

    private static void frames(AudioComponent audio, int count) {
        for (int i = 0; i < count; i++) {
            audio.updateFrame(FRAME);
        }
    }

    /**
     * It starts as its fields say, at its object; follows them while it plays; changing the sound starts the new one;
     * stopping stops it for good and playing starts it from the beginning.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAudioComponentPlaysWhatItsFieldsSay(GameTestHelper helper) {
        SoundPlayback before = SoundPlaybacks.current();
        Recorder heard = new Recorder();
        SoundPlaybacks.install(heard);
        try {
            AudioComponent fresh = new AudioComponent();
            fresh.sound = HUM;
            fresh.category = SoundSource.BLOCKS;
            fresh.volume = 0.8f;
            fresh.pitch = 1.2f;
            AudioComponent audio = running(fresh);
            audio.owner().transform().localPosition(2f, 3f, 4f);
            frames(audio, 1);
            assertEq(helper, "⭐ auto play: started on its first frame", 1, heard.started.size());
            Heard hum = heard.last();
            assertEq(helper, "its sound", HUM, hum.sound);
            assertEq(helper, "its slider", SoundSource.BLOCKS, hum.category);
            assertEq(helper, "its volume", 0.8f, hum.volume, EPS);
            assertEq(helper, "its pitch", 1.2f, hum.pitch, EPS);
            assertTrue(helper, "a loop", hum.looping);
            assertEq(helper, "where its object is", audio.owner().levelPosition(), hum.at);

            audio.pitch = 1.7f;
            audio.volume = 0.3f;
            audio.owner().transform().localPosition(5f, 3f, 4f);
            frames(audio, 1);
            assertEq(helper, "⭐ the pitch followed while it plays", 1.7f, hum.pitch, EPS);
            assertEq(helper, "⭐ and the volume", 0.3f, hum.volume, EPS);
            assertEq(helper, "and the object", audio.owner().levelPosition(), hum.at);
            assertEq(helper, "the same sound all along", 1, heard.started.size());

            audio.sound = BUZZ;
            frames(audio, 1);
            assertTrue(helper, "⭐ a new sound stops the old", !hum.playing);
            assertEq(helper, "and starts itself", BUZZ, heard.last().sound);

            audio.stop();
            Heard buzz = heard.last();
            assertTrue(helper, "⭐ stopped at once", !buzz.playing);
            frames(audio, 40);
            assertEq(helper, "and not started again", 2, heard.started.size());
            assertTrue(helper, "a server plays nothing and says so", !audio.isPlaying());

            audio.play();
            frames(audio, 1);
            assertEq(helper, "⭐ play starts it again", 3, heard.started.size());
            audio.play();
            frames(audio, 1);
            assertTrue(
                    helper,
                    "⭐ playing it again starts it from the beginning",
                    !heard.started.get(2).playing && heard.started.size() == 4 && heard.last().playing);
        } finally {
            SoundPlaybacks.install(before);
        }
        helper.succeed();
    }

    /** A tree being edited or previewed plays nothing, its scripts not running there either. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTreeBeingEditedPlaysNothing(GameTestHelper helper) {
        SoundPlayback before = SoundPlaybacks.current();
        Recorder heard = new Recorder();
        SoundPlaybacks.install(heard);
        try {
            AudioComponent fresh = new AudioComponent();
            fresh.sound = HUM;
            AudioComponent audio = adopted(fresh, true);
            frames(audio, 10);
            audio.play();
            frames(audio, 10);
            assertEq(helper, "⭐ nothing asked for, auto play or played", 0, heard.asked);
        } finally {
            SoundPlaybacks.install(before);
        }
        helper.succeed();
    }

    /** Auto play off: switched on, it waits for a script to play it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withoutAutoPlayItWaitsToBePlayed(GameTestHelper helper) {
        SoundPlayback before = SoundPlaybacks.current();
        Recorder heard = new Recorder();
        SoundPlaybacks.install(heard);
        try {
            AudioComponent fresh = new AudioComponent();
            fresh.sound = HUM;
            fresh.autoPlay = false;
            AudioComponent audio = running(fresh);
            frames(audio, 10);
            assertEq(helper, "⭐ nothing asked for", 0, heard.asked);
            audio.play();
            frames(audio, 1);
            assertEq(helper, "⭐ until played", 1, heard.started.size());
        } finally {
            SoundPlaybacks.install(before);
        }
        helper.succeed();
    }

    /**
     * Fades go by time: one in from silence, a change of level that keeps playing, one out that stops it — even one out
     * to the level it plays at, which still takes its time.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAudioComponentFadesByTime(GameTestHelper helper) {
        SoundPlayback before = SoundPlaybacks.current();
        Recorder heard = new Recorder();
        SoundPlaybacks.install(heard);
        try {
            AudioComponent fresh = new AudioComponent();
            fresh.sound = HUM;
            fresh.autoPlay = false;
            AudioComponent audio = running(fresh);
            audio.fadeIn(1f, 1f);
            frames(audio, 1);
            Heard hum = heard.last();
            assertEq(helper, "⭐ a fade in starts nearly silent", FRAME, hum.volume, EPS);
            frames(audio, 9);
            assertEq(helper, "⭐ halfway at half a second", 0.5f, hum.volume, EPS);
            frames(audio, 15);
            assertEq(helper, "and full after a second", 1f, hum.volume, EPS);

            audio.adjustVolume(0.5f, 0.5f);
            frames(audio, 20);
            assertEq(helper, "⭐ adjusted to half", 0.5f, hum.volume, EPS);
            assertTrue(helper, "and still playing", hum.playing);
            audio.volume = 0.8f;
            frames(audio, 1);
            assertEq(helper, "⭐ the fade is a share of the volume", 0.4f, hum.volume, EPS);

            audio.fadeOut(0.5f, 0.5f);
            frames(audio, 5);
            assertTrue(helper, "⭐ a fade out to where it is still takes its time", hum.playing);
            frames(audio, 7);
            assertTrue(helper, "⭐ and then stops", !hum.playing);
            frames(audio, 40);
            assertEq(helper, "for good", 1, heard.started.size());
        } finally {
            SoundPlaybacks.install(before);
        }
        helper.succeed();
    }

    /**
     * A sound played once ends and stays ended; a loop the sound engine dropped is started again, no more than once a
     * second, and so is one it would not start.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDroppedLoopComesBackOnceASecond(GameTestHelper helper) {
        SoundPlayback before = SoundPlaybacks.current();
        Recorder heard = new Recorder();
        SoundPlaybacks.install(heard);
        try {
            AudioComponent once = new AudioComponent();
            once.sound = BUZZ;
            once.looping = false;
            AudioComponent shot = running(once);
            frames(shot, 1);
            heard.last().playing = false;
            frames(shot, 60);
            assertEq(helper, "⭐ played once, it is done", 1, heard.started.size());

            AudioComponent loop = new AudioComponent();
            loop.sound = HUM;
            AudioComponent audio = running(loop);
            frames(audio, 1);
            heard.last().playing = false;
            frames(audio, 10);
            assertEq(helper, "⭐ a dropped loop waits", 2, heard.started.size());
            frames(audio, 11);
            assertEq(helper, "⭐ and is started again within the second", 3, heard.started.size());

            heard.last().playing = false;
            heard.refuse = true;
            int asked = heard.asked;
            frames(audio, 41);
            assertEq(helper, "⭐ refused, it asks about once a second, not every frame", 2, heard.asked - asked);
            heard.refuse = false;
            frames(audio, 25);
            assertTrue(helper, "and plays once it may", heard.last().playing && heard.started.size() == 4);

            AudioComponent unheard = new AudioComponent();
            unheard.sound = BUZZ;
            unheard.looping = false;
            AudioComponent missed = running(unheard);
            heard.refuse = true;
            asked = heard.asked;
            frames(missed, 1);
            heard.refuse = false;
            frames(missed, 41);
            assertEq(
                    helper,
                    "⭐ a sound played once and not heard as it starts is not heard late",
                    1,
                    heard.asked - asked);
            assertTrue(helper, "and is done", !missed.isPlaying() && heard.started.size() == 4);
        } finally {
            SoundPlaybacks.install(before);
        }
        helper.succeed();
    }
}
