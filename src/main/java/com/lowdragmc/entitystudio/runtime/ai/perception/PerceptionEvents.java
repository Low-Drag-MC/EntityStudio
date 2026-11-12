package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageEvent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.NoiseEvent;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.GameEventTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.VanillaGameEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * <b>Where the game tells perception what happened</b> (doc 50 §6): a server level ticking; a body coming into a level
 * and leaving it — a source of sight, as Unreal's pawns; a vanilla game event, as a noise; a body hurt, to its own
 * damage sense; the server going away. A level unloading takes its perception with it in
 * {@code ESEntityTicker.onLevelUnload}, with everything else per level.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class PerceptionEvents {

    private PerceptionEvents() {}

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        PerceptionSystem system = PerceptionSystem.existing(event.getLevel());
        if (system != null) {
            system.tick();
        }
    }

    /**
     * A body added to a level. ⚠️ Last of every handler: another mod's may still cancel the add, and a body that never
     * came in must not be paired (perception review M1).
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        PerceptionSystem system = PerceptionSystem.existing(event.getLevel());
        if (system != null) {
            system.onNewPawn(event.getEntity());
        }
    }

    /**
     * A body the level stopped tracking. ⚠️ Forgotten only when it is removed: alive, it was untracked — its chunk
     * stopped ticking, or it walked into one not loaded — and it is tracked again later with no event of its own, so
     * sight finds it again round its listeners as before (perception review L5).
     */
    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        PerceptionSystem system = PerceptionSystem.existing(event.getLevel());
        if (system != null && event.getEntity().isRemoved()) {
            system.forgetSource(event.getEntity());
        }
    }

    /**
     * <b>A vanilla game event, heard as a noise</b> (doc 50 §6.3 ①, {@code perception.hearGameEvents}): one of
     * vanilla's vibrations ({@code #vibrations}) with a body behind it, as loud as 1, carrying as far as the event does —
     * its notification radius, 16 for nearly all — by the rules a vibration listener applies
     * ({@code VibrationSystem.User.isValidVibration}): not a spectator's, not one a sneaking body's careful step keeps
     * quiet ({@code #ignore_vibrations_sneaking}), not a body that dampens vibrations, not on wool; and muffled by wool
     * in between ({@link HearingSense#muffled}); and not by the body that made it ({@link NoiseEvent#vibration}). Its tag
     * is the event's id.
     */
    @SubscribeEvent
    public static void onGameEvent(VanillaGameEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !ESServerConfig.perceptionHearsGameEvents()) {
            return;
        }
        PerceptionSystem system = PerceptionSystem.existing(level);
        HearingSense hearing = system == null ? null : system.existingSense(HearingSense.ID, HearingSense.class);
        if (hearing == null || !hearing.hasListeners()) {
            return;
        }
        Entity source = event.getCause();
        Holder<GameEvent> kind = event.getVanillaEvent();
        if (source == null
                || !kind.is(GameEventTags.VIBRATIONS)
                || source.isSpectator()
                || source.isSteppingCarefully() && kind.is(GameEventTags.IGNORE_VIBRATIONS_SNEAKING)
                || source.dampensVibrations()) {
            return;
        }
        BlockState affected = event.getContext().affectedState();
        if (affected != null && affected.is(BlockTags.DAMPENS_VIBRATIONS)) {
            return;
        }
        String tag = kind.unwrapKey().map(key -> key.location().toString()).orElse("");
        hearing.registerEvent(new NoiseEvent(
                event.getEventPosition(), 1f, source, kind.value().notificationRadius(), tag, true));
    }

    /**
     * <b>A body hurt, perceived by itself</b> (doc 50 §6.3 ②, {@code perception.reportDamage}): what got through
     * ({@code LivingDamageEvent.Post}, nothing for a hurt that came to nothing — Unreal's {@code ActualDamage != 0}),
     * from where it came — the projectile or the attacker — to where it landed, its attacker the source; a hurt
     * nobody did is not perceived, as Unreal's.
     */
    @SubscribeEvent
    public static void onDamaged(LivingDamageEvent.Post event) {
        LivingEntity victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel level)
                || !ESServerConfig.perceptionReportsDamage()
                || event.getNewDamage() == 0f) {
            return;
        }
        PerceptionSystem system = PerceptionSystem.existing(level);
        DamageSense damage = system == null ? null : system.existingSense(DamageSense.ID, DamageSense.class);
        if (damage == null || AIPerceptionComponent.of(victim) == null) {
            return;
        }
        DamageSource source = event.getSource();
        DamageEvents.Info info = DamageEvents.Info.of(victim, source, event.getNewDamage());
        Entity attacker = info.attacker();
        if (attacker == null) {
            return;
        }
        Vec3 from = source.getSourcePosition() != null ? source.getSourcePosition() : attacker.position();
        Vec3 landed = info.hit() != null ? info.hit().impactPoint() : null;
        damage.registerEvent(new DamageEvent(victim, attacker, info.amount(), from, landed, info.damageType()));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PerceptionSystem.unloadAll();
    }
}
