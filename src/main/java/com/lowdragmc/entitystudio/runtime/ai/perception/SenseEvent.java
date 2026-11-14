package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Something reported to a sense written as a graph: one shape for every such sense — who, about whom, where, how
 * strongly, and a tag to tell kinds apart — read in its {@code On Update}.
 *
 * @param sense      the sense it is for, by id — a sense asset's reference
 * @param instigator who it is about, or who made it
 * @param target     whom it is for, where it is for one body; none for everybody the sense decides
 * @param location   where
 * @param strength   how strongly
 * @param tag        what kind, for the sense to tell apart
 * @implNote Unreal's {@code UAISenseEvent}, which a game subclasses for what its sense needs to know and hands to
 *           {@code ReportPerceptionEvent}; there the subclass is the game's own type, here one shape serves every sense.
 */
@ScriptStruct
@ScriptClass(category = "es_ai/es_perception")
public record SenseEvent(
        @ScriptProperty String sense,
        @ScriptProperty @Nullable Entity instigator,
        @ScriptProperty @Nullable Entity target,
        Vec3 location,
        @ScriptProperty float strength,
        @ScriptProperty String tag) {

    public SenseEvent {
        sense = sense == null ? "" : sense;
        location = location == null ? Vec3.ZERO : location;
        tag = tag == null ? "" : tag;
    }

    /** Where it happened. */
    @ScriptProperty(name = "location")
    public Vector3f locationVector() {
        return new Vector3f((float) location.x, (float) location.y, (float) location.z);
    }
}
