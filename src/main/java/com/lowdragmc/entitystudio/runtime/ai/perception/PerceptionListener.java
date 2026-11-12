package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A listener as the perception system keeps it</b> — Unreal's {@code FPerceptionListener}
 * ({@code AIPerceptionTypes.h:246-297}): its component, where its eyes were and which way they looked when the senses
 * last ran, its team, and which senses it has on.
 *
 * <p>The senses on are taken when it comes and each time it is told to refresh
 * ({@link AIPerceptionComponent#requestStimuliListenerUpdate}), as Unreal's are; a sense reads them from here, not from
 * the component. Its team is asked each time ({@link #team}).
 */
public final class PerceptionListener {

    private final AIPerceptionComponent component;
    private final int id;
    private Vec3 location = Vec3.ZERO;
    private Vec3 direction = new Vec3(0, 0, 1);
    private final Set<String> senses = new HashSet<>();

    PerceptionListener(AIPerceptionComponent component, int id) {
        this.component = component;
        this.id = id;
    }

    public AIPerceptionComponent component() {
        return component;
    }

    /** Its number in the level, for as long as it listens. */
    public int id() {
        return id;
    }

    /** The body it perceives from, or null when it has none in the world. */
    @Nullable
    public Entity body() {
        return component.hostEntity();
    }

    /** Its eyes, as the senses last ran. */
    public Vec3 location() {
        return location;
    }

    /** Which way it looked, a unit vector, as the senses last ran. */
    public Vec3 direction() {
        return direction;
    }

    /**
     * Its team, asked of its body each time. ⚠️ Not the one taken when it came, as Unreal's: a perception starts
     * listening as its tree is mounted, before the controller beside it can be found, and would be on no team for good;
     * a team changed afterwards reaches it either way ({@code AIControllerComponent.setTeam}).
     */
    public GameplayTag team() {
        return component.team();
    }

    /** Whether it has {@code sense} on. */
    public boolean hasSense(String sense) {
        return senses.contains(sense);
    }

    /** Its config of {@code sense}, cast — null when it has none of that kind. */
    @Nullable
    public <T extends AISenseConfig> T config(String sense, Class<T> type) {
        AISenseConfig config = component.senseConfig(sense);
        return type.isInstance(config) ? type.cast(config) : null;
    }

    /** Takes where its eyes are and which way they look — Unreal's {@code CacheLocation}. */
    void cacheLocation() {
        Entity body = body();
        if (body != null) {
            location = body.getEyePosition();
            direction = body.getViewVector(1f);
        }
    }

    /** Takes its senses on — Unreal's {@code UpdateListenerProperties}; its team is asked each time ({@link #team}). */
    void updateProperties() {
        senses.clear();
        senses.addAll(component.enabledSenses());
    }

    /** Whether it is still listening: running, with a body in its level. */
    boolean isValid(PerceptionSystem system) {
        Entity body = body();
        return component.isActive() && body != null && !body.isRemoved() && body.level() == system.level();
    }
}
