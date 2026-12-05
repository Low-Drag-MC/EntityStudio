package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * One thing an overlap found: an entity, as its own box or as one of its volumes, a block, or a rigid body.
 *
 * @param entity      the entity; null for a block or a rigid body
 * @param volume      its volume; null when the entity was found as its own box, or for a block or a rigid body
 * @param blockPos    the block; null otherwise
 * @param objectType  the object channel of what was found
 * @param blocking    whether the two sides agreed on {@code BLOCK} rather than {@code OVERLAP}
 * @param physicsBody the rigid body of the level's physics found — a crate; null otherwise
 * @implNote Unreal's {@code FOverlapResult}. From a script (doc 47) it is taken apart by one Break node; there is no
 * Make. Rigid bodies: doc 56 §19.
 */
@ScriptStruct
@ScriptClass(category = "es_collision", threadSafe = true)
public record OverlapResult(
        @ScriptProperty(name = "actor") @Nullable Entity entity,
        @Nullable ColliderComponent volume,
        @ScriptProperty @Nullable BlockPos blockPos,
        @ScriptProperty String objectType,
        @ScriptProperty boolean blocking,
        @ScriptProperty @Nullable PhysicsBody physicsBody) {

    /** Anything found but a rigid body. */
    public OverlapResult(
            @Nullable Entity entity,
            @Nullable ColliderComponent volume,
            @Nullable BlockPos blockPos,
            String objectType,
            boolean blocking) {
        this(entity, volume, blockPos, objectType, blocking, null);
    }

    /** Whether what was found is a rigid body of the level's physics — a crate. */
    @ScriptProperty
    public boolean isPhysicsBody() {
        return physicsBody != null;
    }

    /** Whether what was found is an entity's own box rather than one of its parts. */
    @ScriptProperty
    public boolean isBody() {
        return entity != null && volume == null;
    }

    /** Whether what was found is a block. */
    @ScriptProperty
    public boolean isBlock() {
        return blockPos != null;
    }

    /** The name of the object the volume is mounted on — {@code Head}, {@code Chest} — or empty for a body or a block. */
    @ScriptProperty(name = "part")
    public String partName() {
        ESObject owner = volume == null ? null : volume.owner();
        return owner == null ? "" : owner.name();
    }

    /**
     * The entities in a list of results, each once, in order — Unreal's {@code ...OverlapActors} answer,
     * where the list itself has a row per volume. A vanilla part is its owner here ({@link Body#ownerOf}).
     */
    public static List<Entity> entities(List<OverlapResult> results) {
        List<Entity> out = new ArrayList<>(results.size());
        for (OverlapResult each : results) {
            Entity owner = Body.ownerOf(each.entity());
            if (owner != null && !out.contains(owner)) {
                out.add(owner);
            }
        }
        return out;
    }
}
