package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlayback;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlaybacks;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.LevelSweepQuery;
import com.lowdragmc.entitystudio.runtime.cue.CueEffects;
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.CueSound;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.fx.FirstPersonEffect;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Where a hit's cues play (doc 93): an effect's cue set to play at the hit is told the hit's point and normal, and an
 * attack's Cues row plays on the attacker at the hit. That both cross to the clients that see them, and play there, is
 * {@code es_mp_hit_cues}'s.
 *
 * <p>Each test registers its notifies under a tag of its own and takes them off again: the registry is global.
 */
@GameTestHolder(EntityStudio.MODID)
public class HitCueGameTest {

    private static final String BATCH = "hit_cue";

    private static final Vec3 STRUCK = new Vec3(1.5, 2.25, 3.0);
    private static final Vector3f FACING = new Vector3f(0f, 0.6f, 0.8f);

    private HitCueGameTest() {}

    /** A melee hit as a sweep finds one: overlapping, not blocking. */
    private static HitResult sweptInto(Entity target) {
        return new HitResult(
                target,
                null,
                null,
                null,
                "es:body",
                STRUCK.add(0, 0.5, 0),
                STRUCK,
                new Vector3f(FACING),
                new Vector3f(FACING),
                0f,
                0.0,
                STRUCK,
                STRUCK,
                false,
                false,
                null);
    }

    private static boolean at(Vector3d location, Vec3 expected) {
        return location.distance(expected.x, expected.y, expected.z) < 1e-6;
    }

    private static boolean facing(Vector3d normal) {
        return normal.distance(FACING.x, FACING.y, FACING.z) < 1e-6;
    }

    /** Writes down every event, with what it was told. */
    private static final class Recording implements GameplayCueNotify {
        final List<String> heard = new ArrayList<>();
        final List<GameplayCueParameters> parameters = new ArrayList<>();
        final List<Object> on = new ArrayList<>();

