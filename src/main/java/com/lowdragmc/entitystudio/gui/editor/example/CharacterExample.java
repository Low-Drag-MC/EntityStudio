package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.connect;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.notify.PlayPhotonFxNotify;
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
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.animation.AnimationLibrary;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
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
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>The example: a whole character, authored in code, written into the project as ordinary assets.</b>
 *
 * <p>What it produces is a prefab and a blueprint a user can open, look at, edit and break — not a
 * runtime special case. Every node it creates goes through the editor's own graph model, so the
 * result is indistinguishable from one somebody built with a mouse, and anything this can express an
 * author can express too.
 *
 * <p><b>Why in code at all.</b> An example built by hand is a binary blob that nobody can review, that
 * drifts the moment a node gains an option, and that cannot be rebuilt on a different model. This is
 * a recipe: swap the {@link ClipSet} and the same locomotion appears on another character.
 *
 * <h2>What it builds</h2>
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
 * <h2>Three things that are easy to get wrong and are not visible afterwards</h2>
 *
 * <ol>
 *   <li><b>Root motion is set to {@code IGNORE_ROOT_MOTION}.</b> The default is Unreal's —
 *       montages only — under which a graph-played clip keeps its travel <i>in the pose</i>, so a
 *       walk cycle walks away from its own collision box while the mover walks the box somewhere
 *       else. Locomotion is the one case that always wants the clip on the spot.</li>
 *   <li><b>Transition order is priority order.</b> {@code Ground → InAir} ("we left the ground") and
 *       {@code Ground → JumpStart} ("we left the ground going up") are both true on the tick a jump
 *       starts, and the first satisfied one wins — so the jump has to be declared first or the
 *       take-off animation never plays and nothing says why. The four mode states are declared
 *       before both of them, and in the order the mode table uses, because "we left the ground" is
 *       true the instant a creative player takes off as well.</li>
 *   <li><b>Every optional state is genuinely optional.</b> Swim, Fly, Climb and Glide each appear
 *       only when the {@link ClipSet} names clips for them and the source really has them. A state
 *       fed a substitute clip is worse than a missing state, because it looks like the transition
 *       fired and the animation is wrong rather than like an animation nobody exported. Minecraft's
 *       own character model has no elytra clip, so the example ships without a Glide state — and
 *       {@link Installed#glideState} says so rather than leaving it to be discovered.</li>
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
     * The Set By Caller tag the sword character's attack windows carry their damage under (doc 41
     * §7.5): the number lives on the montage, beside the animation it belongs to, and the shipped
     * damage formula reads it under the same name. One name, written once, read once.
     */
    public static final GameplayTag DAMAGE_TAG = DamageExecution.DAMAGE_CALLER;
    /**
     * <b>How high that window's hit throws what it hits</b>, in blocks — 0 for a swing that does not.
     *
     * <p>The same idea as {@link #DAMAGE_TAG} and for the same reason: which swing of a chain is the
     * one that knocks a body into the air is a property of <i>that swing</i>, so it is authored on
     * the notify beside the animation rather than as a branch in the script. The graph reads it with
     * one {@code Get Hit Set By Caller} and hands it to one knock-up, which is not queued for a
     * height of zero — so every stage runs the same nodes and only the numbers differ.
     */
    public static final GameplayTag LAUNCH_TAG = GameplayTag.of("launch");
    /** The sound the attack's Play Sound notify makes as the swing starts — a registered vanilla sound. */
    public static final String ATTACK_SOUND = "minecraft:entity.player.attack.sweep";
    /** The Photon FX the attack's Play Effect notify spawns at the body: the project's {@code photon/fx/test.fx}. */
    public static final String ATTACK_EFFECT = "photon:test";
    /**
     * How long a stand-in attack is made to last, by looping — see {@link #writeAttackMontage}.
     * Three seconds, so that a multi-process scenario's barriers between "the driver clicked" and
     * "the watcher looked" cannot outrun it; a one-second stand-in was over before the watcher saw it.
     */
    static final float MIN_ATTACK_SECONDS = 3f;
    /**
     * <b>The notify state during which a montage may be cut short by something else</b> — the
     * recovery of a swing, the tail of a dodge.
     *
     * <p>The answer to "the recovery is too long and I have to wait to stand still before I can do
     * anything". Nothing here decides <i>what</i> may cut in; a script reads the window
     * ({@code Is Montage Window Open}) and decides — a light attack plays over it, a direction stops it.
     *
     * <p>⚠️ Here rather than on one example because two of them write it and a third reads it, and
     * the name is the contract between the montage and the script. It moved here from
     * {@code SwordCharacterExample} when the four-way character wanted the same window; a second
     * constant with the same literal is how the two would drift apart.
     */
    public static final String CANCEL_WINDOW = "CancelWindow";

    /** Suffix of the dodge montage's asset and name, and its four section names. */
    public static final String DODGE = "Dodge";

    public static final String DODGE_F = "F";
    public static final String DODGE_B = "B";
    public static final String DODGE_L = "L";
    public static final String DODGE_R = "R";

    /**
     * The speeds the locomotion blend space is laid out over, in blocks per second.
     *
     * <p>Vanilla's own: 4.317 walking, ×1.3 sprinting. The middle sample is where the walk clip
     * gives way to the run, and it is deliberately below the walk speed so that ordinary walking is
     * already past it — a blend space whose samples straddle the speed a character actually travels
     * at spends its whole life cross-fading two clips at half weight, which looks like neither.
     */
    static final float WALK_SPEED = 1.6f;

    static final float RUN_SPEED = 4.317f;
    static final float SPRINT_SPEED = 5.6f;
    private static final float CROUCH_SPEED = 1.3f;
    private static final float SWIM_SPEED = 3.0f;

    /**
     * Where the forward pose sits on the creative-flight blend space, blocks per second.
     *
     * <p>{@code FlyingMode.flySpeed}, deliberately <b>not</b> the sprint-flight speed: a blend space
     * whose far sample is twice the speed anything usually travels at spends its whole life halfway
     * between the hover and the pose, which is the fault the walk/run samples above are laid out to
     * avoid. Sprint-flight simply clamps to the far sample, which is the pose it should be in.
     */
    private static final float FLY_SPEED = 10.9f;

    /**
     * The speed a ladder is actually climbed at, blocks per second — the divisor for
     * {@link #CLIMB_RATE}.
     *
     * <p>Not {@code ClimbingMode.climbUpSpeed}. That number is assigned <i>after</i> the
     * displacement it causes, so a tick of gravity comes off it before the body ever travels at it:
     * 4 becomes about 2.4. Dividing by the number in the mode would play the climb at 60% speed for
     * ever, which reads as a character hauling itself up in slow motion.
     */
    private static final float CLIMB_PLAY_SPEED = 2.4f;

    /**
     * <b>What goes between the locomotion pose and Output Pose</b> — the place a character's
     * secondary motion lives.
     *
     * <p>Unreal's anim graph is a chain and this is where its post-process nodes sit: the state
     * machine answers "what is this body doing", and everything after it answers "and what does the
     * cloth, the hair and the IK do about that". {@link SkirtExample} is the worked example — twelve
     * Anim Dynamics chains, each taking the pose the one before it produced.
     *
     * <p>⚠️ A tail that returns the pose it was given is the identity, and {@code null} is the same
     * thing: locomotion straight to the output, which is every other character here.
     */
    @FunctionalInterface
    public interface PoseTail {

        /**
         * Appends nodes to {@code model} and hands back whichever one now carries the pose.
         *
         * @param blueprint the blueprint being built, so a tail can declare the variables its own
         *                  nodes read — a physics chain's Alpha is a graph-level knob and not a
         *                  number typed onto a node, which is the whole reason it is a graph node.
         *                  ⚠️ Declare them and call {@code refreshVariableTypedNodes()} before
         *                  creating any node that reads one
         * @param pose      the node currently producing the pose, and its {@code "pose"} port is the
         *                  one to read — the slot the montages play through, so anything here is
         *                  downstream of an attack as well as of the walk
         */
        NodeModel append(AnimationBlueprint blueprint, CustomGraphModelImpl model, NodeModel pose);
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
     * @param orientToMovement whether the body faces where it is going or where the camera is —
     *                      the decision that makes third-person feel, and an <b>authoring
     *                      decision</b> rather than anything derivable. See
     *                      {@link PlayerInputComponent#orientRotationToMovement}. It is a parameter and not a rule
     *                      about the clip set: what clips exist decides what the blend space
     *                      <i>can</i> be, and the author decides how the character should
     *                      <i>feel</i>. Those are two questions and an earlier version of this
     *                      method answered the second with the first
     * @throws IllegalStateException when the source is not in the library at all. A <i>clip</i> that
     *                               is missing is not fatal: it is reported in
     *                               {@link Installed#missingClips} and the state that wanted it falls
     *                               back, because an example that refuses to build on a model with
     *                               one animation short is an example nobody can try
     */
    public static Installed install(String sourceName, ClipSet clips, String name, boolean orientToMovement) {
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
                buildBlueprint(sourceRef, resolved, locomotionRef, crouchRef, swimRef, flyRef, twoDimensional, null);
        String blueprintRef = writeAsset(
                AnimationBlueprintResource.INSTANCE,
                name + "Locomotion",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        // The other half of a character: what the keys mean, and what it does about them. Written
        // as ordinary assets for the same reason the blueprint is — an example nobody can open and
        // edit is a binary blob with a recipe next to it.
        String attackMontageRef = writeAttackMontage(name, resolved);
        float[] dodgeStarts = new float[4];
        String dodgeMontageRef = writeDodgeMontage(name, resolved, dodgeStarts);
        InputExample.Built input = InputExample.build(name, attackMontageRef, dodgeMontageRef, dodgeStarts);

        var prefabRef = writePrefab(name, buildPrefab(name, source, blueprintRef, orientToMovement, input));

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
     * The attack montage (doc 24 §7): one segment of the attack clip on the default slot, one
     * section, and a {@value #DAMAGE_WINDOW} notify state over the middle of it handled by
     * {@code es:montage_notify_window} — which is how the script hears "the blade is live" on the
     * server, where a hit is judged, and on every client, where it is only shown.
     *
     * <p>⚠️ A source with no attack animation ({@link ClipSet#hasAttack()}) gets the jump's take-off
     * as a <b>stand-in</b>, looped until the montage lasts at least {@value #MIN_ATTACK_SECONDS}
     * seconds so the flow is visible and testable. The window sits at 30–50 % of whatever the
     * montage's length turns out to be, for the same reason. The default character is such a
     * source: mc_man has no attack clip.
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
        // and the swing's sound, on a track of its own: a client-only type (doc 27 §6-5) that the
        // server side of this same montage loads as an unknown notify and never plays
        NotifyEvent swing = NotifyEvent.instant(
                2, 0.05f * length, 1, new com.lowdragmc.entitystudio.client.notify.PlaySoundNotify(ATTACK_SOUND));
        // and a burst of particles at the body as the swing starts — a Photon FX, client-only too;
        // a client without the fx file plays nothing and says so once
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
     * The dodge montage: <b>one montage, four sections</b> — F, B, L, R — each one direction's clip
     * laid end to end on the default slot, and none linked to the next, so a play that starts at a
     * section's start ends at that section's end. The script picks the direction by where it starts
     * the montage ({@code startAt}), which is what {@code dodgeStarts} hands back: the four section
     * starts in seconds, in that order.
     *
     * <p>Sections rather than four montages because the direction is the only thing that differs,
     * and because it is the montage feature an author reaches for first — a combo is the same shape
     * with links. Null when the set has no dodge for every direction, or the source lacks one of
     * them: there is no half a dodge.
     */
    @Nullable
    static String writeDodgeMontage(String name, Clips clips, float[] dodgeStarts) {
        ClipSet set = clips.set;
        if (!set.hasDodge()) {
            return null;
        }
        String[] wanted = {set.dodgeForward(), set.dodgeBack(), set.dodgeLeft(), set.dodgeRight()};
        String[] sections = {DODGE_F, DODGE_B, DODGE_L, DODGE_R};
        // all four first: the loop below writes a clip asset per dodge, and finding the third
        // missing after two were written would leave orphan clips in the library and a half-filled
        // dodgeStarts behind a null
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
     * The clip as an editable asset that <b>offers its travel as movement</b> — what an author does
     * by copying a clip out of the source's cache and ticking Root Motion in the clip editor.
     *
     * <p>Two things decide whether a montage moves the body, and the importer only answers one:
     * it lifts the root's travel into a track, but a clip's {@link Clip#enableRootMotion()} is the
     * author's call and starts off (Unreal's {@code bEnableRootMotion}, per sequence, same default).
     * The cache is regenerated on every import, so the flag cannot live there; hence the copy. A clip
     * with no travel, or one already offering it, is used where it is.
     */
    static String offeringRootMotion(String assetName, String ref, @Nullable Clip clip) {
        if (clip == null || clip.rootMotion() == null || clip.enableRootMotion()) {
            return ref;
        }
        return copiedFrom(ref, writeAsset(ClipResource.INSTANCE, assetName, clip.withRootMotionEnabled(true)));
    }

    /**
     * Records that a clip copied out of a source's import previews on that source — the copy lives in the library, not
     * in the source's cache, so nothing ties it to the model by its path any more, and a copy whose tracks do not match
     * a rig closely enough previews on nothing. Said the way an author says it ({@code EditorMeta}), as a blueprint's
     * Preview Source is: the clip editor, and every montage that borrows its first clip's subject, pose the model.
     *
     * @return {@code copyRef}
     */
    static String copiedFrom(String originalRef, String copyRef) {
        var subject = com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects.sourceWithGeometry(
                com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects.cacheUuidOf(
                        com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.pathOf(
                                ClipResource.INSTANCE, originalRef)));
        var copy = com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.pathOf(ClipResource.INSTANCE, copyRef);
        if (!subject.isEmpty() && copy != null) {
            com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta.setPreview(copy, subject, null);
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
     * The reference of the clip called {@code name} in ONE source's import, or {@code null} when
     * that import has no such clip.
     *
     * <p>Two things this does that a bare name lookup does not, and every example needs both:
     * <ul>
     *   <li><b>Scoped to the source.</b> Clip names belong to whoever exported them and collide
     *       across models — a library-wide name lookup hands back another character's walk, and
     *       poses this rig with somebody else's skeleton.</li>
     *   <li><b>Matched on the name in the PATH.</b> That same collision makes the library LIST
     *       every claimant but the first as {@code "walk (spider)"}, so matching the listed name
     *       finds the clip of whichever model sorts first and <i>nothing</i> for the rest — see
     *       {@link AssetLookup#assetName}. This was a built spider example failing with "the
     *       spider import has no clip called 'idle'" against a cache folder holding exactly
     *       that file.</li>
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
     * Clip references for one source model, by role, resolved once.
     *
     * <p><b>Scoped to the source's own cache folder.</b> Display names are not unique — two models
     * each having a {@code Walk} is ordinary — and a name-based lookup across the whole library
     * silently picks whichever was indexed first, which produces a character animated by somebody
     * else's skeleton. The cache path carries the source's uuid, so the filter is exact.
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
                        // keyed by the name in the PATH, not the one the listing shows: a library
                        // that already has this name shows this source's clip as "walk (mc_man)",
                        // and a role asking for "walk" would find nothing — AssetLookup.assetName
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
         * Whether this source really carries the named clip — <b>and says so when it does not.</b>
         *
         * <p>Recording the miss is the difference between "this character has no swim state because
         * the set does not describe one" and "…because the model was exported without the clip the
         * set names". Both end with the state left out; only the second is a mistake, and it used to
         * be indistinguishable because {@code missing} was filled in exclusively by {@link #or},
         * which the optional states never reach.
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
     * <p>⚠️ That is the response these were tuned with before smoothing had a type — an exponential
     * approach with a 0.15 s time constant — written in Unreal's units: its Exponential divides the
     * Smoothing Time by e ({@code AnimInterpFilter.cpp:218}), and 0.15·e ≈ 0.41. Unreal's default
     * type is a Spring Damper; moving to it would be a change of feel rather than a fix.
     */
    static final BlendSpace.Smoothing AXIS_SMOOTHING =
            BlendSpace.Smoothing.of(0.4f, BlendSpace.SmoothingType.EXPONENTIAL);

    /**
     * The Direction axis every strafe set here is laid out on: −180..180, with <b>Wrap Input on</b>
     * because both ends are straight back ({@link BlendSpace.Axis#wrapInput}). Without it, walking
     * backwards while the view turned flickered through the forward and sideways walks — the report
     * was withered's, "按住 S 后退，鼠标一动就一卡一卡".
     */
    static BlendSpace.Axis directionAxis() {
        return new BlendSpace.Axis(DIRECTION, -180f, 180f, AXIS_SMOOTHING).withWrapInput(true);
    }

    /**
     * Idle → walk → run → sprint along speed, and — when the set has strafes — the same row again
     * at ±90° and 180°.
     *
     * <p>The 2D version is what Epic's {@code BS_MM_WalkRunStrafe} is: a character running north
     * while the camera points east plays the sideways clip rather than turning to face its own
     * velocity. Without a strafe set the row at direction 0 is all there is, and the character
     * always faces where it is going — which is honest, and is what {@code ClipSet.hasStrafe} exists
     * to make visible rather than silently approximate.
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
     * Hovering to flying forward, over speed — creative flight.
     *
     * <p>The same two-sample shape as the swim space, and for the same reason: there are exactly two
     * poses, one for standing still in the air and one for moving through it, and the whole of the
     * animation is the cross-fade between them.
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
        // Montages move the body (doc 24): the attack lunges and a dodge travels by their clips'
        // own root motion, carried as layered moves through the mover. Under this mode the
        // locomotion clips keep their travel in the pose, and can, because none of them has any:
        // mc_man's walk and run cycles are authored in place — their root never leaves the origin
        // horizontally — which is what makes Unreal's default the right one here too.
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);

        declare(blueprint, VarType.FLOAT, SPEED);
        declare(blueprint, VarType.VECTOR, VELOCITY);
        declare(blueprint, VarType.FLOAT, VERTICAL_SPEED);
        // true, not false. This is the value the preview and any un-driven instance runs on once
        // the guard above stops the Event Graph writing, and "not grounded" sends the state machine
        // straight to the airborne state — a character that has never moved, falling for ever.
        declare(blueprint, VarType.BOOL, GROUNDED, 1f);
        declare(blueprint, VarType.BOOL, FALLING);
        declare(blueprint, VarType.BOOL, CROUCHING);
        declare(blueprint, VarType.BOOL, SPRINTING);
        declare(blueprint, VarType.BOOL, SWIMMING);
        declare(blueprint, VarType.BOOL, FLYING);
        declare(blueprint, VarType.BOOL, GLIDING);
        declare(blueprint, VarType.BOOL, CLIMBING);
        // 1, not 0. Same argument as GROUNDED above: with no mover to read, the guard stops the
        // Event Graph writing and this is the value the preview runs on — and a climb clip whose
        // play rate is frozen at zero looks exactly like a broken state rather than like a hanging
        // character, because in the preview there is no ladder for it to be hanging on.
        declare(blueprint, VarType.FLOAT, CLIMB_RATE, 1f);
        declare(blueprint, VarType.FLOAT, FACING);
        declare(blueprint, VarType.FLOAT, DIRECTION);
        blueprint.refreshVariableTypedNodes();

        buildEventGraph(blueprint);
        buildMainGraph(blueprint, main, clips, locomotionRef, crouchRef, swimRef, flyRef, twoDimensional, tail);
        return blueprint;
    }

    /**
     * Everything the pose graph reads, asked of the mover and written into variables.
     *
     * <p>Each reading is a member of the mover, its Target wired from one {@code Get Owning Movement} — Unreal's
     * {@code TryGetPawnOwner()->GetMovementComponent()} — which is also what the guard asks about.
     */
    private static void buildEventGraph(AnimationBlueprint blueprint) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = owningMovement(event, -1800, 0);
        NodeModel found = found(event, mover, -1600, 0);

        // <b>Nothing is written when there is no mover to read.</b> This is the branch every Unreal
        // ABP template opens with — {@code Cast to Character → if invalid, return} — and it is not
        // politeness: the editor preview runs the Event Graph (so does Persona,
        // {@code UAnimInstance::UpdateAnimation} calls {@code BlueprintUpdateAnimation}
        // unconditionally), and there is no entity behind it. Without the guard every reader
        // returns its zero, those zeros are written into the variables every frame, and the preview
        // is permanently "speed 0, not grounded" — which the state machine reads as airborne, and
        // which makes the preview value panel look broken because anything typed in is overwritten
        // a frame later.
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
        // the three modes vanilla has and a walk cycle cannot describe. Asked of the mode rather
        // than of the world, so a character whose table renames one still answers — see
        // CharacterMovementComponent.isClimbing.
        last = setFrom(event, last, mover, CharacterMovementComponent.class, "isFlying", FLYING, -1100, 240);
        last = setFrom(event, last, mover, CharacterMovementComponent.class, "isGliding", GLIDING, -1100, 320);
        last = setFrom(event, last, mover, CharacterMovementComponent.class, "isClimbing", CLIMBING, -1100, 400);
        last = setFrom(event, last, mover, MovementComponent.class, "getActorYaw", FACING, -1100, 480);

        // vertical speed: the Y of the velocity we already read, so a jump can be told from a fall
        NodeModel breakVelocity = addNode(
                event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Break.class, new Vector2f(-820, 580));
        wire(event, velocity, MemberNodes.RESULT, breakVelocity, "in");
        last = set(event, last, "next", VERTICAL_SPEED, breakVelocity, "y", -520, 580);

        // and the same number as a play rate for the climb clip. One animation covers hauling up,
        // hanging still and sliding down, because the rate is signed and a frozen playhead is a
        // pose: the clip runs forward at 1 on a normal climb, stops dead while a crouching body
        // holds on, and runs backwards on the way down. Dividing here rather than in the state's
        // own graph keeps every derived number in one place, which is what the Event Graph is for.
        NodeModel climbRate =
                addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.math.DivideNode.class, new Vector2f(-520, 680));
        wire(event, breakVelocity, "y", climbRate, "a");
        setInputConstant(climbRate, "b", CLIMB_PLAY_SPEED);
        last = set(event, last, "next", CLIMB_RATE, climbRate, "out", -220, 680);

        // direction: the angle between where the body faces and where it is actually going, which is
        // the strafe axis. Written whether or not the blend space uses it, because it costs four
        // nodes and its absence is what makes somebody think 2D locomotion is a bigger change than
        // swapping the blend space.
        /*
         * ⭐ ONE call — Unreal's "Calculate Direction". See AnimationLibrary.calculateDirection for what
         * the six nodes it replaces got wrong, in both this example and WitheredExample, in the same way.
         */
        NodeModel getFacing = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1020, 830));
        setOption(getFacing, "var", FACING);
        // the facing is an angle about the body's up, so the travel is read about it too — the
        // world's up until something turns the body (doc 43). Get Up Direction runs in the chain, as
        // Unreal's does (it is not pure), and its answer is read after it
        NodeModel up = call(event, last, mover, MovementComponent.class, "getUpDirection", -1020, 930);
        NodeModel wrapped = direction(event, velocity, MemberNodes.RESULT, getFacing, "out", up, -620, 830);
        set(event, up, "next", DIRECTION, wrapped, MemberNodes.RESULT, 60, 860);
    }

    /**
     * {@code Get Owning Movement} — the mover the blueprint animates, Unreal's
     * {@code TryGetPawnOwner()->GetMovementComponent()}: asked once, and wired into the Target of every read, which
     * reads nothing when left unwired (doc 14 §7.4.3). Its answer is {@link MemberNodes#RESULT}.
     */
    static NodeModel owningMovement(CustomGraphModelImpl event, float x, float y) {
        return GraphAuthoring.addFunction(
                event,
                com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun.class,
                "getOwningMovement",
                new Vector2f(x, y));
    }

    /**
     * {@code Not Null(mover)} — whether the blueprint has a mover to read, Unreal's {@code TryGetPawnOwner → IsValid}
     * that every template's update opens with. Its {@code out} is the answer.
     */
    static NodeModel found(CustomGraphModelImpl event, NodeModel mover, float x, float y) {
        NodeModel valid =
                addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode.class, new Vector2f(x, y));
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

    static com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase declare(
            AnimationBlueprint blueprint, VarType type, String name) {
        var variable = blueprint.addVariable(type);
        blueprint.renameVariable(variable, name);
        return variable;
    }

    /** The same, starting at a value other than the type's own default. */
    static com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase declare(
            AnimationBlueprint blueprint, VarType type, String name, float defaultValue) {
        var variable = declare(blueprint, type, name);
        com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults.set(variable, defaultValue);
        return variable;
    }

    /**
     * A variable <b>something outside the graph decides</b>, so its value is sent to every client
     * drawing the entity (design doc 39 §7).
     *
     * <p>⚠️ Not the default, and the difference is the whole point of the tick. Almost every
     * variable these examples declare is written by the Event Graph from the mover — speed, whether
     * the feet are down, which way the body is going — and a client works all of those out for
     * itself, every frame, for free. The ones that come through here are the ones it <i>cannot</i>:
     * a stance a script chose, on the server, for reasons the client never saw.
     *
     * <p>Getting this wrong has no symptom in single player. The character animates perfectly for
     * the author and stands in the wrong pose for everybody else.
     */
    static com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase declareReplicated(
            AnimationBlueprint blueprint, VarType type, String name) {
        var variable = declare(blueprint, type, name);
        blueprint.setReplicated(variable, true);
        return variable;
    }

    // ---- the state machine ----

    /**
     * A state that stands for a movement mode, and the variable that says it is running.
     *
     * <p>The list of these <b>is</b> the priority order, and it is the same order as
     * {@code CharacterMovementComponent.buildModes} declares its transitions in: flight beats water,
     * water beats an open elytra, and a ladder is last. Writing it once and deriving every rule from
     * it is what stops the graph and the solver drifting apart — the failure that would produce is a
     * character swimming while a creative-mode player flies, which is a bug in the animation only
     * and therefore looks like a rendering fault.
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
        // the slot montages play through (doc 24 §7): the state machine underneath, an attack on
        // top of it while one plays, and nothing at all the rest of the time
        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(60, 0));
        wire(model, machineNode, "pose", slot, "source");
        // ⚠️ After the slot and not before it: secondary motion answers what the body is actually
        // doing, and while a montage plays that is the montage. Cloth that hung off the state
        // machine alone would go still for the whole of an attack.
        NodeModel pose = tail == null ? slot : tail.append(blueprint, model, slot);
        wire(model, pose, "pose", require(model, OutputPoseEditorNode.class), "result");

        var sm = (AnimStateMachineGraphModel) machine.graphModel;
        NodeModel ground = blendSpaceState(sm, GROUND, locomotionRef, twoDimensional, -120, 0);
        NodeModel crouch = blendSpaceState(sm, CROUCH, crouchRef, false, -120, 260);
        NodeModel jumpStart =
                clipState(sm, JUMP_START, clips.or(clips.set.jumpStart(), clips.set.idle()), false, 240, -220);
        NodeModel inAir = clipState(sm, IN_AIR, clips.or(clips.set.jumpLoop(), clips.set.idle()), true, 520, -60);
        // Only when there is something to play. A landing state fed the idle clip is a fifth of a
        // second where the character visibly does nothing on touching down, which reads as the
        // transition being broken rather than as a missing animation.
        NodeModel land = clips.set.hasLanding() && clips.has(clips.set.jumpLand())
                ? clipState(sm, LAND, clips.or(clips.set.jumpLand(), clips.set.idle()), false, 240, 160)
                : null;
        NodeModel swim = swimRef == null ? null : blendSpaceState(sm, SWIM, swimRef, false, -460, 260);
        NodeModel fly = flyRef == null ? null : blendSpaceState(sm, FLY, flyRef, false, -460, -260);
        // Climbing is one clip played at a signed rate, not a blend space: see CLIMB_RATE.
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

        // ⚠️ ORDER IS PRIORITY, and these go FIRST — before the jump and the fall. On the tick a
        // creative player takes off, "we left the ground" is true as well, and declared the other
        // way round the character would spend the whole flight in the airborne loop.
        List<NodeModel> ordinary = new ArrayList<>(List.of(ground, crouch, jumpStart, inAir));
        if (land != null) {
            ordinary.add(land);
        }
        for (NodeModel from : ordinary) {
            enterOverrides(sm, from, overrides, overrides.size());
        }
        // and each override state may itself be pre-empted, but only by one above it: a swimmer can
        // start flying, a glider that hits water swims, and a climber can be interrupted by any of
        // the three. Nothing pre-empts flight, which is what being first means.
        for (int i = 0; i < overrides.size(); i++) {
            enterOverrides(sm, overrides.get(i).node(), overrides, i);
        }

        // ⚠️ ORDER IS PRIORITY here too. Both "we left the ground" and "we left the ground going up"
        // are true on the tick a jump starts; declared the other way round, the take-off clip is
        // simply never reached and nothing reports it.
        boolBranch(sm, ground, jumpStart, GROUNDED, false, VERTICAL_SPEED, 0.1f, 0.05f);
        boolBranch(sm, crouch, jumpStart, GROUNDED, false, VERTICAL_SPEED, 0.1f, 0.05f);
        boolRule(sm, ground, inAir, GROUNDED, false, 0.15f);
        boolRule(sm, crouch, inAir, GROUNDED, false, 0.15f);

        boolRule(sm, ground, crouch, CROUCHING, true, 0.15f);
        boolRule(sm, crouch, ground, CROUCHING, false, 0.15f);

        // ⚠️⚠️⚠️ <b>Landing while the take-off is still playing, which had no way out at all.</b>
        // Declared BEFORE the exit time, because being back on the floor outranks finishing an
        // animation about leaving it. The only way out of JumpStart used to be "the clip reached 85%
        // of itself", and a jump lasts about three quarters of a second whatever the clip does: give
        // this state a three-second animation — which {@link ClipSet#SKIRT} does, its take-off is a
        // stand-in — and the character lands, stands up, walks away and is still in the take-off pose
        // for another 1.8 seconds. mc_man's is 0.33s long, which is why nothing showed it.
        // ⚠️ Safe on the tick the jump starts: the only way IN to this state is the branch above,
        // which requires GROUNDED to be false already, so this cannot fire on entry.
        boolRule(sm, jumpStart, land != null ? land : ground, GROUNDED, true, 0.15f);
        // and otherwise the take-off clip plays out and hands over; exit time rather than a timer, so
        // re-timing the animation does not need this number changed to match
        exitTimeRule(sm, jumpStart, inAir, 0.85f, 0.1f);
        if (land != null) {
            boolRule(sm, inAir, land, GROUNDED, true, 0.1f);
            exitTimeRule(sm, land, ground, 0.7f, 0.15f);
        } else {
            // straight back, and with a longer blend than a landing would need: the cross-fade is
            // the only thing softening the touchdown, so it is doing the landing's job
            boolRule(sm, inAir, ground, GROUNDED, true, 0.2f);
        }

        // Coming back out. Two rules rather than one, because where an override ends decides which
        // state it belongs in: stop flying in mid-air and the answer is the airborne loop, stop
        // flying on the ground and it is the walk. Routed through Ground either way, the character
        // would stand up for one tick in the middle of a fall — a pop that reads as the blend being
        // broken rather than as a missing rule.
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
     * The same, with the blend space's Play Rate taken from a variable.
     *
     * <p>What it is for: a set whose cycles are authored <b>in place</b> has no stride, so the speed
     * the body travels at and the speed its legs move at are unrelated numbers. A rate that follows
     * the speed is what relates them, and it is the same trick {@link #clipState}'s {@code rateVar}
     * plays for the climb — one animation covering a range of speeds instead of a clip per speed.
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
     * A state whose body plays one clip, optionally at a rate a variable decides.
     *
     * <p>The rate is the whole of the climb: one animation, played forward while the body hauls
     * itself up, frozen while it hangs on and backwards while it slides down. A blend space cannot
     * express that — it interpolates <i>poses</i>, and what is wanted here is the same pose sequence
     * at a different speed and sign.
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
        // Stated rather than left at "UseClip": whether a jump loop is flagged looping in the source
        // file is the exporter's business, and a take-off that loops is a character that never lands.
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

    /** {@code from → to} when {@code variable} is {@code wanted} <b>and</b> {@code number > above}. */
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

    /** {@code from → to} when {@code variable} is {@code wanted} <b>and</b> {@code number < below}. */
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
     * {@code from → to} once the clip has played {@code fraction} of the way through.
     *
     * <p>The rule itself is a constant true; what gates it is {@code hasExitTime}, which is the
     * mechanism Unreal uses for the same thing. A timer compared against {@code state_time} would
     * have to be re-tuned every time the clip's length changes, and would be silently wrong until
     * somebody noticed the take-off pose cutting off.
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
     * The imported model, with the four components that make it a playable character.
     *
     * <p>An {@code animation} component is what an import writes — one clip, no graph — so it is
     * swapped for an {@code animation_blueprint} carrying the same rig. One pose source per object
     * (doc 17), so leaving both on would be an ambiguity rather than a layering.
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

        // and what makes it move, and what makes a person able to move it. Both are components on
        // the prefab because that is the only way anything gets either — there is no field on an
        // entity meaning "can walk" and none meaning "is a player".
        CharacterMovementComponent mover = new CharacterMovementComponent();
        root.addComponent(mover);
        // What a person able to move it looks like: a script that says what the keys mean, and a
        // declaration of which key set is live while this prefab is on somebody. Two components,
        // because they are two decisions — and because that is the split Unreal makes, where the
        // pawn binds actions and the PlayerController owns the mapping contexts. A weapon prefab
        // mounted on a hand contributes a context and no script at all.
        PlayerInputComponent playerInput = new PlayerInputComponent();
        // Whatever the caller asked for, on the producer where Unreal keeps it. It is authored data
        // on the prefab from here on — an author changes it in the Inspector like any other field —
        // and it is inert on a copy nobody is steering.
        playerInput.setOrientRotationToMovement(orientToMovement);
        root.addComponent(playerInput);
        // Unreal's AController, and the reason it is not the component above: that one is
        // UEnhancedInputComponent, whose whole content there is a BindAction table. This owns the
        // control rotation - so a Look action has something to turn - and the two input locks.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
        // The script itself is a third component: Unreal's actor blueprint, which also runs on the
        // server and answers to notifies - the input component only binds actions to it.
        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
        script.setScriptRef(input.scriptRef());
        root.addComponent(script);
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(input.contextRef());
        root.addComponent(controls);
        return root;
    }

    // ---- writing into the project ----

    /**
     * The same source with the importer's <b>180° flip turned off</b>, re-imported if it was on.
     *
     * <p>{@code rotateY180} is a fact about the file: Minecraft's own models face −Z and the
     * renderer turns them to +Z, so an export authored −Z-forward — which is what Blender's glTF
     * exporter produces — is <b>already right</b> and comes in back to front if it gets the flip.
     * The default is on because most exports need it, and there is nothing in the file to tell
     * them apart, so it is a per-source setting with an inspector row.
     *
     * <p>⚠️ <b>An example knows this about its own model, and a person should not have to.</b>
     * Wrong, it is not subtle and it is not obviously an import setting either: the body walks
     * where it is going while its animation plays backwards, which reads as a broken blend space.
     * It cost exactly that on the spider — the mouth bone sits at −Z in the file and it got the
     * flip anyway.
     *
     * @return the source to build from — the same one when the setting was already right
     */
    public static SourceModel authoredFacingForward(SourceModel source) {
        if (!source.settings().rotateY180()) {
            return source;
        }
        SourceModel fixed = new SourceModel(
                source.fileName(), source.uuid(), source.settings().facingAuthoredForward());
        // the cache is keyed on (content, settings), so this re-parses — everything derived from
        // the old setting (skeleton, meshes, every clip) is baked the wrong way round
        com.lowdragmc.entitystudio.gui.editor.importer.SourceCache.ensureParsed(fixed);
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
    private static com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider<SourceModel> sourceFileProvider() {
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
     * Writes an asset through {@code provider} — a folder of the library's, see {@link ResourceFolders}.
     *
     * <p>⚠️ A refused write is an error, not a reference: the provider answers false for a path that
     * is not its own or a value it cannot store, and handing back the path anyway gave a prefab a
     * reference to a file that was never written.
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
