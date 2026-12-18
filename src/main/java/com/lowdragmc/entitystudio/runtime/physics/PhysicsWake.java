package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import org.jetbrains.annotations.Nullable;

/**
 * A simulated body waking or falling asleep, told to whoever listens (doc 90 §7): a rigid body's, or a ragdoll's bone
 * by bone.
 *
 * <p>Seen, not hooked: after each tick's steps, while somebody listens, each body's awake bit is compared with the
 * last tick's, so what is told is the tick's net change. Only bodies simulating on this side count — dynamic, not
 * parked with an unloaded chunk, not a client's copy of the server's (which never sleeps) — and one that starts or stops
 * counting (made, made again, held, let go) is looked at from then on without a word. Waking or putting a body to
 * sleep by its own function is not told either.
 *
 * @implNote Unreal's {@code UPrimitiveComponent::OnComponentWake} / {@code OnComponentSleep}: dispatched once a frame
 *     from the net change ({@code FPhysScene_Chaos::OnSyncBodies}), never for kinematic bodies or a body made or
 *     destroyed, and silent for an explicit {@code WakeRigidBody} / {@code PutRigidBodyToSleep}
 *     ({@code WakeUp_AssumesLocked} clears the event). Two differences: no {@code bGenerateWakeEvents} — a script
 *     listening is what turns it on, and costs nothing otherwise — and a ragdoll's bodies are told with their bone,
 *     where Unreal's live path passes none for each.
 */
public final class PhysicsWake {

    private PhysicsWake() {}

    /** One body that woke or fell asleep: the component, and the bone for a ragdoll's (empty for a rigid body). */
    public record Change(ESComponent component, String bone) {}

    /** A component whose bodies can be watched: {@link RigidBodyComponent}, {@code PoseSourceComponent}. */
    public interface Source {
        Watch wakeWatch();
    }

    /** A body of the component — or of the ragdoll, its bone — woke: moving again, pushed or hit. */
    public static final ESEvent<Source, Change> ON_COMPONENT_WAKE = event(
                    "es:physics/component_wake", "es.event.physics.component_wake")
            .delegate(source -> source.wakeWatch().wake)
            .build();

    /** A body of the component — or of the ragdoll, its bone — came to rest and fell asleep. */
    public static final ESEvent<Source, Change> ON_COMPONENT_SLEEP = event(
                    "es:physics/component_sleep", "es.event.physics.component_sleep")
            .delegate(source -> source.wakeWatch().sleep)
            .build();

    private static ESEvent.Builder<Source, Change> event(String id, String key) {
        return ESEvent.builder(id, key, Source.class, Change.class)
                .docs(key)
                .category("es.event.category.physics")
                .providedBy("es.event.provider.simulated_bodies")
                .side(ESEvent.Side.BOTH)
                .locator(ESEventLocators.inTree(Source.class))
                .param("component", ESComponent.class, "es.event.param.component", Change::component)
                .param("boneName", String.class, "es.event.param.bone_name", Change::bone);
    }

    /**
     * {@code body} was woken or put to sleep on purpose through its {@link PhysicsBody} handle: whatever watches it
     * looks afresh, telling nothing, as when its component's own calls do it.
     */
    static void onPurpose(Body body) {
        Watch watch = body.attachment(Watch.class);
        if (watch != null) {
            watch.quiet();
        }
    }

    /** Whether {@code body} simulates on this side, so its sleeping means something. */
    public static boolean counts(@Nullable Body body) {
        return body != null
                && body.isValid()
                && body.type() == BodyType.DYNAMIC
                && !body.isParked()
                && !SyncedBodies.isReplica(body);
    }

    /** One component's bodies, as last looked at. */
    public static final class Watch {

        private static final Body[] NONE = new Body[0];

        final MulticastDelegate<Change> wake = new MulticastDelegate<>();
        final MulticastDelegate<Change> sleep = new MulticastDelegate<>();
        private final ESComponent owner;
        private Body[] seen = NONE;
        private boolean[] awake = new boolean[0];

        public Watch(ESComponent owner) {
            this.owner = owner;
        }

        public boolean listened() {
            return !wake.isEmpty() || !sleep.isEmpty();
        }

        /**
         * Whether {@link #look} has anything to do — the one thing asked every tick when nobody listens: somebody does,
         * or did, and what was seen then is to be forgotten.
         */
        public boolean wantsLook() {
            return seen.length > 0 || listened();
        }

        /** Looks at everything afresh next time, telling nothing: the bodies were woken or put to sleep on purpose. */
        public void quiet() {
            seen = NONE;
        }

        /**
         * Compares the bodies with last time and tells what changed — after the tick's steps, on the scene's thread.
         *
         * @param body   slot {@code i}'s body if it {@link #counts}, else null
         * @param boneOf slot {@code i}'s bone, asked only for a change
         */
        public void look(int count, IntFunction<Body> body, IntFunction<String> boneOf) {
            if (!listened()) {
                seen = NONE; // a listener arriving later starts from what is then
                return;
            }
            if (seen.length != count) {
                seen = new Body[count];
                awake = new boolean[count];
            }
            List<Change> woke = null;
            List<Change> slept = null;
            for (int i = 0; i < count; i++) {
                Body now = body.apply(i);
                if (now == null) {
                    seen[i] = null;
                    continue;
                }
                boolean isAwake = now.isAwake();
                if (seen[i] != now) {
                    seen[i] = now;
                    awake[i] = isAwake;
                    now.attach(Watch.class, this); // what a wake through its handle quiets
                    continue;
                }
                if (isAwake == awake[i]) {
                    continue;
                }
                awake[i] = isAwake;
                Change change = new Change(owner, boneOf.apply(i));
                if (isAwake) {
                    (woke == null ? woke = new ArrayList<>(1) : woke).add(change);
                } else {
                    (slept == null ? slept = new ArrayList<>(1) : slept).add(change);
                }
            }
            // told once looked at: a listener may take the bodies away
            if (woke != null) {
                for (Change change : woke) {
                    if (!owner.isActive()) {
                        return;
                    }
                    wake.broadcast(change);
                }
            }
            if (slept != null) {
                for (Change change : slept) {
                    if (!owner.isActive()) {
                        return;
                    }
                    sleep.broadcast(change);
                }
            }
        }
    }
}
