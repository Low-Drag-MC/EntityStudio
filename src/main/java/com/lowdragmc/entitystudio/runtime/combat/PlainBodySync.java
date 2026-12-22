package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.ActiveEffects;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyPayload.CueStep;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyPayload.Step;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Tells clients of the bodies with no ability system: the cues of the effects on them, and the tags they hold — what an
 * ability system replicates for its own body. The clients' half is {@link PlainBodyCopies}.
 *
 * <p>One of these listens to each body's effects: a lasting one for as long as {@link PlainBodyEffects} parks the body,
 * or one for a single hit. What it hears is put by and sent once, at the end of the level's tick, to the players
 * tracking the body and to the body's own when it is a player; a body nothing happened to costs nothing. A player who
 * comes to see it later is told what is on it then ({@link #snapshot}).
 *
 * <p>A step sent twice does no harm: a player told of everything on the body as they come to see it is sent that tick's
 * steps too, and their copy knows each held cue by its id.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class PlainBodySync implements ActiveEffects.Listener {

    /** One cue row of a lasting effect that is awake. */
    private static final class Held {
        final int id;
        final int effect;
        final EffectCue cue;
        /** The spec {@link #parameters} were made from: a stack that lands brings the effect a new one. */
        EffectSpec from;

        GameplayCueParameters parameters;

        Held(int id, int effect, EffectCue cue, EffectSpec from, GameplayCueParameters parameters) {
            this.id = id;
            this.effect = effect;
            this.cue = cue;
            this.from = from;
            this.parameters = parameters;
        }
    }

    /** A {@link CueStep} not written yet: nobody may be there to read it. */
    private record Pending(Step step, int id, GameplayTagContainer tags, @Nullable GameplayCueParameters parameters) {

        CueStep write(Level level) {
            return new CueStep(step, id, tags, parameters == null ? new CompoundTag() : parameters.write(level));
        }
    }

    /** What happened to one body since its players were last told. */
    private static final class Outbox {
        final List<Pending> steps = new ArrayList<>(2);

        boolean tagsMoved;
        /** Whose tags to look at when they moved: null for a body let go of, which holds none. */
        @Nullable
        PlainBodySync tagsOf;
        /** What the players were told by a holder let go of since; null when {@link #tagsOf} is who told them. */
        @Nullable
        GameplayTagContainer known;
        /**
         * Whether a latecomer was told in the meantime what the others are not yet: a tag back where it was would be no
         * news to the others, and is to them.
         */
        boolean toldEarly;
    }

    /** What is waiting for the end of the tick. The server thread's; {@link #unload} is what lets a level go. */
    private static final Map<Entity, Outbox> WAITING = new IdentityHashMap<>();

    private static int nextId = 1;

    private final Entity body;
    /** Who keeps its effects and its tags; null for a body hit once, by an instant effect. */
    @Nullable
    private final PlainBodyTarget keeper;

    private final List<Held> held = new ArrayList<>(0);
    private GameplayTagContainer told = GameplayTagContainer.EMPTY;
    /** Let go of: whatever still reaches it is about a body another may keep by now. */
    private boolean released;

    PlainBodySync(Entity body, @Nullable PlainBodyTarget keeper) {
        this.body = body;
        this.keeper = keeper;
    }

    /**
     * A stack that landed brought the effect a spec of its own; its cues come off with what that says, as an ability
     * system's do.
     */
    @Override
    public void applied(EffectSpec landed, int handle) {
        ActiveEffect effect = held.isEmpty() ? null : keeper.effect(handle);
        if (effect == null) {
            return;
        }
        EffectSpec spec = effect.spec();
        for (Held on : held) {
            if (on.effect == handle && on.from != spec) {
                on.from = spec;
                on.parameters = told(
                        on.cue,
                        spec,
                        ActiveEffects.modifiedBy(effect),
                        GameplayCueParameters.replicatedSourceTags(spec),
                        null);
                put(new Pending(Step.RESTATED, on.id, GameplayTagContainer.EMPTY, on.parameters));
            }
        }
    }

    @Override
    public void gameplayCue(
            EffectSpec spec, int handle, GameplayCueEvent event, Map<String, Float> modified, boolean sent) {
        if (released) {
            return;
        }
        switch (event) {
            case EXECUTED -> {
                GameplayTagContainer source = spec.aggregatedSourceTags().frozenCopy();
                GameplayTagContainer target = spec.capturedTargetTags().frozenCopy();
                for (EffectCue cue : spec.def().cues()) {
                    if (!cue.isEmpty()) {
                        put(new Pending(Step.EXECUTED, 0, cue.tags(), told(cue, spec, modified, source, target)));
                    }
                }
            }
            // While Active always follows, and the step says both
            case ON_ACTIVE -> {
                if (sent) {
                    again(spec, handle, modified);
                } else {
                    goesOn(spec, handle, modified);
                }
            }
            case WHILE_ACTIVE -> {}
            case REMOVED -> comesOff(handle);
        }
    }

    private static GameplayCueParameters told(
            EffectCue cue,
            EffectSpec spec,
            Map<String, Float> modified,
            GameplayTagContainer source,
            @Nullable GameplayTagContainer target) {
        return GameplayCueParameters.of(cue, spec.level(), spec.context(), modified, source, target);
    }

    private void again(EffectSpec landed, int handle, Map<String, Float> modified) {
        GameplayTagContainer source = landed.aggregatedSourceTags().frozenCopy();
        GameplayTagContainer target = landed.capturedTargetTags().frozenCopy();
        for (Held on : held) {
            if (on.effect == handle) {
                put(new Pending(
                        Step.AGAIN, on.id, GameplayTagContainer.EMPTY, told(on.cue, landed, modified, source, target)));
            }
        }
    }

    private void goesOn(EffectSpec spec, int handle, Map<String, Float> modified) {
        GameplayTagContainer source = GameplayCueParameters.replicatedSourceTags(spec);
        for (EffectCue cue : spec.def().cues()) {
            if (cue.isEmpty()) {
                continue;
            }
            Held on = new Held(nextId++, handle, cue, spec, told(cue, spec, modified, source, null));
            held.add(on);
            put(new Pending(Step.WENT_ON, on.id, cue.tags(), on.parameters));
        }
    }

    private void comesOff(int handle) {
        for (Iterator<Held> it = held.iterator(); it.hasNext(); ) {
            Held on = it.next();
            if (on.effect == handle) {
                it.remove();
                put(new Pending(Step.CAME_OFF, on.id, GameplayTagContainer.EMPTY, null));
            }
        }
    }

    void tagsMoved() {
        if (released) {
            return;
        }
        Outbox outbox = outbox();
        outbox.tagsOf = this;
        outbox.tagsMoved = true;
    }

    /** The body is let go of: whatever is still on it here comes off its players' copies. */
    void release() {
        released = true;
        for (Held on : held) {
            put(new Pending(Step.CAME_OFF, on.id, GameplayTagContainer.EMPTY, null));
        }
        held.clear();
        Outbox outbox = told.isEmpty() ? WAITING.get(body) : outbox();
        if (outbox == null) {
            return;
        }
        if (!told.isEmpty()) {
            outbox.tagsMoved = true;
            if (outbox.known == null) {
                outbox.known = told;
            }
            told = GameplayTagContainer.EMPTY;
        }
        if (outbox.tagsOf == this) {
            outbox.tagsOf = null;
        }
    }

    private Outbox outbox() {
        return WAITING.computeIfAbsent(body, key -> new Outbox());
    }

    private void put(Pending step) {
        outbox().steps.add(step);
    }

    static void flush(Level level) {
        if (WAITING.isEmpty() || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        List<Entity> here = new ArrayList<>(WAITING.size());
        for (Entity body : WAITING.keySet()) {
            // one gone from the world is gone from its players' too, and its id may be another's by now
            if (body.level() == level || body.isRemoved()) {
                here.add(body);
            }
        }
        for (Entity body : here) {
            List<ServerPlayer> watching = body.isRemoved() ? List.of() : ESStateSync.recipients(serverLevel, body);
            PlainBodyPayload payload = take(body, !watching.isEmpty());
            if (payload != null) {
                PlainBodyPayload.Packet packet = payload.write();
                for (ServerPlayer watcher : watching) {
                    ESPackets.sendTo(watcher, packet);
                }
            }
        }
    }

    /** What is waiting to be told of {@code body}, no longer waiting; null when there is nothing its players lack. */
    @Nullable
    public static PlainBodyPayload take(Entity body) {
        return take(body, true);
    }

    /** @param watched whether anybody is there to be told: otherwise nothing is written */
    @Nullable
    private static PlainBodyPayload take(Entity body, boolean watched) {
        Outbox outbox = WAITING.remove(body);
        if (outbox == null) {
            return null;
        }
        GameplayTagContainer tags = null;
        if (outbox.tagsMoved) {
            PlainBodySync holder = outbox.tagsOf;
            GameplayTagContainer now = holder == null ? GameplayTagContainer.EMPTY : holder.tags();
            GameplayTagContainer known =
                    outbox.known != null ? outbox.known : holder == null ? GameplayTagContainer.EMPTY : holder.told;
            if (outbox.toldEarly || !now.equals(known)) {
                tags = now;
            }
            if (holder != null) {
                holder.told = now;
            }
        }
        if (!watched || (tags == null && outbox.steps.isEmpty())) {
            return null;
        }
        List<CueStep> steps = new ArrayList<>(outbox.steps.size());
        for (Pending step : outbox.steps) {
            steps.add(step.write(body.level()));
        }
        return new PlainBodyPayload(body.getId(), tags, steps);
    }

    /** Everything on {@code body} now, for a player who has just come to see it; null when there is nothing. */
    @Nullable
    public static PlainBodyPayload snapshot(@Nullable Entity body) {
        Outbox outbox = WAITING.get(body);
        if (outbox != null && outbox.tagsMoved) {
            outbox.toldEarly = true;
        }
        PlainBodyTarget parked = PlainBodyEffects.of(body);
        return parked == null ? null : parked.sync().snapshot();
    }

    /** What it holds, its cues' own left out: a client counts those from the cues. */
    private GameplayTagContainer tags() {
        return keeper == null ? GameplayTagContainer.EMPTY : keeper.tagsBesideCues();
    }

    @Nullable
    private PlainBodyPayload snapshot() {
        GameplayTagContainer now = tags();
        if (now.isEmpty() && held.isEmpty()) {
            return null;
        }
        List<CueStep> steps = new ArrayList<>(held.size());
        for (Held on : held) {
            steps.add(new Pending(Step.IS_ON, on.id, on.cue.tags(), on.parameters).write(body.level()));
        }
        return new PlainBodyPayload(body.getId(), now, steps);
    }

    /** A client's level unloads on the client's thread, which has no business here. */
    static void unload(Level level) {
        if (level.isClientSide()) {
            return;
        }
        WAITING.keySet().removeIf(body -> body.level() == level);
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToClient(
                        PlainBodyPayload.Packet.TYPE,
                        PlainBodyPayload.Packet.STREAM_CODEC,
                        (packet, context) ->
                                PlainBodyCopies.receive(packet, context.player().level()));
    }

    /** After the body's own spawn packets, as {@link ESStateSync#onStartTracking} relies on. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        tell(event.getEntity(), event.getTarget());
    }

    /** A player does not track themselves, and their client makes them anew in the level they arrive in. */
    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        tell(event.getEntity(), event.getEntity());
    }

    private static void tell(Entity watcher, Entity body) {
        PlainBodyPayload payload = watcher instanceof ServerPlayer ? snapshot(body) : null;
        if (payload != null) {
            ESPackets.sendTo((ServerPlayer) watcher, payload.write());
        }
    }
}
