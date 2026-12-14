package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabClass;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnBody;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Spawns a prefab where the target data says — Unreal's {@code UAbilityTask_SpawnActor}: a turret put down where the
 * player aimed. Only on the server, and only while the ability may still broadcast; anywhere else,
 * {@code Did Not Spawn} with nothing. Where is the target data's first entry's, as Unreal reads only that one: a hit's
 * place (turned no way), else an end point's place and rotation, else the place and facing of the body the ability
 * system is on. Spawned as Spawn Prefab spawns, its parameters the pins under the class, and nobody its instigator, as
 * Unreal's.
 *
 * <p>Unreal's node is two steps its Blueprint compiler lays out — Begin Spawning Actor, then the exposed pins, then
 * Finish Spawning Actor — and the task's own {@code Activate} never runs. Here it is one task node, which does both as
 * it starts.
 */
@ScriptClass(category = "es_ability_task")
public final class SpawnActorTask implements AbilityTask {

    /**
     * What Success and Did Not Spawn hand over.
     *
     * @param spawnedActor the spawned prefab's root; nothing when it did not spawn
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record Spawned(@ScriptProperty @Nullable ESObject spawnedActor) {}

    /** It spawned. */
    @ScriptDelegate
    public final MulticastDelegate<Spawned> success = new MulticastDelegate<>();

    /** It did not — not on the server, no class picked, or the class could not be spawned. */
    @ScriptDelegate
    public final MulticastDelegate<Spawned> didNotSpawn = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final TargetDataHandle targetData;

    @Nullable
    private final PrefabClass<ESComponent> prefabClass;

    private final SpawnBody spawnBody;

    private SpawnActorTask(
            AbilityActivation run,
            @Nullable TargetDataHandle targetData,
            @Nullable PrefabClass<ESComponent> prefabClass,
            @Nullable SpawnBody spawnBody) {
        this.run = run;
        this.targetData = targetData == null ? TargetDataHandle.EMPTY : targetData;
        this.prefabClass = prefabClass;
        this.spawnBody = spawnBody == null ? SpawnBody.AUTO : spawnBody;
    }

    /**
     * Spawns a prefab where the target data says. Only on the server; once the ability has ended, it spawns nothing and
     * says neither result.
     *
     * @param owningAbility the ability it runs in
     * @param targetData    where — its first entry
     * @param prefabClass   the prefab, and what to set on it first
     * @param body          Auto: living when the prefab has an Ability System. Living or Non-living: that, whatever it
     *     has
     * @return the task
     */
    @ScriptCallable
    public static SpawnActorTask spawnActor(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            TargetDataHandle targetData,
            @ScriptPin(name = "Class") PrefabClass<ESComponent> prefabClass,
            @ScriptPin(defaultValue = "AUTO") SpawnBody body) {
        return new SpawnActorTask(owningAbility, targetData, prefabClass, body);
    }

    /** {@link #spawnActor(AbilityActivation, TargetDataHandle, PrefabClass, SpawnBody)} with Body at Auto. */
    public static SpawnActorTask spawnActor(
            AbilityActivation owningAbility, TargetDataHandle targetData, PrefabClass<ESComponent> prefabClass) {
        return spawnActor(owningAbility, targetData, prefabClass, SpawnBody.AUTO);
    }

    @Override
    public void activate() {
        ESObject spawned = null;
        Entity body = run.system().hostEntity();
        // Unreal's BeginSpawningActor: the authority, while it may still broadcast
        if (body != null && run.system().isAuthority() && run.shouldBroadcastTaskDelegates()) {
            if (prefabClass == null) {
                WarnOnce.warn("spawn-actor-task-no-class", "Spawn Actor has no class picked, so it spawned nothing");
            } else {
                Vec3 where = body.position();
                Quaternionf facing = Orientation.toRotation(body.getYRot(), 0f, 0f, new Quaternionf());
                // Unreal's FinishSpawningActor: the first entry only ("Hardcode to use data 0")
                if (targetData.size() > 0 && targetData.hasHitResult(0)) {
                    where = targetData.hitResult(0).location();
                    facing = new Quaternionf();
                } else if (targetData.size() > 0 && targetData.hasEndPoint(0)) {
                    where = targetData.endPoint(0);
                    facing = new Quaternionf(targetData.endPointRotation(0));
                }
                spawned = ESObject.spawnPrefab(body.level(), prefabClass, where, facing, false, null, spawnBody);
            }
        }
        if (spawned == null) {
            if (run.shouldBroadcastTaskDelegates()) {
                didNotSpawn.broadcast(new Spawned(null));
            }
        } else if (run.shouldBroadcastTaskDelegates()) {
            success.broadcast(new Spawned(spawned));
        }
        run.endTask(this);
    }

    @Override
    public void cancel() {}
}
