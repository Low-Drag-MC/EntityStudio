package com.lowdragmc.entitystudio.runtime.sequence;

import com.google.common.collect.MapMaker;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.Destroyable;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.BrainComponent;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Holds a body for the sequence: while the sequence moves or animates it, it does not move itself and is not steered.
 * Made on the server for every slot with a transform or animation track when the playback begins; everything taken is
 * given back when the playback ends, however it ends.
 *
 * <ul>
 *   <li>a player's body the sequence puts somewhere ({@link #places}) ignores move and look input
 *       ({@code ControllerComponent.clientIgnoreMoveInput}), told to its own client, where its input is read</li>
 *   <li>a body with one of our brains has it paused ({@code BrainComponent.pauseLogic}) and its current move
 *       stopped</li>
 *   <li>a vanilla mob has its AI switched off</li>
 *   <li>a slot the playback {@linkplain SequencePlayback#protect protects} cannot be hurt</li>
 * </ul>
 *
 * <p>Counted by body, not by playback: two sequences holding the same body hold it until both are over.
 *
 * <p>Nothing here may outlast the playback, and a playback can end unannounced (server stopped, the body's chunk
 * unloaded, its player gone). So what is taken stays out of saved state: a blow is refused as it lands rather than
 * through the saved invulnerable flag, and the one saved change, a mob's AI switch, is written beside a mark in the
 * body's own data that undoes it when the body is next loaded ({@link #onJoin}).
 *
 * @implNote Unreal's {@code FMovieSceneSequencePlaybackSettings} ({@code bDisableMovementInput},
 *     {@code bDisableLookAtInput}) for the player, and what Contextual Animation does to its actors for a scene
 *     (movement mode off, collision between the pair ignored), of which only the first is done here.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
final class SequenceHold implements TrackRuntime {

    static final String REASON = "sequence";

    /** In a mob's persistent data while a sequence has its AI off, so a body saved that way is put right on load. */
    static final String AI_OFF_MARK = "es:sequence_ai_off";

    /** One body's holds, across however many playbacks. */
    private static final class Held {
        int holds;
        int protects;
        boolean aiOff;

        @Nullable
        BrainComponent brain;
    }

    /**
     * By identity, not {@code equals}: an entity equals any other with its network id, and a respawned player is a new
     * body with the old id, which would be found here as protected by a playback that no longer has it.
     */
    private static final Map<Entity, Held> HELD = new MapMaker().weakKeys().makeMap();

    private final TrackContext context;
    private final boolean protect;

    @Nullable
    private Entity held;

    private boolean took;

    @Nullable
    private ControllerComponent controller;

    private Subscription rebuilt = Subscription.NONE;

    private SequenceHold(TrackContext context, boolean protect) {
        this.context = context;
        this.protect = protect;
    }

    /** Only a slot the sequence moves or animates has its body held. */
    static boolean controls(SequenceBinding binding) {
        for (SequenceTrack track : binding.tracks()) {
            if (track instanceof AnimationTrack) {
                return true;
            }
        }
        return places(binding);
    }

