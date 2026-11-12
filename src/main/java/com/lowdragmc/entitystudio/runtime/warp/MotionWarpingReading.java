package com.lowdragmc.entitystudio.runtime.warp;

import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Condition;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Play;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Target;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Use;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Window;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.warp.MotionWarping;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier;
import com.lowdragmc.entitystudio.core.warp.SwitchOffConditions;
import com.lowdragmc.entitystudio.core.warp.WarpListing;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.core.warp.WarpWindow;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;

/**
 * <b>What the server reads off a motion warping component</b> — {@link MotionWarpingDebugSnapshot}: the
 * targets, the switch-off conditions with what each last said, and the windows of every montage the body's
 * mover is running. The server's, because its targets are the ones every client is told
 * ({@link MotionWarpingComponent}'s class note) and its conditions are the ones that act on them.
 *
 * <p>The text is {@link WarpListing}'s, which {@code /es warp} prints too: the panel and the command say
 * the same thing about the same warp.
 */
public final class MotionWarpingReading
        implements ComponentReading<MotionWarpingComponent, MotionWarpingDebugSnapshot> {

    public static final MotionWarpingReading INSTANCE = new MotionWarpingReading();

    private MotionWarpingReading() {}

    @Override
    public String id() {
        return "es:motion_warping";
    }

    @Override
    public Class<MotionWarpingComponent> target() {
        return MotionWarpingComponent.class;
    }

    @Override
    public StreamCodec<? super RegistryFriendlyByteBuf, MotionWarpingDebugSnapshot> codec() {
        return MotionWarpingDebugSnapshot.STREAM_CODEC;
    }

    @Override
    public MotionWarpingDebugSnapshot read(MotionWarpingComponent warping) {
        PrefabInstance tree = warping.owner() == null ? null : warping.owner().tree();
        Entity host = tree == null ? null : tree.host();
        ESEntityRuntime runtime = host == null ? null : ESEntityRuntime.of(host);
        MovementComponent mover = runtime == null ? null : runtime.drivingMover();
        // ⚠️ The mover's answer, not the question asked again: it remembers the component it paired with
        // (MovementComponent.warpSource) and a fresh ranked find can name another — one switched back on after
        // the memo moved past it — which is exactly the "the lunge did not warp" this panel is opened for
        MotionWarpingComponent sampled = mover == null ? null : mover.warpSource();
        Use use;
        String other = "";
        if (!warping.isActive()) {
            use = Use.SWITCHED_OFF;
        } else if (sampled != null && sampled != warping) {
            use = Use.ANOTHER_WINS;
            other = sampled.owner() == null ? "?" : sampled.owner().name();
        } else if (mover == null) {
            use = Use.NO_MOVER;
        } else {
            use = Use.READ;
        }

        List<Target> targets = new ArrayList<>();
        for (WarpTarget target : warping.warpTargets()) {
            targets.add(new Target(target.name(), WarpListing.target(target), WarpListing.agreement(target)));
        }
        List<Condition> conditions = new ArrayList<>();
        for (SwitchOffConditions.Judged judged : warping.switchOffConditions().judged()) {
            conditions.add(new Condition(judged.target(), WarpListing.condition(judged.condition()), judged.verdict()));
        }
        List<Play> plays = new ArrayList<>();
        // only the movement that reads this component is carrying the body by its targets
        if (use == Use.READ) {
            for (MontageRootMotionMove move : MotionWarpings.montageMoves(mover)) {
                plays.add(play(move));
            }
        }
        return new MotionWarpingDebugSnapshot(use, other, targets, conditions, plays);
    }

    private static Play play(MontageRootMotionMove move) {
        MotionWarping warping = move.warping();
        List<Window> windows = new ArrayList<>();
        for (WarpWindow window : warping.windows()) {
            RootMotionModifier.State state = warping.stateOf(window.index());
            windows.add(new Window(
                    WarpListing.window(window),
                    WarpListing.aim(window.modifier()),
                    state == null ? null : state.phase,
                    state == null ? "" : state.toString()));
        }
        return new Play(move.montageRef, warping.lastPosition(), windows);
    }
}
