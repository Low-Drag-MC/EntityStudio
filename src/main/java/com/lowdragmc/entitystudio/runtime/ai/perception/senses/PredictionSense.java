package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISense;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionListener;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Prediction</b> (doc 50 §6) — Unreal's {@code UAISense_Prediction} ({@code AISense_Prediction.cpp:12-38}): asked, it
 * tells the asker's perception where a body will be in so many seconds — where it is now plus its velocity times that,
 * nothing cleverer — at strength 1.
 *
 * <p>Where a body is, as for sight, is the middle of its box; its velocity, {@link #velocity}.
 */
public final class PredictionSense extends AISense {

    public static final String ID = "es:prediction";

    private final List<PredictionEvent> events = new ArrayList<>();

    @Override
    public String id() {
        return ID;
    }

    /** A request to answer at the next tick — Unreal's {@code RegisterEvent}. */
    public void registerEvent(PredictionEvent event) {
        if (event.requestor() == null || event.predictedActor() == null) {
            return;
        }
        events.add(event);
        requestImmediateUpdate();
    }

    @Override
    protected float update() {
        List<PredictionEvent> asked = new ArrayList<>(events);
        events.clear();
        for (PredictionEvent event : asked) {
            AIPerceptionComponent perception = AIPerceptionComponent.of(event.requestor());
            PerceptionListener listener = perception == null ? null : system.listener(perception);
            if (listener == null
                    || !listener.hasSense(ID)
                    || event.predictedActor().isRemoved()) {
                continue;
            }
            Vec3 predicted = SightSense.targetLocation(event.predictedActor())
                    .add(velocity(event.predictedActor()).scale(event.timeToPredict()));
            system.registerStimulus(
                    listener, event.predictedActor(), AIStimulus.sensed(this, 1f, predicted, listener.location(), ""));
        }
        return SUSPEND;
    }

    /**
     * How fast {@code body} is moving, blocks a second — Unreal's {@code GetVelocity}: its mover's where one drives it;
     * a player's, and a mount a player steers, from what the client last sent ({@code getKnownMovement}); any other
     * body's from how far it went last tick. ⚠️ Not a mob's {@code deltaMovement}: by the time perception runs that is next tick's, friction taken and
     * gravity added — a zombie standing still would be foreseen sinking a block and a half a second (P2 review M1).
     */
    public static Vec3 velocity(Entity body) {
        MovementComponent mover = ESEntityRuntime.drivingMover(body);
        if (mover != null) {
            return new Vec3(mover.state().velocity.x, mover.state().velocity.y, mover.state().velocity.z);
        }
        // a player, or what one rides and steers: moved between ticks by what its client sends, never in its own tick —
        // vanilla's getKnownMovement hands either the rider's (P2 re-review M1)
        if (body instanceof Player || body.getControllingPassenger() instanceof Player) {
            return body.getKnownMovement().scale(20.0);
        }
        return new Vec3(body.getX() - body.xo, body.getY() - body.yo, body.getZ() - body.zo).scale(20.0);
    }
}