        @Override
        public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters given) {
            heard.add(event.name());
            parameters.add(given);
            on.add(target);
        }
    }

    /**
     * An effect's cue set to play at the hit is told the hit's point and the surface's normal there — over the wire
     * too — and its FX go there rather than on the body. One that is not plays on the body, as before the switch: a
     * sweep's hits do not block.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCueSetToPlayAtTheHitIsToldWhereItLanded(GameTestHelper helper) {
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        GameplayTagContainer tags = GameplayTagContainer.of(GameplayTag.of("gameplaycue.hcgt.spark"));
        EffectContext struck = EffectContext.NONE.withHitResult(sweptInto(pig));

        GameplayCueParameters atHit = GameplayCueParameters.of(EffectCue.atHit(tags), 2, struck, Map.of(), null, null);
        assertTrue(helper, "⭐ at the hit's point: " + atHit.location(), at(atHit.location(), STRUCK));
        assertTrue(helper, "facing out of the surface: " + atHit.normal(), facing(atHit.normal()));
        assertTrue(helper, "the hit still in its context", atHit.effectContext().hit() != null);
        assertEq(helper, "its level as given", 2, atHit.gameplayEffectLevel());

        GameplayCueParameters onBody = GameplayCueParameters.of(EffectCue.of(tags), 2, struck, Map.of(), null, null);
        assertTrue(helper, "⭐ the default plays on the body: a sweep's hit does not block", !onBody.hasLocation());
        assertTrue(
                helper,
                "set to the hit, with no hit: on the body",
                !GameplayCueParameters.of(EffectCue.atHit(tags), 2, EffectContext.NONE, Map.of(), null, null)
                        .hasLocation());

        GameplayCueParameters arrived =
                GameplayCueParameters.read(atHit.write(helper.getLevel()), helper.getLevel(), null);
        assertTrue(helper, "the place crosses the wire", at(arrived.location(), STRUCK) && facing(arrived.normal()));

        // and where its FX go: an effect applied with the hit in its context, on a body that plays its own cues
        GameplayTag sparkTag = GameplayTag.of("gameplaycue.hcgt.spark_fx");
        GameplayCueManager.register(
                sparkTag, GameplayCueNotifyDef.burst(sparkTag, List.of(CueParticle.of("photon:hcgt_spark", "", true))));
        FxPlayback before = FxPlaybacks.current();
        Placed fx = new Placed();
        FxPlaybacks.install(fx);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            EffectDef spark = GameplayEffects.register(EffectDef.builder("estest:hcgt_spark")
                    .cue(EffectCue.atHit(GameplayTagContainer.of(sparkTag)))
                    .build());
            body.applyEffect(new EffectSpec(spark, 1, struck, body.attributes()), 0);
            assertEq(helper, "⭐ the spark was put at the hit, not on the body", List.of("location"), fx.take());
            assertTrue(helper, "there: " + fx.position, fx.position != null && fx.position.distanceTo(STRUCK) < 1e-6);
            assertTrue(helper, "turned out of the surface", fx.normal.distance(FACING) < 1e-6);

            EffectDef thud = GameplayEffects.register(EffectDef.builder("estest:hcgt_thud")
                    .cue(EffectCue.of(GameplayTagContainer.of(sparkTag)))
                    .build());
            body.applyEffect(new EffectSpec(thud, 1, struck, body.attributes()), 0);
            assertEq(helper, "the default on the body", List.of("object"), fx.take());
        } finally {
            FxPlaybacks.install(before);
            GameplayCueManager.unregister(sparkTag);
        }
        helper.succeed();
    }

    /**
     * An FX that says where on the body it belongs plays there however the effect landed: the same blow leaves one said
     * to play at the hit at the hit, one for the body on the body, one for above it above it and one for round it round it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anFxPlacedOnTheBodyIsNotLeftAtTheHit(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.hcgt.placed");
        GameplayCueManager.register(
                tag,
                GameplayCueNotifyDef.burst(
                        tag,
                        List.of(
                                CueParticle.of("photon:hcgt_blow", "", true),
                                CueParticle.following("photon:hcgt_state", CueParticle.Placement.BODY),
                                CueParticle.following("photon:hcgt_over", CueParticle.Placement.ABOVE_BODY),
                                CueParticle.following("photon:hcgt_round", CueParticle.Placement.AROUND_BODY))));
        FxPlayback before = FxPlaybacks.current();
        Placed fx = new Placed();
        FxPlaybacks.install(fx);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            EffectContext struck = EffectContext.NONE.withHitResult(sweptInto(pig(helper, new BlockPos(1, 2, 1))));
            EffectDef blow = GameplayEffects.register(EffectDef.builder("estest:hcgt_placed")
                    .cue(EffectCue.atHit(GameplayTagContainer.of(tag)))
                    .build());
            body.applyEffect(new EffectSpec(blow, 1, struck, body.attributes()), 0);
            assertEq(helper, "⭐ each where it says", List.of("location", "object", "above", "around"), fx.take());

            body.applyEffect(new EffectSpec(blow, 1, EffectContext.NONE, body.attributes()), 0);
            assertEq(helper, "and with no hit", List.of("object", "object", "above", "around"), fx.take());
        } finally {
            FxPlaybacks.install(before);
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /**
     * Whether an FX shows in first person, and how it ends with its body, is told to what plays, wherever it was put;
     * shown, and ending naturally, for one that does not say.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anFxIsToldWhetherItShowsInFirstPerson(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.hcgt.first_person");
        CueParticle blow = CueParticle.of("photon:hcgt_blow", "", true);
        CueParticle state = CueParticle.following("photon:hcgt_state", CueParticle.Placement.BODY);
        CueParticle over = CueParticle.following("photon:hcgt_over", CueParticle.Placement.ABOVE_BODY);
        GameplayCueManager.register(
                tag,
                GameplayCueNotifyDef.burst(
                        tag,
                        List.of(
                                blow,
                                blow.inFirstPerson(FirstPersonEffect.HIDE),
                                state.inFirstPerson(FirstPersonEffect.HIDE),
                                over.inFirstPerson(FirstPersonEffect.HIDE).withForcedDeath(),
                                over)));
        FxPlayback before = FxPlaybacks.current();
        Placed fx = new Placed();
        FxPlaybacks.install(fx);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            EffectContext struck = EffectContext.NONE.withHitResult(sweptInto(pig(helper, new BlockPos(1, 2, 1))));
            EffectDef effect = GameplayEffects.register(EffectDef.builder("estest:hcgt_first_person")
                    .cue(EffectCue.atHit(GameplayTagContainer.of(tag)))
                    .build());
            body.applyEffect(new EffectSpec(effect, 1, struck, body.attributes()), 0);
            assertEq(helper, "where each is", List.of("location", "location", "object", "above", "above"), fx.take());
            assertEq(
                    helper,
                    "⭐ and what it was told",
                    List.of(
                            FirstPersonEffect.WORLD,
                            FirstPersonEffect.HIDE,
                            FirstPersonEffect.HIDE,
                            FirstPersonEffect.HIDE,
                            FirstPersonEffect.WORLD),
                    fx.playing.stream().map(each -> each.firstPerson).toList());
            assertEq(
                    helper,
                    "⭐ of its end too",
                    List.of(false, false, false, true, false),
                    fx.playing.stream().map(each -> each.forcedDeath).toList());
        } finally {
            FxPlaybacks.install(before);
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /** A sound that is attached goes with the body the hit landed on; one that is not stays where the hit was. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAttachedSoundGoesWithTheBodyThatWasHit(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.hcgt.crackle");
        String fire = "minecraft:block.fire.ambient";
        CueSound attached = new CueSound(fire, "", true, 1f, 1f, 0f, 0f, null);
        GameplayCueManager.register(
                tag,
                new GameplayCueNotifyDef(
                        tag,
                        GameplayCueNotifyDef.Style.BURST,
                        true,
                        new CueEffects(null, List.of(attached, CueSound.of(fire))),
                        null,
                        null,
                        null,
                        null));
        SoundPlayback before = SoundPlaybacks.current();
        List<String> heard = new ArrayList<>();
        SoundPlaybacks.install(new SoundPlayback() {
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
                heard.add((at == null ? "on the body" : "at the hit") + (follow ? ", with it" : ""));
                return null;
            }

            @Override
            public void preview(SoundEvent sound, float volume, float pitch) {}
        });
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            EffectContext struck = EffectContext.NONE.withHitResult(sweptInto(pig(helper, new BlockPos(1, 2, 1))));
            EffectDef blow = GameplayEffects.register(EffectDef.builder("estest:hcgt_crackle")
                    .cue(EffectCue.atHit(GameplayTagContainer.of(tag)))
                    .build());
            body.applyEffect(new EffectSpec(blow, 1, struck, body.attributes()), 0);
            assertEq(helper, "⭐ each as its row says", List.of("on the body, with it", "at the hit"), heard);
        } finally {
            SoundPlaybacks.install(before);
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /**
     * An attack's Cues row: each cue executed once on the attacker, told the hit's point and normal as its location and
     * the hit in its context — on the side with authority, and for a blocked hit only when the attack's actions run for
     * one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAttacksCuesPlayOnTheAttackerAtTheHit(GameTestHelper helper) {
        GameplayTag clang = GameplayTag.of("gameplaycue.hcgt.clang");
        GameplayTag ring = GameplayTag.of("gameplaycue.hcgt.ring");
        Recording clangs = new Recording();
        Recording rings = new Recording();
        GameplayCueManager.register(clang, clangs);
        GameplayCueManager.register(ring, rings);
        try {
            Pig target = pig(helper, new BlockPos(2, 2, 1));
            // a body with no host plays its own cues where it is, so what the row executes is heard here
            AbilitySystemComponent attacker = loaded(new AbilitySystemComponent());
            PrefabInstance tree = attacker.owner().tree();
            AttackActions actions = new AttackActions().cue(clang).cue(ring);

            attacker.onHit(Hit.on(target, null, STRUCK, FACING, false, attack(tree, actions, true)));
            assertEq(helper, "⭐ the clang, once", List.of("EXECUTED"), clangs.heard);
            assertEq(helper, "and the ring, once", List.of("EXECUTED"), rings.heard);
            GameplayCueParameters told = clangs.parameters.getFirst();
            assertTrue(helper, "⭐ on the attacker", clangs.on.getFirst() == attacker.owner());
            assertTrue(helper, "⭐ at the hit's point: " + told.location(), at(told.location(), STRUCK));
            assertTrue(helper, "facing out of what it struck", facing(told.normal()));
            assertTrue(
                    helper,
                    "the hit in its context, on the target",
                    told.effectContext().hit() != null
                            && told.effectContext().hit().isOn(target));
            clangs.heard.clear();
            rings.heard.clear();

            attacker.onHit(Hit.on(target, null, STRUCK, FACING, false, attack(tree, actions, false)));
            assertEq(helper, "not from a side without authority", List.of(), clangs.heard);
            attacker.onHit(Hit.on(target, null, STRUCK, FACING, true, attack(tree, actions, true)));
            assertEq(helper, "not for a blocked hit, by default", List.of(), clangs.heard);
            actions.whenBlocked(true);
            attacker.onHit(Hit.on(target, null, STRUCK, FACING, true, attack(tree, actions, true)));
            assertEq(helper, "but with Also When Blocked", List.of("EXECUTED"), clangs.heard);
        } finally {
            GameplayCueManager.unregister(clang);
            GameplayCueManager.unregister(ring);
        }
        helper.succeed();
    }

    private static AttackInfo attack(PrefabInstance tree, AttackActions actions, boolean authority) {
        return new AttackInfo(null, tree, "Slash", 1, 0, actions, authority);
    }

    /** The Cues row is saved only when it has something, and a file from before it reads as none. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAttacksCuesAreSavedAndAnOlderAttackHasNone(GameTestHelper helper) {
        GameplayTag clang = GameplayTag.of("gameplaycue.hcgt.saved_clang");
        AttackActions written = new AttackActions().cue(clang).cue(GameplayTag.NONE);
        AttackActions read = new AttackActions();
        read.load(written.save());
        assertEq(helper, "⭐ the row survives the save", List.of(clang), read.cues.explicit());
        assertEq(helper, "and a copy", List.of(clang), written.copy().cues.explicit());
        assertTrue(
                helper,
                "an attack with none writes nothing of it",
                !new AttackActions().save().contains("cues"));
        AttackActions older = new AttackActions();
        older.load(new AttackActions().eventToTarget(clang).save());
        assertTrue(helper, "an older attack has none", older.cues.isEmpty());
        helper.succeed();
    }

    /**
     * A blade that starts inside its target meets it on the target's surface, on the blade's side, facing out there —
     * where a spark set to play at the hit belongs — and not at the target's middle (doc 93 §7). The blade's middle
     * outside the pig's box: the box's nearest point to it. Inside the box: out through the nearest face. A sweep
     * starting inside: the same as the overlap.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBladeStartingInsideItsTargetMeetsItOnTheSurfaceOnItsSide(GameTestHelper helper) {
        CollisionChannels.bootstrap();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(2, 2, 2));
        AABB box = pig.getBoundingBox();
        Vec3 middle = box.getCenter();
        LevelSweepQuery query = new LevelSweepQuery(helper.getLevel(), CollisionChannels.ATTACK_ID, List.of(), null);

        Vec3 west = new Vec3(box.minX - 0.3, middle.y, middle.z);
        HitResult reached = onThe(pig, query.overlap(EsShape.sphere(0.6f), west.x, west.y, west.z, new Quaternionf()));
        assertTrue(helper, "the pig, met", reached != null);
        assertTrue(
                helper,
                "⭐ on its west face, level with the blade, not at its middle: " + reached.impactPoint(),
                reached.impactPoint().distanceTo(new Vec3(box.minX, middle.y, middle.z)) < 1e-6);
        assertTrue(helper, "facing the blade: " + reached.impactNormal(), reached.impactNormal().x < -0.999f);

        Vec3 inside = new Vec3(middle.x, box.maxY - 0.1, middle.z);
        HitResult within =
                onThe(pig, query.overlap(EsShape.sphere(0.3f), inside.x, inside.y, inside.z, new Quaternionf()));
        assertTrue(helper, "met from inside", within != null);
        assertTrue(
                helper,
                "⭐ from inside, out through the nearest face, the top: " + within.impactPoint(),
                within.impactPoint().distanceTo(new Vec3(middle.x, box.maxY, middle.z)) < 1e-6);
        assertTrue(helper, "facing up: " + within.impactNormal(), within.impactNormal().y > 0.999f);

        HitResult swept = onThe(
                pig,
                query.cast(
                        EsShape.sphere(0.3f),
                        inside.x,
                        inside.y,
                        inside.z,
                        new Quaternionf(),
                        inside.x,
                        inside.y,
                        inside.z + 3.0));
        assertTrue(helper, "a sweep starting inside meets it, at once", swept != null && swept.startPenetrating());
        assertTrue(
                helper,
                "⭐ on the same face: " + swept.impactPoint(),
                swept.impactPoint().distanceTo(new Vec3(middle.x, box.maxY, middle.z)) < 1e-6);
        helper.succeed();
    }

    @Nullable
    private static HitResult onThe(Entity target, List<HitResult> met) {
        for (HitResult each : met) {
            if (each.entity() == target) {
                return each;
            }
        }
        return null;
    }

    // ---- recorders ----

    /** A playback that writes down how each FX was put, and plays nothing. */
    private static final class Placed implements FxPlayback {
        final List<String> how = new ArrayList<>();
        final List<Running> playing = new ArrayList<>();

        @Nullable
        Vec3 position;

        final Vector3f normal = new Vector3f();

        List<String> take() {
            List<String> taken = List.copyOf(how);
            how.clear();
            return taken;
        }

        private FxHandle put(String way) {
            how.add(way);
            Running made = new Running();
            playing.add(made);
            return made;
        }

        @Override
        public FxHandle spawnAt(
                ESObject object,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            return put("object");
        }

        @Override
        public FxHandle spawnAtBone(
                ESObject body,
                String bone,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            return put("bone");
        }

        @Override
        public FxHandle spawnAbove(
                PrefabInstance tree,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            return put("above");
        }

        @Override
        public FxHandle spawnAround(
                PrefabInstance tree,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            return put("around");
        }

        @Override
        public FxHandle spawnAtLocation(
                PrefabInstance tree,
                String fx,
                Vec3 position,
                Vector3f normal,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            this.position = position;
            this.normal.set(normal);
            return put("location");
        }

        @Override
        public List<FxHandle> ofNotify(PrefabInstance tree, String label) {
            return List.of();
        }

        @Override
        public List<FxHandle> ofTag(PrefabInstance tree, String tag) {
            return List.of();
        }

        @Override
        public void stopAll(PrefabInstance tree, boolean force) {}
    }

    /** An FX that is running until it is stopped. */
    private static final class Running implements FxHandle {
        boolean alive = true;

        @Nullable
        FirstPersonEffect firstPerson;

        boolean forcedDeath;

        @Override
        public boolean isAlive() {
            return alive;
        }

        @Override
        public void stop(boolean force) {
            alive = false;
        }

        @Override
        public void restart() {}

        @Override
        public void setPlayRate(float rate) {}

        @Override
        public void setForcedDeath(boolean forced) {
            forcedDeath = forced;
        }

        @Override
        public void setFirstPerson(FirstPersonEffect shown) {
            firstPerson = shown;
        }

        @Override
        public boolean set(String object, String path, Object value) {
            return false;
        }

        @Override
        public boolean drive(String object, String property, float[] values, int channels) {
            return false;
        }

        @Override
        public boolean clear(String object, String path) {
            return false;
        }

        @Override
        public boolean copyPose(String emitter, @Nullable ESTarget body) {
            return false;
        }
    }
}
