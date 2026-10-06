package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.Overlap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits for this body to start overlapping something</b> — Unreal's {@code UAbilityTask_WaitOverlap}, <b>with the
 * meaning its name has</b> (doc 41 §10.7).
 *
 * <p>⚠️ A deliberate difference. Unreal's binds its root component's {@code OnComponentHit} — <i>blocking</i> hits — and
 * its header says so: "Fixme: this is still incomplete … Only actually activates on Blocking hits"
 * ({@code AbilityTask_WaitOverlap.h:16–20}). This waits for an overlap to begin: the body's first pair with another
 * ({@code On Actor Begin Overlap}), or one volume's when {@code volume} is wired — a parameter Unreal's has not got. What
 * stays Unreal's: it answers once, ends, and hands the other body over as one {@code SingleTargetHit}. Not Unreal's
 * {@code SetWaitingOnAvatar} ({@code AbilityTask_WaitOverlap.cpp:48}), which cancels an ability whose avatar is gone: a run
 * here ends with its body (doc 33 §37.2).
 */
@ScriptClass(category = "es_ability_task")
public final class WaitOverlapTask implements AbilityTask {

    /**
     * What {@link #onOverlap} hands over — Unreal's {@code FWaitOverlapDelegate}.
     *
     * @param targetData the body it began overlapping, as one entry — its volume, when it was one of its volumes
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record Overlapped(@ScriptProperty TargetDataHandle targetData) {
    }

    /** An overlap began. */
    @ScriptDelegate
    public final MulticastDelegate<Overlapped> onOverlap = new MulticastDelegate<>();

    private final AbilityActivation run;
    @Nullable
    private final ColliderComponent volume;
    @Nullable
    private Subscription subscription;
    private boolean answered;

    private WaitOverlapTask(AbilityActivation run, @Nullable ColliderComponent volume) {
        this.run = run;
        this.volume = volume;
    }

    /**
     * Waits for this body to start overlapping something — Unreal's {@code WaitForOverlap}. Once.
     *
     * @param owningAbility the ability it waits in
     * @param volume        one volume of this body to watch; unwired, the whole body
     * @return the task
     */
    @ScriptCallable
    public static WaitOverlapTask waitForOverlap(@ScriptPin(hidden = true) AbilityActivation owningAbility,
                                                 @Nullable ColliderComponent volume) {
        return new WaitOverlapTask(owningAbility, volume);
    }

    @Override
    public void activate() {
        Entity avatar = run.system().hostEntity();
        if (volume != null) {
            subscription = volume.onBeginOverlap(this::began);
        } else if (avatar != null) {
            subscription = Body.of(avatar).onBeginOverlap(this::began);
        }
    }

    private void began(Overlap overlap) {
        if (answered) {
            return;   // once: a chain that starts another overlap inside the broadcast is too late for this one
        }
        answered = true;
        ColliderComponent mine = overlap.volume();
        Entity avatar = run.system().hostEntity();
        Vec3 from = mine != null ? mine.worldPositionAbsolute() : avatar != null ? avatar.position() : Vec3.ZERO;
        if (run.shouldBroadcastTaskDelegates()) {
            onOverlap.broadcast(new Overlapped(TargetDataHandle.fromHitResult(
                    HitResult.found(overlap.other(), overlap.otherVolume(), from, mine, false))));
        }
        run.endTask(this);
    }

    @Override
    public void cancel() {
        if (subscription != null) {
            subscription.close();
            subscription = null;
        }
    }
}
