package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier;
import com.lowdragmc.entitystudio.core.warp.SkewWarpModifier;
import com.lowdragmc.entitystudio.core.warp.WarpPointProvider;
import com.lowdragmc.entitystudio.core.warp.WarpRotationMethod;
import com.lowdragmc.entitystudio.core.warp.WarpRotationType;
import com.lowdragmc.entitystudio.core.warp.WarpWindowSource;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Motion Warping</b> — Unreal's {@code UAnimNotifyState_MotionWarping} carrying its default
 * {@code URootMotionModifier_SkewWarp} ({@code AnimNotifyState_MotionWarping.cpp:17}): the window of
 * an animation over which its root motion is bent so that it ends on the warp target named here.
 * The fields are the modifier's, one for one ({@code RootMotionModifier.h:353-418},
 * {@code RootMotionModifier_SkewWarp.h:48-55}); doc 34 §3.7 has the table.
 *
 * <p><b>This notify's begin and end do nothing.</b> The window is found by the montage's root
 * motion move from the playhead's position, so that a replayed tick warps as the original did
 * (doc 34 §1.3, {@code core.warp.MotionWarping}); what a script hears as {@code On Warp Begin} comes
 * from there, not from here. Unreal's notify is the same: its callbacks are deliberately unused
 * ({@code AnimNotifyState_MotionWarping.h:22}).
 */
public final class MotionWarpNotify extends ConfiguredStateNotify<Void> implements WarpWindowSource, RelabelableByName {

