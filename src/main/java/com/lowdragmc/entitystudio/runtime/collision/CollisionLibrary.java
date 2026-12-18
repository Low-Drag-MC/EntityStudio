package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3dc;
import org.joml.Vector3fc;

/**
 * Traces and overlaps from a script — Unreal's Kismet traces and overlaps, each shape in Unreal's three families: By
 * Channel (whoever does not ignore a channel), For Objects (whoever is one of some object types, responses unasked)
 * and By Profile (asked as a profile's object type, answered with its table). Thin shells over {@link Collision}, the
 * Java API.
 *
 * <p>Ours, beside Unreal's:
 * <ul>
 *   <li>a trace answers single and multi at once ({@link TraceResults}): every hit up to the first blocker, that one,
 *       and whether there was one, where Unreal has a Single and a Multi of each;</li>
 *   <li>By Channel and By Profile take Only Object Types too (meet only these types, still asking as the channel or
 *       the profile): an attack that should only ever cut hurt boxes needs both, where Unreal's filters are one or the
 *       other;</li>
 *   <li>the overlaps come in all three families, where Unreal's are For Objects only; centre on an object (this
 *       script's own when unwired) when no place is given; and take Ignore Self and the four debug pins, which Unreal's
 *       overlaps have none of;</li>
 *   <li>a capsule trace turns its capsule (Orientation), where Unreal's stands upright;</li>
 *   <li>a capsule's Half Height is its straight section, the caps on top of it, where Unreal's includes the caps.</li>
 * </ul>
 *
 * <p>Unreal's, not here: Trace Complex (a block is met by its collision shape only) and the overlaps' Actor Class
 * Filter. For Objects with no object type finds nothing, as Unreal's does ({@code LineTraceSingleForObjects} returns
 * on the invalid filter an empty list makes).
 *
 * <p>Asking is not deciding: these run wherever the script runs, both sides. Gate the consequence on authority, not
 * the question. A query is tagged with its function's name, so {@code /es collision tracetag lineTraceByChannel} draws
 * every one of them.
 */
@ScriptClass(category = "es_collision")
public final class CollisionLibrary {

    /** Unreal's Trace Color and Trace Hit Color, as pin defaults. */
    private static final String RED = DebugDraw.RED_PIN;

    private static final String GREEN = DebugDraw.GREEN_PIN;

    private CollisionLibrary() {}

    // ---- line ----

