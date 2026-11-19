package com.lowdragmc.entitystudio.runtime.sequence;

import com.google.common.collect.MapMaker;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.BrainComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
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
 * A body the sequence has: while the sequence moves or animates it, it does not move itself and is not steered. Made
 * on the server for every slot with a transform or an animation track, when the playback begins; everything it took is
 * given back when the playback ends, however it ends.
 *
 * <ul>
 *   <li>a player's body takes no move and no look input ({@code ControllerComponent.clientIgnoreMoveInput}): told to
 *       its own client, which is where its input is read</li>
 *   <li>a body with a brain of ours has it paused ({@code BrainComponent.pauseLogic}) and whatever move it was on
 *       stopped</li>
 *   <li>a mob of Minecraft's own has its AI switched off</li>
 *   <li>a slot the playback {@linkplain SequencePlayback#protect protects} cannot be hurt</li>
 * </ul>
 *
 * <p>Counted by body, not by playback: two sequences that have the same body have it until both are over.
 *
 * <p>Nothing here may outlast the playback, and a playback can end without being told — the server stopped, the body's
 * chunk unloaded with it inside, its player gone. So what is taken is taken in ways that are not saved: a blow is
 * refused as it lands rather than by the saved invulnerable flag, and the one thing that is saved, a mob's AI switch,
 * is written beside a mark in the body's own data that puts it right when the body is next seen ({@link #onJoin}).
 *
 * @implNote Unreal's {@code FMovieSceneSequencePlaybackSettings} ({@code bDisableMovementInput},
 *     {@code bDisableLookAtInput}) for the player, and what Contextual Animation does to its actors for the length of
 *     a scene (movement mode off, collision between the pair ignored): the first half of that here.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
final class SequenceHold implements TrackRuntime {

    static final String REASON = "sequence";

    /** In a mob's own data while a sequence has its AI off: found again on a body that was saved that way. */
    static final String AI_OFF_MARK = "es:sequence_ai_off";

    /** What is held of one body, by however many playbacks. */
    private static final class Held {
        int holds;
        int protects;
        boolean aiOff;

        @Nullable
        BrainComponent brain;
    }

    /**
     * By identity, not {@code equals}: an entity equals any other of its network id, and a player who respawns is a new
     * body with the old one's id — which would be found here as protected by a playback that no longer has it.
     */
    private static final Map<Entity, Held> HELD = new MapMaker().weakKeys().makeMap();

    private final TrackContext context;
    private final boolean protect;

    @Nullable
    private Entity held;

    private boolean took;

    @Nullable
    private ControllerComponent controller;

    private SequenceHold(TrackContext context, boolean protect) {
        this.context = context;
        this.protect = protect;
    }

    /** Whether the sequence moves or animates the slot: only then is its body the sequence's for the while. */
    static boolean controls(SequenceBinding binding) {
        for (SequenceTrack track : binding.tracks()) {
            if (track instanceof TransformTrack || track instanceof AnimationTrack) {
                return true;
            }
        }
        return false;
    }

    /** What holds the slot's body on a server; null on a client, and for a slot the sequence does not move. */
    @Nullable
    static SequenceHold start(TrackContext context, boolean protect) {
        SequenceBinding binding = context.binding();
        if (context.isClient() || binding == null || !(controls(binding) || protect)) {
            return null;
        }
        return new SequenceHold(context, protect);
    }

    /** Whether a blow to {@code entity} is refused: some playback protects it. */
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
                // gone to another level (a player through a portal): its own there, and taken again if it comes back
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
            // a controller's locks are counted by the controller itself: one taken a playback, one given back
            ControllerComponent driving = ESEntityRuntime.drivingController(entity);
            if (driving != null) {
                driving.clientIgnoreMoveInput(true);
                driving.clientIgnoreLookInput(true);
                controller = driving;
            }
        }
    }

    private static void take(Entity entity, Held state) {
        BrainComponent thinking = ESEntityRuntime.find(entity, BrainComponent.class);
        if (thinking != null && thinking.isRunning() && !thinking.isPaused()) {
            thinking.pauseLogic(REASON);
            state.brain = thinking;
        }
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
        if (controller != null) {
            controller.clientIgnoreMoveInput(false);
            controller.clientIgnoreLookInput(false);
            controller = null;
        }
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
                if (state.brain != null) {
                    state.brain.resumeLogic(REASON);
                    state.brain = null;
                }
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

    /** A blow to a protected body does not land; what is meant to kill whatever stands in its way still does. */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (isProtected(event.getEntity()) && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            event.setCanceled(true);
        }
    }

    /**
     * A mob saved with its AI off by a sequence that never got to give it back (the server stopped, its chunk
     * unloaded under the playback) has it back when it is next loaded.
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
                // the very body a playback has now: joining again, not loaded again
                return;
            }
        }
        giveBackAi(entity);
    }

    /** Gone from the server, or to another level: their client has lost every playback it was told of. */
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

    /** Respawned, perhaps into another level — which is not said as a change of dimension. */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Sequences.forgetElsewhere(player);
        }
    }
}