    public static final String ID = "es:motion_warp";
    public static final NotifyType<MotionWarpNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, MotionWarpNotify::new).build());

    @Configurable(name = "es.notify.warp.target", tips = "es.notify.warp.target.tips")
    private String warpTargetName = "";

    @Configurable(name = "es.notify.warp.point", tips = "es.notify.warp.point.tips")
    private WarpPointProvider warpPointProvider = WarpPointProvider.NONE;

    @Configurable(name = "es.notify.warp.point_position", tips = "es.notify.warp.point_position.tips")
    private org.joml.Vector3f warpPointPosition = new org.joml.Vector3f();

    @Configurable(name = "es.notify.warp.point_yaw", tips = "es.notify.warp.point_yaw.tips")
    @ConfigNumber(
            range = {-180, 180},
            wheel = 5)
    private float warpPointYaw;

    @Configurable(name = "es.notify.warp.point_bone", tips = "es.notify.warp.point_bone.tips")
    private BoneName warpPointBone = BoneName.EMPTY;

    @Configurable(name = "es.notify.warp.translation", tips = "es.notify.warp.translation.tips")
    private boolean warpTranslation = true;

    @Configurable(name = "es.notify.warp.ignore_vertical", tips = "es.notify.warp.ignore_vertical.tips")
    private boolean ignoreVertical = true;

    @Configurable(name = "es.notify.warp.easing", tips = "es.notify.warp.easing.tips")
    private AlphaBlendOption addTranslationEasing = AlphaBlendOption.DEFAULT;

    @Configurable(name = "es.notify.warp.easing_curve", tips = "es.notify.warp.easing_curve.tips")
    private RichCurve addTranslationCurve = new RichCurve();

    @Configurable(name = "es.notify.warp.rotation", tips = "es.notify.warp.rotation.tips")
    private boolean warpRotation = true;

    @Configurable(name = "es.notify.warp.rotation_type", tips = "es.notify.warp.rotation_type.tips")
    private WarpRotationType rotationType = WarpRotationType.DEFAULT;

    @Configurable(name = "es.notify.warp.rotation_method", tips = "es.notify.warp.rotation_method.tips")
    private WarpRotationMethod rotationMethod = WarpRotationMethod.SLERP;

    @Configurable(name = "es.notify.warp.subtract_remaining", tips = "es.notify.warp.subtract_remaining.tips")
    private boolean subtractRemainingRootMotion;

    @Configurable(name = "es.notify.warp.rotation_offset", tips = "es.notify.warp.rotation_offset.tips")
    @ConfigNumber(
            range = {-180, 180},
            wheel = 5)
    private float additionalRotationOffset;

    @Configurable(
            name = "es.notify.warp.rotation_time_multiplier",
            tips = "es.notify.warp.rotation_time_multiplier.tips")
    @ConfigNumber(
            range = {0.01, 10},
            wheel = 0.1)
    private float warpRotationTimeMultiplier = 1f;

    @Configurable(name = "es.notify.warp.max_rotation_rate", tips = "es.notify.warp.max_rotation_rate.tips")
    @ConfigNumber(
            range = {0, 3600},
            wheel = 10)
    private float warpMaxRotationRate;

    @Configurable(name = "es.notify.warp.max_speed_ratio", tips = "es.notify.warp.max_speed_ratio.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.5)
    private float maxSpeedClampRatio;

    public MotionWarpNotify() {}

    public MotionWarpNotify(String warpTargetName) {
        this.warpTargetName = warpTargetName == null ? "" : warpTargetName;
    }

    // ---- the window ----

    /** The modifier as configured: a fresh, immutable definition each time it is asked for. */
    @Override
    public RootMotionModifier warpModifier() {
        SkewWarpModifier.Builder builder = SkewWarpModifier.builder()
                .warpTargetName(warpTargetName)
                .warpTranslation(warpTranslation)
                .ignoreVertical(ignoreVertical)
                .addTranslationEasing(
                        addTranslationEasing,
                        addTranslationEasing == AlphaBlendOption.CUSTOM ? addTranslationCurve : null)
                .warpRotation(warpRotation)
                .rotationType(rotationType)
                .rotationMethod(rotationMethod)
                .subtractRemainingRootMotion(subtractRemainingRootMotion)
                .additionalRotationOffset(additionalRotationOffset)
                .warpRotationTimeMultiplier(warpRotationTimeMultiplier)
                .warpMaxRotationRate(warpMaxRotationRate)
                .maxSpeedClampRatio(maxSpeedClampRatio);
        switch (warpPointProvider == null ? WarpPointProvider.NONE : warpPointProvider) {
            case STATIC ->
                builder.staticWarpPoint(warpPointPosition.x, warpPointPosition.y, warpPointPosition.z, warpPointYaw);
            case BONE -> builder.boneWarpPoint(warpPointBone == null ? "" : warpPointBone.name());
            case NONE -> builder.warpPoint(WarpPointProvider.NONE);
        }
        return builder.build();
    }

    // ---- the fields, for the examples and the tests ----

    public String warpTargetName() {
        return warpTargetName;
    }

    public MotionWarpNotify setWarpTargetName(String name) {
        this.warpTargetName = name == null ? "" : name;
        return this;
    }

    public MotionWarpNotify setRotationType(WarpRotationType type) {
        this.rotationType = type == null ? WarpRotationType.DEFAULT : type;
        return this;
    }

    public MotionWarpNotify setRotationMethod(WarpRotationMethod method) {
        this.rotationMethod = method == null ? WarpRotationMethod.SLERP : method;
        return this;
    }

    public MotionWarpNotify setWarpTranslation(boolean on) {
        this.warpTranslation = on;
        return this;
    }

    public MotionWarpNotify setWarpRotation(boolean on) {
        this.warpRotation = on;
        return this;
    }

    public MotionWarpNotify setIgnoreVertical(boolean on) {
        this.ignoreVertical = on;
        return this;
    }

    public MotionWarpNotify setMaxSpeedClampRatio(float ratio) {
        this.maxSpeedClampRatio = ratio;
        return this;
    }

    public MotionWarpNotify setWarpMaxRotationRate(float degreesPerSecond) {
        this.warpMaxRotationRate = degreesPerSecond;
        return this;
    }

    public MotionWarpNotify setSubtractRemainingRootMotion(boolean on) {
        this.subtractRemainingRootMotion = on;
        return this;
    }

    public MotionWarpNotify setStaticWarpPoint(float x, float y, float z, float yaw) {
        this.warpPointProvider = WarpPointProvider.STATIC;
        this.warpPointPosition = new org.joml.Vector3f(x, y, z);
        this.warpPointYaw = yaw;
        return this;
    }

    public MotionWarpNotify setBoneWarpPoint(String bone) {
        this.warpPointProvider = WarpPointProvider.BONE;
        this.warpPointBone = BoneName.of(bone);
        return this;
    }

    public MotionWarpNotify setAddTranslationEasing(AlphaBlendOption easing, @Nullable RichCurve curve) {
        this.addTranslationEasing = easing == null ? AlphaBlendOption.DEFAULT : easing;
        this.addTranslationCurve = curve == null ? new RichCurve() : curve;
        return this;
    }

    // ---- the notify ----

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    /** The bar reads the target's name, so a timeline of windows reads as where the body goes. */
    @Override
    public String label() {
        return warpTargetName;
    }

    @Override
    public String name() {
        return warpTargetName;
    }

    @Override
    public void setName(String name) {
        setWarpTargetName(name);
    }

    @Override
    public boolean canRelabel() {
        return true;
    }

    @Override
    public boolean relabel(String label) {
        return relabelName(label);
    }

    @Override
    @Nullable
    public Void begin(NotifyContext ctx) {
        return null; // the move finds this window by position; see the class note
    }

    @Override
    public void end(NotifyContext ctx, @Nullable Void state) {}
}