    /**
     * Whoever a line between two points meets, asking a channel: the first thing that blocks it, and everything met
     * up to there, from one trace.
     *
     * <p>Hit is "something blocked", not "something was met": an attack overlaps a hurt box, so a trace by the
     * attack channel straight through a body says no and still lists the body in Hits. Use Line Trace For Objects when
     * every hit should count — every one of its hits blocks.
     *
     * <p>Precise first: an entity with a live volume this trace does not ignore is met only by its volumes, never by
     * its box, so a trace that passes between its volumes misses it. The box answers only for an entity with no such
     * volume — a vanilla mob, or a rig the server is not posing.
     *
     * @param start           where it starts, in the level
     * @param end             where it ends, in the level
     * @param traceChannel    the channel it asks: whoever does not ignore it is met. Vanilla Aim by default, which
     *                        blocks and creatures both stop; Visibility passes through every creature
     * @param onlyObjectTypes meet only these object types, still asking the channel; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it met
     * @param drawTime        how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Line Trace By Channel, single and multi in one.
     */
    @ScriptCallable(keywords = {"line trace single", "multi line trace", "raycast", "raytrace"})
    @ScriptPin(split = true)
    public static TraceResults lineTraceByChannel(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(kind = "collision_channel", defaultValue = CollisionChannels.VANILLA_AIM_ID) String traceChannel,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "lineTraceByChannel",
                null,
                Collision.NO_TURN,
                start,
                end,
                CollisionQuery.Mode.CHANNEL,
                traceChannel,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Whoever a line between two points meets, of some object types. Every hit blocks, so the first one met is the
     * answer, and Hits lists everything along the line.
     *
     * <p>Unlike the By Channel and By Profile traces, an entity's box is met as well as its volumes, whenever its
     * object type is one of those listed.
     *
     * @param start          where it starts, in the level
     * @param end            where it ends, in the level
     * @param objectTypes    the object types it meets: whoever is one of them, responses unasked
     * @param actorsToIgnore entities left out entirely
     * @param ignoreSelf     leave this script's own body out
     * @param drawDebugType  draw the query: for a frame, for Draw Time, or for good
     * @param traceColor     the colour the query is drawn in
     * @param traceHitColor  the colour of what it met
     * @param drawTime       how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Line Trace For Objects, single and multi in one.
     */
    @ScriptCallable(keywords = {"line trace single for objects", "multi line trace for objects", "raycast"})
    @ScriptPin(split = true)
    public static TraceResults lineTraceForObjects(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(kind = "collision_object_types") String objectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "lineTraceForObjects",
                null,
                Collision.NO_TURN,
                start,
                end,
                CollisionQuery.Mode.OBJECT_TYPES,
                objectTypes,
                "",
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Whoever a line between two points meets, asked as a profile: the first thing that blocks it, and everything met
     * up to there, from one trace.
     *
     * <p>Hit is "something blocked", not "something was met" — see Line Trace By Channel.
     *
     * <p>Precise first: an entity with a live volume this trace does not ignore is met only by its volumes, never by
     * its box, so a trace that passes between its volumes misses it. The box answers only for an entity with no such
     * volume — a vanilla mob, or a rig the server is not posing.
     *
     * @param start           where it starts, in the level
     * @param end             where it ends, in the level
     * @param profileName     the profile it asks as: its object type, answered with its table
     * @param onlyObjectTypes meet only these object types, still asking as the profile; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it met
     * @param drawTime        how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Line Trace By Profile, single and multi in one.
     */
    @ScriptCallable(keywords = {"line trace single by profile", "multi line trace by profile", "raycast"})
    @ScriptPin(split = true)
    public static TraceResults lineTraceByProfile(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(kind = "collision_profile") String profileName,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "lineTraceByProfile",
                null,
                Collision.NO_TURN,
                start,
                end,
                CollisionQuery.Mode.PROFILE,
                profileName,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    // ---- sphere ----

    /**
     * Whoever a sphere travelling between two points meets, asking a channel.
     *
     * <p>Blocks, volumes and entities' boxes are all met by the whole sphere.
     *
     * @param start           where its centre starts, in the level
     * @param end             where its centre ends, in the level
     * @param radius          its radius, blocks
     * @param traceChannel    the channel it asks: whoever does not ignore it is met. Vanilla Aim by default, which
     *                        blocks and creatures both stop; Visibility passes through every creature
     * @param onlyObjectTypes meet only these object types, still asking the channel; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it met
     * @param drawTime        how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Sphere Trace By Channel.
     */
    @ScriptCallable(keywords = {"sphere trace single", "multi sphere trace", "sweep"})
    @ScriptPin(split = true)
    public static TraceResults sphereTraceByChannel(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(defaultValue = "0.5") float radius,
            @ScriptPin(kind = "collision_channel", defaultValue = CollisionChannels.VANILLA_AIM_ID) String traceChannel,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "sphereTraceByChannel",
                EsShape.sphere(radius),
                Collision.NO_TURN,
                start,
                end,
                CollisionQuery.Mode.CHANNEL,
                traceChannel,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Whoever a sphere travelling between two points meets, of some object types.
     *
     * <p>Blocks, volumes and entities' boxes are all met by the whole sphere.
     *
     * @param start          where its centre starts, in the level
     * @param end            where its centre ends, in the level
     * @param radius         its radius, blocks
     * @param objectTypes    the object types it meets: whoever is one of them, responses unasked
     * @param actorsToIgnore entities left out entirely
     * @param ignoreSelf     leave this script's own body out
     * @param drawDebugType  draw the query: for a frame, for Draw Time, or for good
     * @param traceColor     the colour the query is drawn in
     * @param traceHitColor  the colour of what it met
     * @param drawTime       how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Sphere Trace For Objects.
     */
    @ScriptCallable(keywords = {"sphere trace single for objects", "multi sphere trace for objects", "sweep"})
    @ScriptPin(split = true)
    public static TraceResults sphereTraceForObjects(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(defaultValue = "0.5") float radius,
            @ScriptPin(kind = "collision_object_types") String objectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "sphereTraceForObjects",
                EsShape.sphere(radius),
                Collision.NO_TURN,
                start,
                end,
                CollisionQuery.Mode.OBJECT_TYPES,
                objectTypes,
                "",
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Whoever a sphere travelling between two points meets, asked as a profile.
     *
     * <p>Blocks, volumes and entities' boxes are all met by the whole sphere.
     *
     * @param start           where its centre starts, in the level
     * @param end             where its centre ends, in the level
     * @param radius          its radius, blocks
     * @param profileName     the profile it asks as: its object type, answered with its table
     * @param onlyObjectTypes meet only these object types, still asking as the profile; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it met
     * @param drawTime        how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Sphere Trace By Profile.
     */
    @ScriptCallable(keywords = {"sphere trace single by profile", "multi sphere trace by profile", "sweep"})
    @ScriptPin(split = true)
    public static TraceResults sphereTraceByProfile(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(defaultValue = "0.5") float radius,
            @ScriptPin(kind = "collision_profile") String profileName,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "sphereTraceByProfile",
                EsShape.sphere(radius),
                Collision.NO_TURN,
                start,
                end,
                CollisionQuery.Mode.PROFILE,
                profileName,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    // ---- box ----

    /**
     * Whoever a box travelling between two points meets, asking a channel.
     *
     * <p>Blocks, volumes and entities' boxes are all met by the whole shape.
     *
     * @param start           where its centre starts, in the level
     * @param end             where its centre ends, in the level
     * @param halfSize        half its size on each axis, blocks
     * @param orientation     degrees about x (pitch), y (yaw) and z (roll), turned yaw first
     * @param traceChannel    the channel it asks: whoever does not ignore it is met. Vanilla Aim by default, which
     *                        blocks and creatures both stop; Visibility passes through every creature
     * @param onlyObjectTypes meet only these object types, still asking the channel; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it met
     * @param drawTime        how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Box Trace By Channel.
     */
    @ScriptCallable(keywords = {"box trace single", "multi box trace", "sweep"})
    @ScriptPin(split = true)
    public static TraceResults boxTraceByChannel(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(defaultValue = "0.5, 0.5, 0.5") Vector3fc halfSize,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_channel", defaultValue = CollisionChannels.VANILLA_AIM_ID) String traceChannel,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "boxTraceByChannel",
                box(halfSize),
                turn(orientation),
                start,
                end,
                CollisionQuery.Mode.CHANNEL,
                traceChannel,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Whoever a box travelling between two points meets, of some object types.
     *
     * <p>Blocks, volumes and entities' boxes are all met by the whole shape.
     *
     * @param start          where its centre starts, in the level
     * @param end            where its centre ends, in the level
     * @param halfSize       half its size on each axis, blocks
     * @param orientation    degrees about x (pitch), y (yaw) and z (roll), turned yaw first
     * @param objectTypes    the object types it meets: whoever is one of them, responses unasked
     * @param actorsToIgnore entities left out entirely
     * @param ignoreSelf     leave this script's own body out
     * @param drawDebugType  draw the query: for a frame, for Draw Time, or for good
     * @param traceColor     the colour the query is drawn in
     * @param traceHitColor  the colour of what it met
     * @param drawTime       how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Box Trace For Objects.
     */
    @ScriptCallable(keywords = {"box trace single for objects", "multi box trace for objects", "sweep"})
    @ScriptPin(split = true)
    public static TraceResults boxTraceForObjects(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(defaultValue = "0.5, 0.5, 0.5") Vector3fc halfSize,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_object_types") String objectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "boxTraceForObjects",
                box(halfSize),
                turn(orientation),
                start,
                end,
                CollisionQuery.Mode.OBJECT_TYPES,
                objectTypes,
                "",
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Whoever a box travelling between two points meets, asked as a profile.
     *
     * <p>Blocks, volumes and entities' boxes are all met by the whole shape.
     *
     * @param start           where its centre starts, in the level
     * @param end             where its centre ends, in the level
     * @param halfSize        half its size on each axis, blocks
     * @param orientation     degrees about x (pitch), y (yaw) and z (roll), turned yaw first
     * @param profileName     the profile it asks as: its object type, answered with its table
     * @param onlyObjectTypes meet only these object types, still asking as the profile; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it met
     * @param drawTime        how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Box Trace By Profile.
     */
    @ScriptCallable(keywords = {"box trace single by profile", "multi box trace by profile", "sweep"})
    @ScriptPin(split = true)
    public static TraceResults boxTraceByProfile(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(defaultValue = "0.5, 0.5, 0.5") Vector3fc halfSize,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_profile") String profileName,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "boxTraceByProfile",
                box(halfSize),
                turn(orientation),
                start,
                end,
                CollisionQuery.Mode.PROFILE,
                profileName,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    // ---- capsule ----

    /**
     * Whoever a capsule travelling between two points meets, asking a channel.
     *
     * <p>Blocks, volumes and entities' boxes are all met by the whole shape.
     *
     * @param start           where its centre starts, in the level
     * @param end             where its centre ends, in the level
     * @param radius          its radius, blocks
     * @param halfHeight      half its straight section, blocks — the caps sit on top of it
     * @param orientation     degrees about x (pitch), y (yaw) and z (roll), turned yaw first; its axis is its own up
     * @param traceChannel    the channel it asks: whoever does not ignore it is met. Vanilla Aim by default, which
     *                        blocks and creatures both stop; Visibility passes through every creature
     * @param onlyObjectTypes meet only these object types, still asking the channel; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it met
     * @param drawTime        how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Capsule Trace By Channel.
     */
    @ScriptCallable(keywords = {"capsule trace single", "multi capsule trace", "sweep"})
    @ScriptPin(split = true)
    public static TraceResults capsuleTraceByChannel(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(defaultValue = "0.3") float radius,
            @ScriptPin(defaultValue = "0.5") float halfHeight,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_channel", defaultValue = CollisionChannels.VANILLA_AIM_ID) String traceChannel,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "capsuleTraceByChannel",
                EsShape.capsule(radius, halfHeight),
                turn(orientation),
                start,
                end,
                CollisionQuery.Mode.CHANNEL,
                traceChannel,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Whoever a capsule travelling between two points meets, of some object types.
     *
     * <p>Blocks, volumes and entities' boxes are all met by the whole shape.
     *
     * @param start          where its centre starts, in the level
     * @param end            where its centre ends, in the level
     * @param radius         its radius, blocks
     * @param halfHeight     half its straight section, blocks — the caps sit on top of it
     * @param orientation    degrees about x (pitch), y (yaw) and z (roll), turned yaw first; its axis is its own up
     * @param objectTypes    the object types it meets: whoever is one of them, responses unasked
     * @param actorsToIgnore entities left out entirely
     * @param ignoreSelf     leave this script's own body out
     * @param drawDebugType  draw the query: for a frame, for Draw Time, or for good
     * @param traceColor     the colour the query is drawn in
     * @param traceHitColor  the colour of what it met
     * @param drawTime       how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Capsule Trace For Objects.
     */
    @ScriptCallable(keywords = {"capsule trace single for objects", "multi capsule trace for objects", "sweep"})
    @ScriptPin(split = true)
    public static TraceResults capsuleTraceForObjects(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(defaultValue = "0.3") float radius,
            @ScriptPin(defaultValue = "0.5") float halfHeight,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_object_types") String objectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "capsuleTraceForObjects",
                EsShape.capsule(radius, halfHeight),
                turn(orientation),
                start,
                end,
                CollisionQuery.Mode.OBJECT_TYPES,
                objectTypes,
                "",
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Whoever a capsule travelling between two points meets, asked as a profile.
     *
     * <p>Blocks, volumes and entities' boxes are all met by the whole shape.
     *
     * @param start           where its centre starts, in the level
     * @param end             where its centre ends, in the level
     * @param radius          its radius, blocks
     * @param halfHeight      half its straight section, blocks — the caps sit on top of it
     * @param orientation     degrees about x (pitch), y (yaw) and z (roll), turned yaw first; its axis is its own up
     * @param profileName     the profile it asks as: its object type, answered with its table
     * @param onlyObjectTypes meet only these object types, still asking as the profile; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it met
     * @param drawTime        how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Capsule Trace By Profile.
     */
    @ScriptCallable(keywords = {"capsule trace single by profile", "multi capsule trace by profile", "sweep"})
    @ScriptPin(split = true)
    public static TraceResults capsuleTraceByProfile(
            ScriptContext run,
            Vector3dc start,
            Vector3dc end,
            @ScriptPin(defaultValue = "0.3") float radius,
            @ScriptPin(defaultValue = "0.5") float halfHeight,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_profile") String profileName,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return trace(
                run,
                "capsuleTraceByProfile",
                EsShape.capsule(radius, halfHeight),
                turn(orientation),
                start,
                end,
                CollisionQuery.Mode.PROFILE,
                profileName,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    // ---- sphere overlaps ----

    /**
     * Every entity in a sphere, of some object types.
     *
     * <p>A radius has no facing in it: an attack that should only hit what is in front wants the character's own
     * attack volume, through Attack Overlap, which is directional because the blade is.
     *
     * @param around         what the sphere sits on while Sphere Pos is left at zero; unwired, this script's own object
     * @param spherePos      where the sphere is, in the level; zero, wired or not,
     *                       is on Around — to ask at the world's origin itself, give a hair off it
     * @param sphereRadius   its radius, blocks
     * @param objectTypes    the object types it finds: whoever is one of them, responses unasked
     * @param actorsToIgnore entities left out entirely
     * @param ignoreSelf     leave this script's own body out
     * @param drawDebugType  draw the query: for a frame, for Draw Time, or for good
     * @param traceColor     the colour the query is drawn in
     * @param traceHitColor  the colour of what it found
     * @param drawTime       how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Sphere Overlap Actors.
     */
    @ScriptCallable(keywords = {"area", "radius"})
    @ScriptPin(split = true)
    public static OverlapResults sphereOverlapActors(
            ScriptContext run,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject around,
            Vector3dc spherePos,
            @ScriptPin(defaultValue = "3") float sphereRadius,
            @ScriptPin(kind = "collision_object_types") String objectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return overlap(
                run,
                "sphereOverlapActors",
                sphere(sphereRadius),
                Collision.NO_TURN,
                around,
                spherePos,
                CollisionQuery.Mode.OBJECT_TYPES,
                objectTypes,
                "",
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Every entity in a sphere that does not ignore a channel — Sphere Overlap Actors, asking a channel.
     *
     * <p>A radius has no facing in it: an attack that should only hit what is in front wants the character's own
     * attack volume, through Attack Overlap, which is directional because the blade is.
     *
     * @param around          what the sphere sits on while Sphere Pos is left at zero; unwired, this script's own
     *                        object
     * @param spherePos       where the sphere is, in the level; zero, wired or not,
     *                        is on Around — to ask at the world's origin itself, give a hair off it
     * @param sphereRadius    its radius, blocks
     * @param channel         the channel it asks: whoever does not ignore it is found
     * @param onlyObjectTypes find only these object types, still asking the channel; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it found
     * @param drawTime        how long a Draw Time drawing stays, seconds
     */
    @ScriptCallable(keywords = {"area", "radius"})
    @ScriptPin(split = true)
    public static OverlapResults sphereOverlapActorsByChannel(
            ScriptContext run,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject around,
            Vector3dc spherePos,
            @ScriptPin(defaultValue = "3") float sphereRadius,
            @ScriptPin(kind = "collision_channel", defaultValue = CollisionChannels.ATTACK_ID) String channel,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return overlap(
                run,
                "sphereOverlapActorsByChannel",
                sphere(sphereRadius),
                Collision.NO_TURN,
                around,
                spherePos,
                CollisionQuery.Mode.CHANNEL,
                channel,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Every entity in a sphere, asked as a profile — Sphere Overlap Actors, asking as a profile.
     *
     * <p>A radius has no facing in it: an attack that should only hit what is in front wants the character's own
     * attack volume, through Attack Overlap, which is directional because the blade is.
     *
     * @param around          what the sphere sits on while Sphere Pos is left at zero; unwired, this script's own
     *                        object
     * @param spherePos       where the sphere is, in the level; zero, wired or not,
     *                        is on Around — to ask at the world's origin itself, give a hair off it
     * @param sphereRadius    its radius, blocks
     * @param profileName     the profile it asks as: its object type, answered with its table
     * @param onlyObjectTypes find only these object types, still asking as the profile; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it found
     * @param drawTime        how long a Draw Time drawing stays, seconds
     */
    @ScriptCallable(keywords = {"area", "radius"})
    @ScriptPin(split = true)
    public static OverlapResults sphereOverlapActorsByProfile(
            ScriptContext run,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject around,
            Vector3dc spherePos,
            @ScriptPin(defaultValue = "3") float sphereRadius,
            @ScriptPin(kind = "collision_profile") String profileName,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return overlap(
                run,
                "sphereOverlapActorsByProfile",
                sphere(sphereRadius),
                Collision.NO_TURN,
                around,
                spherePos,
                CollisionQuery.Mode.PROFILE,
                profileName,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    // ---- box overlaps ----

    /**
     * Every entity in a box, of some object types.
     *
     * @param around         what the box sits on while Box Pos is left at zero; unwired, this script's own object
     * @param boxPos         where the box's centre is, in the level; zero, wired or not,
     *                       is on Around — to ask at the world's origin itself, give a hair off it
     * @param boxExtent      half its size on each axis, blocks
     * @param orientation    degrees about x (pitch), y (yaw) and z (roll), turned yaw first
     * @param objectTypes    the object types it finds: whoever is one of them, responses unasked
     * @param actorsToIgnore entities left out entirely
     * @param ignoreSelf     leave this script's own body out
     * @param drawDebugType  draw the query: for a frame, for Draw Time, or for good
     * @param traceColor     the colour the query is drawn in
     * @param traceHitColor  the colour of what it found
     * @param drawTime       how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Box Overlap Actors With Orientation.
     */
    @ScriptCallable(keywords = {"area", "box overlap actors with orientation"})
    @ScriptPin(split = true)
    public static OverlapResults boxOverlapActors(
            ScriptContext run,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject around,
            Vector3dc boxPos,
            @ScriptPin(defaultValue = "1, 1, 1") Vector3fc boxExtent,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_object_types") String objectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return overlap(
                run,
                "boxOverlapActors",
                box(boxExtent),
                turn(orientation),
                around,
                boxPos,
                CollisionQuery.Mode.OBJECT_TYPES,
                objectTypes,
                "",
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Every entity in a box that does not ignore a channel — Box Overlap Actors, asking a channel.
     *
     * @param around          what the box sits on while Box Pos is left at zero; unwired, this script's own object
     * @param boxPos          where the box's centre is, in the level; zero, wired or not,
     *                        is on Around — to ask at the world's origin itself, give a hair off it
     * @param boxExtent       half its size on each axis, blocks
     * @param orientation     degrees about x (pitch), y (yaw) and z (roll), turned yaw first
     * @param channel         the channel it asks: whoever does not ignore it is found
     * @param onlyObjectTypes find only these object types, still asking the channel; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it found
     * @param drawTime        how long a Draw Time drawing stays, seconds
     */
    @ScriptCallable(keywords = {"area", "box overlap actors with orientation"})
    @ScriptPin(split = true)
    public static OverlapResults boxOverlapActorsByChannel(
            ScriptContext run,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject around,
            Vector3dc boxPos,
            @ScriptPin(defaultValue = "1, 1, 1") Vector3fc boxExtent,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_channel", defaultValue = CollisionChannels.ATTACK_ID) String channel,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return overlap(
                run,
                "boxOverlapActorsByChannel",
                box(boxExtent),
                turn(orientation),
                around,
                boxPos,
                CollisionQuery.Mode.CHANNEL,
                channel,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Every entity in a box, asked as a profile — Box Overlap Actors, asking as a profile.
     *
     * @param around          what the box sits on while Box Pos is left at zero; unwired, this script's own object
     * @param boxPos          where the box's centre is, in the level; zero, wired or not,
     *                        is on Around — to ask at the world's origin itself, give a hair off it
     * @param boxExtent       half its size on each axis, blocks
     * @param orientation     degrees about x (pitch), y (yaw) and z (roll), turned yaw first
     * @param profileName     the profile it asks as: its object type, answered with its table
     * @param onlyObjectTypes find only these object types, still asking as the profile; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it found
     * @param drawTime        how long a Draw Time drawing stays, seconds
     */
    @ScriptCallable(keywords = {"area", "box overlap actors with orientation"})
    @ScriptPin(split = true)
    public static OverlapResults boxOverlapActorsByProfile(
            ScriptContext run,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject around,
            Vector3dc boxPos,
            @ScriptPin(defaultValue = "1, 1, 1") Vector3fc boxExtent,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_profile") String profileName,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return overlap(
                run,
                "boxOverlapActorsByProfile",
                box(boxExtent),
                turn(orientation),
                around,
                boxPos,
                CollisionQuery.Mode.PROFILE,
                profileName,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    // ---- capsule overlaps ----

    /**
     * Every entity in a capsule, of some object types.
     *
     * @param around         what the capsule sits on while Capsule Pos is left at zero; unwired, this script's own
     *                       object
     * @param capsulePos     where the capsule's centre is, in the level; zero, wired or not,
     *                       is on Around — to ask at the world's origin itself, give a hair off it
     * @param radius         its radius, blocks
     * @param halfHeight     half its straight section, blocks — the caps sit on top of it
     * @param orientation    degrees about x (pitch), y (yaw) and z (roll), turned yaw first; its axis is its own up
     * @param objectTypes    the object types it finds: whoever is one of them, responses unasked
     * @param actorsToIgnore entities left out entirely
     * @param ignoreSelf     leave this script's own body out
     * @param drawDebugType  draw the query: for a frame, for Draw Time, or for good
     * @param traceColor     the colour the query is drawn in
     * @param traceHitColor  the colour of what it found
     * @param drawTime       how long a Draw Time drawing stays, seconds
     * @implNote Unreal's Capsule Overlap Actors With Orientation.
     */
    @ScriptCallable(keywords = {"area", "capsule overlap actors with orientation"})
    @ScriptPin(split = true)
    public static OverlapResults capsuleOverlapActors(
            ScriptContext run,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject around,
            Vector3dc capsulePos,
            @ScriptPin(defaultValue = "0.5") float radius,
            @ScriptPin(defaultValue = "1") float halfHeight,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_object_types") String objectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return overlap(
                run,
                "capsuleOverlapActors",
                EsShape.capsule(radius, halfHeight),
                turn(orientation),
                around,
                capsulePos,
                CollisionQuery.Mode.OBJECT_TYPES,
                objectTypes,
                "",
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Every entity in a capsule that does not ignore a channel — Capsule Overlap Actors, asking a channel.
     *
     * @param around          what the capsule sits on while Capsule Pos is left at zero; unwired, this script's own
     *                        object
     * @param capsulePos      where the capsule's centre is, in the level; zero, wired or not,
     *                        is on Around — to ask at the world's origin itself, give a hair off it
     * @param radius          its radius, blocks
     * @param halfHeight      half its straight section, blocks — the caps sit on top of it
     * @param orientation     degrees about x (pitch), y (yaw) and z (roll), turned yaw first; its axis is its own up
     * @param channel         the channel it asks: whoever does not ignore it is found
     * @param onlyObjectTypes find only these object types, still asking the channel; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it found
     * @param drawTime        how long a Draw Time drawing stays, seconds
     */
    @ScriptCallable(keywords = {"area", "capsule overlap actors with orientation"})
    @ScriptPin(split = true)
    public static OverlapResults capsuleOverlapActorsByChannel(
            ScriptContext run,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject around,
            Vector3dc capsulePos,
            @ScriptPin(defaultValue = "0.5") float radius,
            @ScriptPin(defaultValue = "1") float halfHeight,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_channel", defaultValue = CollisionChannels.ATTACK_ID) String channel,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return overlap(
                run,
                "capsuleOverlapActorsByChannel",
                EsShape.capsule(radius, halfHeight),
                turn(orientation),
                around,
                capsulePos,
                CollisionQuery.Mode.CHANNEL,
                channel,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /**
     * Every entity in a capsule, asked as a profile — Capsule Overlap Actors, asking as a profile.
     *
     * @param around          what the capsule sits on while Capsule Pos is left at zero; unwired, this script's own
     *                        object
     * @param capsulePos      where the capsule's centre is, in the level; zero, wired or not,
     *                        is on Around — to ask at the world's origin itself, give a hair off it
     * @param radius          its radius, blocks
     * @param halfHeight      half its straight section, blocks — the caps sit on top of it
     * @param orientation     degrees about x (pitch), y (yaw) and z (roll), turned yaw first; its axis is its own up
     * @param profileName     the profile it asks as: its object type, answered with its table
     * @param onlyObjectTypes find only these object types, still asking as the profile; none for any
     * @param actorsToIgnore  entities left out entirely
     * @param ignoreSelf      leave this script's own body out
     * @param drawDebugType   draw the query: for a frame, for Draw Time, or for good
     * @param traceColor      the colour the query is drawn in
     * @param traceHitColor   the colour of what it found
     * @param drawTime        how long a Draw Time drawing stays, seconds
     */
    @ScriptCallable(keywords = {"area", "capsule overlap actors with orientation"})
    @ScriptPin(split = true)
    public static OverlapResults capsuleOverlapActorsByProfile(
            ScriptContext run,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject around,
            Vector3dc capsulePos,
            @ScriptPin(defaultValue = "0.5") float radius,
            @ScriptPin(defaultValue = "1") float halfHeight,
            Vector3fc orientation,
            @ScriptPin(kind = "collision_profile") String profileName,
            @ScriptPin(kind = "collision_object_types") String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = RED) int traceColor,
            @ScriptPin(kind = "color", defaultValue = GREEN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        return overlap(
                run,
                "capsuleOverlapActorsByProfile",
                EsShape.capsule(radius, halfHeight),
                turn(orientation),
                around,
                capsulePos,
                CollisionQuery.Mode.PROFILE,
                profileName,
                onlyObjectTypes,
                actorsToIgnore,
                ignoreSelf,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    // ---- shared ----

    private static TraceResults trace(
            ScriptContext run,
            String tag,
            @Nullable EsShape shape,
            Quaternionf rotation,
            @Nullable Vector3dc start,
            @Nullable Vector3dc end,
            CollisionQuery.Mode mode,
            @Nullable String filter,
            @Nullable String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            boolean ignoreSelf,
            @Nullable DrawDebugTrace drawDebugType,
            int traceColor,
            int traceHitColor,
            float drawTime) {
        Level level = run.level();
        List<HitResult> hits = new ArrayList<>(2);
        if (level != null) {
            Vec3 from = vec(start);
            Vec3 to = vec(end);
            TraceQuery query = shape == null
                    ? Collision.trace(level, from, to)
                    : Collision.sweep(level, shape, rotation, from, to);
            asked(
                            query,
                            run,
                            tag,
                            mode,
                            filter,
                            onlyObjectTypes,
                            actorsToIgnore,
                            ignoreSelf,
                            drawDebugType,
                            traceColor,
                            traceHitColor,
                            drawTime)
                    .multi(hits);
        }
        return TraceResults.of(hits);
    }

    /** The {@code ...Overlap Actors} functions: entities only, as the name says — blocks are not actors. */
    private static OverlapResults overlap(
            ScriptContext run,
            String tag,
            EsShape shape,
            Quaternionf rotation,
            @Nullable ESObject around,
            @Nullable Vector3dc at,
            CollisionQuery.Mode mode,
            @Nullable String filter,
            @Nullable String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            boolean ignoreSelf,
            @Nullable DrawDebugTrace drawDebugType,
            int traceColor,
            int traceHitColor,
            float drawTime) {
        Level level = run.level();
        Vec3 centre = centre(around, at);
        List<OverlapResult> found = new ArrayList<>(2);
        if (level != null && centre != null) {
            asked(
                            Collision.overlap(level, shape, rotation, centre),
                            run,
                            tag,
                            mode,
                            filter,
                            onlyObjectTypes,
                            actorsToIgnore,
                            ignoreSelf,
                            drawDebugType,
                            traceColor,
                            traceHitColor,
                            drawTime)
                    .world(false)
                    .multi(found);
        }
        return OverlapResults.of(found);
    }

    /**
     * The shape's centre: {@code at} when it holds a place, else where {@code around} is — the object itself, a hand
     * or a muzzle as much as a body's root, as Unreal's actor location is the actor wired.
     *
     * <p>Not "null means unwired": a vector pin left alone hands over its zero, and read as a place, every area attack
     * whose author left it alone went off at the world's origin. So zero is "on Around", wired or not, and a place at
     * the world's origin is asked for a hair off it.
     */
    @Nullable
    private static Vec3 centre(@Nullable ESObject around, @Nullable Vector3dc at) {
        if (at != null && at.lengthSquared() > 0.0) {
            return new Vec3(at.x(), at.y(), at.z());
        }
        var tree = around == null ? null : around.tree();
        return tree == null || tree.level() == null ? null : around.levelPosition(1f);
    }

    private static <Q extends CollisionQuery<Q>> Q asked(
            Q query,
            ScriptContext run,
            String tag,
            CollisionQuery.Mode mode,
            @Nullable String filter,
            @Nullable String onlyObjectTypes,
            @Nullable List<Entity> actorsToIgnore,
            boolean ignoreSelf,
            @Nullable DrawDebugTrace drawDebugType,
            int traceColor,
            int traceHitColor,
            float drawTime) {
        String value = filter == null ? "" : filter.trim();
        switch (mode) {
            case OBJECT_TYPES -> query.byObjectTypes(types(value));
            case PROFILE -> query.byProfile(value);
            default -> query.byChannel(value.isEmpty() ? CollisionChannels.VISIBILITY_ID : value);
        }
        if (mode != CollisionQuery.Mode.OBJECT_TYPES && onlyObjectTypes != null && !onlyObjectTypes.isBlank()) {
            query.onlyObjectTypes(types(onlyObjectTypes.trim()));
        }
        return common(
                query,
                tag,
                ignoreSelf ? run.hostEntity() : null,
                actorsToIgnore,
                drawDebugType,
                traceColor,
                traceHitColor,
                drawTime);
    }

    /** What every query function ends with: who is left out, how it is drawn, and its tag. */
    static <Q extends CollisionQuery<Q>> Q common(
            Q query,
            String tag,
            @Nullable Entity self,
            @Nullable List<Entity> actorsToIgnore,
            @Nullable DrawDebugTrace drawDebugType,
            int traceColor,
            int traceHitColor,
            float drawTime) {
        if (self != null) {
            query.ignore(self);
        }
        if (actorsToIgnore != null) {
            for (Entity ignored : actorsToIgnore) {
                if (ignored != null) {
                    query.ignore(ignored);
                }
            }
        }
        return query.debug(
                        drawDebugType == null ? DrawDebugTrace.NONE : drawDebugType,
                        drawTime,
                        traceColor,
                        traceHitColor)
                .tag(tag);
    }

    /** Object types separated by commas, as the object types pin holds them. */
    static String[] types(String commaSeparated) {
        return commaSeparated.isEmpty() ? new String[0] : commaSeparated.split("\\s*,\\s*");
    }

    private static Vec3 vec(@Nullable Vector3dc value) {
        return value == null ? Vec3.ZERO : new Vec3(value.x(), value.y(), value.z());
    }

    /** A sphere that is there at all: a radius of nothing still asks a speck. */
    private static EsShape sphere(float radius) {
        return EsShape.sphere(Math.max(0.01f, radius));
    }

    /** Half extents as a box. */
    private static EsShape box(@Nullable Vector3fc half) {
        return half == null ? EsShape.box(0.5f, 0.5f, 0.5f) : EsShape.box(half.x(), half.y(), half.z());
    }

    /** Euler degrees, YXZ — the order everything else here turns in. */
    private static Quaternionf turn(@Nullable Vector3fc degrees) {
        if (degrees == null || degrees.lengthSquared() == 0f) {
            return Collision.NO_TURN;
        }
        return new Quaternionf()
                .rotateY((float) Math.toRadians(degrees.y()))
                .rotateX((float) Math.toRadians(degrees.x()))
                .rotateZ((float) Math.toRadians(degrees.z()));
    }
}
