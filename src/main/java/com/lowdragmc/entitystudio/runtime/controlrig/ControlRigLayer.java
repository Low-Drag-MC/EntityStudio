package com.lowdragmc.entitystudio.runtime.controlrig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigControlChannels;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigPoseMapping;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * A rig laid over a body's pose, after whatever animates it: what a sequence's Control Rig track puts on the body it
 * keys ({@link PoseSourceComponent#addRigLayer}).
 *
 * <p>Each frame it takes the pose, the controls the frame keys (by name, each its channels:
 * {@link RigControlChannels}), and gives back the rig's bones in the pose, blended in by a weight:
 * <ul>
 *   <li>{@link Blend#ABSOLUTE}: the rig as authored, with the keyed controls set; every bone the rig has is the rig's.
 *   <li>{@link Blend#OVERRIDE}: the pose read back into the rig's controls (its backwards solve), the keyed controls set
 *       over them: a bone whose control is keyed is the key's, the others the animation's.
 *   <li>{@link Blend#ADDITIVE}: the pose read back, the keys added to it: the animation with a keyed change on top.
 * </ul>
 * The two that read the pose back need a rig that can solve backwards (an FK rig can: {@code FkRig}); with one that
 * cannot, the keys meet the rig's own controls instead (warned once).
 *
 * <p>What a frame keys is handed on the render thread before the frame ({@link #frame}, {@link #key}); the rig is run
 * on the worker evaluating the pose ({@link #apply}), the one thread that touches it then.
 *
 * @implNote Unreal's Control Rig section blend types (Absolute / Additive / Override) as its
 *     {@code ControlRigLayerInstance} applies them over the mesh's animation; the section's weight channel is
 *     {@link #frame}'s weight.
 */
public final class ControlRigLayer implements PoseSourceComponent.RigLayer {

    /** How the keys meet the pose. */
    public enum Blend {
        ABSOLUTE,
        OVERRIDE,
        ADDITIVE
    }

    private final ControlRig rig;

    @Nullable
    private final Skeleton skeleton;

    private final Blend blend;
    private final long priority;
    private final RigPoseMapping mapping = new RigPoseMapping();

    @Nullable
    private LocalPose saved;

    // ---- this frame's, set on the render thread
    private float weight = 1f;
    private float deltaSeconds;
    private final Trs toWorld = new Trs();
    private RigWorld world = RigWorld.NONE;
    private String[] names = new String[0];
    private RigControlType[] types = new RigControlType[0];
    private float[][] channels = new float[0][];
    private int keyed;

    // ---- the keyed controls found in the rig, again when its elements change
    private RigControlElement[] controls = new RigControlElement[0];
    private int controlsTopology = -1;
    /** How many of the keyed names {@link #controls} has found. */
    private int resolved;

    private final RigControlValue value = new RigControlValue();

    /**
     * @param skeleton the body's skeleton, which a rig that imports its bones takes them from; null for none yet
     * @param priority lower first, among the layers of one body: one that replaces bones before one that adds
     */
    public ControlRigLayer(ControlRigDefinition definition, @Nullable Skeleton skeleton, Blend blend, long priority) {
        this.rig = new ControlRig(definition);
        this.skeleton = skeleton;
        if (skeleton != null) {
            rig.bind(skeleton);
        }
        rig.setKeepCurrentTransformsThroughConstruction(true);
        this.blend = blend;
        this.priority = priority;
    }

    /**
     * The rig, for whoever looks at it (an editor drawing its controls): between frames only. Asked for, the rig is run
     * on the next frame even weighed out, so that what is looked at is where it is.
     */
    public ControlRig rig() {
        watched = true;
        return rig;
    }

    /** Asked for since the last frame: read and cleared by the frame on the worker, set between frames. */
    private boolean watched;

    private boolean toldNoBackwards;

    public Blend blend() {
        return blend;
    }

    /** Whether its rig broke, which leaves it doing nothing from then on. Unlike {@link #rig()}, not looking at it. */
    public boolean hasFailed() {
        return rig.hasFailed();
    }

    /** The skeleton it was made for: a body posing another one needs another layer. */
    @Nullable
    public Skeleton skeleton() {
        return skeleton;
    }

    @Override
    public long priority() {
        return priority;
    }

    /**
     * What the next frame is: where the body stands, what the rig may ask of the world, how much time passes and how
     * much of the rig's pose the body takes. Render thread.
     */
    public void frame(Trs rigToWorld, RigWorld world, float deltaSeconds, float weight) {
        toWorld.set(rigToWorld);
        this.world = world == null ? RigWorld.NONE : world;
        this.deltaSeconds = deltaSeconds > 0f ? deltaSeconds : 0f;
        this.weight = weight > 0f ? Math.min(1f, weight) : 0f;
        keyed = 0;
    }

    /** {@link #key(String, RigControlType, float[])} for a control of whatever kind the rig has it. */
    public void key(String control, float[] values) {
        key(control, null, values);
    }

    /**
     * One control the next frame keys, after {@link #frame}: its channels, as many as its type has (for
     * {@link Blend#ADDITIVE}, each the change to its channel). The array is copied. Render thread.
     *
     * @param type what the keys were made for; a control of another kind in the rig keys nothing. Null for any
     */
    public void key(String control, @Nullable RigControlType type, float[] values) {
        if (keyed == names.length) {
            int grown = Math.max(4, keyed * 2);
            names = Arrays.copyOf(names, grown);
            types = Arrays.copyOf(types, grown);
            channels = Arrays.copyOf(channels, grown);
        }
        if (channels[keyed] == null) {
            channels[keyed] = new float[RigControlChannels.MAX];
        }
        if (!control.equals(names[keyed]) || types[keyed] != type) {
            names[keyed] = control;
            types[keyed] = type;
            controlsTopology = -1;
        }
        int given = Math.min(values.length, RigControlChannels.MAX);
        System.arraycopy(values, 0, channels[keyed], 0, given);
        Arrays.fill(channels[keyed], given, RigControlChannels.MAX, Float.NaN);
        keyed++;
    }

    @Override
    public void apply(Skeleton skeleton, LocalPose pose) {
        rig.context().setToWorldTransform(toWorld);
        rig.context().setWorld(world);
        boolean watchedNow = watched;
        watched = false;
        boolean none = weight <= 1e-4f;
        // weighed out, the rig is run only for whoever is looking at it (an editor drawing its controls where they are)
        if ((none && !watchedNow) || rig.hasFailed()) {
            return;
        }
        if (rig.constructIfRequired() && rig.hasFailed()) {
            sayFailed();
            return;
        }
        RigHierarchy hierarchy = rig.hierarchy();
        if (mapping.isStale(hierarchy, skeleton)) {
            mapping.rebuild(hierarchy, skeleton);
        }
        if (controlsTopology != hierarchy.topologyVersion() || resolved < keyed) {
            resolve(hierarchy);
        }
        boolean partial = !none && weight < 1f - 1e-4f;
        if (partial) {
            if (saved == null || saved.size() != pose.size()) {
                saved = new LocalPose(pose.size());
            }
            saved.copyFrom(pose);
        }
        mapping.input(pose, true);
        // The controls from where the rig has them, each frame, before anything reads the pose back into them: what was
        // keyed or held a frame ago is not added to again and a control let go of goes back, whatever a backwards solve
        // leaves alone (a rig in Java says it has one whether or not it does anything).
        hierarchy.resetPoseToInitial(RigElementType.CONTROL.mask);
        if (blend != Blend.ABSOLUTE) {
            if (rig.supportsEvent(RigEvents.BACKWARDS_SOLVE)) {
                rig.execute(RigEvents.BACKWARDS_SOLVE);
            } else if (!toldNoBackwards) {
                toldNoBackwards = true;
                EntityStudio.LOGGER.warn(
                        "[es] a rig laid over a pose {} cannot read the pose back into its controls (it has no "
                                + "Backwards Solve): its keys are taken from where the rig has its controls instead",
                        blend == Blend.OVERRIDE ? "to override" : "to add to");
            }
        }
        for (int i = 0; i < keyed; i++) {
            RigControlElement control = controls[i];
            if (control == null) {
                continue;
            }
            RigControlSettings settings = control.settings();
            hierarchy.getControlValue(control, RigControlValueType.CURRENT, value);
            if (blend == Blend.ADDITIVE) {
                RigControlChannels.add(value, settings.controlType, settings.rotationOrder(), channels[i]);
            } else {
                RigControlChannels.set(value, settings.controlType, settings.rotationOrder(), channels[i]);
            }
            rig.setControlValue(control, value, null);
        }
        rig.setDeltaTime(deltaSeconds);
        // the frame's time is passed once, however often the pose is asked again before the next frame
        deltaSeconds = 0f;
        rig.evaluate();
        if (rig.hasFailed()) {
            sayFailed();
            return;
        }
        if (none) {
            return;
        }
        mapping.output(pose);
        if (partial) {
            float back = 1f - weight;
            for (int i = 0, n = mapping.mappedCount(); i < n; i++) {
                pose.blendJoint(mapping.mappedJoint(i), saved, back);
            }
        }
    }

    /** A rig that broke stays stopped for the rest of the playback, and nobody else reads its messages. */
    private void sayFailed() {
        if (!toldFailed) {
            toldFailed = true;
            List<RigContext.Message> said = rig.context().messages();
            EntityStudio.LOGGER.warn(
                    "[es] a rig laid over a pose stopped: {}",
                    said.isEmpty() ? "it threw" : said.getLast().text());
        }
    }

    private boolean toldFailed;

    /** The keyed controls by name, in the rig as it is now; a name it has not got keys nothing. */
    private void resolve(RigHierarchy hierarchy) {
        controlsTopology = hierarchy.topologyVersion();
        if (controls.length < names.length) {
            controls = new RigControlElement[names.length];
        }
        for (int i = 0; i < keyed; i++) {
            RigControlElement found = names[i] == null ? null : hierarchy.findControl(names[i]);
            controls[i] =
                    found != null && (types[i] == null || found.settings().controlType == types[i]) ? found : null;
        }
        resolved = keyed;
    }
}
