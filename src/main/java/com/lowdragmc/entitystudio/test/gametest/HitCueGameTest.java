package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.ActiveEffects;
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
import com.lowdragmc.entitystudio.runtime.cue.CueEffects;
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.CueSound;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Where a hit's cues play (doc 93): an effect's cue set to play at the hit is told the hit's point and normal, an
 * attack's Cues row plays on the attacker at the hit, and a notify asset plays on an entity that carries no prefab — a
 * vanilla mob. That a vanilla mob's cues cross to the clients that see it, and play there, is {@code es_mp_hit_cues}'s.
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

        GameplayCueParameters atHit = GameplayCueParameters.of(EffectCue.atHit(tags), 2, struck, Map.of());
        assertTrue(helper, "⭐ at the hit's point: " + atHit.location(), at(atHit.location(), STRUCK));
        assertTrue(helper, "facing out of the surface: " + atHit.normal(), facing(atHit.normal()));
        assertTrue(helper, "the hit still in its context", atHit.effectContext().hit() != null);
        assertEq(helper, "its level as given", 2, atHit.gameplayEffectLevel());

        GameplayCueParameters onBody = GameplayCueParameters.of(EffectCue.of(tags), 2, struck, Map.of());
        assertTrue(helper, "⭐ the default plays on the body: a sweep's hit does not block", !onBody.hasLocation());
        assertTrue(
                helper,
                "set to the hit, with no hit: on the body",
                !GameplayCueParameters.of(EffectCue.atHit(tags), 2, EffectContext.NONE, Map.of())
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
     * A notify asset on an entity that carries no prefab: a burst on the entity itself, or at the place it was given; a
     * loop started on it and stopped as it comes off; a sound in the middle of it. What the client plays when a vanilla
     * mob's effect sends it a cue.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNotifyAssetPlaysOnAnEntityThatCarriesNoPrefab(GameTestHelper helper) {
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        FxPlayback fxBefore = FxPlaybacks.current();
        SoundPlayback soundBefore = SoundPlaybacks.current();
        Placed fx = new Placed();
        Heard sounds = new Heard();
        FxPlaybacks.install(fx);
        SoundPlaybacks.install(sounds);
        try {
            GameplayCueNotifyDef burst = new GameplayCueNotifyDef(
                    GameplayTag.of("gameplaycue.hcgt.bare_burst"),
                    GameplayCueNotifyDef.Style.BURST,
                    true,
                    new CueEffects(
                            List.of(CueParticle.of("photon:hcgt_puff", "head", true)),
                            List.of(CueSound.of("minecraft:entity.generic.hurt"))),
                    null,
                    null,
                    null,
                    null);
            burst.handle(pig, GameplayCueEvent.EXECUTED, GameplayCueParameters.NONE);
            assertEq(helper, "⭐ on the entity itself, its bone ignored", List.of("entity"), fx.take());
            assertTrue(helper, "following it", fx.entity == pig && fx.attached);
            assertEq(helper, "⭐ and its sound on it", List.of("minecraft:entity.generic.hurt once"), sounds.take());

            GameplayCueParameters placed = GameplayCueParameters.of(
                    EffectCue.atHit(GameplayTagContainer.EMPTY),
                    1,
                    EffectContext.NONE.withHitResult(sweptInto(pig)),
                    Map.of());
            burst.handle(pig, GameplayCueEvent.EXECUTED, placed);
            assertEq(helper, "⭐ given a place, there", List.of("level"), fx.take());
            assertTrue(helper, "at it: " + fx.position, fx.position.distanceTo(STRUCK) < 1e-6);
            assertTrue(helper, "in the entity's level", fx.level == pig.level());
            assertEq(helper, "the sound there too", List.of("minecraft:entity.generic.hurt once at"), sounds.take());

            GameplayCueNotifyDef looping = GameplayCueNotifyDef.looping(
                    GameplayTag.of("gameplaycue.hcgt.bare_loop"),
                    List.of(CueParticle.of("photon:hcgt_smoke", "", true)));
            GameplayCueNotify.Instance loop = looping.instantiate(pig);
            assertTrue(helper, "⭐ a loop is one per entity", loop != null);
            loop.handle(GameplayCueEvent.WHILE_ACTIVE, GameplayCueParameters.NONE);
            assertEq(helper, "started on the entity", List.of("entity"), fx.take());
            assertTrue(helper, "and running", fx.last != null && fx.last.alive);
            assertTrue(
                    helper,
                    "it ends as it comes off",
                    loop.handle(GameplayCueEvent.REMOVED, GameplayCueParameters.NONE));
            assertTrue(helper, "⭐ its FX stopped", !fx.last.alive);

            GameplayCueManager.handle(
                    pig,
                    GameplayTagContainer.of(burst.cueTag()),
                    GameplayCueEvent.EXECUTED,
                    GameplayCueParameters.NONE);
            assertEq(helper, "a server's copy of the entity plays nothing", List.of(), fx.take());
            assertEq(helper, "and nothing is kept for it", 0, GameplayCueManager.runningOn(pig));
        } finally {
            FxPlaybacks.install(fxBefore);
            SoundPlaybacks.install(soundBefore);
        }
        helper.succeed();
    }

    /**
     * What somebody who starts seeing a body is told of its lasting effects: each one's loop, not the burst of going
     * on, and nothing of an instant one — what a vanilla mob's newcomer is sent.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNewcomerIsToldTheLoopsOfWhatIsOn(GameTestHelper helper) {
        GameplayTag smoke = GameplayTag.of("gameplaycue.hcgt.replay_smoke");
        AbilitySystemComponent body = loaded(new AbilitySystemComponent());
        EffectDef burning = GameplayEffects.register(EffectDef.builder("estest:hcgt_burning")
                .lasting(30f)
                .cue(EffectCue.of(GameplayTagContainer.of(smoke)))
                .build());
        EffectDef quiet = GameplayEffects.register(
                EffectDef.builder("estest:hcgt_quiet").lasting(30f).build());
        EffectDef flash = GameplayEffects.register(EffectDef.builder("estest:hcgt_flash")
                .cue(EffectCue.of(GameplayTagContainer.of(smoke)))
                .build());
        body.applyEffect(EffectSpec.of(burning), 0);
        body.applyEffect(EffectSpec.of(quiet), 0);
        body.applyEffect(EffectSpec.of(flash), 0);
        List<String> told = new ArrayList<>();
        body.effects().replayActiveCues(new ActiveEffects.Listener() {
            @Override
            public void gameplayCue(
                    EffectSpec spec, GameplayCueEvent event, Map<String, Float> modified, boolean sent) {
                told.add(spec.def().id() + " " + event.name());
            }
        });
        assertEq(helper, "⭐ the burning's loop, only", List.of("estest:hcgt_burning WHILE_ACTIVE"), told);
        helper.succeed();
    }

    // ---- recorders ----

    /** A playback that writes down how each FX was put, and plays nothing. */
    private static final class Placed implements FxPlayback {
        final List<String> how = new ArrayList<>();

        @Nullable
        Vec3 position;

        final Vector3f normal = new Vector3f();

        @Nullable
        Entity entity;

        @Nullable
        Level level;

        boolean attached;

        @Nullable
        Running last;

        List<String> take() {
            List<String> taken = List.copyOf(how);
            how.clear();
            return taken;
        }

        private FxHandle put(String way) {
            how.add(way);
            last = new Running();
            return last;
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
        public FxHandle spawnOnEntity(
                Entity entity,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            this.entity = entity;
            this.attached = attached;
            return put("entity");
        }

        @Override
        public FxHandle spawnAtLocation(
                Level level,
                String fx,
                Vec3 position,
                Vector3f normal,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            this.level = level;
            this.position = position;
            this.normal.set(normal);
            return put("level");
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
    }

    /** A playback that writes down each sound asked for on an entity, and plays nothing. */
    private static final class Heard implements SoundPlayback {
        final List<String> heard = new ArrayList<>();

        List<String> take() {
            List<String> taken = List.copyOf(heard);
            heard.clear();
            return taken;
        }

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
            heard.add("on a body");
            return null;
        }

        @Override
        public SoundHandle play(
                Entity entity,
                String sound,
                SoundSource category,
                float volume,
                float pitch,
                @Nullable Vec3 at,
                boolean follow,
                boolean looping) {
            heard.add(sound + (looping ? " looping" : " once") + (at != null ? " at" : ""));
            return null;
        }

        @Override
        public void preview(net.minecraft.sounds.SoundEvent sound, float volume, float pitch) {}
    }
}
