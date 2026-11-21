package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchyController;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigClock;
import com.lowdragmc.entitystudio.core.rigvm.RigVmDebug;
import com.lowdragmc.entitystudio.core.rigvm.RigVmHost;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What a rig's logic is handed when it runs: the hierarchy, the variables, time, where the rig stands in the world
 * and what it may ask of it, somewhere to draw and somewhere to complain.
 *
 * <p>One per rig instance, filled in by the rig before each event.
 *
 * @implNote Unreal's {@code FControlRigExecuteContext} with the {@code FRigUnitContext} in it.
 */
public final class RigContext implements RigVmHost, RigClock {

    /** How bad a {@link #report} is. */
    public enum Severity {
        INFO,
        WARNING,
        ERROR
    }

    /**
     * One thing a rig said while it ran.
     *
     * @param instruction the instruction of the rig's program it was said from, or -1 when that is not known: a rig
     *                    whose logic is Java has none, and a graph's is only known while the rig is being watched
     *                    or when it is the instruction the run broke at
     */
    public record Message(Severity severity, String event, String text, int instruction) {

        public Message(Severity severity, String event, String text) {
            this(severity, event, text, -1);
        }
    }

    /** Set by a graph's logic for as long as a watched run of it lasts; see {@link #report}. */
    @Nullable
    RigVmDebug watching;

    private static final int MAX_MESSAGES = 64;

    private final ControlRig rig;
    String event = "";
    float deltaTime;
    float absoluteTime;
    float framesPerSecond = 60f;
    boolean interacting;
    boolean interactionJustBegan;
    private RigWorld world = RigWorld.NONE;
    private final Trs toWorld = new Trs();
    private final Trs toRig = new Trs();
    private final RigDrawInterface draw = new RigDrawInterface();
    private final List<Message> messages = new ArrayList<>();
    private final Trs scratch = new Trs();

    RigContext(ControlRig rig) {
        this.rig = rig;
    }

    public ControlRig rig() {
        return rig;
    }

    public RigHierarchy hierarchy() {
        return rig.hierarchy();
    }

    public RigVariables variables() {
        return rig.variables();
    }

    /** The same variables, as a compiled graph's instructions reach them. */
    @Override
    public RigVmHost.Variables variableStore() {
        return rig.variables();
    }

    /** The event being run: one of {@link RigEvents}, or a name of the rig's own. */
    public String event() {
        return event;
    }

    public boolean isConstruction() {
        return RigEvents.CONSTRUCTION.equals(event) || RigEvents.POST_CONSTRUCTION.equals(event);
    }

    /**
     * The hierarchy's controller, for a construction to add and reparent elements with.
     *
     * @throws IllegalStateException outside a construction, where the elements may not change
     */
    public RigHierarchyController controller() {
        if (!isConstruction()) {
            throw new IllegalStateException("a rig's elements can only be changed while it is constructing");
        }
        return rig.hierarchy().controller();
    }

    /** Seconds since the last evaluation. Zero while paused, and for an evaluation that is not a step in time. */
    public float deltaTime() {
        return deltaTime;
    }

    /** Seconds this rig has been running: the sum of every {@link #deltaTime} since it was initialised. */
    public float absoluteTime() {
        return absoluteTime;
    }

    public float framesPerSecond() {
        return framesPerSecond;
    }

    /** Whether a control is being dragged. */
    public boolean isInteracting() {
        return interacting;
    }

    /** What the rig may ask of the world, in world space. */
    public RigWorld world() {
        return world;
    }

    public void setWorld(RigWorld world) {
        this.world = world == null ? RigWorld.NONE : world;
    }

    /** Where the rig's own space sits in the world. The host sets it before each evaluation. */
    public Trs toWorldTransform() {
        return toWorld;
    }

    public void setToWorldTransform(Trs rigToWorld) {
        toWorld.set(rigToWorld);
        toRig.invert(toWorld);
    }

