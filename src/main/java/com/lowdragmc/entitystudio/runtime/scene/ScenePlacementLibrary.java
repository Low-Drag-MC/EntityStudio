package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A scene's placements, asked from a script (doc 65 §10.26): the scenes put into the script's level, found by where
 * they are, by the scene, by an entity that came with one; their anchors' places; the entities their objects became;
 * the objects kept for later brought in; a record let go of. A placement goes by its number (Place Scene says it once
 * the scene is in), a level's own — and never given to another, so one held after it was released finds nothing.
 *
 * <p>Server only: the records are kept there, and a client asking finds nothing.
 */
@ScriptClass(category = "es_scene")
public final class ScenePlacementLibrary {

    /**
     * A placement found, and whether it was.
     *
     * @param placement its number; 0 when none was found
     * @param found     whether one was
     */
    @ScriptStruct
    @ScriptClass(category = "es_scene")
    public record FoundPlacement(@ScriptProperty int placement, @ScriptProperty boolean found) {}

    /**
     * What a placement is: which scene, and the room it fills.
     *
     * @param scene  the scene's id
     * @param boxMin the box's smallest corner
     * @param boxMax the box's largest corner: its last blocks' far faces
     * @param found  whether there is such a placement
     */
    @ScriptStruct
    @ScriptClass(category = "es_scene")
    public record PlacementInfo(
            @ScriptProperty String scene,
            @ScriptProperty Vector3f boxMin,
            @ScriptProperty Vector3f boxMax,
            @ScriptProperty boolean found) {}

    /**
     * An anchor of a placed scene, where the placement put it.
     *
     * @param name     its name
     * @param tags     its tags
     * @param location where it stands
     * @param rotation which way it faces: pitch, yaw, roll in degrees, as Get World Rotation has them
     */
    @ScriptStruct
    @ScriptClass(category = "es_scene")
    public record AnchorPoint(
            @ScriptProperty String name,
            @ScriptProperty List<String> tags,
            @ScriptProperty Vector3f location,
            @ScriptProperty Vector3f rotation) {}

    /**
     * An anchor found by its name, and whether it was.
     *
     * @param location where it stands; zero when none was found
     * @param rotation which way it faces: pitch, yaw, roll in degrees, as Get World Rotation has them
     * @param tags     its tags
     * @param found    whether there is one of that name
     */
    @ScriptStruct
    @ScriptClass(category = "es_scene")
    public record FoundAnchor(
            @ScriptProperty Vector3f location,
            @ScriptProperty Vector3f rotation,
            @ScriptProperty List<String> tags,
            @ScriptProperty boolean found) {}

    private ScenePlacementLibrary() {}

