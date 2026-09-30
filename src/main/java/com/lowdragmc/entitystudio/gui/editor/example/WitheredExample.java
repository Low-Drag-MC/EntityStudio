package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraphModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotifyWindow;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.ClampNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.DivideNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MaxNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MinNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DIRECTION;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_B;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_F;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_L;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_R;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.FACING;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.VELOCITY;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>The third example: a character that moves in four directions and dodges, and does nothing
 * else.</b> {@link CharacterExample}'s recipe pared back to the two verbs it has clips for, and
 * opened out on the one axis the other two examples could never use.
 *
 * <h2>What it builds</h2>
 *
 * <pre>
 * Blend space  &lt;name&gt;Locomotion    Speed × Direction — the 2D set, idle in the middle column
 *
 * Event Graph  mover ─┬─ Velocity, Speed, Facing
 *                     ├─ Speed / WALK_SPEED, clamped → WalkRate   (the blend space's Play Rate)
 *                     └─ Facing vs Velocity → Direction
 *
 * Main Graph   [Locomotion machine] → Slot → Output Pose
 *                 Entry → Ground (the blend space, Play Rate = WalkRate)
 *
 * Montage      &lt;name&gt;Dodge   sections F, B, L, R — one clip each, all carrying root motion,
 *                             each with a CancelWindow over its tail so a held direction cuts it
 *              &lt;name&gt;Light   sections 1..3 — SLICES of one clip, chained by ComboWindow
 *              &lt;name&gt;Heavy   sections 0..3 — the finisher for a chain that many lights in
 *              &lt;name&gt;Skills  one section per standalone skill, named after its clip
 * Input        see {@link WitheredInputExample}
 * Prefab       blueprint + mover + player input (faces the view) + script + context,
 *              and CameraBoom (spring arm) → FollowCamera (camera)
 * </pre>
 *
 * <h2>Why there is one state and no run</h2>
 *
 * <p>A state machine with a single state looks like a machine that should not be there. It is here
 * because the <b>slot</b> below it is not optional — a montage plays through one — and because the
 * next state this character gets (a stagger, a spawn) is a state, not a rewrite. What is <i>not</i>
 * here is the run: the source has {@code run} and {@code run_start} clips and this set does not name
 * them, because "faster" on a character with no stride is a play rate rather than a second clip. See
 * {@link WitheredSet#WITHERED} for the measurement that makes that true.
 *
 * <h2>⚠️ The body is locked to the camera, and that is what the second axis is for</h2>
 *
 * <p>{@code player_input}'s {@code orientRotationToMovement = false} — the branch Unreal's
 * {@code bOrientRotationToMovement} falls to, which asks for the control rotation. The body faces exactly where the view
 * faces, so the angle between facing and travel becomes a full strafe axis, and {@code Direction}
 * sweeps the whole −180…180 of the blend space. Every other example in this project orients to
 * movement because none of them had sideways clips; this one does, so it can hold the camera and
 * step sideways instead of pirouetting.
 *
 * <p>⚠️ It is still an <b>authoring</b> decision rather than one derived from the clip list — see
 * {@link CharacterExample#install}, which says why at length — so it is a parameter here too.
 */
public final class WitheredExample {

    private WitheredExample() {
    }

    // ---- the numbers ----

    /**
     * <b>Where the walk ring sits, and what the body's top speed is</b> — one number, deliberately,
     * in blocks per second.
     *
     * <p>{@link CharacterExample#WALK_SPEED} puts its ring <i>below</i> the speed the body travels
     * at, so that ordinary walking is already past it and does not spend its life cross-fading the
     * walk with the run. That reasoning is about having two rings. With one, the opposite is right:
     * the ring belongs exactly at the top speed, so that moving normally is the pure walk pose and
     * the blend below it is the acceleration ramp out of the idle.
     *
     * <p>Vanilla's own walk, because this is a character a player wears and a player expects to
     * travel at the speed they always have. It is not a stride match — there is no stride
     * ({@link WitheredSet#WITHERED}) — so nothing but feel argues for any particular number, and
     * "the same as walking" is the least surprising feel there is.
     */
    public static final float WALK_SPEED = 4.317f;

    /** The blend space's Play Rate, written by the event graph and read by the Ground state. */
    public static final String WALK_RATE = "WalkRate";

    /**
     * Where the walk stops speeding up.
     *
     * <p>Only reachable when something pushes the body past {@link #WALK_SPEED} — a speed potion, or
     * an author raising {@code maxWalkSpeed} — because the input alone cannot. Past 3× the cycle
     * reads as a flicker rather than as hurrying.
     */
    public static final float MAX_WALK_RATE = 3f;

    // ---- names ----

    /**
     * <b>A little higher than a player jumps</b>, in blocks per second.
     *
     * <p>{@code CharacterMovementSettings.jumpUpwardsSpeed}'s default of 8.4 is vanilla's own, which clears about 1.25
     * blocks; height goes with the square of this, so {@value #JUMP_VELOCITY} reaches about
     * {@code 1.25 × (9.5/8.4)² ≈ 1.6} blocks. Enough to feel like a boss rather than a person, and
     * short of the 2-block step that would change what the character can walk onto.
     */
    static final float JUMP_VELOCITY = 9.5f;

    public static final String MACHINE = "Locomotion";
    /** The one state: the blend space, on the ground, for ever. */
    public static final String GROUND = "Ground";

    /** The camera: over the right shoulder, close, with a little weight behind the body. */
    public static final float CAMERA_DISTANCE = 3.4f;
    /** The arm's socket offset across: over the right shoulder. */
    static final float CAMERA_SIDE = 0.55f;
    /**
     * The socket offset up. ⚠️ <b>Zero, and it was 0.45 for one round — which cut the character off at
     * the bottom of the screen.</b>
     *
     * <p>It raises the camera <b>without tilting it down</b>, so every block it goes up pushes the
     * subject a block further toward the bottom edge. Minecraft puts the camera at the eyes (about
     * 1.62) and a body 2 blocks tall therefore already hangs below the centre of the frame; at
     * {@value #CAMERA_DISTANCE} blocks and the default 70° FOV the visible half-height is about
     * {@code distance · tan 35°}, and 0.45 of lift was enough to put the feet outside it.
     *
     * <p>A modern over-the-shoulder camera really is above the shoulder <i>looking down</i>, and the
     * second half of that is the lens's own tilt: the {@code FollowCamera} object's rotation, relative
     * to the end of the arm it hangs off. Lifting without tilting is not an approximation of that
     * shot, it is a different and worse one.
     */
    static final float CAMERA_HEIGHT = 0f;
    /**
     * ⚠️ Position lag only, and rotation lag deliberately left at zero. Lagging the <b>pivot</b> is
     * what reads as weight when the body starts and stops; lagging the <b>rotation</b> puts the
     * crosshair somewhere the camera is not, which on a character whose body is locked to the view
     * would also mean the body is not where the view says it is.
     */
    static final float CAMERA_POSITION_LAG = 14f;

    /**
     * What {@link #install} produced.
     *
     * <p>⚠️ No {@code missingClips}, unlike the other two examples: theirs report a clip a state
     * could fall back from, and every clip this one names is load-bearing — a set without
     * {@code walk_l} has no second axis, which is the whole character. {@link #install} throws
     * instead.
     */
    public record Installed(ResourceLocation prefabRef,
                            String blueprintRef,
                            String locomotionSpaceRef,
                            String dodgeMontageRef,
                            String lightMontageRef,
                            String heavyMontageRef,
                            String skillsMontageRef,
                            String recoilMontageRef,
                            String damageEffectRef,
                            boolean orientToMovement,
                            WitheredInputExample.Built input) {
    }

    /**
     * Builds the whole example on {@code sourceName} and writes it into the project.
     *
     * @param sourceName    the source model's display name, as it appears in the Resources panel
     * @param set           which clip plays which role — see {@link WitheredSet}
     * @param name          what to call the assets; {@code "Withered"} gives {@code withered.esprefab}
     * @param orientToMovement whether the body faces where it is going. <b>false for this
     *                      character</b> — see the class javadoc
     * @throws IllegalStateException when the source is not in the library, or lacks one of the nine
     *                               clips: this example <i>is</i> the four-way set, so a missing
     *                               {@code walk_l} is a wrong model rather than a state to fall back
     *                               from
     */
    public static Installed install(String sourceName, WitheredSet set, String name,
                                    boolean orientToMovement) {
        return install(sourceName, set, name, orientToMovement, root -> { });
    }

    /**
     * The same, letting a caller put more components on the tree before it is written.
     *
     * <p>⚠️ A hook rather than a second copy of this method: {@link WitheredGasExample} adds an
     * ability system to this character, and a layer that needed its own copy of a character would
     * be a layer nobody could add to a character they already had.
     */
    public static Installed install(String sourceName, WitheredSet set, String name,
                                    boolean orientToMovement,
                                    java.util.function.Consumer<ESObject> extra) {
        SourceModel source = liftingHeight(sourceName);
        String sourceRef = CharacterExample.refOf(SourceModelResource.INSTANCE, sourceName);
        Clips clips = new Clips(source.uuid());

        String spaceRef = CharacterExample.writeBlendSpace(locomotionSpace(name, set, clips),
                name + MACHINE);
        AnimationBlueprint blueprint = buildBlueprint(sourceRef, spaceRef);
        String blueprintRef = writeAsset(AnimationBlueprintResource.INSTANCE, name + MACHINE,
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        // ⚠️ What every blow does is an effect on its window, not a node in the script — the sword
        // example's arrangement and the sword example's asset: the shipped formula, one asset for the
        // light chain, the heavies and the skills, and each window saying how much with a Set By
        // Caller row
        String damageRef = writeAsset(EffectResource.INSTANCE, name + "BlowDamage",
                SwordCharacterExample.swingDamage());
        String dodgeRef = writeDodgeMontage(name, set, clips);
        String lightRef = writeLightMontage(name, set, clips, damageRef);
        String heavyRef = writeHeavyMontage(name, set, clips, damageRef);
        String skillsRef = writeSkillsMontage(name, set, clips, damageRef);
        String recoilRef = writeRecoilMontage(name, set, clips);
        WitheredInputExample.Built input = WitheredInputExample.build(name, dodgeRef, lightRef,
                set.lightStages().size(), heavyRef, skillsRef, set.skills(), recoilRef);

        ESObject root = buildPrefab(name, source, blueprintRef, orientToMovement, input, set.weaponJoint());
        extra.accept(root);
        ResourceLocation prefabRef = CharacterExample.writePrefab(name, root);

        return new Installed(prefabRef, blueprintRef, spaceRef, dodgeRef, lightRef, heavyRef,
                skillsRef, recoilRef, damageRef, orientToMovement, input);
    }

    /**
     * <b>The source, importing the root's height as travel</b>
     * ({@code ImportSettings.extractVerticalRootMotion}, on by default) — corrected if someone
     * switched it off.
     *
     * <p>Withered's rig has a real {@code Root} above its hips, and five of the blows it plays rise:
     * measured in the file's units, the heavies {@code attacka1}, {@code skills1} and {@code skills3}
     * climb 0.90, 0.69 and 1.41 and the skills {@code skills2} and {@code skillsx} 0.45 and 4.52
     * ({@code attacka2} and the light chain's {@code skills5} stay within 3 cm). Imported
     * horizontally only, the mesh went up and the body — its collision, its hurt box, the camera —
     * stayed on the ground.
     *
     * <p>⚠️ Everything else from this source is lifted too. What is kept in the pose — the walks'
     * bob, the idle — is put back exactly ({@code RootMotionSupport.travelInPose}); what a montage
     * plays on the ground loses its height, as in Unreal, which for these clips is the dodges' side
     * steps ending 0.2 lower or higher than they began.
     *
     * <p>⭐ <b>And its helper joint baked</b> ({@code ImportSettings.bakeHelperJoints}): the rig is the
     * Wither Queen's, whose {@code Bone001_All} carries no skin and faces anywhere up to 158° apart
     * from one clip's first frame to another's, its children making up for it — so every blend between
     * two clips swung what hangs off it through the air. See {@code AresWitherQueenExample.importSettings}.
     *
     * <p>⚠️ Only those two settings are touched, and the uuid is carried across — it keys the cache,
     * and every reference into this import goes through it (SkirtExample corrects its source the
     * same way). The author's own answers, the height it is fitted to and which way it faces, stay
     * theirs.
     */
    private static SourceModel liftingHeight(String sourceName) {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            if (!entry.getValue().equalsIgnoreCase(sourceName)) {
                continue;
            }
            SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
            if (found == null) {
                continue;
            }
            ImportSettings wanted = found.settings().withVerticalRootMotion(true).withHelperJointsBaked(true);
            if (found.settings().equals(wanted)) {
                return found;
            }
            SourceModel lifted = new SourceModel(found.fileName(), found.uuid(), wanted);
            SourceCache.ensureParsed(lifted);
            CharacterExample.writeAsset(SourceModelResource.INSTANCE, entry.getValue(), lifted);
            return lifted;
        }
        throw new IllegalStateException("no source model called '" + sourceName + "' — import one first");
    }

    // ---- clips ----

    /**
     * Clip references for one source, by the name the animation has <b>in the file</b>, scoped to
     * that source's cache folder.
     *
     * <p>⚠️⚠️ <b>Keyed off the reference's own file name, not off the library's display name</b>, and
     * that is not a detail. The library <b>disambiguates</b>: when two sources both offer a clip
     * called {@code idle} it shows one of them as {@code idle (withered)}, so a set that looks up
     * {@code "idle"} finds it right up until somebody imports a second model with an {@code idle} —
     * and then stops, with an error about a clip the source plainly has. Withered's names
     * ({@code idle}, {@code walk}, {@code run}, {@code dodge_f}…) are exactly the ones every other
     * export also uses.
     *
     * <p>The cache writes one file per animation named after it ({@code walk_f.es_animation.nbt}),
     * inside a folder named after the source's uuid, so the stem of the reference is the animation's
     * own name and is unique without any disambiguation. The display name is kept as a fallback for
     * anything whose file name had to be sanitised.
     *
     * <p>⚠️ {@code CharacterExample.Clips} and {@code SwordCharacterExample.Clips} still match on the
     * display name. They have not been bitten because their sources' clips are named in Chinese and
     * collide with nothing; the same import would break them the same way.
     */
    static final class Clips {

        final Map<String, String> byName = new LinkedHashMap<>();
        private final String marker;

        Clips(String sourceUuid) {
            this.marker = "/" + sourceUuid + "/";
            for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
                if (entry.getKey().contains(marker)) {
                    byName.putIfAbsent(stemOf(entry.getKey()), entry.getKey());
                }
            }
            // second pass, so a real file-name match always wins over a display name
            for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
                if (entry.getKey().contains(marker)) {
                    byName.putIfAbsent(entry.getValue(), entry.getKey());
                }
            }
        }

        /** {@code file(…/animation/walk_f.es_animation.nbt)} → {@code walk_f}. */
        private static String stemOf(String ref) {
            int slash = Math.max(ref.lastIndexOf('/'), ref.lastIndexOf('\\'));
            String file = slash < 0 ? ref : ref.substring(slash + 1);
            int dot = file.indexOf('.');
            return dot < 0 ? file : file.substring(0, dot);
        }

        /**
         * @throws IllegalStateException when the source has no such clip — every clip this example
         *                               names is load-bearing, so there is nothing to fall back to
         */
        String require(String clip, String role) {
            String ref = byName.get(clip);
            if (ref == null) {
                // ⚠️ What it DID find, not just what it wanted. "No clip 'idle'" is the same message
                // whether the source is the wrong model, the cache was never written, or the library
                // has not noticed a cache this session wrote — and those need different fixes.
                throw new IllegalStateException("the source has no clip '" + clip + "' (" + role
                        + "), which the four-way locomotion example cannot do without; its cache "
                        + marker + " offers " + byName.keySet());
            }
            return ref;
        }
    }

    static float durationOf(String clipRef) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, clipRef);
        return clip == null || clip.duration() <= 0f ? 1f : clip.duration();
    }

    // ---- the blend space ----

    /**
     * <b>Speed × Direction</b>, the layout Epic's {@code BS_MM_WalkRunStrafe} has and
     * {@link CharacterExample#locomotionSpace} builds when a set has the clips — with one ring
     * instead of two, because there is no run.
     *
     * <p>⚠️ The idle sits on <b>every</b> direction column at speed 0, and not just at direction 0.
     * Without that the triangulation at speed 0 interpolates between two walk cycles and the
     * character marches on the spot; with it, standing still is the same pose whichever way the stick
     * was last pointing. {@code walk_b} appears at both −180 and +180 for the same reason on the
     * other axis: the seam has to be the same pose from both sides or crossing it pops.
     *
     * <p>⚠️⚠️ <b>And that is only half of the seam.</b> The same pose on both sides stops a jump from
     * +180 to −180 popping only while nothing smooths the input; the axis's smoothing, left to itself,
     * chases −180 from +180 the long way, through +90, 0 and −90. Straight back is exactly where the
     * input sits on the seam and flips across it on a rounding error whenever the view turns, so
     * holding S and moving the mouse walked the blend through the forward and sideways cycles —
     * "按住 S 后退，鼠标一动就一卡一卡". The Direction axis wraps ({@link CharacterExample#directionAxis}),
     * which is the other half.
     */
    private static BlendSpace locomotionSpace(String name, WitheredSet set, Clips clips) {
        var speed = new BlendSpace.Axis(SPEED, 0f, WALK_SPEED, CharacterExample.AXIS_SMOOTHING);
        var direction = CharacterExample.directionAxis();
        String idle = clips.require(set.idle(), "Idle");
        String forward = clips.require(set.walkForward(), "WalkForward");
        String back = clips.require(set.walkBack(), "WalkBack");
        String left = clips.require(set.walkLeft(), "WalkLeft");
        String right = clips.require(set.walkRight(), "WalkRight");
        return new BlendSpace(name + MACHINE, speed, direction, List.of(
                new BlendSpace.Sample(idle, 0f, -180f),
                new BlendSpace.Sample(idle, 0f, -90f),
                new BlendSpace.Sample(idle, 0f, 0f),
                new BlendSpace.Sample(idle, 0f, 90f),
                new BlendSpace.Sample(idle, 0f, 180f),

                new BlendSpace.Sample(back, WALK_SPEED, -180f),
                new BlendSpace.Sample(left, WALK_SPEED, -90f),
                new BlendSpace.Sample(forward, WALK_SPEED, 0f),
                new BlendSpace.Sample(right, WALK_SPEED, 90f),
                new BlendSpace.Sample(back, WALK_SPEED, 180f)));
    }

    // ---- the dodge ----

    /**
     * Four directions, four sections, one montage — {@link CharacterExample#writeDodgeMontage}'s
     * shape, and the script picks the section from the direction the player is already holding.
     *
     * <p>Each clip is written out as an editable copy with root motion <b>offered</b>: the importer
     * lifts the travel into a track but whether a clip hands it to the mover is the author's call and
     * starts off (Unreal's {@code bEnableRootMotion}, same default). Without this the dodge animates
     * on the spot, which looks like the montage playing and the movement being broken.
     *
     * <p>⚠️⚠️ <b>Each section carries a {@value CharacterExample#CANCEL_WINDOW} over its tail</b>, and
     * it was left out for one round — which produced exactly the complaint it exists to answer:
     * <i>"闪避完后会有个很短暂的停顿感才能继续移动"</i>. A dodge is travel followed by the character
     * standing back up, and the standing up is the part a player resents waiting through: the
     * sideways clips are 1.183 s and their travel is spent well before that. Without a window,
     * asking to move during the tail does nothing at all until the montage ends on its own and then
     * fades for another {@value #DODGE_BLEND_OUT} s on top.
     *
     * <p>⚠️ One window per section, not one across the whole montage: only one section ever plays,
     * and a window spanning a boundary would be open through the whole of a direction that is not
     * being played.
     */
    private static String writeDodgeMontage(String name, WitheredSet set, Clips clips) {
        String[] wanted = {set.dodgeForward(), set.dodgeBack(), set.dodgeLeft(), set.dodgeRight()};
        String[] sections = {DODGE_F, DODGE_B, DODGE_L, DODGE_R};
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> starts = new ArrayList<>();
        List<NotifyEvent> notifies = new ArrayList<>();
        float at = 0f;
        for (int i = 0; i < 4; i++) {
            String ref = clips.require(wanted[i], DODGE + sections[i]);
            float duration = durationOf(ref);
            ref = CharacterExample.offeringRootMotion(name + DODGE + sections[i], ref,
                    AssetLookup.findByRef(ClipResource.INSTANCE, ref));
            segments.add(new MontageSegment(ref, at, duration));
            starts.add(new MontageSection(sections[i], at));
            notifies.add(cancelWindow(at + duration * DODGE_CANCEL_AFTER, at + duration));
            at += duration;
        }
        Montage montage = new Montage(name + DODGE, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                starts,
                new MontageBlend(0.05f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(DODGE_BLEND_OUT, AlphaBlendOption.LINEAR, ""),
                -1f, true, "", 0, numbered(notifies));
        return writeAsset(MontageResource.INSTANCE, name + DODGE, montage);
    }

    /**
     * How much of a dodge has to have played before it may be cut short — a fraction, because what
     * matters is "after the travel" and the travel is the first part of a dodge.
     *
     * <p>Measured off the root tracks rather than guessed. How much of each dodge's travel is spent
     * by this point:
     *
     * <pre>
     *            90% of the travel   95%     at 0.45
     * dodge_f          31%           39%      ~97%
     * dodge_b          42%           47%      ~94%
     * dodge_l          48%           56%      ~88%
     * dodge_r          38%           46%      ~94%
     * </pre>
     *
     * <p>So the worst case is {@code dodge_l}: a player who cancels at the first possible instant
     * gives up about half a block of a 4.8-block leap — and only by asking to go somewhere else. What
     * it buys back is the 0.65 s of that clip which is purely the body standing up.
     */
    public static final float DODGE_CANCEL_AFTER = 0.45f;

    /** The dodge's own blend-out, for when it is allowed to finish rather than being cut. */
    static final float DODGE_BLEND_OUT = 0.15f;

    // ---- the light chain ----

    /** The asset suffix, and the notify a stage opens when the next one may be started. */
    public static final String LIGHT = "Light";
    public static final String COMBO_WINDOW = "ComboWindow";

    /**
     * <b>Four stages cut out of one clip</b> — {@code skills5} is a single 5.35 s take containing a
     * four-hit flourish cut into three stages, and {@link WitheredSet#WITHERED} records where the blows
     * was measured.
     *
     * <p>No new clip assets: a {@code MontageSegment} carries {@code animStart}/{@code animEnd}
     * (Unreal's {@code FAnimSegment}), so the stages are segments of the same clip laid end
     * to end. ⭐ Because they are contiguous slices of one take, <b>the pose at the end of a stage IS
     * the pose at the start of the next</b> — the thing a hand-authored chain has to be tuned for
     * ({@code SwordSet}'s measured {@code comboWindows}) is free here.
     *
     * <p>The stages are <b>not linked</b>: pressed once, the chain plays one stage and ends. What
     * continues it is the script jumping to the next section inside that stage's
     * {@value #COMBO_WINDOW} — Unreal's combo idiom, and what makes the chain one asset rather than a
     * counter the script could drift from.
     */
    private static String writeLightMontage(String name, WitheredSet set, Clips clips, String damageRef) {
        String ref = clips.require(set.light(), LIGHT);
        ref = CharacterExample.offeringRootMotion(name + LIGHT + "Clip", ref,
                AssetLookup.findByRef(ClipResource.INSTANCE, ref));
        List<WitheredSet.Stage> stages = set.lightStages();
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> sections = new ArrayList<>();
        List<NotifyEvent> notifies = new ArrayList<>();
        float at = 0f;
        for (int i = 0; i < stages.size(); i++) {
            WitheredSet.Stage stage = stages.get(i);
            segments.add(new MontageSegment(ref, at, stage.from(), stage.to(), 1f, 1));
            sections.add(new MontageSection(String.valueOf(i + 1), at));
            float end = at + stage.length();
            // the stage's own blows, from the same seconds it was cut at: a blow belongs to the stage
            // it falls in, so a chain stopped after stage 1 never swings stage 2's
            for (float strike : set.strikesOf(set.light())) {
                if (stage.holds(strike)) {
                    notifies.add(blowWindow(at + strike - stage.from(), damageRef, LIGHT_DAMAGE));
                }
            }
            if (i + 1 < stages.size()) {
                // ⚠️⚠️ <b>From the stage's first instant, and all but its last quarter</b> — see
                // COMBO_TAIL for what came off the end and why it had to be the end. The chain
                // <i>queues</i> rather than cuts ({@code WitheredInputExample.advanceChain}), so
                // asking early costs nothing at all — the stage still plays out and the next one
                // picks up at the boundary. There is therefore no reason to open late, and
                // every reason not to: the stages are 0.58–1.55 s long and a window that opened
                // after the blow left 0.12 s to be right about on stage 2 and <b>nothing</b> on
                // stage 3, which measured as a chain that stopped where the player was still
                // pressing.
                //
                // ⚠️⚠️ It still has to close before the fade starts — a link set on a montage that has
                // already been asked to stop revives it from whatever weight it had reached — but
                // with {@link #LIGHT_BLEND_TRIGGER} the fade starts at the section's END rather than
                // a blend-out before it, so "before the fade" is all but the last frame.
                //
                // ⚠️⚠️⚠️ That decoupling is the whole reason the trigger is set. With the default,
                // the fade is subtracted from every window: at a 0.3 s blend-out stage 2's slice of
                // 0.58 s had <b>0.17 s</b> of window left, and the chain broke at stage 2 depending
                // on how the frames happened to land. Every attempt to make the hand-back smoother
                // made the chain harder to finish, and every attempt to make the chain reachable
                // made the hand-back snap. They are not actually in tension; the trigger is what
                // says so.
                //
                // ⚠️⚠️ A tick INTO the stage, not on its first instant. A section change <b>places</b>
                // the playhead on the boundary rather than moving it there
                // ({@code MontageInstance}: "two adjacent sections share their boundary and moved
                // nothing"), and a notify fires over the range the playhead moved through — so a
                // window whose Begin sits precisely on a boundary never opens.
                //
                // ⚠️ Confirmed by putting this back to 0 with everything else held: stage 1 hands over
                // correctly and stage 2's window never opens, so the chain stops at 2 with the player
                // still clicking. It is the offset and not the timing of the click.
                float opens = at + COMBO_OPEN_OFFSET;
                float closes = end - COMBO_GUARD - stage.length() * COMBO_TAIL;
                if (closes > opens) {
                    notifies.add(window(opens, closes - opens, COMBO_WINDOW));
                }
            }
            // ⚠️⚠️ <b>And the last stage gets NO cancel window</b>, which it had for one round.
            //
            // A cancel window invites the movement handler to cut the montage short, and a cut is a
            // {@code Stop Montage} with a very short fade — which on this character is a snap
            // between its two most distant poses: the attacks are planted on the ground and the
            // locomotion floats. The report was <i>"我攻击的时候按移动键会怪怪的，经常闪一下"</i>, and
            // the flash is that fade.
            //
            // ⚠️ So a light chain is committed: it plays out and hands back over its own
            // {@value #LIGHT_BLEND_OUT}s blend. The dodges keep their windows, because a dodge is a
            // move and being able to walk out of its tail is the point of one.
            at = end;
        }
        Montage montage = new Montage(name + LIGHT, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                sections,
                new MontageBlend(ATTACK_BLEND_IN, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(LIGHT_BLEND_OUT, LIGHT_BLEND_CURVE, ""),
                LIGHT_BLEND_TRIGGER, true, "", 0, numbered(notifies));
        return writeAsset(MontageResource.INSTANCE, name + LIGHT, montage);
    }

    /** ⚠️ How far before the automatic blend-out a window closes — one tick and a little. */
    static final float COMBO_GUARD = 0.06f;

    /**
     * <b>How much of a stage's tail no longer takes a press</b>, as a fraction of that stage.
     *
     * <p>⚠️ The window used to run from a stage's first instant to its last, on the argument that
     * queueing early costs nothing — true, and it left nothing to be right about: any press at all
     * during a stage continued the chain. Reported as <i>"light 的 combo 的窗口有点点长了"</i>.
     *
     * <p>⚠️⚠️ <b>Taken off the END, and it has to be.</b> Opening the window later would change
     * nothing a player can feel: a press before it opens is remembered for
     * {@link WitheredInputExample#ATTACK_BUFFER_SECONDS}s and spent the instant it does, so the
     * chain would continue exactly as before and only the link would be set later. The tail is the
     * only edge the buffer does not cover.
     *
     * <p>A fraction rather than a flat number because the stages are 1.30 s and 0.58 s: a fifth of a
     * second off the short one is a third of its window and a rounding error on the long one. At
     * {@value} the two windows come out 0.87 s and 0.33 s, against a buffer that already reaches
     * 0.4 s <i>back</i> from each stage's start — so a press has to be roughly in the stage it is
     * aimed at without having to be aimed at the blow.
     */
    static final float COMBO_TAIL = 0.25f;
    /**
     * How far the stick has to be pushed before it is taken as a direction to face.
     *
     * <p>A key released on the same frame leaves a value near zero, and a direction taken out of that
     * noise would spin the blend space on the way to a stop.
     */
    static final float STEERING_THRESHOLD = 0.1f;

    /** ⚠️ How far into a stage its window opens, so its Begin is not on a section boundary. */
    public static final float COMBO_OPEN_OFFSET = 0.05f;


    /**
     * <b>The light chain's blend-out — long, and that is the point.</b>
     *
     * <p>⚠️⚠️ It was 0.12 for one round, shortened to buy room for the combo windows, and the
     * complaint was immediate: <i>"平A完了回到原始的移动，idle动画超级僵硬，会直接闪现回去"</i>. This
     * character's attacks are <b>planted on the ground</b> and its locomotion <b>floats</b> — the two
     * poses are further apart than any two poses in the set — so the cross-fade between them is the
     * one blend in this example that has real distance to cover. An eighth of a second across it is a
     * cut, not a blend.
     *
     * <p>Buying window room with it was the wrong trade anyway: the windows are paid for by
     * <b>queueing instead of cutting</b>, which lets them open at each stage's first instant. Nothing
     * now competes with this number, so it is set by what it looks like.
     */
    static final float LIGHT_BLEND_OUT = 0.3f;

    /**
     * ⚠️ And an <b>ease</b> rather than a straight line. A linear cross-fade between two distant
     * poses moves fastest exactly where the eye is on it — at the start, where the attack pose is
     * still recognisable. Unreal's montages default to a cubic for the same reason.
     */
    static final AlphaBlendOption LIGHT_BLEND_CURVE = AlphaBlendOption.CUBIC;

    /**
     * <b>When the chain starts fading: at the section's end, not a blend-out before it.</b> Unreal's
     * {@code UAnimMontage::BlendOutTriggerTime}, which likewise treats a negative value as "use the
     * blend-out time".
     *
     * <p>⚠️⚠️⚠️ With the default (−1) a montage begins fading {@link #LIGHT_BLEND_OUT} seconds
     * <b>before</b> a section ends and blends over exactly what is left — so the fade is taken out of
     * the section, and with it out of every combo window, since nothing can be queued onto a montage
     * that has been asked to stop. That put the hand-back's smoothness and the chain's reachability
     * in direct competition: 0.12 s of blend-out made the return to walking a cut, and 0.3 s left
     * stage 2 with 0.17 s of window and a chain that broke depending on frame timing. Both were
     * measured, on this character, on consecutive rounds.
     *
     * <p>At 0 they stop competing. The stage plays every frame it has, the window covers all of it,
     * and the fade happens afterwards over the authored {@link #LIGHT_BLEND_OUT} — the montage holds
     * its last pose while its weight falls, which is what the end of an attack looks like anyway.
     */
    static final float LIGHT_BLEND_TRIGGER = 0f;

    // ---- the heavy, and the skills ----

    /** The asset suffix for the heavy — one section per number of light stages played before it. */
    public static final String HEAVY = "Heavy";
    /** The asset suffix for the standalone skills — one section each, named after the clip. */
    public static final String SKILLS = "Skills";

    /**
     * What a chain of {@code n} lights is finished with, as the section name the script asks for.
     *
     * <p>⚠️ <b>The number itself.</b> The heavy's sections are "0", "1", "2", "3" and the script
     * reads the light stage that is <b>playing</b> — so picking one is a number turned into a string
     * rather than a chain of comparisons that has to be extended every time the light chain grows a
     * stage. Naming them "Opener"/"Second"/… would read better in the montage editor and would put
     * the table in two places.
     */
    public static String heavySection(int lightsBefore) {
        return String.valueOf(lightsBefore);
    }

    /**
     * <b>The heavy: four clips, four sections, one montage</b> — the combo table as an asset.
     *
     * <p>Section {@code n} is what the right button plays when the light chain is {@code n} stages
     * in, {@code 0} being a right click on its own. {@link WitheredSet#heavies()} says which clip
     * that is; this only lays them out.
     *
     * <p>⚠️ <b>No cancel or combo windows</b> — only its blows' Attack Windows. A heavy is committed: it
     * is the end of a chain rather than a link in one, so there is nothing to queue onto it, and a
     * cancel window would invite the movement handler to cut it — which on this character is a snap
     * between the planted attack pose and the floating locomotion, the flash {@link #writeLightMontage}
     * describes.
     *
     * @throws IllegalStateException when the table does not cover every place the chain can be
     *                               finished from — a press that reached a section the montage has
     *                               not got plays from the start instead, which reads as the wrong
     *                               attack rather than as a missing one
     */
    private static String writeHeavyMontage(String name, WitheredSet set, Clips clips, String damageRef) {
        int wanted = set.lightStages().size() + 1;
        if (set.heavies().size() != wanted) {
            throw new IllegalStateException("the set has " + set.heavies().size() + " heavies but a "
                    + set.lightStages().size() + "-stage chain can be finished from " + wanted
                    + " places (0.." + set.lightStages().size() + " lights in)");
        }
        List<String> sections = new ArrayList<>();
        for (int i = 0; i < wanted; i++) {
            sections.add(heavySection(i));
        }
        return writeAlternatives(name + HEAVY, sections, set.heavies(), clips, HEAVY, set, damageRef,
                HEAVY_DAMAGE);
    }

    /**
     * <b>The skills: one section per key</b>, in the same one montage.
     *
     * <p>One asset rather than one per skill, for the reason the dodge is one asset: only ever one of
     * them plays, and a montage whose sections are the alternatives lets the script name which by a
     * string — so a second skill costs a clip and a binding rather than another RPC entry and another
     * handler on the server.
     *
     * <p>The section is the clip's own name, which is what a skill is identified by everywhere else
     * in the set.
     */
    private static String writeSkillsMontage(String name, WitheredSet set, Clips clips, String damageRef) {
        return writeAlternatives(name + SKILLS, set.skills(), set.skills(), clips, SKILLS, set, damageRef,
                SKILL_DAMAGE);
    }

    /**
     * <b>The stagger a blocked blow throws the character into</b> — one section, played by the script's
     * {@code On Hit} when the hit says Blocked (see {@link WitheredInputExample}).
     *
     * <p>A montage of its own rather than a section of the heavy's: it has to <b>stop</b> the attack it
     * interrupts, which a play in the same group does and a section of another montage cannot.
     */
    private static String writeRecoilMontage(String name, WitheredSet set, Clips clips) {
        // ⚠️ The clip as imported, root motion NOT offered, unlike every attack: the take throws the
        // body 0.6 of a block back, and a staggered attacker carried out of reach is one the guard's
        // answer can never land on — the stagger is the opening the parry buys
        String ref = clips.require(set.recoil(), RECOIL);
        float duration = durationOf(ref);
        Montage montage = new Montage(name + RECOIL, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment(ref, 0f, duration)))),
                List.of(new MontageSection(RECOIL, 0f)),
                // quick in: the arm is thrown back by the shield, it does not drift there
                new MontageBlend(0.05f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(LIGHT_BLEND_OUT, LIGHT_BLEND_CURVE, ""),
                LIGHT_BLEND_TRIGGER, true, "", 0, new NotifyEvent[0]);
        return writeAsset(MontageResource.INSTANCE, name + RECOIL, montage);
    }

    // ---- the blows (doc 41 C3) ----

    /** The asset suffix and section of the stagger — see {@link #writeRecoilMontage}. */
    public static final String RECOIL = "Recoil";
    /** What every blow's Attack Window is called, which is what {@code On Hit} filters on. */
    public static final String BLOW = "Blow";
    /**
     * A blow's window opens this long before its measured instant ({@link WitheredSet#strikes}) and
     * lasts {@link #HIT_LENGTH}: the socket's spike is about a fifth of a second wide either side of
     * its peak, so this covers the blow and none of the wind-up or the recovery.
     */
    static final float HIT_LEAD = 0.10f;
    static final float HIT_LENGTH = 0.24f;
    /** How far the attack volume on the weapon socket reaches, in blocks — see {@link #addWeaponVolume}. */
    static final float WEAPON_REACH = 1.0f;
    /** What each kind of blow is worth, on its window. */
    public static final float LIGHT_DAMAGE = 3f;
    public static final float HEAVY_DAMAGE = 6f;
    public static final float SKILL_DAMAGE = 5f;

    /**
     * <b>One blow's Attack Window</b> at montage second {@code strike}: the weapon socket's volume swept
     * through the blow, landing the character's damage effect with {@code damage} as its number.
     */
    private static NotifyEvent blowWindow(float strike, String damageRef, float damage) {
        float start = Math.max(0f, strike - HIT_LEAD);
        AttackNotify attack = new AttackNotify(BLOW);
        attack.actions().effect(damageRef).setByCaller(CharacterExample.DAMAGE_TAG, damage);
        return NotifyEvent.state(0, start, HIT_LENGTH, 0, attack);
    }


    /**
     * <b>Alternatives laid end to end</b>: one clip per section, the next starting where the last
     * ended — {@link #writeDodgeMontage}'s shape without the cancel windows, and with an Attack Window
     * on every blow {@link WitheredSet#strikes} knows the clip for.
     *
     * <p>Every clip is written out with root motion <b>offered</b> (see
     * {@link CharacterExample#offeringRootMotion}), because these attacks lunge: measured, the
     * character's own light chain carries it 2–3 blocks, and a heavy that animated on the spot would
     * read as the montage playing and the movement being broken.
     */
    private static String writeAlternatives(String assetName, List<String> sections,
                                            List<String> clipNames, Clips clips, String role,
                                            WitheredSet set, String damageRef, float damage) {
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> starts = new ArrayList<>();
        List<NotifyEvent> notifies = new ArrayList<>();
        float at = 0f;
        for (int i = 0; i < clipNames.size(); i++) {
            String clip = clipNames.get(i);
            String ref = clips.require(clip, role + " " + sections.get(i));
            float duration = durationOf(ref);
            // named after the clip rather than after the section: the section of the heavy is a
            // number, and "WitheredHeavy2" would say nothing about which animation it holds
            ref = CharacterExample.offeringRootMotion(assetName + capitalised(clip), ref,
                    AssetLookup.findByRef(ClipResource.INSTANCE, ref));
            segments.add(new MontageSegment(ref, at, duration));
            starts.add(new MontageSection(sections.get(i), at));
            for (float strike : set.strikesOf(clip)) {
                if (strike < duration) {
                    notifies.add(blowWindow(at + strike, damageRef, damage));
                }
            }
            at += duration;
        }
        Montage montage = new Montage(assetName, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                starts,
                new MontageBlend(ATTACK_BLEND_IN, AlphaBlendOption.LINEAR, ""),
                // the same long eased hand-back the light chain has, and for the same reason: these
                // poses are planted on the ground and the locomotion underneath floats
                new MontageBlend(LIGHT_BLEND_OUT, LIGHT_BLEND_CURVE, ""),
                LIGHT_BLEND_TRIGGER, true, "", 0, numbered(notifies));
        return writeAsset(MontageResource.INSTANCE, assetName, montage);
    }

    /** {@code attacka1} → {@code Attacka1}, so an asset name reads as one. */
    private static String capitalised(String name) {
        return name.isEmpty() ? name
                : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    /** How fast an attack takes the body over from whatever was posing it. */
    static final float ATTACK_BLEND_IN = 0.1f;

    /** A Montage Notify Window; ids are handed out once the list is complete — see {@link #numbered}. */
    private static NotifyEvent window(float start, float length, String name) {
        return NotifyEvent.state(0, start, length, 0, new MontageNotifyWindow(name));
    }

    /** Ids 1..n in list order: unique within the montage, which is all a {@code NotifyEvent.id} promises. */
    private static NotifyEvent[] numbered(List<NotifyEvent> notifies) {
        NotifyEvent[] out = new NotifyEvent[notifies.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = notifies.get(i).withId(i + 1);
        }
        return out;
    }

    /**
     * {@value CharacterExample#CANCEL_WINDOW} from {@code from} to {@code until}.
     *
     * <p>⚠️ All the way to the end and <b>not</b> shortened by the blend-out: cancelling a montage
     * that is already fading is either a no-op or exactly what was wanted, so closing the window
     * early only narrows it for no gain.
     */
    private static NotifyEvent cancelWindow(float from, float until) {
        float start = Math.max(0f, from);
        float end = Math.max(start + 0.05f, until);
        return window(start, end - start, CharacterExample.CANCEL_WINDOW);
    }

    // ---- the blueprint ----

    private static AnimationBlueprint buildBlueprint(String sourceRef, String spaceRef) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        // the dodge montage moves the body; the walk cycles are authored in place and have nothing
        // to give, so the default mode is exactly right and says so
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);

        CharacterExample.declare(blueprint, VarType.FLOAT, SPEED);
        CharacterExample.declare(blueprint, VarType.VECTOR, VELOCITY);
        CharacterExample.declare(blueprint, VarType.FLOAT, FACING);
        CharacterExample.declare(blueprint, VarType.FLOAT, DIRECTION);
        // 1, not 0: the editor preview and an instance nobody is driving walk at the clip's own rate
        // rather than standing frozen
        CharacterExample.declare(blueprint, VarType.FLOAT, WALK_RATE, 1f);
        blueprint.refreshVariableTypedNodes();

        buildEventGraph(blueprint);
        buildMainGraph(main, spaceRef);
        return blueprint;
    }

    /**
     * Five variables, and every one of them is read by something — which is the whole list of what
     * this character's pose depends on.
     */
    private static void buildEventGraph(AnimationBlueprint blueprint) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes.Entry.class);
        NodeModel mover = CharacterExample.owningMovement(event, -1800, 0);
        NodeModel found = CharacterExample.found(event, mover, -1600, 0);
        // nothing is written when there is no mover to read: the preview has none, and a variable
        // written from a missing reader would be a zero overwriting the default every frame
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-1400, -420));
        wire(event, found, "out", guard, "cond");
        wire(event, entry, "next", guard, "in");

        NodeModel velocity = CharacterExample.read(event, mover, MovementComponent.class, "getVelocity", -1100, -320);
        NodeModel last = CharacterExample.set(event, guard, "trueExec", VELOCITY, velocity, MemberNodes.RESULT,
                -820, -320);

        // ⚠️⚠️⚠️ Speed leads the body by one acceleration ramp, and it is not a refinement: the
        // blend space's sample at speed 0 is the idle, so for the two or three ticks a standing
        // start takes to accelerate, a body the player has already told to move is posed standing
        // still. Taking the larger of what the body HAS and what it is being ASKED for makes the
        // walk begin on the frame the key goes down. Lifted from SwordCharacterExample, which found
        // it the hard way on a character coming out of a cancelled montage. The request is Get Movement
        // Intent, for the reason given there: every client has it.
        NodeModel speed = CharacterExample.read(event, mover, MovementComponent.class, "getGroundSpeed", -1100, -240);
        NodeModel asked = CharacterExample.read(event, mover, MovementComponent.class, "getMovementIntent", -1100,
                -300);
        NodeModel amount = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class,
                new Vector2f(-1030, -300));
        wire(event, asked, MemberNodes.RESULT, amount, "in");
        NodeModel askedSpeed = addNode(event, MultiplyNode.class, new Vector2f(-960, -300));
        wire(event, amount, "out", askedSpeed, "in1");
        setInputConstant(askedSpeed, "in2", WALK_SPEED);
        NodeModel leading = addNode(event, MaxNode.class, new Vector2f(-900, -240));
        wire(event, speed, MemberNodes.RESULT, leading, "in1");
        wire(event, askedSpeed, "out", leading, "in2");

        // ⚠️⚠️⚠️ <b>Capped at the mode's own ceiling, which is what makes this LOCOMOTION speed
        // rather than body speed</b> — and it is the fix for "和移动的衔接…有点那种快速插值动画到移动
        // 的闪烁感".
        //
        // A dodge's root motion is body speed: measured, this character's sideways dodge peaks at
        // about 14 blocks/s against a walk of 4.3. The blend space's X axis clamps, so the pose is
        // unaffected — but WalkRate is Speed over the walk's speed, so the walk cycle UNDERNEATH the
        // montage was being played at its 3× ceiling for the whole dodge. Nobody sees that while the
        // montage covers it; the moment it blends out, a walk running at three times speed is
        // revealed and then decays back to 1. That is the flicker, and it is not a blend-length
        // problem, which is where anyone would look first.
        //
        // Locomotion cannot exceed the mode's ceiling by definition — anything above it is something
        // else moving the body: a montage, a knockback, an explosion. So the cap is general rather
        // than a special case for dodges, and {@code GetMaxSpeed} exists for exactly this (its own
        // javadoc says "dividing speed by this is how a walk cycle keeps its feet planted at any max
        // speed"). It also keeps "faster than walking plays the walk faster" working, because the
        // ceiling rises with whatever raised it.
        NodeModel ceiling = CharacterExample.read(event, mover, MovementComponent.class, "getMaxSpeed", -1100, -180);
        NodeModel locomotion = addNode(event, MinNode.class, new Vector2f(-900, -200));
        wire(event, leading, "out", locomotion, "in1");
        wire(event, ceiling, MemberNodes.RESULT, locomotion, "in2");

        // ⚠️⚠️⚠️ <b>And then gated on there BEING a request at all</b>, which is the half the cap
        // above cannot do. Capping stops the walk cycle from whirring; it does not stop it from
        // walking. Measured with nothing held at all, this character's attack drives Speed to 5.6
        // blocks/s off its own lunge — past the blend space's top sample — so the pose the
        // locomotion layer wants during an attack is a full-stride walk.
        //
        // That is invisible while the montage covers it ({@link SlotNode} stops updating the source
        // once the slot owns the pose, as Unreal does — {@code bAlwaysUpdateSourcePose} defaults to
        // false), and it becomes visible on exactly the frames the montage blends out: the blend
        // space thaws and is immediately told to walk. The report is "经常闪一下".
        //
        // Unreal's own locomotion graphs gate on ACCELERATION rather than velocity —
        // {@code bHasAcceleration}, and root motion never writes acceleration, only velocity
        // ({@code CharacterMovementComponent.cpp} sets {@code Velocity} from root motion and
        // {@code PhysWalking} skips {@code CalcVelocity} entirely while it runs). The intent is our
        // acceleration: the mode's reading of the input, and a montage, knockback or explosion proposes
        // none of its own, so none of them can forge it.
        //
        // A ramp rather than an if, so that a half-deflected stick asks for half a stride; with keys
        // the amount is 0 or 1 and this is the gate it reads as.
        NodeModel gate = addNode(event, DivideNode.class, new Vector2f(-760, -140));
        wire(event, amount, "out", gate, "a");
        setInputConstant(gate, "b", STEERING_THRESHOLD);
        NodeModel gateRamp = addNode(event, ClampNode.class, new Vector2f(-700, -140));
        wire(event, gate, "out", gateRamp, "in");
        setInputConstant(gateRamp, "min", 0f);
        setInputConstant(gateRamp, "max", 1f);
        NodeModel gated = addNode(event, MultiplyNode.class, new Vector2f(-640, -200));
        wire(event, locomotion, "out", gated, "in1");
        wire(event, gateRamp, "out", gated, "in2");
        last = CharacterExample.set(event, last, "next", SPEED, gated, "out", -520, -240);

        last = CharacterExample.setFrom(event, last, mover, MovementComponent.class, "getActorYaw", FACING, -1100, -80);

        // the blend space's Play Rate: never below 1 (under WALK_SPEED the idle blend is what covers
        // the slowing down, and a cycle played slower than authored reads as wading), never above
        // MAX_WALK_RATE. ⚠️ Off the CAPPED AND GATED speed — the same number the blend space is
        // positioned by, because the rate a cycle is played at and the cycle being played have to be
        // describing the same movement. Off the raw speed an attack's lunge set this to 1.3.
        NodeModel ratio = addNode(event, DivideNode.class, new Vector2f(-820, 60));
        wire(event, gated, "out", ratio, "a");
        setInputConstant(ratio, "b", WALK_SPEED);
        NodeModel clamp = addNode(event, ClampNode.class, new Vector2f(-620, 60));
        wire(event, ratio, "out", clamp, "in");
        setInputConstant(clamp, "min", 1f);
        setInputConstant(clamp, "max", MAX_WALK_RATE);
        last = CharacterExample.set(event, last, "next", WALK_RATE, clamp, "out", -320, 60);

        // Direction: the signed angle from where the body faces to where it is <b>being asked to
        // go</b>, which for a body facing the view is the angle from the CAMERA to that — the strafe axis, and
        // the only reason the blend space has a second dimension.
        //
        // ⚠️⚠️⚠️ <b>From the REQUEST, not from the velocity, and that is a departure from
        // CharacterExample.</b> Direction off the velocity is right for a character whose body is only
        // ever moved by its own locomotion; this one's body is also moved by montages, and a montage's
        // root motion IS velocity. Measured while holding A through an attack, Direction wandered
        // <b>170°</b> from the held direction — the blend space underneath the montage was walking
        // almost backwards — and the hand-back at the end of the attack swung it back over the axis's
        // smoothing. That swing is the report: "我攻击的时候按移动键会怪怪的，经常闪一下".
        //
        // The request is also the better signal on its own terms, for the same reason SPEED leads the
        // body: it is non-zero on the frame the key goes down, where the velocity is an acceleration
        // ramp behind it.
        //
        // ⚠️ And it is only written while there IS a request. Releasing the keys makes the request
        // zero, which has no direction at all — so Direction keeps its last value and the character
        // decelerates along the way it was going, instead of snapping to whatever angle a zero vector
        // produces. Nothing reads a stale value at rest: the idle sits on every column of the blend
        // space at speed 0.
        /*
         * ⭐ ONE node — Unreal's "Calculate Direction", which is what every directional blend space
         * it ships is fed by. This used to be six nodes of trigonometry here and six more in
         * CharacterExample, and both copies had the same fault: the facing vector was built as
         * (+sin, cos) where Minecraft's is (−sin, cos), which is that vector mirrored across Z. The
         * strafe axis then meant something different depending on which way the body pointed —
         * right facing north or south, reversed facing east or west, ninety degrees out on a
         * diagonal. A player found it: "面向 west 和 east 就反了…面向斜 45 度 a 和 d 直接是正面行走
         * 的动画". Arithmetic copied between examples is arithmetic that can be copied wrong.
         */
        NodeModel getFacing = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1020, 290));
        setOption(getFacing, "var", FACING);
        // about the body's up, as its facing is (doc 43) — Get Up Direction runs in the chain, as Unreal's does
        NodeModel up = CharacterExample.call(event, last, mover, MovementComponent.class, "getUpDirection", -1020,
                390);
        NodeModel wrapped = CharacterExample.direction(event, asked, MemberNodes.RESULT, getFacing, "out", up,
                -620, 290);

        NodeModel steering = addNode(event, GreaterThanNode.class, new Vector2f(-220, 460));
        wire(event, amount, "out", steering, "a");
        setInputConstant(steering, "b", STEERING_THRESHOLD);
        NodeModel asking = addNode(event, BranchNode.class, new Vector2f(-60, 320));
        wire(event, up, "next", asking, "in");
        wire(event, steering, "out", asking, "cond");
        // only the true side is wired on: the false side ends the chain, which is what "leave
        // Direction as it was" looks like in a graph
        CharacterExample.set(event, asking, "trueExec", DIRECTION, wrapped, MemberNodes.RESULT, 200, 320);
    }

    /** The machine, then the slot the dodge plays through, then the output. */
    private static void buildMainGraph(AnimGraph main, String spaceRef) {
        CustomGraphModelImpl model = main.graphModel;
        AnimStateMachineGraph machine = new AnimStateMachineGraph(true);
        model.addLocalSubgraph(machine.graphModel);
        NodeModel machineNode = model.createNodeWithType(StateMachineNodeModel.class, MACHINE,
                new Vector2f(-360, 0), null, node -> node.setLocalSubgraph(machine.graphModel),
                SpawnFlags.DEFAULT);
        machineNode.defineNode();

        AnimStateMachineGraphModel sm = (AnimStateMachineGraphModel) machine.graphModel;
        NodeModel ground = CharacterExample.blendSpaceState(sm, GROUND, spaceRef, true, -120, 0,
                WALK_RATE);
        wire(sm, require(sm, EntryEditorNode.class), "out", ground, "in");

        // ⚠️ The slot is not decoration: a montage plays through one, so without this node the dodge
        // would be started, replicated, tick its playhead, move the body — and never be seen.
        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(40, 0));
        wire(model, machineNode, "pose", slot, "source");
        wire(model, slot, "pose", require(model, OutputPoseEditorNode.class), "result");
    }

    // ---- the prefab ----

    private static ESObject buildPrefab(String name, SourceModel source, String blueprintRef,
                                        boolean orientToMovement, WitheredInputExample.Built input,
                                        String weaponJoint) {
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), source);
        if (root == null) {
            throw new IllegalStateException("the importer produced nothing for " + source.fileName());
        }
        root.setParent(null, false);

        AnimationComponent imported = root.getComponent(AnimationComponent.class);
        AnimationBlueprintComponent graph = new AnimationBlueprintComponent();
        if (imported != null) {
            graph.setSkeletonRef(imported.skeletonRef());
            graph.copyRigFrom(imported);
            root.removeComponent(imported);
        }
        graph.setBlueprintRef(blueprintRef);
        // ⚠️⚠️ Without this the blows cannot hit anything, and nothing on screen says why: the attack
        // volume hangs on a joint, a joint has no place to be until something poses it, and a server
        // poses nothing by default — see SwordCharacterExample.buildPrefab, which found it first
        graph.setServerPoseEvaluation(
                com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        root.addComponent(graph);
        addWeaponVolume(root, weaponJoint);
        // what runs a blow's actions: the damage effect on every window lands through this
        root.addComponent(new AbilitySystemComponent());

        CharacterMovementComponent mover = new CharacterMovementComponent();
        // The ring the blend space is laid out at IS the cap, so "moving" is the walk pose — see
        // WALK_SPEED. It is vanilla's own number, so this line changes nothing today and is here
        // because the two have to be the same number and one of them is in an asset.
        mover.settings().characterMovement().maxSpeed = WALK_SPEED;
        mover.settings().characterMovement().jumpUpwardsSpeed = JUMP_VELOCITY;
        // ⭐ The one prefab that turns this on, so there is somewhere to see what it does. Withered
        // is a four-hit combo with root motion in every swing, and with the default - the clip owns
        // the facing outright - a player who starts the chain pointing the wrong way cannot correct
        // it until the whole thing is over. On, the two compose: the animation still turns the body
        // by whatever the author animated, AND the ordinary turning toward the camera happens on
        // top. Unreal's bAllowPhysicsRotationDuringAnimRootMotion, and the same two statements in
        // the same order. Every other prefab here leaves it off, which is the engine's default and
        // what a committed attack normally wants.
        mover.settings().characterMovement().allowTurnDuringRootMotion = true;
        root.addComponent(mover);

        PlayerInputComponent playerInput = new PlayerInputComponent();
        playerInput.setOrientRotationToMovement(orientToMovement);
        root.addComponent(playerInput);
        // Unreal's AController: what a Look action turns, and what a cutscene locks.
        root.addComponent(
                new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(input.scriptRef());
        root.addComponent(script);
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(input.contextRef());
        root.addComponent(controls);

        // ⚠️ The camera is components on the prefab, like everything else, in Unreal's two parts: a
        // boom that follows the view and keeps out of walls, and the lens hung off its end
        // (TP_ThirdPersonCharacter.cpp:39-47). The boom has an object of its own because everything
        // under it hangs off the end of the arm. Only consulted while somebody is looking through
        // this body, so the same file spawned as an NPC carries it inertly.
        ESObject boom = new ESObject("CameraBoom");
        SpringArmComponent arm = new SpringArmComponent();
        arm.targetArmLength = CAMERA_DISTANCE;
        arm.socketOffset.set(CAMERA_SIDE, CAMERA_HEIGHT, 0f);
        arm.positionLagSpeed = CAMERA_POSITION_LAG;
        boom.addComponent(arm);
        ESObject lens = new ESObject("FollowCamera");
        lens.addComponent(new CameraComponent());
        boom.addChild(lens);
        root.addChild(boom);
        return root;
    }

    /**
     * <b>The attack volume</b>: an {@code AttackVolume} sphere on the weapon socket — dark until one of
     * the blow windows borrows it (doc 41 §7.1), and the only thing on the prefab that can hurt anything.
     *
     * <p>⚠️ A sphere of {@value #WEAPON_REACH} of a block, which is a <b>reach</b> rather than a weapon:
     * the socket stays within half a block of the body through every blow ({@link WitheredSet#strikes()})
     * — there is no blade in this file to measure — so the volume is sized to what the animation
     * visibly covers in front of the body.
     */
    private static void addWeaponVolume(ESObject root, String weaponJoint) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        ESObject joint = byName.get(weaponJoint);
        if (joint == null) {
            throw new IllegalStateException("no joint called '" + weaponJoint + "' to hang the attack "
                    + "volume on; the rig has " + byName.keySet());
        }
        joint.addComponent(ColliderComponent.attackVolume(EsShape.sphere(WEAPON_REACH)));
    }
}