    /** A transform in rig space, in world space. {@code dest} may be {@code rigSpace}. */
    public Trs toWorld(Trs rigSpace, Trs dest) {
        return dest.mul(toWorld, rigSpace);
    }

    /** A transform in world space, in rig space. {@code dest} may be {@code worldSpace}. */
    public Trs toRig(Trs worldSpace, Trs dest) {
        return dest.relativeTo(worldSpace, toWorld);
    }

    /** A position in rig space, in world space, in place. */
    public Vector3f toWorldPosition(Vector3f position) {
        return toWorld.transformPosition(position);
    }

    public Vector3f toRigPosition(Vector3f position) {
        return toWorld.inverseTransformPosition(position);
    }

    /** A direction in rig space, in world space, in place: turned, not scaled or moved. */
    public Vector3f toWorldDirection(Vector3f direction) {
        return toWorld.transformDirection(direction);
    }

    public Vector3f toRigDirection(Vector3f direction) {
        return toWorld.inverseTransformDirection(direction);
    }

    public Quaternionf toWorldRotation(Quaternionf rotation) {
        return toWorld.rotation.mul(rotation, rotation);
    }

    public Quaternionf toRigRotation(Quaternionf rotation) {
        scratch.rotation.set(toWorld.rotation).conjugate();
        return scratch.rotation.mul(rotation, rotation);
    }

    /** Where the rig draws what it wants seen, in rig space. Cleared before each evaluation. */
    public RigDrawInterface draw() {
        return draw;
    }

    /**
     * Says something about this run: a bone that was not found, a setting that makes no sense. Kept for whoever is
     * looking at the rig (the editor, the debugger); the same text is kept once however often it is said.
     */
    public void report(Severity severity, String text) {
        report(severity, text, saidFrom());
    }

    /** {@link #report(Severity, String)} for something known to be about one instruction of the rig's program. */
    public void report(Severity severity, String text, int instruction) {
        for (int i = 0, n = messages.size(); i < n; i++) {
            Message known = messages.get(i);
            if (known.severity() == severity && known.text().equals(text)) {
                // Said before anybody was watching, and said again now that somebody is: who says it is known
                // now. Once, so a message said every frame goes on costing nothing but the looking.
                if (known.instruction() < 0 && instruction >= 0) {
                    messages.set(i, new Message(severity, known.event(), text, instruction));
                }
                return;
            }
        }
        if (messages.size() < MAX_MESSAGES) {
            messages.add(new Message(severity, event, text, instruction));
        }
    }

    /** The instruction whose node is running, while the rig is being watched; -1 otherwise. */
    private int saidFrom() {
        RigVmDebug from = watching;
        return from == null ? -1 : from.runningInstruction();
    }

    /**
     * Says something in place of what the same speaker said before: for a value said again whenever it changes,
     * which would otherwise fill the list with every value it has had and leave no room for anything else. The
     * message stays where it was in the list, so whoever reads the list sees what was said last, and whoever has
     * been handing the messages on one by one is not handed this one again.
     *
     * @param previous what this gave the last time, or null the first time
     * @return what is in the list now, to be given back the next time; null when the list was full
     */
    @Nullable
    public Message reportInstead(@Nullable Message previous, Severity severity, String text) {
        if (previous != null) {
            for (int i = 0, n = messages.size(); i < n; i++) {
                // by identity: the same text said by somebody else is theirs
                if (messages.get(i) == previous) {
                    if (previous.severity() == severity && previous.text().equals(text)) {
                        return previous;
                    }
                    Message now = new Message(severity, event, text, saidFrom());
                    messages.set(i, now);
                    return now;
                }
            }
        }
        if (messages.size() >= MAX_MESSAGES) {
            return null;
        }
        Message now = new Message(severity, event, text, saidFrom());
        messages.add(now);
        return now;
    }

    /** What the rig has said since the messages were last cleared. */
    public List<Message> messages() {
        return messages;
    }

    public void clearMessages() {
        messages.clear();
    }
}
