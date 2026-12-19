package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.effects.ActiveEffects;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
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
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.cue.CueEffects;
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.CueSound;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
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
    /** A batch of its own: a player joined to the level for it. */
    private static final String WATCH_BATCH = "hit_cue_watch";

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

    private static final ResourceLocation MOB_BODY = ResourceLocation.fromNamespaceAndPath("estest", "hcgt_mob_body");
    private static final ResourceLocation MOB_HAT = ResourceLocation.fromNamespaceAndPath("estest", "hcgt_mob_hat");

    /**
     * A cue on a mob with no ability system plays on the prefab it is drawn as — the one on its body mount, or one
     * worn in place of its own model under another name — and not on whatever else it wears: a mob with only a hat on
     * is still the mob, and its cue plays on the mob (doc 93 §7). An asset's FX, and a notify written for bodies alone,
     * both.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCueOnAMobPlaysOnThePrefabItIsDrawnAsNotOnWhatElseItWears(GameTestHelper helper) {
        ESAssets previous = ESAssets.server();
        FxPlayback fxBefore = FxPlaybacks.current();
        Placed fx = new Placed();
        try {
            ESAssets.installServer(ESAssets.builder()
                    .source(AssetSource.of(ESAssetKinds.PREFAB, ref -> {
                        if (MOB_BODY.toString().equals(ref)) {
                            ESObject root = new ESObject("MobBody");
                            root.addChild(new ESObject("head"));
                            return root;
                        }
                        return MOB_HAT.toString().equals(ref) ? new ESObject("Hat") : null;
                    }))
                    .source(asSource(previous))
                    .build());
            Pig bodied = pig(helper, new BlockPos(1, 2, 1));
            Pig costumed = pig(helper, new BlockPos(3, 2, 1));
            Pig hatted = pig(helper, new BlockPos(1, 2, 3));
            IESEntity.of(bodied).addESMount(new ESMount(ESMount.BODY, MOB_BODY, ESMountFlags.SKIN));
            IESEntity.of(costumed).addESMount(new ESMount("costume", MOB_BODY, ESMountFlags.SKIN));
            IESEntity.of(hatted).addESMount(new ESMount("hat", MOB_HAT, ESMountFlags.ADDITIVE));
            for (Pig each : List.of(bodied, costumed, hatted)) {
                tick(each);
                tick(each);
            }
            ESObject body = ESEntityRuntime.instance(bodied, ESMount.BODY).root();
            ESObject costume = ESEntityRuntime.instance(costumed, "costume").root();
            assertTrue(helper, "the hat is on", ESEntityRuntime.instance(hatted, "hat") != null);
            FxPlaybacks.install(fx);

            GameplayCueNotifyDef burst = GameplayCueNotifyDef.burst(
                    GameplayTag.of("gameplaycue.hcgt.mob_burst"),
                    List.of(CueParticle.of("photon:hcgt_mob", "head", true)));
            burst.handle(bodied, GameplayCueEvent.EXECUTED, GameplayCueParameters.NONE);
            assertEq(helper, "⭐ on its body, at the bone", List.of("bone"), fx.take());
            assertTrue(helper, "the body's", fx.object == body);
            burst.handle(costumed, GameplayCueEvent.EXECUTED, GameplayCueParameters.NONE);
            assertEq(helper, "⭐ on a prefab worn in place of its model, the same", List.of("bone"), fx.take());
            assertTrue(helper, "the costume's", fx.object == costume);
            burst.handle(hatted, GameplayCueEvent.EXECUTED, GameplayCueParameters.NONE);
            assertEq(helper, "⭐ with only a hat on: on the mob itself", List.of("entity"), fx.take());
            assertTrue(helper, "the mob", fx.entity == hatted);

            Recording written = new Recording();
            written.handle(bodied, GameplayCueEvent.EXECUTED, GameplayCueParameters.NONE);
            written.handle(hatted, GameplayCueEvent.EXECUTED, GameplayCueParameters.NONE);
            assertEq(
                    helper,
                    "⭐ a notify written for bodies plays on the body, and not on a hat",
                    List.of(body),
                    written.on);

            GameplayCueNotify instanced = new GameplayCueNotify() {
                @Override
                public Instance instantiate(ESObject target) {
                    return new Instance() {
                        @Override
                        public boolean handle(GameplayCueEvent event, GameplayCueParameters parameters) {
                            return false;
                        }

                        @Override
                        public void end() {}
                    };
                }
            };
            assertTrue(helper, "⭐ its loop is made for the body", instanced.instantiate(bodied) != null);
            assertTrue(helper, "and none for a mob with a hat on", instanced.instantiate(hatted) == null);
        } finally {
            FxPlaybacks.install(fxBefore);
            ESAssets.installServer(previous);
        }
        helper.succeed();
    }

    /**
     * A player who sees a vanilla mob over a connection that never opened the cue channel — a test's mock player — is
     * skipped, not thrown at: the cue was sent from inside the effect's application, or a tick's expiry, and the throw
     * went up through the server's tick (doc 93 §7). Here the throw would come out of the application below.
     */
    @GameTest(template = "empty", batch = WATCH_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aWatcherThatCannotTakeTheCueIsSkippedNotThrownAt(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        GameplayTag smoke = GameplayTag.of("gameplaycue.hcgt.watched_smoke");
        EffectDef smoking = GameplayEffects.register(EffectDef.builder("estest:hcgt_watched_smoke")
                .lasting(30f)
                .cue(EffectCue.of(GameplayTagContainer.of(smoke)))
                .build());
        ServerLevel level = helper.getLevel();
        Watcher watcher = Watcher.join(helper, 3.5, 2.5);
        helper.onEachTick(watcher::keepUp);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        level.getChunkSource().chunkMap.getPlayersWatching(pig).contains(watcher.player),
                        "the mock player watches the pig"))
                .thenExecute(() -> {
                    try {
                        assertTrue(
                                helper,
                                "⭐ the smoke went on, its cue sent past the one who cannot take it",
                                PlainBodyTarget.applyTo(pig, null, EffectSpec.of(smoking), 0));
                        assertTrue(helper, "on", PlainBodyEffects.hasTag(pig, smoke));
                        assertEq(
                                helper,
                                "⭐ and came off the same",
                                1,
                                PlainBodyEffects.of(pig).removeMatching(EffectQuery.ofDefinition(smoking.id()), null));
                        assertTrue(helper, "off", !PlainBodyEffects.hasTag(pig, smoke));
                    } finally {
                        watcher.leave(level);
                        PlainBodyTarget parked = PlainBodyEffects.of(pig);
                        if (parked != null) {
                            parked.removeMatching(EffectQuery.ofDefinition(smoking.id()), null);
                        }
                    }
                })
                .thenSucceed();
    }

    /** A player joined over a connection of its own that opened no channel of ours, kept up as its client would. */
    private static final class Watcher {
        final ServerPlayer player;
        private final EmbeddedChannel channel;

        private Watcher(ServerPlayer player, EmbeddedChannel channel) {
            this.player = player;
            this.channel = channel;
        }

        static Watcher join(GameTestHelper helper, double x, double z) {
            ServerLevel level = helper.getLevel();
            CommonListenerCookie cookie = CommonListenerCookie.createInitial(
                    new GameProfile(UUID.randomUUID(), "eshcgt" + (watchers++)), false);
            ServerPlayer player =
                    new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            EmbeddedChannel channel = new EmbeddedChannel(connection);
            level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
            player.setGameMode(GameType.CREATIVE);
            Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
            player.teleportTo(level, at.x, at.y, at.z, 0f, 0f);
            level.getChunkSource().move(player);
            return new Watcher(player, channel);
        }

        /** Each chunk batch acknowledged, as a client does — what being sent the pig waits on. */
        void keepUp() {
            if (player.isRemoved()) {
                return;
            }
            channel.flushOutbound();
            for (Object sent; (sent = channel.readOutbound()) != null; ) {
                if (sent instanceof ClientboundChunkBatchFinishedPacket) {
                    player.connection.handleChunkBatchReceived(new ServerboundChunkBatchReceivedPacket(64f));
                }
            }
            player.serverLevel().getChunkSource().move(player);
        }

        void leave(ServerLevel level) {
            if (!player.isRemoved()) {
                level.getServer().getPlayerList().remove(player);
            }
        }
    }

    private static int watchers;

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

        @Nullable
        Vec3 position;

        final Vector3f normal = new Vector3f();

        @Nullable
        Entity entity;

        @Nullable
        Level level;

        boolean attached;

        /** The object an FX was put on, for one put on a body. */
        @Nullable
        ESObject object;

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
            this.object = object;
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
            this.object = body;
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

        @Override
        public boolean copyPose(String emitter, @Nullable ESTarget body) {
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
