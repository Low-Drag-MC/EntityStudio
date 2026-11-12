package com.lowdragmc.entitystudio.client.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.NotifyRef;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>How fast a Photon FX notify plays its FX</b> — the notify's own Play Rate, and Unreal's
 * {@code bApplyRateScaleAsTimeDilation} taken from the montage that fired it
 * ({@link PhotonFxNotifies#rateFor}).
 *
 * <p>The arithmetic only: what the number <i>does</i> (Photon's {@code FXRuntime.setRate} scaling
 * both the particles and the FX's own timeline) needs a client and has no automated test. What is
 * here is the part that can be wrong quietly — reading the rate
 * off the wrong montage, or off a source that has none.
 */
class PhotonFxPlayRateTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    /** A delivery from {@code montages}' instance {@code instanceId}; 0 is "not from a montage". */
    private static NotifyContext delivery(@Nullable MontagePlayer montages, int instanceId) {
        NotifyEnvironment env = new NotifyEnvironment();
        env.setClientSide(true);
        NotifyEvent event = NotifyEvent.instant(1, 0.5f, 0, new PlayPhotonFxNotify("photon:test"));
        NotifyRef ref = new NotifyRef(event, "montage", "montage", 1f, 0.5f, false, instanceId);
        return new NotifyContext(
                new NotifyFire(ref, NotifyPhase.POINT, 0f, 0f, false, 1), new Object(), null, montages, env);
    }

    /** A player with one montage playing at {@code rate}, and the id it is playing under. */
    private record Playing(MontagePlayer player, int instanceId) {}

    private static Playing playing(float rate) {
        // one 1 s clip on the default slot, instant blends — the fixtures are built here rather than
        // borrowed from MontagePlayerTest, which is package-private and should stay that way
        Clip clip = new Clip("swing", 1f, false, new Track[0], Clip.NO_NOTIFIES, null);
        MontageBlend instant = new MontageBlend(0f, AlphaBlendOption.LINEAR, "");
        Montage montage = new Montage(
                "swing_m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        "DefaultSlot", List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                List.of(),
                instant,
                instant,
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                true,
                "",
                0,
                Clip.NO_NOTIFIES);
        MontagePlayer player = new MontagePlayer(name -> clip.name().equals(name) ? clip : null);
        int id = player.play(montage, rate, 0f, true);
        return new Playing(player, id);
    }

    @Test
    void theNotifysOwnRateIsUsedAsItStands() {
        PlayPhotonFxNotify notify = new PlayPhotonFxNotify("photon:test");
        notify.setPlayRate(0.5f);
        assertEquals(0.5f, PhotonFxNotifies.rateFor(delivery(null, 0), notify), 1e-6f);
    }

    @Test
    void aDefaultNotifyPlaysAtNormalSpeed() {
        assertEquals(1f, PhotonFxNotifies.rateFor(delivery(null, 0), new PlayPhotonFxNotify("photon:test")), 1e-6f);
    }

    /** ⚠️ The two multiply: a half-speed FX in a double-speed montage is normal speed. */
    @Test
    void followingTheAnimationMultipliesTheMontagesOwnRate() {
        Playing playing = playing(2f);
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setPlayRate(0.5f);
        notify.setFollowAnimationRate(true);
        assertEquals(1f, PhotonFxNotifies.rateFor(delivery(playing.player(), playing.instanceId()), notify), 1e-6f);
    }

    @Test
    void theSwitchOffIgnoresTheMontageEntirely() {
        Playing playing = playing(2f);
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setPlayRate(0.5f);
        assertEquals(0.5f, PhotonFxNotifies.rateFor(delivery(playing.player(), playing.instanceId()), notify), 1e-6f);
    }

    /**
     * ⚠️ A clip player and a graph's sequence player deliver with instance id 0 and no rate in the
     * plumbing, so there is nothing to multiply by — the switch reads 1 rather than guessing.
     */
    @Test
    void aSourceThatIsNotAMontageHasNoRateToRead() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setPlayRate(0.75f);
        notify.setFollowAnimationRate(true);
        Playing playing = playing(2f);
        assertEquals(
                0.75f,
                PhotonFxNotifies.rateFor(delivery(playing.player(), 0), notify),
                1e-6f,
                "id 0 is a clip, not this montage");
        assertEquals(
                0.75f,
                PhotonFxNotifies.rateFor(delivery(null, playing.instanceId()), notify),
                1e-6f,
                "and no player at all is the same answer");
    }

    /** An instance id from another play — one that has already ended — is not this delivery's rate. */
    @Test
    void anIdNoInstanceAnswersToReadsAsNormalSpeed() {
        Playing playing = playing(3f);
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setFollowAnimationRate(true);
        assertEquals(1f, PhotonFxNotifies.rateFor(delivery(playing.player(), playing.instanceId() + 7), notify), 1e-6f);
    }

    /** ⚠️ A montage played backwards is still an FX playing forwards — Unreal takes the absolute too. */
    @Test
    void aBackwardsMontageStillPlaysItsFxForwards() {
        Playing playing = playing(-2f);
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setFollowAnimationRate(true);
        assertEquals(2f, PhotonFxNotifies.rateFor(delivery(playing.player(), playing.instanceId()), notify), 1e-6f);
    }

    /**
     * Frozen is a rate; backwards is not one, and is not silently turned into forwards either.
     *
     * <p>⚠️ Asserted on <b>both</b> types' setters and not only through {@code rateFor}: that method
     * clamps as well, so a stored negative would never show up in the effective rate — and would
     * still be what the file kept and what the Inspector row displayed. A mutation sweep found this
     * test reading only the instant notify while the mutation was applied to the window one.
     */
    @Test
    void zeroIsAllowedAndNegativeIsClampedToFrozen() {
        PlayPhotonFxNotify instant = new PlayPhotonFxNotify("photon:test");
        instant.setPlayRate(0f);
        assertEquals(0f, PhotonFxNotifies.rateFor(delivery(null, 0), instant), 1e-6f);
        instant.setPlayRate(-4f);
        assertEquals(0f, instant.playRate(), 1e-6f, "the field itself refuses to go below zero");
        assertEquals(0f, PhotonFxNotifies.rateFor(delivery(null, 0), instant), 1e-6f);

        TimedPhotonFxNotify window = new TimedPhotonFxNotify("photon:test");
        window.setPlayRate(-4f);
        assertEquals(0f, window.playRate(), 1e-6f, "and so does the window's");
        window.setPlayRate(0f);
        assertEquals(0f, PhotonFxNotifies.rateFor(delivery(null, 0), window), 1e-6f);
    }

    /**
     * ⚠️ <b>Why both clamps exist.</b> The setter refuses a negative and so does the effective rate,
     * which looks like one guard too many until you remember where a notify's fields also come
     * from: a <b>file</b>. Loading writes the field through the accessors and never calls the setter,
     * so a hand-edited or downgraded asset can carry -2 — and a negative handed to Photon would be
     * a rate nothing downstream has a meaning for.
     */
    @Test
    void aNegativeRateThatCameFromAFileIsStillFrozenAndNotBackwards() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setPlayRate(2f);
        var tag = notify.save();
        tag.putFloat("playRate", -2f); // what the setter would have refused
        TimedPhotonFxNotify loaded = new TimedPhotonFxNotify();
        loaded.load(tag);
        assertEquals(-2f, loaded.playRate(), 1e-6f, "the file's value is what it is");
        assertEquals(
                0f,
                PhotonFxNotifies.rateFor(delivery(null, 0), loaded),
                1e-6f,
                "and the rate anything is played at is never negative");
    }

    @Test
    void bothSettingsSurviveTheFile() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setPlayRate(0.25f);
        notify.setFollowAnimationRate(true);
        TimedPhotonFxNotify back = new TimedPhotonFxNotify();
        back.load(notify.save());
        assertEquals(0.25f, back.playRate(), 1e-6f);
        assertEquals(true, back.followsAnimationRate());
    }
}
