package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * A scene's placements, asked from a script (doc 65 §10.26, §10.27): the scenes put into the script's level, found by
 * where they are, by the scene, by an entity that came with one; their anchors' places; the entities their objects
 * became; the objects kept for later brought in; a record let go of. A placement is the one Place Scene hands over, or
 * one found — kept by a variable for as long as the script needs it. One placed keeping no record is found by nothing:
 * only the one handed over has it.
 *
 * <p>Server only: the placements are put in there, and a client asking finds nothing.
 */
@ScriptClass(category = "es_scene")
public final class ScenePlacementLibrary {

    /**
     * A placement found, and whether it was.
     *
     * @param placement the placement; none when none was found
     * @param found     whether one was
     */
    @ScriptStruct
    @ScriptClass(category = "es_scene")
    public record FoundPlacement(@ScriptProperty @Nullable ScenePlacement placement, @ScriptProperty boolean found) {}

    /**
     * What a placement is: which scene, the room it fills, and whether its record is kept.
     *
     * @param scene    the scene's id
     * @param boxMin   the box's smallest corner
     * @param boxMax   the box's largest corner: its last blocks' far faces
     * @param number   its number, as {@code /es scene placements} lists it; 0 when it keeps no record
     * @param recorded whether its record is kept in the level — found by where it is and by its entities; not once
     *                 released, nor for one placed keeping none
     */
    @ScriptStruct
    @ScriptClass(category = "es_scene")
    public record PlacementInfo(
            @ScriptProperty String scene,
            @ScriptProperty Vector3d boxMin,
            @ScriptProperty Vector3d boxMax,
            @ScriptProperty int number,
            @ScriptProperty boolean recorded) {}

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
            @ScriptProperty Vector3d location,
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
            @ScriptProperty Vector3d location,
            @ScriptProperty Vector3f rotation,
            @ScriptProperty List<String> tags,
            @ScriptProperty boolean found) {}

    private ScenePlacementLibrary() {}

    /**
     * The placement an entity came in with: one of its scene's objects, or one kept for later and brought in since.
     * Not found for any other entity, once that placement is released, or when it was placed keeping no record.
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
        return new FoundPlacement(found.orElse(null), found.isPresent());
    }

    /**
     * The placements kept whose room holds a point, newest first: the one put in last is on top.
     *
     * @param location the point
     * @return the placements
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "find", "where", "inside"})
    public static List<ScenePlacement> findScenePlacementsAt(ScriptContext run, Vector3dc location) {
        ScenePlacements placements = placementsOf(run);
        return placements == null
                ? List.of()
                : placements.at(BlockPos.containing(location.x(), location.y(), location.z()));
    }

    /**
     * The placements of a scene still kept, newest first.
     *
     * @param scene the scene
     * @return the placements
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "find", "all"})
    public static List<ScenePlacement> findScenePlacementsOfScene(
            ScriptContext run, @ScriptPin(kind = "asset:" + ESAssetKinds.SCENE_ID) String scene) {
        ScenePlacements placements = placementsOf(run);
        ResourceLocation id = ResourceLocation.tryParse(scene == null ? "" : scene);
        return placements == null || id == null ? List.of() : placements.ofScene(id);
    }

    /**
     * Which scene a placement is of, the room it fills, and whether its record is kept.
     *
     * @param placement the placement
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "bounds", "box", "size", "number"})
    @ScriptPin(split = true)
    public static PlacementInfo getScenePlacementInfo(@Nullable ScenePlacement placement) {
        if (placement == null) {
            return new PlacementInfo("", new Vector3d(), new Vector3d(), 0, false);
        }
        BoundingBox box = placement.box();
        return new PlacementInfo(
                placement.scene().toString(),
                new Vector3d(box.minX(), box.minY(), box.minZ()),
                new Vector3d(box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1),
                placement.id(),
                placement.recorded());
    }

    /**
     * A placed scene's anchor, by its name — the first of that name: where it stands and which way it faces. A point
     * to walk to (AI MoveTo's Destination), to put something at, to look from. Read once, it stays good after the
     * placement is released.
     *
     * @param placement the placement
     * @param name      the anchor's name
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "anchor", "point", "spot", "marker", "waypoint"})
    @ScriptPin(split = true)
    public static FoundAnchor getSceneAnchor(@Nullable ScenePlacement placement, String name) {
        Optional<ScenePlacement.Anchor> anchor =
                placement == null || name == null ? Optional.empty() : placement.anchor(name);
        if (anchor.isEmpty()) {
            return new FoundAnchor(new Vector3d(), new Vector3f(), List.of(), false);
        }
        AnchorPoint point = pointOf(anchor.get());
        return new FoundAnchor(point.location(), point.rotation(), point.tags(), true);
    }

    /**
     * A placed scene's anchors tagged a tag, in the scene's order — every one with the tag left blank: a patrol's
     * points, a wave's spawn spots.
     *
     * @param placement the placement
     * @param tag       the tag they all have; blank for every anchor
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "anchor", "points", "spots", "markers", "waypoints"})
    public static List<AnchorPoint> getSceneAnchors(@Nullable ScenePlacement placement, String tag) {
        if (placement == null) {
            return List.of();
        }
        List<ScenePlacement.Anchor> anchors = blank(tag) ? placement.anchors() : placement.anchorsTagged(tag);
        return anchors.stream().map(ScenePlacementLibrary::pointOf).toList();
    }

    /**
     * The entities a placed scene's objects became, that are loaded now — those of a name, of a tag, or both; every
     * one with both left blank. One kept for later is among them once it is brought in.
     *
     * @param placement the placement
     * @param name      their own name; blank for any
     * @param tag       a tag they have; blank for any
     */
    @ScriptCallable(
            pure = true,
            keywords = {"scene", "objects", "entities", "find", "boss"})
    public static List<Entity> getSceneObjects(
            ScriptContext run, @Nullable ScenePlacement placement, String name, String tag) {
        if (placement == null || !(run.level() instanceof ServerLevel level)) {
            return List.of();
        }
        return placement.loaded(
                level,
                entity -> (blank(name) || name.equals(ScenePlacing.nameOf(entity)))
                        && (blank(tag) || entity.getTags().contains(tag)));
    }

    /**
     * Brings in the objects a placed scene kept for later — those of a name, of a tag, or both; every one with both
     * left blank — where the placement put them. Each comes in once: from then on it is one of the placement's objects.
     * Nothing comes once the placement is released, nor into another level than its own.
     *
     * @param placement the placement
     * @param name      their own name; blank for any
     * @param tag       a tag they have; blank for any
     * @return the entities brought in
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"scene", "spawn", "later", "wave", "boss", "bring"})
    public static List<Entity> spawnSceneObjects(
            ScriptContext run, @Nullable ScenePlacement placement, String name, String tag) {
        if (placement == null || !(run.level() instanceof ServerLevel level)) {
            return List.of();
        }
        return placement.spawn(
                level,
                kept -> (blank(name) || name.equals(kept.name()))
                        && (blank(tag) || kept.tags().contains(tag)));
    }

    /**
     * Lets go of a placement's record: read what is needed of it first — its anchors' places stay good — or keep it
     * for as long as the scene is played, and let go after. What it put in stays in the world; the objects it kept for
     * later and has not brought in go with it. One placed keeping no record has none to let go of: it is let go of
     * with the last variable that holds it.
     *
     * @param placement the placement
     * @return whether it had a record kept to let go of
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"scene", "release", "forget", "unload", "done"})
    public static boolean releaseScenePlacement(@Nullable ScenePlacement placement) {
        return placement != null && placement.release();
    }

    @Nullable
    private static ScenePlacements placementsOf(ScriptContext run) {
        return run.level() instanceof ServerLevel level ? ScenePlacements.of(level) : null;
    }

    private static AnchorPoint pointOf(ScenePlacement.Anchor anchor) {
        return new AnchorPoint(
                anchor.name(),
                anchor.tags(),
                new Vector3d(anchor.pos().x, anchor.pos().y, anchor.pos().z),
                // the anchor keeps Minecraft's yaw and pitch; a script gets a rotation (doc 84), so that fed to Set
                // World Rotation or a spawn, a thing's front faces as the anchor does
                ESTransform.degrees(Orientation.toRotation(anchor.yaw(), anchor.pitch(), 0f, new Quaternionf())));
    }

    private static boolean blank(@Nullable String text) {
        return text == null || text.isEmpty();
    }
}