    /**
     * The placement an entity came in with: one of its scene's objects, or one kept for later and brought in since.
     * Not found for any other entity, or once that placement is released.
     *
     * @param actor the entity; unwired, the script's own
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "arena", "came", "from"})
    @ScriptPin(split = true)
    public static FoundPlacement getScenePlacementOf(ScriptContext run, @ScriptPin(defaultToSelf = true) Entity actor) {
        ScenePlacements placements = placementsOf(run);
        Optional<ScenePlacement> found =
                placements == null || actor == null ? Optional.empty() : placements.placementOf(actor);
        return found.map(placement -> new FoundPlacement(placement.id(), true))
                .orElseGet(() -> new FoundPlacement(0, false));
    }

    /**
     * The placements whose room holds a point, newest first: the one put in last is on top.
     *
     * @param location the point
     * @return their numbers
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "find", "where", "inside"})
    public static List<Integer> findScenePlacementsAt(ScriptContext run, Vector3fc location) {
        ScenePlacements placements = placementsOf(run);
        return placements == null
                ? List.of()
                : ids(placements.at(BlockPos.containing(location.x(), location.y(), location.z())));
    }

    /**
     * The placements of a scene still kept, newest first.
     *
     * @param scene the scene
     * @return their numbers
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "find", "all"})
    public static List<Integer> findScenePlacementsOfScene(
            ScriptContext run, @ScriptPin(kind = "asset:" + ESAssetKinds.SCENE_ID) String scene) {
        ScenePlacements placements = placementsOf(run);
        ResourceLocation id = ResourceLocation.tryParse(scene == null ? "" : scene);
        return placements == null || id == null ? List.of() : ids(placements.ofScene(id));
    }

    /**
     * Which scene a placement is of, and the room it fills.
     *
     * @param placement its number
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "bounds", "box", "size"})
    @ScriptPin(split = true)
    public static PlacementInfo getScenePlacementInfo(ScriptContext run, int placement) {
        ScenePlacement found = placement(run, placement);
        if (found == null) {
            return new PlacementInfo("", new Vector3f(), new Vector3f(), false);
        }
        BoundingBox box = found.box();
        return new PlacementInfo(
                found.scene().toString(),
                new Vector3f(box.minX(), box.minY(), box.minZ()),
                new Vector3f(box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1),
                true);
    }

    /**
     * A placed scene's anchor, by its name — the first of that name: where it stands and which way it faces. A point
     * to walk to (AI MoveTo's Destination), to put something at, to look from. Read once, it stays good after the
     * placement is released.
     *
     * @param placement its number
     * @param name      the anchor's name
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "anchor", "point", "spot", "marker", "waypoint"})
    @ScriptPin(split = true)
    public static FoundAnchor getSceneAnchor(ScriptContext run, int placement, String name) {
        ScenePlacement found = placement(run, placement);
        Optional<ScenePlacement.Anchor> anchor = found == null || name == null ? Optional.empty() : found.anchor(name);
        if (anchor.isEmpty()) {
            return new FoundAnchor(new Vector3f(), new Vector3f(), List.of(), false);
        }
        AnchorPoint point = pointOf(anchor.get());
        return new FoundAnchor(point.location(), point.rotation(), point.tags(), true);
    }

    /**
     * A placed scene's anchors tagged a tag, in the scene's order — every one with the tag left blank: a patrol's
     * points, a wave's spawn spots.
     *
     * @param placement its number
     * @param tag       the tag they all have; blank for every anchor
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "anchor", "points", "spots", "markers", "waypoints"})
    public static List<AnchorPoint> getSceneAnchors(ScriptContext run, int placement, String tag) {
        ScenePlacement found = placement(run, placement);
        if (found == null) {
            return List.of();
        }
        List<ScenePlacement.Anchor> anchors = tag == null || tag.isEmpty() ? found.anchors() : found.anchorsTagged(tag);
        return anchors.stream().map(ScenePlacementLibrary::pointOf).toList();
    }

    /**
     * The entities a placed scene's objects became, that are loaded now — those of a name, of a tag, or both; every
     * one with both left blank. One kept for later is among them once it is brought in.
     *
     * @param placement its number
     * @param name      their own name; blank for any
     * @param tag       a tag they have; blank for any
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "objects", "entities", "find", "boss"})
    public static List<Entity> getSceneObjects(ScriptContext run, int placement, String name, String tag) {
        ScenePlacement found = placement(run, placement);
        ServerLevel level = run.level() instanceof ServerLevel server ? server : null;
        if (found == null || level == null) {
            return List.of();
        }
        return found.loaded(
                level,
                entity -> (blank(name) || name.equals(ScenePlacing.nameOf(entity)))
                        && (blank(tag) || entity.getTags().contains(tag)));
    }

    /**
     * Brings in the objects a placed scene kept for later — those of a name, of a tag, or both; every one with both
     * left blank — where the placement put them. Each comes in once: from then on it is one of the placement's objects.
     * Nothing comes once the placement is released.
     *
     * @param placement its number
     * @param name      their own name; blank for any
     * @param tag       a tag they have; blank for any
     * @return the entities brought in
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"scene", "spawn", "later", "wave", "boss", "bring"})
    public static List<Entity> spawnSceneObjects(ScriptContext run, int placement, String name, String tag) {
        ScenePlacement found = placement(run, placement);
        if (found == null || !(run.level() instanceof ServerLevel level)) {
            return List.of();
        }
        return found.spawn(
                level,
                kept -> (blank(name) || name.equals(kept.name()))
                        && (blank(tag) || kept.tags().contains(tag)));
    }

    /**
     * Lets go of a placement's record: read what is needed of it first — its anchors' places stay good — or keep it
     * for as long as the scene is played, and let go after. What it put in stays in the world; the objects it kept for
     * later and has not brought in go with it.
     *
     * @param placement its number
     * @return whether there was one to let go of
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"scene", "release", "forget", "unload", "done"})
    public static boolean releaseScenePlacement(ScriptContext run, int placement) {
        ScenePlacements placements = placementsOf(run);
        return placements != null && placements.release(placement);
    }

    @Nullable
    private static ScenePlacements placementsOf(ScriptContext run) {
        return run.level() instanceof ServerLevel level ? ScenePlacements.of(level) : null;
    }

    @Nullable
    private static ScenePlacement placement(ScriptContext run, int id) {
        ScenePlacements placements = placementsOf(run);
        return placements == null ? null : placements.get(id).orElse(null);
    }

    private static AnchorPoint pointOf(ScenePlacement.Anchor anchor) {
        return new AnchorPoint(
                anchor.name(),
                anchor.tags(),
                new Vector3f((float) anchor.pos().x, (float) anchor.pos().y, (float) anchor.pos().z),
                // the level's turn about Y is Minecraft's yaw the other way round, as an entity's is (Get World
                // Rotation): fed to Set World Rotation or a spawn, it faces as the anchor does
                new Vector3f(anchor.pitch(), -anchor.yaw(), 0f));
    }

    private static List<Integer> ids(List<ScenePlacement> placements) {
        List<Integer> ids = new ArrayList<>(placements.size());
        placements.forEach(placement -> ids.add(placement.id()));
        return ids;
    }

    private static boolean blank(@Nullable String text) {
        return text == null || text.isEmpty();
    }
}
