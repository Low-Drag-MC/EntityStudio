package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import java.util.concurrent.CompletionException;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Place Scene (doc 65 §10.26–§10.28): a scene put into the script's level, as {@code /es scene place} puts one, and a
 * wait till it is all in — a large one goes in over several ticks. On Placed with the placement, which its anchors, its
 * objects and the ones it kept for later are read from ({@link ScenePlacementLibrary}); On Failed when it could not go
 * in. Its record is kept till released — or, asked to keep none, the placement is the one On Placed hands over alone.
 *
 * <p>The server's alone: on a client's copy only Then goes on. The placement goes in on the server's tick, not the
 * entity's; what waits for it is the entity's script. A script that stops waiting — its entity gone — leaves the
 * placement going on, its record kept for whoever finds it; one keeping no record is then found by nobody. So the box
 * cleared leaves the script's own entity standing, and what it rides with: cleared, it would take the wait with it.
 */
@ScriptClass(category = "es_scene")
public final class PlaceSceneTask implements ScriptTask {

    /**
     * What On Placed hands over.
     *
     * @param placement the placement
     */
    @ScriptStruct
    @ScriptClass(category = "es_scene")
    public record Placed(@ScriptProperty ScenePlacement placement) {}

    /** It is all in. */
    @ScriptDelegate
    public final MulticastDelegate<Placed> onPlaced = new MulticastDelegate<>();

    /**
     * It could not go in: no such scene, a location that is no number, out of the level's height or past the world
     * border, a scene's edit level, or the level going. What did go in before it stopped stays.
     */
    @ScriptDelegate
    public final MulticastDelegate<Void> onFailed = new MulticastDelegate<>();

    private final ScriptTaskHost host;

    @Nullable
    private final ScriptContext context;

    private final String scene;
    private final Vector3f location;
    private final Rotation rotation;
    private final Mirror mirror;
    private final ScenePlacing.Options options;
    private boolean ended;

    private PlaceSceneTask(
            ScriptTaskHost host,
            @Nullable ScriptContext context,
            String scene,
            Vector3fc location,
            Rotation rotation,
            Mirror mirror,
            ScenePlacing.Options options) {
        this.host = host;
        this.context = context;
        this.scene = scene;
        this.location = new Vector3f(location);
        this.rotation = rotation;
        this.mirror = mirror;
        this.options = options;
    }

    /**
     * Puts a scene into the level, and waits till it is all in.
     *
     * @param host     the run holding it
     * @param context  the run
     * @param scene    the scene
     * @param location where the box it fills starts: its smallest corner once turned, the block this point is in
     * @param rotation how it is turned, about its box's corner
     * @param mirror   how it is mirrored, before it is turned
     * @param blocks        which of its blocks go in over what is there: every one, all but its air, or only where
     *                      there is room
     * @param entities      whether its objects come in as entities, now and kept for later; its anchors are points of
     *                      the placement either way
     * @param clearEntities whether the entities already in its box go first: every one but a player, this script's
     *                      own entity, and what carries or rides with either; nothing they hold spilled
     * @param keepRecord    whether its record is kept in the level — found by where it is and by its entities, saved
     *                      with the level, till released; without, the placement On Placed hands over is the only one
     * @return the task
     */
    @ScriptCallable(
            name = "placeScene",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"scene", "place", "spawn", "build", "arena", "structure", "paste", "replace", "clear"})
    public static PlaceSceneTask placeScene(
            @ScriptPin(hidden = true) ScriptTaskHost host,
            ScriptContext context,
            @ScriptPin(kind = "asset:" + ESAssetKinds.SCENE_ID) String scene,
            Vector3fc location,
            Rotation rotation,
            Mirror mirror,
            ScenePlacing.BlockMode blocks,
            @ScriptPin(defaultValue = "true") boolean entities,
            boolean clearEntities,
            @ScriptPin(defaultValue = "true") boolean keepRecord) {
        return new PlaceSceneTask(
                host,
                context,
                scene == null ? "" : scene,
                location,
                rotation == null ? Rotation.NONE : rotation,
                mirror == null ? Mirror.NONE : mirror,
                new ScenePlacing.Options(
                        blocks == null ? ScenePlacing.BlockMode.ALL : blocks,
                        entities,
                        clearEntities,
                        keepRecord,
                        context == null ? null : context.hostEntity()));
    }

    @Override
    public void activate() {
        ResourceLocation id = ResourceLocation.tryParse(scene);
        // a location of NaN would be the block at 0, Infinity the last there is: neither is anywhere
        if (context == null
                || !(context.level() instanceof ServerLevel level)
                || id == null
                || scene.isEmpty()
                || !location.isFinite()) {
            end(null);
            return;
        }
        BlockPos at = BlockPos.containing(location.x(), location.y(), location.z());
        ScenePlacing.place(level, id, at, rotation, mirror, options).whenComplete((placed, failed) -> {
            Throwable why =
                    failed instanceof CompletionException && failed.getCause() != null ? failed.getCause() : failed;
            end(why == null ? placed : null);
        });
    }

    private void end(@Nullable ScenePlacement placed) {
        if (ended) {
            return;
        }
        ended = true;
        if (placed != null) {
            onPlaced.broadcast(new Placed(placed));
        } else {
            onFailed.broadcast(null);
        }
        host.endTask(this);
    }

    /** Stops waiting; the placement, if one is going in, goes on. */
    @Override
    public void cancel() {
        ended = true;
    }
}