    /**
     * Whether the sequence puts the body somewhere ({@code TransformTrack}, a followed {@code AttachTrack}): then a
     * player's walk and view are held too. An animation alone does not hold them — on a player's body it is played as
     * that player's client predicts it ({@code AnimationTrack}), as an ability's montage is, and what it locks meanwhile
     * is the animation's own lock windows; a look held from the server under it leaves the travel unrun.
     */
    static boolean places(SequenceBinding binding) {
        for (SequenceTrack track : binding.tracks()) {
            if (track instanceof TransformTrack
                    || track instanceof AttachTrack attach && !attach.sections().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Null on a client, and for a slot the sequence neither moves, animates nor protects. */
    @Nullable
    static SequenceHold start(TrackContext context, boolean protect) {
        SequenceBinding binding = context.binding();
        if (context.isClient() || binding == null || !(controls(binding) || protect)) {
            return null;
        }
        return new SequenceHold(context, protect);
    }

    static boolean isProtected(Entity entity) {
        synchronized (HELD) {
            Held state = HELD.get(entity);
            return state != null && state.protects > 0;
        }
    }

    @Override
    public void evaluate(float time, float previous, boolean played) {
        if (held != null) {
            if (held.level() != context.player().level()) {
                // gone to another level (a player through a portal): released, and taken again if it comes back
                finish();
            }
            return;
        }
        SequenceTarget target = context.target();
        Entity entity = target == null ? null : target.entity();
        if (entity == null) {
            return;
        }
        held = entity;
        SequenceBinding binding = context.binding();
        took = binding != null && controls(binding);
        synchronized (HELD) {
            Held state = HELD.computeIfAbsent(entity, key -> new Held());
            if (took && state.holds++ == 0) {
                take(entity, state);
            }
            if (protect) {
                state.protects++;
            }
        }
        if (took) {
            lockInput(entity);
            // a prefab saved meanwhile has a brain and a controller of its own, told of before they begin
            rebuilt = Body.of(entity).onMountBuilt(built -> takeNewParts(entity));
        }
    }

    private void takeNewParts(Entity entity) {
        synchronized (HELD) {
            Held state = HELD.get(entity);
            if (state != null) {
                pauseBrain(entity, state);
            }
        }
        lockInput(entity);
    }

    /** The controller counts its own locks, one per playback, so this is outside the per-body count. */
    private void lockInput(Entity entity) {
        ControllerComponent driving = ESEntityRuntime.drivingController(entity);
        if (driving == controller || !places(context.binding())) {
            return;
        }
        releaseInput();
        if (driving != null) {
            driving.clientIgnoreMoveInput(true);
            driving.clientIgnoreLookInput(true);
            controller = driving;
        }
    }

    private void releaseInput() {
        if (controller != null && !controller.isDestroyed()) {
            controller.clientIgnoreMoveInput(false);
            controller.clientIgnoreLookInput(false);
        }
        controller = null;
    }

    private static void pauseBrain(Entity entity, Held state) {
        if (state.brain != null && !isGone(state.brain)) {
            return;
        }
        state.brain = null;
        BrainComponent thinking = ESEntityRuntime.find(entity, BrainComponent.class);
        // one that has not started yet too: its body's first tick would start it
        if (thinking != null && !thinking.isPaused()) {
            thinking.pauseLogic(REASON);
            state.brain = thinking;
        }
    }

    private static boolean isGone(BrainComponent brain) {
        return brain instanceof Destroyable component && component.isDestroyed();
    }

    private static void take(Entity entity, Held state) {
        pauseBrain(entity, state);
        AIControllerComponent ai = ESEntityRuntime.find(entity, AIControllerComponent.class);
        if (ai != null) {
            ai.stopMovement();
        }
        if (entity instanceof Mob mob && !mob.isNoAi()) {
            mob.getPersistentData().putBoolean(AI_OFF_MARK, true);
            mob.setNoAi(true);
            state.aiOff = true;
        }
    }

    @Override
    public void finish() {
        Entity entity = held;
        held = null;
        rebuilt.close();
        rebuilt = Subscription.NONE;
        releaseInput();
        if (entity == null) {
            return;
        }
        synchronized (HELD) {
            Held state = HELD.get(entity);
            if (state == null) {
                return;
            }
            if (protect) {
                state.protects--;
            }
            if (took && --state.holds == 0) {
                if (state.brain != null && !isGone(state.brain)) {
                    state.brain.resumeLogic(REASON);
                }
                state.brain = null;
                if (state.aiOff) {
                    state.aiOff = false;
                    giveBackAi(entity);
                }
            }
            if (state.holds <= 0 && state.protects <= 0) {
                HELD.remove(entity);
            }
        }
    }

    private static void giveBackAi(Entity entity) {
        entity.getPersistentData().remove(AI_OFF_MARK);
        if (entity instanceof Mob mob) {
            mob.setNoAi(false);
        }
    }

    /** Damage that bypasses invulnerability (a kill) still lands on a protected body. */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (isProtected(event.getEntity()) && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            event.setCanceled(true);
        }
    }

    /**
     * A mob saved with its AI off by a sequence that never gave it back (server stopped, chunk unloaded under the
     * playback) gets it back when next loaded.
     */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (event.getLevel().isClientSide() || !entity.getPersistentData().contains(AI_OFF_MARK)) {
            return;
        }
        synchronized (HELD) {
            Held state = HELD.get(entity);
            if (state != null && state.aiOff) {
                // the body a playback holds right now, rejoining rather than loaded from disk
                return;
            }
        }
        giveBackAi(entity);
    }

    /** Logged out or changed level: the client has lost every playback it was told of. */
    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Sequences.forget(player);
        }
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Sequences.forget(player);
        }
    }

    /** Respawned, perhaps into another level, which does not fire a change of dimension. */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Sequences.forgetElsewhere(player);
        }
    }
}
