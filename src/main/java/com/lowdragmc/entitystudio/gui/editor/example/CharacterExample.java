package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.connect;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.notify.PlayPhotonFxNotify;
import com.lowdragmc.entitystudio.client.notify.PlaySoundNotify;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraphModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.animation.AnimationLibrary;
import com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotifyWindow;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.DivideNode;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A whole character, authored in code and written into the project as ordinary assets: a prefab and a blueprint a
 * user can open, edit and break, not a runtime special case. Every node goes through the editor's own graph model, so
 * the result is the same as one built with a mouse.
 *
 * <p>In code because an example built by hand is a binary blob nobody can review, that drifts the moment a node gains
 * an option, and that cannot be rebuilt on another model. This is a recipe: swap the {@link ClipSet} and the same
 * locomotion appears on another character.
 *
 * <p>What it builds:
 *
 * <pre>
 * Blend spaces          Locomotion   speed [× direction, when the set has strafes]
 *                       Crouch       speed
 *                       Swim         speed                      (when the set has swimming)
 *                       Fly          speed                      (when the set has creative flight)
 *
 * Event Graph           mover ─┬─ Speed, Velocity, VerticalSpeed
 *                              ├─ Grounded, Falling, Crouching, Sprinting
 *                              ├─ Swimming, Flying, Gliding, Climbing
 *                              ├─ VerticalSpeed → ClimbRate (the climb clip's play rate)
 *                              └─ Facing → Direction (the strafe axis)
 *
 * Main Anim Graph       [State Machine: Locomotion] → Output Pose
 *
 *   Entry → Ground ⇄ Crouch
 *             │  ╲
 *             │   ╲── JumpStart ── InAir ── Land ──┐
 *             │        (a jump)   (any fall)       │
 *             └────────────────────────────────────┘
 *
 *   any of the above  →  Fly → Swim → Glide → Climb   (in that priority order)
 *   each of those     →  Ground when it ends on the floor, InAir when it ends in the air
 * </pre>
 *
 * <p>Three things that are easy to get wrong and are not visible afterwards:
 *
 * <ol>
 *   <li>Root motion is Unreal's default, montages only: the attack and dodges travel by their clips' root motion,
 *       and a graph-played clip keeps its travel in the pose. That is right only because these locomotion cycles are
 *       authored in place; a walk cycle that travels would walk away from its own collision box while the mover
 *       walks the box somewhere else (see {@link #buildBlueprint}).</li>
 *   <li>Transition order is priority order. {@code Ground → InAir} ("we left the ground") and
 *       {@code Ground → JumpStart} ("we left the ground going up") are both true on the tick a jump starts and the
 *       first satisfied one wins, so the jump is declared first or the take-off never plays and nothing says why.
 *       The four mode states come before both, in the mode table's order, because "we left the ground" is also
 *       true the instant a creative player takes off.</li>
 *   <li>Every optional state is genuinely optional. Swim, Fly, Climb and Glide appear only when the
 *       {@link ClipSet} names clips for them and the source really has them: a state fed a substitute clip looks
 *       like the transition fired and the animation is wrong, which is worse than a missing state. Minecraft's own
 *       character model has no elytra clip, so the example ships without a Glide state, and
 *       {@link Installed#glideState} says so.</li>
 * </ol>
 */
public final class CharacterExample {

    private CharacterExample() {}

    // ---- the variables the graph runs on. Public, because the tests read them by name ----

    public static final String SPEED = "Speed";
    public static final String VELOCITY = "Velocity";
    public static final String VERTICAL_SPEED = "VerticalSpeed";
    public static final String GROUNDED = "Grounded";
    public static final String FALLING = "Falling";
    public static final String CROUCHING = "Crouching";
    public static final String SPRINTING = "Sprinting";
    public static final String SWIMMING = "Swimming";
    public static final String FLYING = "Flying";
    public static final String GLIDING = "Gliding";
    public static final String CLIMBING = "Climbing";
    /** Vertical speed as a fraction of a normal climb — the climb clip's play rate. */
    public static final String CLIMB_RATE = "ClimbRate";

    public static final String FACING = "Facing";
    public static final String DIRECTION = "Direction";

    // ---- state names, likewise ----

    public static final String GROUND = "Ground";
    public static final String CROUCH = "Crouch";
    public static final String JUMP_START = "JumpStart";
    public static final String IN_AIR = "InAir";
    public static final String LAND = "Land";
    public static final String SWIM = "Swim";
    public static final String FLY = "Fly";
    public static final String GLIDE = "Glide";
    public static final String CLIMB = "Climb";

    // ---- the attack (doc 24 §7) ----

    /** Suffix of the attack montage's asset and name: {@code <name>Attack}. */
    public static final String ATTACK = "Attack";
    /** The notify state over the middle of the attack; the script hears it begin and end. */
    public static final String DAMAGE_WINDOW = "DamageWindow";
    /**
     * The Set By Caller tag the sword character's attack windows carry their damage under (doc 41 §7.5): the number
     * lives on the montage beside its animation, and the shipped damage formula reads it under the same name.
     */
    public static final GameplayTag DAMAGE_TAG = DamageExecution.DAMAGE_CALLER;
    /**
     * How high that window's hit throws what it hits, in blocks; 0 for a swing that does not.
     *
     * <p>Like {@link #DAMAGE_TAG}, which swing of a chain launches is a property of that swing, so it is authored on
     * the notify rather than as a branch in the script. The graph reads it with one {@code Get Hit Parameter} and
     * hands it to one knock-up, which is not queued for a height of zero, so every stage runs the same nodes.
     */
    public static final GameplayTag LAUNCH_TAG = GameplayTag.of("data.knockup");
    /** The sound the attack's Play Sound notify makes as the swing starts — a registered vanilla sound. */
    public static final String ATTACK_SOUND = "minecraft:entity.player.attack.sweep";
    /** The Photon FX the attack's Play Effect notify spawns at the body: the project's {@code photon/fx/test.fx}. */
    public static final String ATTACK_EFFECT = "photon:test";
    /**
     * How long a stand-in attack is made to last, by looping (see {@link #writeAttackMontage}). Three seconds so a
     * multi-process scenario's barriers between "the driver clicked" and "the watcher looked" cannot outrun it; a
     * one-second stand-in was over before the watcher saw it.
     */
    static final float MIN_ATTACK_SECONDS = 3f;

    /** Suffix of the dodge montage's asset and name, and its four section names. */
    public static final String DODGE = "Dodge";

    public static final String DODGE_F = "F";
    public static final String DODGE_B = "B";
    public static final String DODGE_L = "L";
    public static final String DODGE_R = "R";

    /**
     * The speeds the locomotion blend space is laid out over, in blocks per second.
     *
     * <p>Vanilla's own: 4.317 walking, ×1.3 sprinting. This middle sample, where the walk clip gives way to the run,
     * is deliberately below vanilla's walking speed so ordinary walking is already past it: samples that straddle the
     * speed a character actually travels at leave it cross-fading two clips at half weight, which looks like neither.
     */
    static final float WALK_SPEED = 1.6f;

    static final float RUN_SPEED = 4.317f;
    static final float SPRINT_SPEED = 5.6f;
    /** From here a body on the ground travels: well under the slowest gait, {@link #CROUCH_SPEED}. */
    private static final float TRAVEL_SPEED = 0.5f;

    private static final float CROUCH_SPEED = 1.3f;
    private static final float SWIM_SPEED = 3.0f;

    /**
     * Where the forward pose sits on the creative-flight blend space, blocks per second.
     *
     * <p>{@code FlightSettings.flySpeed}, deliberately not the sprint-flight speed: a far sample at twice the usual
     * speed would leave ordinary flight halfway between hover and pose, the fault the walk/run samples avoid.
     * Sprint-flight simply clamps to the far sample.
     */
    private static final float FLY_SPEED = 10.9f;

    /**
     * The speed a ladder is actually climbed at, blocks per second: the divisor for {@link #CLIMB_RATE}.
     *
     * <p>Not {@code ClimbingSettings.climbUpSpeed}: that is assigned after the displacement it causes, so a tick of
     * gravity comes off it first and 4 becomes about 2.4. Dividing by the setting would play the climb at 60% speed.
     */
    private static final float CLIMB_PLAY_SPEED = 2.4f;

    /**
     * What goes between the locomotion pose and Output Pose: where a character's secondary motion lives, as Unreal's
     * post-process nodes sit after the state machine. {@link SkirtExample} is the worked example, twelve Anim
     * Dynamics chains each taking the pose the one before produced.
     *
     * <p>A tail that returns the pose it was given is the identity, and {@code null} is the same: locomotion straight
     * to the output, which is every other character here.
     */
    @FunctionalInterface
    public interface PoseTail {

        /**
         * Appends nodes to {@code model} and hands back whichever one now carries the pose.
         *
         * @param blueprint the blueprint being built, so a tail can declare the variables its nodes read (a physics
         *                  chain's Alpha is a graph-level knob). Declare them and call
         *                  {@code refreshVariableTypedNodes()} before creating any node that reads one
         * @param pose      the node currently producing the pose; read its {@code "pose"} port. It is the slot the
         *                  montages play through, so anything here is downstream of an attack as well as the walk
         */
        NodeModel append(AnimationBlueprint blueprint, CustomGraphModelImpl model, NodeModel pose);

        /**
         * Appends to the Event Graph what the nodes above read, before they are made: declare the variables here (and
         * call {@code refreshVariableTypedNodes()}), then write them after {@code last}.
         *
         * @param last the last statement of the update, run only while there is a body to read; chain from its
         *             {@code "next"}
         * @return the new last statement
         */
        default NodeModel appendEvents(AnimationBlueprint blueprint, CustomGraphModelImpl event, NodeModel last) {
            return last;
        }
    }

    /** What {@link #install} produced, and what it could not. */
    public record Installed(
            ResourceLocation prefabRef,
            String blueprintRef,
            String locomotionSpaceRef,
            String crouchSpaceRef,
            @Nullable String swimSpaceRef,
            @Nullable String flySpaceRef,
            boolean twoDimensional,
            boolean climbState,
            boolean glideState,
            boolean orientToMovement,
            List<String> missingClips,
            InputExample.Built input,
            String attackMontageRef,
            @Nullable String dodgeMontageRef) {}

    /**
     * Builds the whole example on {@code sourceName} and writes it into the project.
     *
     * @param sourceName the source model's display name, as it appears in the Resources panel
     * @param clips      which clip plays which role — see {@link ClipSet}
     * @param name       what to call the assets; {@code "Character"} gives {@code Character.esprefab}
     * @param orientToMovement whether the body faces where it is going or where the camera is
     *                      ({@link PlayerInputComponent#orientRotationToMovement}). A parameter, not a rule about the
     *                      clip set: the clips decide what the blend space can be, the author decides how the
     *                      character should feel, and an earlier version answered the second with the first
     * @throws IllegalStateException when the source is not in the library at all. A missing clip is not fatal: it
     *                               is reported in {@link Installed#missingClips} and its state falls back, because
     *                               an example that refuses to build on a model one animation short is one nobody
     *                               can try
     */
    public static Installed install(String sourceName, ClipSet clips, String name, boolean orientToMovement) {
        return install(sourceName, clips, name, orientToMovement, null, null, false);
    }

    /**
     * {@link #install(String, ClipSet, String, boolean)}, for an example that is this character and a little more
     * ({@link FirstPersonExample}).
     *
     * @param dress        handed the prefab before it is written: objects and settings of its own
     * @param tail         what goes between the locomotion pose and Output Pose, and what it reads ({@link PoseTail})
     * @param itemUseSlows whether the controls walk at a fifth of the speed while an item is in use, as Minecraft's own
     *                     do ({@link InputExample#build(String, String, String, float[], boolean)}); that no sprint
     *                     starts then is the mover's own rule
     */
    public static Installed install(
            String sourceName,
            ClipSet clips,
            String name,
            boolean orientToMovement,
            @Nullable Consumer<ESObject> dress,
            @Nullable PoseTail tail,
            boolean itemUseSlows) {
        SourceModel source = findSource(sourceName);
        String sourceRef = refOf(SourceModelResource.INSTANCE, sourceName);
        // the character's own clips first, then the ones its set borrows — mc_man's attack and
        // dodges live in mc_man_fist, a second export of the same rig with the same skin
        List<String> clipSources = new ArrayList<>();
        clipSources.add(source.uuid());
        for (String extra : clips.animationSources()) {
            SourceModel borrowed = findSourceOrNull(extra);
            if (borrowed == null) {
                EntityStudio.LOGGER.warn(
                        "[es] the {} example borrows animations from '{}', which is not "
                                + "imported — those roles fall back",
                        name,
                        extra);
                continue;
            }
            clipSources.add(borrowed.uuid());
        }
        Clips resolved = new Clips(clipSources, clips);

        boolean twoDimensional =
                clips.hasStrafe() && resolved.hasAll(clips.walkBack(), clips.strafeLeft(), clips.strafeRight());
        // no preview model on the spaces: the editor infers it from their clips (PreviewSubjects)
        String locomotionRef = writeBlendSpace(locomotionSpace(name, resolved, twoDimensional), name + "Locomotion");
        String crouchRef = writeBlendSpace(crouchSpace(name, resolved), name + "Crouch");
        String swimRef = resolved.hasAll(clips.swimIdle(), clips.swimForward())
                ? writeBlendSpace(swimSpace(name, resolved), name + "Swim")
                : null;
        String flyRef = clips.hasFlight() && resolved.hasAll(clips.flyIdle(), clips.flyForward())
                ? writeBlendSpace(flySpace(name, resolved), name + "Fly")
                : null;
        boolean climbState = clips.hasClimb() && resolved.has(clips.climb());
        boolean glideState = clips.hasGlide() && resolved.has(clips.glide());

        AnimationBlueprint blueprint =
                buildBlueprint(sourceRef, resolved, locomotionRef, crouchRef, swimRef, flyRef, twoDimensional, tail);
        String blueprintRef = writeAsset(
                AnimationBlueprintResource.INSTANCE,
                name + "Locomotion",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        // the other half of a character: what the keys mean, and what it does about them, also as ordinary assets
        String attackMontageRef = writeAttackMontage(name, resolved);
        float[] dodgeStarts = new float[4];
        String dodgeMontageRef = writeDodgeMontage(name, resolved, dodgeStarts);
        InputExample.Built input =
                InputExample.build(name, attackMontageRef, dodgeMontageRef, dodgeStarts, itemUseSlows);

        ESObject root = buildPrefab(name, source, blueprintRef, orientToMovement, input);
        if (dress != null) {
            dress.accept(root);
        }
        var prefabRef = writePrefab(name, root);

        if (!resolved.missing.isEmpty()) {
            EntityStudio.LOGGER.warn(
                    "[es] the {} example was built without {} — those states fall " + "back to a clip that does exist",
                    name,
                    resolved.missing);
        }
        return new Installed(
                prefabRef,
                blueprintRef,
                locomotionRef,
                crouchRef,
                swimRef,
                flyRef,
                twoDimensional,
                climbState,
                glideState,
                orientToMovement,
                List.copyOf(resolved.missing),
                input,
                attackMontageRef,
                dodgeMontageRef);
    }

    /**
     * The attack montage (doc 24 §7): one segment of the attack clip on the default slot, one section, and a
     * {@value #DAMAGE_WINDOW} notify state over the middle handled by {@code es:montage_notify_window}, which is how
     * the script hears "the blade is live" on the server, where a hit is judged, and on every client, where it is only
     * shown.
     *
     * <p>A source with no attack animation (none named, or not found) gets the jump's take-off as a stand-in, looped
     * until the montage lasts at least {@value #MIN_ATTACK_SECONDS} seconds so the flow is visible and testable. The
     * window sits at 30–50 % of whatever the montage's length turns out to be, for the same reason.
     */
    static String writeAttackMontage(String name, Clips clips) {
        String wanted = clips.set.attack();
        String clipRef = clips.or(wanted, clips.set.jumpStart());
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, clipRef);
        float duration = clip == null || clip.duration() <= 0f ? 1f : clip.duration();
        boolean standIn = wanted == null || !clipRef.equals(clips.byName.get(wanted));
        if (!standIn) {
            clipRef = offeringRootMotion(name + ATTACK + "Clip", clipRef, clip);
        }
        int laps = standIn ? Math.max(1, (int) Math.ceil(MIN_ATTACK_SECONDS / duration)) : 1;
        MontageSegment segment = new MontageSegment(clipRef, 0f, 0f, duration, 1f, laps);
        float length = duration * laps;
        NotifyEvent window =
                NotifyEvent.state(1, 0.3f * length, 0.2f * length, 0, new MontageNotifyWindow(DAMAGE_WINDOW));
        // the swing's sound, on a track of its own: a client-only type (doc 27 §6-5) that the server side of this
        // same montage loads as an unknown notify and never plays
        NotifyEvent swing = NotifyEvent.instant(2, 0.05f * length, 1, new PlaySoundNotify(ATTACK_SOUND));
        // a Photon FX burst at the body, client-only too; a client without the fx file plays nothing and says so once
        NotifyEvent burst = NotifyEvent.instant(3, 0.1f * length, 1, new PlayPhotonFxNotify(ATTACK_EFFECT));
        Montage montage = new Montage(
                name + ATTACK,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, List.of(segment))),
                List.of(new MontageSection("Default", 0f)),
                new MontageBlend(0.1f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.2f, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                new NotifyEvent[] {window, swing, burst});
        return writeAsset(MontageResource.INSTANCE, name + ATTACK, montage);
    }

    /**
     * The dodge montage: one montage, four sections (F, B, L, R), each direction's clip laid end to end on the
     * default slot and none linked to the next, so a play that starts at a section's start ends at its end. The
     * script picks the direction by where it starts the montage ({@code startAt}); {@code dodgeStarts} hands back the
     * four section starts in seconds, in that order.
     *
     * <p>Sections rather than four montages because the direction is the only thing that differs, and it is the
     * montage feature an author reaches for first (a combo is the same shape with links). Null when the set has no
     * dodge for every direction or the source lacks one: there is no half a dodge.
     */
    @Nullable
    static String writeDodgeMontage(String name, Clips clips, float[] dodgeStarts) {
        ClipSet set = clips.set;
        if (!set.hasDodge()) {
            return null;
        }
        String[] wanted = {set.dodgeForward(), set.dodgeBack(), set.dodgeLeft(), set.dodgeRight()};
        String[] sections = {DODGE_F, DODGE_B, DODGE_L, DODGE_R};
        // all four first: the loop below writes a clip asset per dodge, and a miss found after two were written
        // would leave orphan clips in the library and a half-filled dodgeStarts behind a null
        for (String clip : wanted) {
            if (!clips.has(clip)) {
                return null;
            }
        }
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> starts = new ArrayList<>();
        float at = 0f;
        for (int i = 0; i < 4; i++) {
            String ref = clips.byName.get(wanted[i]);
            Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
            float duration = clip == null || clip.duration() <= 0f ? 1f : clip.duration();
            ref = offeringRootMotion(name + DODGE + sections[i], ref, clip);
            segments.add(new MontageSegment(ref, at, duration));
            starts.add(new MontageSection(sections[i], at));
            dodgeStarts[i] = at;
            at += duration;
        }
        Montage montage = new Montage(
                name + DODGE,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                starts,
                new MontageBlend(0.05f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.15f, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0]);
        return writeAsset(MontageResource.INSTANCE, name + DODGE, montage);
    }

    /**
     * The clip as an editable asset that offers its travel as movement: what an author does by copying a clip out of
     * the source's cache and ticking Root Motion in the clip editor.
     *
     * <p>The importer lifts the root's travel into a track, but {@link Clip#enableRootMotion()} is the author's call
     * and starts off (Unreal's per-sequence {@code bEnableRootMotion}, same default). The cache is regenerated on
     * every import, so the flag cannot live there; hence the copy. A clip with no travel, or already offering it, is
     * used where it is.
     */
    static String offeringRootMotion(String assetName, String ref, @Nullable Clip clip) {
        if (clip == null || clip.rootMotion() == null || clip.enableRootMotion()) {
            return ref;
        }
        return copiedFrom(ref, writeAsset(ClipResource.INSTANCE, assetName, clip.withRootMotionEnabled(true)));
    }

    /**
     * Records that a clip copied out of a source's import previews on that source. The copy lives in the library, not
     * the source's cache, so its path no longer ties it to the model, and a copy whose tracks do not match a rig
     * closely enough previews on nothing. Recorded the way an author would ({@code EditorMeta}), like a blueprint's
     * Preview Source: the clip editor, and every montage that borrows its first clip's subject, pose the model.
     *
     * @return {@code copyRef}
     */
    static String copiedFrom(String originalRef, String copyRef) {
        var subject = PreviewSubjects.sourceWithGeometry(
                PreviewSubjects.cacheUuidOf(AssetLookup.pathOf(ClipResource.INSTANCE, originalRef)));
        var copy = AssetLookup.pathOf(ClipResource.INSTANCE, copyRef);
        if (!subject.isEmpty() && copy != null) {
            EditorMeta.setPreview(copy, subject, null);
        }
        return copyRef;
    }

    @Nullable
    static SourceModel findSourceOrNull(String name) {
        try {
            return findSource(name);
        } catch (IllegalStateException missing) {
            return null;
        }
    }

    // ---- clips ----

    /**
     * The reference of the clip called {@code name} in one source's import, or {@code null} when that import has no
     * such clip. Unlike a bare name lookup:
     * <ul>
     *   <li>Scoped to the source. Clip names collide across models, and a library-wide lookup hands back another
     *       character's walk, posing this rig with somebody else's skeleton.</li>
     *   <li>Matched on the name in the path. The same collision makes the library list every claimant but the first
     *       as {@code "walk (spider)"}, so matching the listed name finds the clip of whichever model sorts first and
     *       nothing for the rest ({@link AssetLookup#assetName}).</li>
     * </ul>
     */
    @Nullable
    public static String clipIn(String sourceUuid, String name) {
        String marker = "/" + sourceUuid + "/";
        for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
            if (entry.getKey().contains(marker)
                    && AssetLookup.assetName(entry.getKey()).equals(name)) {
                return entry.getKey();
            }
        }
        return null;
    }

    /**
     * Clip references for one source model, by role, resolved once. Scoped to the given sources' cache folders (the
     * path carries the uuid), for the reason {@link #clipIn} is.
     */
    static final class Clips {

        private final Map<String, String> byName = new LinkedHashMap<>();
        private final List<String> missing = new ArrayList<>();
        private final ClipSet set;

        /**
         * @param sourceUuids the character's own source first, then any the set borrows animations
         *                    from ({@link ClipSet#animationSources()}); a name found in several is
         *                    taken from the first
         */
        Clips(List<String> sourceUuids, ClipSet set) {
            this.set = set;
            for (String uuid : sourceUuids) {
                String marker = "/" + uuid + "/";
                for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
                    if (entry.getKey().contains(marker)) {
                        // keyed by the name in the path, not the listed one ("walk (mc_man)"): see clipIn
                        byName.putIfAbsent(AssetLookup.assetName(entry.getKey()), entry.getKey());
                    }
                }
            }
        }

        /** The ref for a role, or the idle clip when that role's animation is not in this source. */
        String or(@Nullable String wanted, String fallbackRole) {
            String found = wanted == null ? null : byName.get(wanted);
            if (found != null) {
                return found;
            }
            if (wanted != null && !missing.contains(wanted)) {
                missing.add(wanted);
            }
            String fallback = byName.get(fallbackRole);
            if (fallback == null) {
                throw new IllegalStateException("this source has neither " + wanted + " nor the " + "fallback "
                        + fallbackRole + " — it is not a character");
            }
            return fallback;
        }

        /** The idle clip, which every fallback lands on and which must exist. */
        String idle() {
            return or(set.idle(), set.idle());
        }

        /** The roles whose clip this source has not got, in the order they were asked for. */
        List<String> missing() {
            return List.copyOf(missing);
        }

        /**
         * Whether this source really carries the named clip, recording a miss when it does not: that tells "the set
         * describes no swim state" from "the model was exported without the clip the set names". Both leave the state
         * out; only the second is a mistake, and {@link #or} alone would not record it, since the optional states
         * never reach it.
         */
        boolean has(@Nullable String name) {
            if (name == null) {
                return false;
            }
            if (byName.containsKey(name)) {
                return true;
            }
            if (!missing.contains(name)) {
                missing.add(name);
            }
            return false;
        }

        boolean hasAll(String... names) {
            boolean all = true;
            for (String candidate : names) {
                all &= has(candidate); // every one of them, so every miss is reported
            }
            return all;
        }
    }

    // ---- blend spaces ----

    /**
     * How every example blend space eases its inputs: Unreal's Exponential at 0.4 s.
     *
     * <p>That is the response these were tuned with before smoothing had a type, an exponential approach with a
     * 0.15 s time constant, in Unreal's units: its Exponential divides the Smoothing Time by e
     * ({@code FFIRFilterTimeBased::UpdateAndGetFilteredData}), and 0.15·e ≈ 0.41. Unreal's default type is a Spring
     * Damper; moving to it would be a change of feel rather than a fix.
     */
    static final BlendSpace.Smoothing AXIS_SMOOTHING =
            BlendSpace.Smoothing.of(0.4f, BlendSpace.SmoothingType.EXPONENTIAL);

    /**
     * The Direction axis every strafe set here is laid out on: −180..180, with Wrap Input on because both ends are
     * straight back ({@link BlendSpace.Axis#wrapInput}). Without it, walking backwards while the view turned
     * flickered through the forward and sideways walks.
     */
    static BlendSpace.Axis directionAxis() {
        return new BlendSpace.Axis(DIRECTION, -180f, 180f, AXIS_SMOOTHING).withWrapInput(true);
    }

    /**
     * Idle → walk → run → sprint along speed, and, when the set has strafes, the same row again at ±90° and 180°.
     *
     * <p>The 2D version is Epic's {@code BS_MM_WalkRunStrafe}: a character running north while the camera points east
     * plays the sideways clip rather than turning to face its velocity. Without a strafe set the row at direction 0 is
     * all there is, and {@code ClipSet.hasStrafe} makes that visible rather than silently approximated.
     */
    static BlendSpace locomotionSpace(String name, Clips clips, boolean twoDimensional) {
        var speed = new BlendSpace.Axis(SPEED, 0f, SPRINT_SPEED, AXIS_SMOOTHING);
        String idle = clips.idle();
        String walk = clips.or(clips.set.walk(), clips.set.idle());
        String run = clips.or(clips.set.run(), clips.set.walk());
        String sprint = clips.or(clips.set.sprint(), clips.set.run());
        if (!twoDimensional) {
            return new BlendSpace(
                    name + "Locomotion",
                    speed,
                    null,
                    List.of(
                            new BlendSpace.Sample(idle, 0f, 0f),
                            new BlendSpace.Sample(walk, WALK_SPEED, 0f),
                            new BlendSpace.Sample(run, RUN_SPEED, 0f),
                            new BlendSpace.Sample(sprint, SPRINT_SPEED, 0f)));
        }
        String back = clips.or(clips.set.walkBack(), clips.set.walk());
        String left = clips.or(clips.set.strafeLeft(), clips.set.walk());
        String right = clips.or(clips.set.strafeRight(), clips.set.walk());
        return new BlendSpace(
                name + "Locomotion",
                speed,
                directionAxis(),
                List.of(
                        // standing still is the same pose whichever way the stick was last pointing, so the
                        // idle sits on every column: without it the triangulation at speed 0 interpolates
                        // between two walk cycles and the character marches on the spot
                        new BlendSpace.Sample(idle, 0f, -180f),
                        new BlendSpace.Sample(idle, 0f, -90f),
                        new BlendSpace.Sample(idle, 0f, 0f),
                        new BlendSpace.Sample(idle, 0f, 90f),
                        new BlendSpace.Sample(idle, 0f, 180f),
                        new BlendSpace.Sample(back, WALK_SPEED, -180f),
                        new BlendSpace.Sample(left, WALK_SPEED, -90f),
                        new BlendSpace.Sample(walk, WALK_SPEED, 0f),
                        new BlendSpace.Sample(right, WALK_SPEED, 90f),
                        new BlendSpace.Sample(back, WALK_SPEED, 180f),
                        new BlendSpace.Sample(back, RUN_SPEED, -180f),
                        new BlendSpace.Sample(left, RUN_SPEED, -90f),
                        new BlendSpace.Sample(run, RUN_SPEED, 0f),
                        new BlendSpace.Sample(right, RUN_SPEED, 90f),
                        new BlendSpace.Sample(back, RUN_SPEED, 180f),
                        new BlendSpace.Sample(sprint, SPRINT_SPEED, 0f)));
    }

    static BlendSpace crouchSpace(String name, Clips clips) {
        var speed = new BlendSpace.Axis(SPEED, 0f, CROUCH_SPEED, AXIS_SMOOTHING);
        String crouchIdle = clips.or(clips.set.crouchIdle(), clips.set.idle());
        String crouchWalk = clips.or(clips.set.crouchWalk(), clips.set.walk());
        if (clips.set.crouchBack() == null) {
            return new BlendSpace(
                    name + "Crouch",
                    speed,
                    null,
                    List.of(
                            new BlendSpace.Sample(crouchIdle, 0f, 0f),
                            new BlendSpace.Sample(crouchWalk, CROUCH_SPEED, 0f)));
        }
        String crouchBack = clips.or(clips.set.crouchBack(), clips.set.crouchWalk());
        return new BlendSpace(
                name + "Crouch",
                speed,
                directionAxis(),
                List.of(
                        new BlendSpace.Sample(crouchIdle, 0f, -180f),
                        new BlendSpace.Sample(crouchIdle, 0f, 0f),
                        new BlendSpace.Sample(crouchIdle, 0f, 180f),
                        new BlendSpace.Sample(crouchBack, CROUCH_SPEED, -180f),
                        new BlendSpace.Sample(crouchWalk, CROUCH_SPEED, 0f),
                        new BlendSpace.Sample(crouchBack, CROUCH_SPEED, 180f)));
    }

    static BlendSpace swimSpace(String name, Clips clips) {
        var speed = new BlendSpace.Axis(SPEED, 0f, SWIM_SPEED, AXIS_SMOOTHING);
        return new BlendSpace(
                name + "Swim",
                speed,
                null,
                List.of(
                        new BlendSpace.Sample(clips.or(clips.set.swimIdle(), clips.set.idle()), 0f, 0f),
                        new BlendSpace.Sample(clips.or(clips.set.swimForward(), clips.set.walk()), SWIM_SPEED, 0f)));
    }

    /**
     * Hovering to flying forward, over speed: creative flight. Two samples like the swim space, because there are
     * exactly two poses, still in the air and moving through it, and the animation is the cross-fade between them.
     */
    static BlendSpace flySpace(String name, Clips clips) {
        var speed = new BlendSpace.Axis(SPEED, 0f, FLY_SPEED, AXIS_SMOOTHING);
        return new BlendSpace(
                name + "Fly",
                speed,
                null,
                List.of(
                        new BlendSpace.Sample(clips.or(clips.set.flyIdle(), clips.set.idle()), 0f, 0f),
                        new BlendSpace.Sample(clips.or(clips.set.flyForward(), clips.set.idle()), FLY_SPEED, 0f)));
    }

    // ---- the blueprint ----

    static AnimationBlueprint buildBlueprint(
            String sourceRef,
            Clips clips,
            String locomotionRef,
            String crouchRef,
            @Nullable String swimRef,
            @Nullable String flyRef,
            boolean twoDimensional,
            @Nullable PoseTail tail) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        // Montages move the body (doc 24): the attack lunges and a dodge travels by their clips' own root motion,
        // carried as layered moves through the mover. Under this mode the locomotion clips keep their travel in the
        // pose, and can, because mc_man's walk and run cycles are authored in place (the root never leaves the origin
        // horizontally); that is what makes Unreal's default right here too.
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);

        declare(blueprint, VarType.FLOAT, SPEED);
        declare(blueprint, VarType.VECTOR, VELOCITY);
        declare(blueprint, VarType.FLOAT, VERTICAL_SPEED);
        // true: the preview and any un-driven instance run on this once the Event Graph's guard stops writing, and
        // "not grounded" would send the state machine to the airborne state, falling for ever
        declare(blueprint, VarType.BOOL, GROUNDED, 1f);
        declare(blueprint, VarType.BOOL, FALLING);
        declare(blueprint, VarType.BOOL, CROUCHING);
        declare(blueprint, VarType.BOOL, SPRINTING);
        declare(blueprint, VarType.BOOL, SWIMMING);
        declare(blueprint, VarType.BOOL, FLYING);
        declare(blueprint, VarType.BOOL, GLIDING);
        declare(blueprint, VarType.BOOL, CLIMBING);
        // 1, as GROUNDED: the preview runs on this, and a climb frozen at rate zero with no ladder in view looks
        // like a broken state rather than a hanging character
        declare(blueprint, VarType.FLOAT, CLIMB_RATE, 1f);
        declare(blueprint, VarType.FLOAT, FACING);
        declare(blueprint, VarType.FLOAT, DIRECTION);
        blueprint.refreshVariableTypedNodes();

        NodeModel last = buildEventGraph(blueprint);
        if (tail != null) {
            tail.appendEvents(blueprint, blueprint.eventGraph().graphModel, last);
        }
        buildMainGraph(blueprint, main, clips, locomotionRef, crouchRef, swimRef, flyRef, twoDimensional, tail);
        return blueprint;
    }

    /**
     * Everything the pose graph reads, asked of the mover and written into variables.
     *
     * <p>Each reading is a member of the mover, its Target wired from one {@code Get Owning Movement} — Unreal's
     * {@code TryGetPawnOwner()->GetMovementComponent()} — which is also what the guard asks about.
     */
    private static NodeModel buildEventGraph(AnimationBlueprint blueprint) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = owningMovement(event, -1800, 0);
        NodeModel found = found(event, mover, -1600, 0);

        // Nothing is written when there is no mover to read: the branch every Unreal ABP template opens with
        // (Cast to Character, if invalid return). The editor preview runs the Event Graph with no entity behind it
        // (Persona too: UAnimInstance::UpdateAnimation calls BlueprintUpdateAnimation unconditionally). Without the
        // guard every reader's zero is written each frame, the preview is permanently "speed 0, not grounded", which
        // the state machine reads as airborne, and anything typed into the preview value panel is overwritten a frame
        // later.
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-1400, -420));
        wire(event, found, "out", guard, "cond");
        wire(event, entry, "next", guard, "in");

        NodeModel velocity = read(event, mover, MovementComponent.class, "getVelocity", -1100, -320);
        NodeModel last = set(event, guard, "trueExec", VELOCITY, velocity, MemberNodes.RESULT, -820, -320);
        last = setFrom(event, last, mover, MovementComponent.class, "getGroundSpeed", SPEED, -1100, -240);
        last = setFrom(event, last, mover, CharacterMovementComponent.class, "isGrounded", GROUNDED, -1100, -160);
        last = setFrom(event, last, mover, CharacterMovementComponent.class, "isFalling", FALLING, -1100, -80);
        last = setFrom(event, last, mover, CharacterMovementComponent.class, "isCrouching", CROUCHING, -1100, 0);
        last = setFrom(event, last, mover, CharacterMovementComponent.class, "isSprinting", SPRINTING, -1100, 80);
        last = setFrom(event, last, mover, CharacterMovementComponent.class, "isSwimming", SWIMMING, -1100, 160);
        // the three modes vanilla has and a walk cycle cannot describe; asked of the mode, not the world, so a
        // character whose table renames one still answers (CharacterMovementComponent.isClimbing)
        last = setFrom(event, last, mover, CharacterMovementComponent.class, "isFlying", FLYING, -1100, 240);
        last = setFrom(event, last, mover, CharacterMovementComponent.class, "isGliding", GLIDING, -1100, 320);
        last = setFrom(event, last, mover, CharacterMovementComponent.class, "isClimbing", CLIMBING, -1100, 400);
        last = setFrom(event, last, mover, MovementComponent.class, "getActorYaw", FACING, -1100, 480);

        // vertical speed: the Y of the velocity we already read, so a jump can be told from a fall
        NodeModel breakVelocity = addNode(event, VectorNodes.Break.class, new Vector2f(-820, 580));
        wire(event, velocity, MemberNodes.RESULT, breakVelocity, "in");
        last = set(event, last, "next", VERTICAL_SPEED, breakVelocity, "y", -520, 580);

        // the same number as the climb clip's play rate. Signed, so one animation covers hauling up (forward at 1),
        // a crouching body holding on (stopped) and sliding down (backwards). Divided here rather than in the
        // state's graph so every derived number is in the Event Graph.
        NodeModel climbRate = addNode(event, DivideNode.class, new Vector2f(-520, 680));
        wire(event, breakVelocity, "y", climbRate, "a");
        setInputConstant(climbRate, "b", CLIMB_PLAY_SPEED);
        last = set(event, last, "next", CLIMB_RATE, climbRate, "out", -220, 680);

        // direction: the angle between where the body faces and where it is going, the strafe axis. Written whether
        // or not the blend space uses it, so 2D locomotion is only a matter of swapping the blend space. One call,
        // Unreal's Calculate Direction: see AnimationLibrary.calculateDirection for what the hand-built nodes it
        // replaces got wrong.
        NodeModel getFacing = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1020, 830));
        setOption(getFacing, "var", FACING);
        // the facing is an angle about the body's up, so the travel is read about it too (the world's up until
        // something turns the body, doc 43). Get Up Direction is not pure, so it runs in the chain, as Unreal's does,
        // and its answer is read after it
        NodeModel up = call(event, last, mover, MovementComponent.class, "getUpDirection", -1020, 930);
        NodeModel wrapped = direction(event, velocity, MemberNodes.RESULT, getFacing, "out", up, -620, 830);
        return set(event, up, "next", DIRECTION, wrapped, MemberNodes.RESULT, 60, 860);
    }

    /**
     * {@code Get Owning Movement} — the mover the blueprint animates, Unreal's
     * {@code TryGetPawnOwner()->GetMovementComponent()}: asked once, and wired into the Target of every read, which
     * reads nothing when left unwired (doc 14 §7.4.3). Its answer is {@link MemberNodes#RESULT}.
     */
    static NodeModel owningMovement(CustomGraphModelImpl event, float x, float y) {
        return GraphAuthoring.addFunction(event, AnimationBlueprintRun.class, "getOwningMovement", new Vector2f(x, y));
    }

    /**
     * {@code Not Null(mover)} — whether the blueprint has a mover to read, Unreal's {@code TryGetPawnOwner → IsValid}
     * that every template's update opens with. Its {@code out} is the answer.
     */
    static NodeModel found(CustomGraphModelImpl event, NodeModel mover, float x, float y) {
        NodeModel valid = addNode(event, NotNullNode.class, new Vector2f(x, y));
        wire(event, mover, MemberNodes.RESULT, valid, "in");
        return valid;
    }

    /** A {@code Set Variable} fed by a reading of {@code mover}, appended to the execution chain. */
    static NodeModel setFrom(
            CustomGraphModelImpl event,
            NodeModel previous,
            NodeModel mover,
            Class<?> owner,
            String member,
            String variable,
            float x,
            float y) {
        NodeModel node = read(event, mover, owner, member, x, y);
        return set(event, previous, "next", variable, node, MemberNodes.RESULT, x + 280, y);
    }

    /** A reading of {@code mover} — a pure member, its Target wired from it. Its answer is {@link MemberNodes#RESULT}. */
    static NodeModel read(
            CustomGraphModelImpl event, NodeModel mover, Class<?> owner, String member, float x, float y) {
        NodeModel node = GraphAuthoring.addFunction(event, owner, member, new Vector2f(x, y));
        wire(event, mover, MemberNodes.RESULT, node, ScriptTargets.PORT);
        return node;
    }

    /** A member of {@code mover} with execution pins, run after {@code previous}; read its answer after it. */
    static NodeModel call(
            CustomGraphModelImpl event,
            NodeModel previous,
            NodeModel mover,
            Class<?> owner,
            String member,
            float x,
            float y) {
        NodeModel node = read(event, mover, owner, member, x, y);
        wire(event, previous, "next", node, MemberNodes.TRIGGER);
        return node;
    }

    /** Unreal's {@code Calculate Direction} of a travel, a facing and the up the facing is about. */
    static NodeModel direction(
            CustomGraphModelImpl event,
            NodeModel travel,
            String travelPort,
            NodeModel facing,
            String facingPort,
            NodeModel up,
            float x,
            float y) {
        NodeModel node =
                GraphAuthoring.addFunction(event, AnimationLibrary.class, "calculateDirection", new Vector2f(x, y));
        wire(event, travel, travelPort, node, "velocity");
        wire(event, facing, facingPort, node, "facing");
        wire(event, up, MemberNodes.RESULT, node, "up");
        return node;
    }

    static NodeModel set(
            CustomGraphModelImpl event,
            NodeModel previous,
            String previousPort,
            String variable,
            NodeModel value,
            String valuePort,
            float x,
            float y) {
        NodeModel node = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(x, y));
        setOption(node, "var", variable);
        wire(event, value, valuePort, node, "value");
        wire(event, previous, previousPort, node, "trigger");
        return node;
    }

    static VariableDeclarationModelBase declare(AnimationBlueprint blueprint, VarType type, String name) {
        var variable = blueprint.addVariable(type);
        blueprint.renameVariable(variable, name);
        return variable;
    }

    /** The same, starting at a value other than the type's own default. */
    static VariableDeclarationModelBase declare(
            AnimationBlueprint blueprint, VarType type, String name, float defaultValue) {
        var variable = declare(blueprint, type, name);
        EsVariableDefaults.set(variable, defaultValue);
        return variable;
    }

    /**
     * A variable something outside the graph decides, so its value is sent to every client drawing the entity (design
     * doc 39 §7).
     *
     * <p>Not the default. Almost every variable here is written by the Event Graph from the mover, which a client
     * works out for itself every frame; these are the ones it cannot, such as a stance a script chose on the server.
     * Getting this wrong has no symptom in single player: the character animates perfectly for the author and stands
     * in the wrong pose for everybody else.
     */
    static VariableDeclarationModelBase declareReplicated(AnimationBlueprint blueprint, VarType type, String name) {
        var variable = declare(blueprint, type, name);
        blueprint.setReplicated(variable, true);
        return variable;
    }

    // ---- the state machine ----

    /**
     * A state that stands for a movement mode, and the variable that says it is running.
     *
     * <p>The list of these is the priority order, the same order {@code CharacterMovementComponent.buildModes}
     * declares its transitions in: flight beats water, water beats an open elytra, a ladder is last. Deriving every
     * rule from the one list stops the graph and the solver drifting apart, which would show as a character swimming
     * while a creative player flies: a bug in the animation only, so it looks like a rendering fault.
     */
    private record ModeState(NodeModel node, String variable) {}

    private static void buildMainGraph(
            AnimationBlueprint blueprint,
            AnimGraph main,
            Clips clips,
            String locomotionRef,
            String crouchRef,
            @Nullable String swimRef,
            @Nullable String flyRef,
            boolean twoDimensional,
            @Nullable PoseTail tail) {
        CustomGraphModelImpl model = main.graphModel;
        AnimStateMachineGraph machine = new AnimStateMachineGraph(true);
        model.addLocalSubgraph(machine.graphModel);
        NodeModel machineNode = model.createNodeWithType(
                StateMachineNodeModel.class,
                "Locomotion",
                new Vector2f(-160, 0),
                null,
                node -> node.setLocalSubgraph(machine.graphModel),
                SpawnFlags.DEFAULT);
        machineNode.defineNode();
        // the slot montages play through (doc 24 §7): the state machine underneath, an attack on top of it while
        // one plays
        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(60, 0));
        wire(model, machineNode, "pose", slot, "source");
        // after the slot, not before: secondary motion answers what the body is doing, and while a montage plays
        // that is the montage. Cloth hung off the state machine alone would go still for a whole attack.
        NodeModel pose = tail == null ? slot : tail.append(blueprint, model, slot);
        wire(model, pose, "pose", require(model, OutputPoseEditorNode.class), "result");

        var sm = (AnimStateMachineGraphModel) machine.graphModel;
        NodeModel ground = blendSpaceState(sm, GROUND, locomotionRef, twoDimensional, -120, 0);
        NodeModel crouch = blendSpaceState(sm, CROUCH, crouchRef, false, -120, 260);
        NodeModel jumpStart =
                clipState(sm, JUMP_START, clips.or(clips.set.jumpStart(), clips.set.idle()), false, 240, -220);
        NodeModel inAir = clipState(sm, IN_AIR, clips.or(clips.set.jumpLoop(), clips.set.idle()), true, 520, -60);
        // only when there is something to play: a landing fed the idle clip reads as a broken transition
        NodeModel land = clips.set.hasLanding() && clips.has(clips.set.jumpLand())
                ? clipState(sm, LAND, clips.or(clips.set.jumpLand(), clips.set.idle()), false, 240, 160)
                : null;
        NodeModel swim = swimRef == null ? null : blendSpaceState(sm, SWIM, swimRef, false, -460, 260);
        NodeModel fly = flyRef == null ? null : blendSpaceState(sm, FLY, flyRef, false, -460, -260);
        // climbing is one clip played at a signed rate, not a blend space: see CLIMB_RATE
        NodeModel climb = clips.set.hasClimb() && clips.has(clips.set.climb())
                ? clipState(sm, CLIMB, clips.or(clips.set.climb(), clips.set.idle()), true, -460, 520, CLIMB_RATE)
                : null;
        NodeModel glide = clips.set.hasGlide() && clips.has(clips.set.glide())
                ? clipState(sm, GLIDE, clips.or(clips.set.glide(), clips.set.jumpLoop()), true, 820, -260)
                : null;

        wire(sm, require(sm, EntryEditorNode.class), "out", ground, "in");

        // The four modes an ordinary locomotion state can be pre-empted by, most important first.
        List<ModeState> overrides = new ArrayList<>();
        if (fly != null) {
            overrides.add(new ModeState(fly, FLYING));
        }
        if (swim != null) {
            overrides.add(new ModeState(swim, SWIMMING));
        }
        if (glide != null) {
            overrides.add(new ModeState(glide, GLIDING));
        }
        if (climb != null) {
            overrides.add(new ModeState(climb, CLIMBING));
        }

        // Order is priority, and these go first, before the jump and the fall: on the tick a creative player takes
        // off "we left the ground" is true as well, and the other way round the whole flight plays the airborne loop.
        List<NodeModel> ordinary = new ArrayList<>(List.of(ground, crouch, jumpStart, inAir));
        if (land != null) {
            ordinary.add(land);
        }
        for (NodeModel from : ordinary) {
            enterOverrides(sm, from, overrides, overrides.size());
        }
        // each override state may itself be pre-empted, only by one above it: a swimmer can start flying, a glider
        // that hits water swims, a climber yields to any of the three, and nothing pre-empts flight
        for (int i = 0; i < overrides.size(); i++) {
            enterOverrides(sm, overrides.get(i).node(), overrides, i);
        }

        // Order is priority here too: "we left the ground" and "we left the ground going up" are both true on the
        // tick a jump starts, and the other way round the take-off is never reached and nothing reports it.
        boolBranch(sm, ground, jumpStart, GROUNDED, false, VERTICAL_SPEED, 0.1f, 0.05f);
        boolBranch(sm, crouch, jumpStart, GROUNDED, false, VERTICAL_SPEED, 0.1f, 0.05f);
        boolRule(sm, ground, inAir, GROUNDED, false, 0.15f);
        boolRule(sm, crouch, inAir, GROUNDED, false, 0.15f);
        if (land != null) {
            boolBranch(sm, land, jumpStart, GROUNDED, false, VERTICAL_SPEED, 0.1f, 0.05f);
            boolRule(sm, land, inAir, GROUNDED, false, 0.15f);
            // The landing stands in place, and slides under a body that travels: that one walks on, whether it came
            // down at speed or sets off before the landing is over. Before each rule into the landing.
            boolBranch(sm, jumpStart, ground, GROUNDED, true, SPEED, TRAVEL_SPEED, 0.15f);
            boolBranch(sm, inAir, ground, GROUNDED, true, SPEED, TRAVEL_SPEED, 0.2f);
            boolBranch(sm, land, ground, GROUNDED, true, SPEED, TRAVEL_SPEED, 0.15f);
        }

        boolRule(sm, ground, crouch, CROUCHING, true, 0.15f);
        boolRule(sm, crouch, ground, CROUCHING, false, 0.15f);

        // Landing while the take-off still plays. Declared before the exit time, because being back on the floor
        // outranks finishing an animation about leaving it. When exit time was the only way out of JumpStart, a long
        // take-off (SKIRT's stand-in, about three seconds, against a jump of about three quarters of a second) left
        // the character landed, walking away and still in the take-off pose; mc_man's 0.33 s hid it.
        // Safe on the tick the jump starts: the only way in is the branch above, which needs GROUNDED false.
        boolRule(sm, jumpStart, land != null ? land : ground, GROUNDED, true, 0.15f);
        // otherwise the take-off plays out and hands over; exit time rather than a timer, so re-timing the
        // animation needs no change here
        exitTimeRule(sm, jumpStart, inAir, 0.85f, 0.1f);
        if (land != null) {
            boolRule(sm, inAir, land, GROUNDED, true, 0.1f);
            exitTimeRule(sm, land, ground, 0.7f, 0.15f);
        } else {
            // straight back, on a longer blend: the cross-fade is doing the landing's job
            boolRule(sm, inAir, ground, GROUNDED, true, 0.2f);
        }

        // Coming back out: two rules, because where an override ends decides where it goes (mid-air to the airborne
        // loop, on the ground to the walk). Routed through Ground either way, the character would stand up for one
        // tick in the middle of a fall.
        for (ModeState override : overrides) {
            boolPair(sm, override.node(), ground, override.variable(), false, GROUNDED, true, 0.2f);
            boolPair(sm, override.node(), inAir, override.variable(), false, GROUNDED, false, 0.2f);
        }
    }

    /** Adds {@code from → override} for the first {@code count} overrides, in priority order. */
    private static void enterOverrides(
            AnimStateMachineGraphModel sm, NodeModel from, List<ModeState> overrides, int count) {
        for (int i = 0; i < count; i++) {
            ModeState override = overrides.get(i);
            if (override.node() != from) {
                boolRule(sm, from, override.node(), override.variable(), true, 0.2f);
            }
        }
    }

    /** A state whose body plays a blend space driven by {@code Speed} (and {@code Direction}). */
    static NodeModel blendSpaceState(
            AnimStateMachineGraphModel sm, String name, String ref, boolean twoDimensional, float x, float y) {
        return blendSpaceState(sm, name, ref, twoDimensional, x, y, null);
    }

    /**
     * The same, with the blend space's Play Rate taken from a variable: a set whose cycles are authored in place has
     * no stride, so the body's speed and its legs' speed are unrelated, and a rate that follows the speed relates
     * them (the trick {@link #clipState}'s {@code rateVar} plays for the climb).
     */
    static NodeModel blendSpaceState(
            AnimStateMachineGraphModel sm,
            String name,
            String ref,
            boolean twoDimensional,
            float x,
            float y,
            @Nullable String rateVar) {
        AnimGraph body = new AnimGraph(true);
        sm.addLocalSubgraph(body.graphModel);
        NodeModel state = sm.createNodeWithType(
                StateNodeModel.class,
                name,
                new Vector2f(x, y),
                null,
                node -> node.setLocalSubgraph(body.graphModel),
                SpawnFlags.DEFAULT);
        state.defineNode();

        CustomGraphModelImpl inner = body.graphModel;
        NodeModel player = addNode(inner, BlendSpacePlayerEditorNode.class, new Vector2f(-260, 0));
        setOption(player, "blendSpace", ref);
        NodeModel speed = addNode(inner, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, -40));
        setOption(speed, "var", SPEED);
        wire(inner, speed, "out", player, "x");
        if (twoDimensional) {
            NodeModel direction = addNode(inner, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, 60));
            setOption(direction, "var", DIRECTION);
            wire(inner, direction, "out", player, "y");
        }
        if (rateVar != null) {
            NodeModel rate = addNode(inner, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, 160));
            setOption(rate, "var", rateVar);
            wire(inner, rate, "out", player, "playRate");
        }
        wire(inner, player, "pose", require(inner, OutputPoseEditorNode.class), "result");
        return state;
    }

    /** A state whose body plays one clip. */
    static NodeModel clipState(
            AnimStateMachineGraphModel sm, String name, String clipRef, boolean loop, float x, float y) {
        return clipState(sm, name, clipRef, loop, x, y, null);
    }

    /**
     * A state whose body plays one clip, optionally at a rate a variable decides. The rate is the whole of the climb
     * (forward, frozen, backwards); a blend space cannot express that, since it interpolates poses and this is the
     * same pose sequence at a different speed and sign.
     */
    static NodeModel clipState(
            AnimStateMachineGraphModel sm,
            String name,
            String clipRef,
            boolean loop,
            float x,
            float y,
            @Nullable String rateVar) {
        AnimGraph body = new AnimGraph(true);
        sm.addLocalSubgraph(body.graphModel);
        NodeModel state = sm.createNodeWithType(
                StateNodeModel.class,
                name,
                new Vector2f(x, y),
                null,
                node -> node.setLocalSubgraph(body.graphModel),
                SpawnFlags.DEFAULT);
        state.defineNode();

        CustomGraphModelImpl inner = body.graphModel;
        NodeModel player = addNode(inner, SequencePlayerEditorNode.class, new Vector2f(-260, 0));
        setOption(player, "clip", clipRef);
        // stated rather than left at "UseClip": the source file's loop flag is the exporter's business, and a
        // take-off that loops never lands
        setOption(player, "loop", loop ? "Loop" : "Once");
        if (rateVar != null) {
            NodeModel rate = addNode(inner, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, -40));
            setOption(rate, "var", rateVar);
            wire(inner, rate, "out", player, "playRate");
        }
        wire(inner, player, "pose", require(inner, OutputPoseEditorNode.class), "result");
        return state;
    }

    // ---- transitions ----

    /** {@code from → to} when {@code variable} is {@code wanted}. */
    static void boolRule(
            AnimStateMachineGraphModel sm,
            NodeModel from,
            NodeModel to,
            String variable,
            boolean wanted,
            float duration) {
        CustomGraphModelImpl rule = ruleFor(sm, from, to);
        NodeModel result = require(rule, RuleResultEditorNode.class);
        wire(rule, readBool(rule, variable, wanted, -260, 0), "out", result, "in");
        setOption(result, "duration", duration);
    }

    /** {@code from → to} when two booleans both say so. */
    static void boolPair(
            AnimStateMachineGraphModel sm,
            NodeModel from,
            NodeModel to,
            String first,
            boolean wantedFirst,
            String second,
            boolean wantedSecond,
            float duration) {
        CustomGraphModelImpl rule = ruleFor(sm, from, to);
        NodeModel result = require(rule, RuleResultEditorNode.class);
        NodeModel and = addNode(rule, ExprEditorNodes.And.class, new Vector2f(-160, 40));
        wire(rule, readBool(rule, first, wantedFirst, -360, -40), "out", and, "a");
        wire(rule, readBool(rule, second, wantedSecond, -360, 120), "out", and, "b");
        wire(rule, and, "out", result, "in");
        setOption(result, "duration", duration);
    }

    /** {@code from → to} when {@code variable} is {@code wanted} and {@code number > above}. */
    static void boolBranch(
            AnimStateMachineGraphModel sm,
            NodeModel from,
            NodeModel to,
            String variable,
            boolean wanted,
            String number,
            float above,
            float duration) {
        CustomGraphModelImpl rule = ruleFor(sm, from, to);
        NodeModel result = require(rule, RuleResultEditorNode.class);
        NodeModel value = addNode(rule, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, 120));
        setOption(value, "var", number);
        NodeModel gt = addNode(rule, ExprEditorNodes.Gt.class, new Vector2f(-360, 120));
        wire(rule, value, "out", gt, "a");
        setInputConstant(gt, "b", above);
        NodeModel and = addNode(rule, ExprEditorNodes.And.class, new Vector2f(-160, 40));
        wire(rule, readBool(rule, variable, wanted, -360, -40), "out", and, "a");
        wire(rule, gt, "out", and, "b");
        wire(rule, and, "out", result, "in");
        setOption(result, "duration", duration);
    }

    /** {@code from → to} when {@code variable} is {@code wanted} and {@code number < below}. */
    static void boolBelow(
            AnimStateMachineGraphModel sm,
            NodeModel from,
            NodeModel to,
            String variable,
            boolean wanted,
            String number,
            float below,
            float duration) {
        CustomGraphModelImpl rule = ruleFor(sm, from, to);
        NodeModel result = require(rule, RuleResultEditorNode.class);
        NodeModel value = addNode(rule, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, 120));
        setOption(value, "var", number);
        NodeModel lt = addNode(rule, ExprEditorNodes.Lt.class, new Vector2f(-360, 120));
        wire(rule, value, "out", lt, "a");
        setInputConstant(lt, "b", below);
        NodeModel and = addNode(rule, ExprEditorNodes.And.class, new Vector2f(-160, 40));
        wire(rule, readBool(rule, variable, wanted, -360, -40), "out", and, "a");
        wire(rule, lt, "out", and, "b");
        wire(rule, and, "out", result, "in");
        setOption(result, "duration", duration);
    }

    /**
     * {@code from → to} once the clip has played {@code fraction} of the way through. The rule is a constant true,
     * gated by {@code hasExitTime} as in Unreal; a timer against {@code state_time} would need re-tuning whenever the
     * clip's length changes, and would be silently wrong until then.
     */
    static void exitTimeRule(
            AnimStateMachineGraphModel sm, NodeModel from, NodeModel to, float fraction, float duration) {
        CustomGraphModelImpl rule = ruleFor(sm, from, to);
        NodeModel result = require(rule, RuleResultEditorNode.class);
        setInputConstant(result, "in", true);
        setOption(result, "hasExitTime", true);
        setOption(result, "exitTime", fraction);
        setOption(result, "duration", duration);
    }

    static NodeModel readBool(CustomGraphModelImpl rule, String variable, boolean wanted, float x, float y) {
        NodeModel get = addNode(rule, GetVariableEditorNodes.GetBool.class, new Vector2f(x, y));
        setOption(get, "var", variable);
        if (wanted) {
            return get;
        }
        NodeModel not = addNode(rule, ExprEditorNodes.Not.class, new Vector2f(x + 180, y));
        wire(rule, get, "out", not, "in");
        return not;
    }

    /** Creates the transition and hands back its rule graph, which the wire creates eagerly. */
    static CustomGraphModelImpl ruleFor(AnimStateMachineGraphModel sm, NodeModel from, NodeModel to) {
        var wire = connect(sm, from, "out", to, "in");
        var rule = sm.ruleGraphFor(wire.getUid());
        if (rule == null) {
            throw new IllegalStateException("a transition was created without its rule graph");
        }
        return (CustomGraphModelImpl) rule;
    }

    // ---- the prefab ----

    /**
     * The imported model, with the components that make it a playable character.
     *
     * <p>An import writes an {@code animation} component (one clip, no graph), so it is swapped for an
     * {@code animation_blueprint} carrying the same rig: one pose source per object (doc 17), so both would be an
     * ambiguity rather than a layering.
     */
    static ESObject buildPrefab(
            String name, SourceModel source, String blueprintRef, boolean orientToMovement, InputExample.Built input) {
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
        root.addComponent(graph);

        // what makes it move and what lets a person move it: components, because an entity has no field meaning
        // "can walk" or "is a player"
        CharacterMovementComponent mover = new CharacterMovementComponent();
        root.addComponent(mover);
        // What the keys mean, and which key set is live while this prefab is on somebody: two components, two
        // decisions, Unreal's split (the pawn binds actions, the PlayerController owns the mapping contexts). A weapon
        // prefab mounted on a hand contributes a context and no script.
        PlayerInputComponent playerInput = new PlayerInputComponent();
        // on the producer, where Unreal keeps it; authored data from here on, inert on a copy nobody steers
        playerInput.setOrientRotationToMovement(orientToMovement);
        root.addComponent(playerInput);
        // Unreal's AController, separate from the component above (UEnhancedInputComponent, a BindAction table):
        // it owns the control rotation, so a Look action has something to turn, and the two input locks
        root.addComponent(new ControllerComponent());
        // the script is a third component: Unreal's actor blueprint, which also runs on the server and answers to
        // notifies; the input component only binds actions to it
        var script = new ScriptComponent();
        script.setScriptRef(input.scriptRef());
        root.addComponent(script);
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(input.contextRef());
        root.addComponent(controls);
        return root;
    }

    // ---- writing into the project ----

    /**
     * The same source with the importer's 180° flip turned off, re-imported if it was on.
     *
     * <p>{@code rotateY180} is a fact about the file: Minecraft's own models face −Z and the renderer turns them to
     * +Z, so an export authored −Z-forward (what Blender's glTF exporter produces) is already right and comes in back
     * to front if flipped. The default is on because most exports need it and nothing in the file tells them apart,
     * so it is a per-source setting.
     *
     * <p>An example knows this about its own model, and a person should not have to. Wrong, it does not look like an
     * import setting: the body walks where it is going while its animation plays backwards, which reads as a broken
     * blend space (it did on the spider, whose mouth bone sits at −Z in the file).
     *
     * @return the source to build from, the same one when the setting was already right
     */
    public static SourceModel authoredFacingForward(SourceModel source) {
        if (!source.settings().rotateY180()) {
            return source;
        }
        SourceModel fixed = source.withSettings(source.settings().facingAuthoredForward());
        // the cache is keyed on (content, settings), so this re-parses: everything derived from the old setting is
        // baked the wrong way round
        SourceCache.ensureParsed(fixed);
        for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
            if (entry.getValue().uuid().equals(source.uuid())) {
                var provider = sourceFileProvider();
                if (provider != null) {
                    provider.addResource(entry.getKey(), fixed);
                }
                break;
            }
        }
        // …and the library has just been rewritten under whoever asks next
        AssetLookup.invalidate();
        EntityStudio.LOGGER.info(
                "[studio] {} is authored facing forward — re-imported without the 180° flip", source.fileName());
        return fixed;
    }

    /** The provider that owns the library's source files, so a corrected one can be written back. */
    @Nullable
    private static IResourceProvider<SourceModel> sourceFileProvider() {
        return ResourceFolders.library(SourceModelResource.INSTANCE);
    }

    static SourceModel findSource(String name) {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            if (entry.getValue().equalsIgnoreCase(name)) {
                SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
                if (found != null) {
                    return found;
                }
            }
        }
        throw new IllegalStateException("no source model called '" + name + "' — import one first");
    }

    static String refOf(Resource<?> resource, String name) {
        for (var entry : AssetLookup.listRefs(resource)) {
            if (entry.getValue().equalsIgnoreCase(name)) {
                return entry.getKey();
            }
        }
        return "";
    }

    static String writeBlendSpace(BlendSpace space, String name) {
        return writeAsset(BlendSpaceResource.INSTANCE, name, space);
    }

    /** Writes an asset into the library's own folder — see {@link ResourceFolders#library}. */
    public static <T> String writeAsset(Resource<T> resource, String name, T value) {
        IResourceProvider<T> provider = ResourceFolders.library(resource);
        if (provider == null) {
            throw new IllegalStateException("no library folder for " + resource.getName());
        }
        return writeAsset(provider, name, value);
    }

    /**
     * Writes an asset through {@code provider}, a folder of the library's ({@link ResourceFolders}).
     *
     * <p>A refused write is an error, not a reference: the provider answers false for a path not its own or a value
     * it cannot store, and handing back the path anyway gave a prefab a reference to a file never written.
     */
    public static <T> String writeAsset(IResourceProvider<T> provider, String name, T value) {
        IResourcePath path = provider.createSubPath(name);
        if (!provider.addResource(path, value)) {
            throw new IllegalStateException("could not write " + name + " into " + provider.getName());
        }
        return path.getPathWithType();
    }

    /** Straight to the file the id names — see {@code PrefabLoader}. */
    static ResourceLocation writePrefab(String name, ESObject root) {
        String path = PrefabLoader.nameFrom(name);
        if (path == null) {
            throw new IllegalStateException("'" + name + "' cannot name a prefab — " + PrefabLoader.NAMING_RULE);
        }
        var id = PrefabLoader.defaultId(path);
        if (!PrefabLoader.write(id, root)) {
            throw new IllegalStateException("could not write the prefab " + id);
        }
        return id;
    }
}
