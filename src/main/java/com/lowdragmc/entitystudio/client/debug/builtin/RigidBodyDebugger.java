package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import java.util.List;
import java.util.Locale;
import org.joml.Vector3f;

/**
 * <b>A rigid body's section</b> (doc 56 §21.7): whether it has a body and which — this client's own or MineBox3D's copy of
 * the server's — simulating or following, asleep, what it weighs, how fast, how many shapes, and whether the entity goes
 * where it goes. This machine's copy, as every section here.
 */
public final class RigidBodyDebugger implements ComponentDebugger<RigidBodyComponent> {

    public static final RigidBodyDebugger INSTANCE = new RigidBodyDebugger();

    private RigidBodyDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.rigid_body";
    }

    @Override
    public void describe(DebugContext<RigidBodyComponent> context, List<DebugLine> into) {
        RigidBodyComponent component = context.local();
        if (component == null) {
            return;
        }
        Body body = component.currentBody();
        if (body == null || !body.isValid()) {
            into.add(
                    new DebugLine("  no body — no collider under it has physics on, or it is not in a level yet", BAD));
            return;
        }
        boolean copy = SyncedBodies.isReplica(body);
        boolean simulating = copy ? SyncedBodies.isDynamicOnServer(body) : body.type() == BodyType.DYNAMIC;
        into.add(new DebugLine("Body", HEADING));
        into.add(new DebugLine(
                "  "
                        + (copy
                                ? "MineBox3D's copy of the server's"
                                : component.isRoot() && !copy && LevelBodies.synced(body)
                                        ? "the server's, synced to clients"
                                        : "this side's own, not synced"),
                WHITE));
        into.add(new DebugLine(
                "  "
                        + (simulating
                                ? copy
                                        ? "simulating on the server"
                                        : body.isAwake() ? "simulating" : "simulating, asleep"
                                : "following its object"),
                WHITE));
        Vector3f velocity =
                copy ? SyncedBodies.serverVelocity(body, new Vector3f()) : body.linearVelocity(new Vector3f());
        into.add(new DebugLine(
                String.format(
                        Locale.ROOT,
                        "  %.1f kg, moving %.2f blocks/s, %d shape(s)",
                        component.getMass(),
                        velocity.length(),
                        body.shapes().size()),
                WHITE));
        into.add(new DebugLine(
                "  "
                        + (component.movesEntityNow()
                                ? "the entity goes where it goes"
                                : component.isRoot()
                                        ? "the root's, not moving the entity now"
                                        : "on a child object: the entity stays"),
                DIM));
    }
}
