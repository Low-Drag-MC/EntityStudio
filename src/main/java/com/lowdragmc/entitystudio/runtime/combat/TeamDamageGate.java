package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * <b>Damage between teammates refused, wherever it came from</b> — Lyra's damage execution asking
 * {@code ULyraTeamSubsystem::CanCauseDamage} ({@link Teams#canCauseDamage}), at the moment every blow that goes through
 * Minecraft's {@code hurt} passes: a sword of ours, a radial blast, a gameplay effect's bite, a vanilla mob's swing, its
 * arrow (doc 52 §4.19.20). A health written straight, or a body that is no living entity, does not come here.
 *
 * <p>First of the incoming listeners, so that a body's own On Damage Incoming never hears a blow its side refused —
 * refused as Unreal's {@code ShouldTakeDamage} refuses one, before anything reacts to it.
 *
 * <p>What gets through anyway:
 * <ul>
 *   <li>a blow that said it hurts allies — a damage node's Hit Allies ({@link EsDamageSource#hitsAllies()});</li>
 *   <li>the damage of an attack's hit when the attack was told to strike allies — its Hit Allies
 *       ({@link AttackInfo#hitsAllies()}), which the effects it applied keep with the hit;</li>
 *   <li>everything on a team that lets its members hurt each other ({@link Teams#setFriendlyFire}).</li>
 * </ul>
 *
 * <p>⚠️ Asked of whoever the damage is <b>blamed on</b> ({@code DamageSource.getEntity()}), not of who swung: an attack's
 * sweep leaves out the swinger's teammates ({@link AttackExclusion}), and a blade wave on no team, its hits blamed on
 * the boss that cast it, would otherwise hurt her summons. The sweep's leaving out is what saves the hit reactions; this
 * is what decides.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class TeamDamageGate {

    private TeamDamageGate() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!refuses(event.getSource(), event.getEntity())) {
            return;
        }
        event.setCanceled(true);
    }

    /** Whether {@code victim}'s side keeps {@code source} off it — see the class. */
    public static boolean refuses(DamageSource source, Entity victim) {
        if (source instanceof EsDamageSource ours
                && (ours.hitsAllies() || ours.attack() != null && ours.attack().hitsAllies())) {
            return false;
        }
        return !Teams.canCauseDamage(source.getEntity(), victim);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        Teams.resetFriendlyFire();
    }
}
