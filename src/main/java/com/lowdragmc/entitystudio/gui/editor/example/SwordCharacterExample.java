package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.CANCEL_WINDOW;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.CROUCHING;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DAMAGE_WINDOW;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DIRECTION;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.FACING;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.FALLING;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.GROUNDED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.RUN_SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.SPRINTING;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.SPRINT_SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.VELOCITY;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.VERTICAL_SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.WALK_SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.core.warp.WarpRotationType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraphModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.CachedPoseEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TagTableResource;
import com.lowdragmc.entitystudio.gui.editor.tags.TagTableDocument;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify;
import com.lowdragmc.entitystudio.runtime.notify.TagWindowNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.ClampNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.DivideNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MaxNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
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
 * <b>The second example: a character with a sword</b>, authored in code the way {@link CharacterExample}
 * is and for the same reasons — a recipe over a {@link SwordSet} rather than a binary nobody can
 * review. What it adds is <i>state</i>: the blade is drawn or sheathed, and everything else — which
 * locomotion set plays, what the keys do — follows from that one bit.
 *
 * <h2>What it builds</h2>
 *
 * <pre>
 * Material     es_player (built-in)  the wearer's own skin ({@link MaterialData#PLAYER}) on the body mesh — nothing written
 * Blend space  &lt;name&gt;Armed       idle → walk → run over speed
 *
 * Event Graph  mover ─┬─ Speed, Velocity, VerticalSpeed, Grounded, Falling, Crouching, Sprinting
 *                     ├─ Speed / walk speed, clamped → WalkRate   (the sheathed walk's play rate)
 *                     └─ Facing → Direction
 *              Armed is NOT written here: the script writes it, with Set Anim Variable
 *
 * Main Graph   [Sheathed]──false─┐
 *                                ├─ Blend By Bool(Armed) → Slot → Output Pose
 *              [Armed]─────true──┘
 *
 *   Sheathed:  Entry → SheathedIdle ⇄ SheathedWalk (play rate = WalkRate)
 *   Armed:     Entry → ArmedGround ── !Grounded ──► ArmedInAir ── VerticalSpeed &lt; -0.05 ──► ArmedFall
 *                           ▲                  │                                              │
 *                           └───── Grounded ───┴──────────────────────────────────────────────┘
 *
 * Montages     &lt;name&gt;Draw, &lt;name&gt;Sheathe            one clip each, on the default slot
 *              &lt;name&gt;Light   sections 1..n           the light chain; MotionWarp + ComboWindow + DamageWindow notifies
 *              &lt;name&gt;Heavy   sections Heavy, Finisher
 *              &lt;name&gt;Dodge   sections F, B
 * Input        see {@link SwordInputExample}
 * </pre>
 *
 * <h2>Why the state is an animation variable</h2>
 *
 * <p>{@code Armed} has to be known on the server, on every proxy, and by the pose graph. The
 * blueprint's variable block is already replicated with its component and survives a late join, so
 * the script writes it there ({@code Set Anim Variable}) and the state machine reads it like any
 * other variable — Unreal's "the AnimBP reads a replicated variable of the character", with the
 * variable and the reader on the same asset. The draw and sheathe montages cover the switch: the
 * variable flips as the montage starts, the montage owns the whole body while it plays, and its last
 * frame is the pose the other locomotion set idles in (the draw ends on the armed idle exactly; the
 * sheathe within a hand's width of the sheathed one), so the blend out lands on itself.
 *
 * <h2>Two things worth knowing before changing it</h2>
 *
 * <ul>
 *   <li><b>Blend By Bool over two state machines, not one machine with two halves.</b> A single
 *       machine would need every locomotion state twice with a rule out of each into the other set,
 *       and the moment of switching is under a montage anyway. Two machines each stay simple, and
 *       the bool is exactly the fact that changed.</li>
 *   <li><b>The clips are used as the file has them.</b> The importer keeps a clip's vertical
 *       motion in the pose on purpose (a jump's height is a pose), so an export whose root sits
 *       under the floor walks under the floor; that is fixed in the file
 *       ({@code tools/glb_lift_root.py}), never patched over here.</li>
 * </ul>
 */
public final class SwordCharacterExample {

    private SwordCharacterExample() {}

    // ---- variables the graph runs on, beyond CharacterExample's ----

    /** Whether the blade is out — written by the script, read by the pose graph. */
    public static final String ARMED = "Armed";
    /** The sheathed walk's play rate: speed over the walk clip's own speed, clamped. */
    public static final String WALK_RATE = "WalkRate";
    /** How much wider than authored the stride has to be for the feet to cover the ground — Stride Warping's scale. */
    public static final String STRIDE_SCALE = "StrideScale";
    /**
     * Which way the body is travelling relative to the way it faces, degrees — what the strafe
     * variant's Orientation Warping turns the lower body by.
     *
     * <p>Written every frame from {@code Calculate Direction}, Unreal's own helper and the same
     * number its locomotion graphs blend a strafe set on. Zero for the ordinary character, whose
     * body turns to face its travel and so never differs from it.
     */
    public static final String LOCOMOTION_ANGLE = "LocomotionAngle";
    /**
     * The curve a full-body montage carries to say <b>the legs are mine</b> — 1 for its whole length,
     * read by the two IK controls' alphas so they hand the legs back while it plays.
     */
    public static final String DISABLE_FOOT_IK = "DisableFootIK";
    /** Where the walk stops speeding up: past this the legs would blur rather than read as a jog. */
    static final float MAX_WALK_RATE = 3f;

    // ---- state and machine names ----

    public static final String SHEATHED_MACHINE = "SheathedSet";
    public static final String ARMED_MACHINE = "ArmedSet";
    public static final String SHEATHED_IDLE = "SheathedIdle";
    public static final String SHEATHED_WALK = "SheathedWalk";
    public static final String ARMED_GROUND = "ArmedGround";
    /** Going up: the take-off clip, which clamps on its last frame. */
    public static final String ARMED_IN_AIR = "ArmedInAir";
    /**
     * Coming down.
     *
     * <p>⚠️ <b>Called {@code ArmedLand} for one round, and played after touchdown</b>, which is what
     * put a descending body on the ground: the set's two jump clips are "up" and "down", and neither
     * is a landing. See {@link #buildArmedMachine}.
     */
    public static final String ARMED_FALL = "ArmedFall";
    /** Below this speed the sheathed body idles; above it, walks. */
    static final float SHEATHED_WALK_SPEED = 0.25f;

    // ---- montages ----

    public static final String DRAW = "Draw";
    public static final String SHEATHE = "Sheathe";
    public static final String LIGHT = "Light";
    public static final String HEAVY = "Heavy";
    public static final String DODGE = "Dodge";
    /**
     * The slot the draw and the sheathe play on. It sits under a Layered Blend Per Bone whose one
     * layer is the set's {@link SwordSet#upperBodyRoot()} subtree, so those two montages move the
     * arms and the blade while the legs go on with whatever the locomotion set is doing — the body
     * keeps walking through a draw (Unreal's UpperBody slot). The attacks and the dodges stay on
     * {@link MontageSlotTrack#DEFAULT_SLOT}: they own the whole body and carry root motion.
     */
    public static final String UPPER_BODY_SLOT = "UpperBody";
    /** The cached locomotion pose both the base and the upper-body slot read — evaluated once. */
    public static final String LOCOMOTION_CACHE = "Locomotion";
    /**
     * <b>The tag the body holds while the next light stage (or the finisher) may be started</b> — a
     * {@code Tag Window} on each stage, from its cancel point to its blend-out.
     *
     * <p>A tag, not a named montage window and a script variable: the window is dropped by the
     * notify runtime whichever way the montage leaves it (a jump, a stop, its end), so the script
     * keeps no boolean that has to be cleared on every path out — and the same tag is what an
     * ability's activation rules will read once there are abilities (doc 33 §4.8).
     */
    public static final GameplayTag COMBO_WINDOW = GameplayTag.of("state.combo_window");
    /**
     * <b>The tag the body holds while this montage may be cut short by something else</b> — the
     * recovery of a heavy swing, the tail of a dodge.
     *
     * <p>The answer to "the recovery is too long and I have to wait to stand still before I can do
     * anything". Nothing here decides <i>what</i> may cut in; the script reads the tag
     * ({@code Has Tag}) and decides — a light attack plays over it, movement stops it. See
     * {@code SwordInputExample.cancelable}.
     *
     * <p>⚠️ Deliberately <b>not</b> on the light chain's stages: their continuation is
     * {@link #COMBO_WINDOW}, which hands over to the next stage rather than starting a new montage,
     * and a stage that was cancelable as well would answer a press with the first stage again instead
     * of the next one.
     */
    public static final GameplayTag CANCEL_WINDOW = GameplayTag.of("state.cancelable");

    public static final String HEAVY_SECTION = "Heavy";
    public static final String FINISHER_SECTION = "Finisher";
    public static final String DODGE_F = "F";
    public static final String DODGE_B = "B";
    /** A damage window opens this long before the blade's fastest moment and lasts this long. */
    static final float HIT_LEAD = 0.1f;

    static final float HIT_LENGTH = 0.25f;
    /** The light chain's blend-out — and so the tail of every stage during which nothing can be jumped. */
    static final float LIGHT_BLEND_OUT = 0.2f;
    /** The heavy's, which is the tail of the heavy during which the finisher can no longer be queued. */
    static final float HEAVY_BLEND_OUT = 0.2f;
    /**
     * <b>The per-bone table this example writes onto its own copy of the rig</b>, and names on the
     * heavy's blend in (doc 24 §4.15).
     *
     * <p>Every bone under {@link SwordSet#upperBodyRoot()} runs the whole blend in
     * {@value #UPPER_BODY_BLEND_FACTOR} of its time — a <b>Time Factor</b> table, so the bones it
     * does not mention (the legs) take the blend as it is. That is what lets the heavy blend in over
     * {@value #HEAVY_BLEND_IN} s without feeling slow: the blade is where it belongs in a tenth of a
     * second while the legs settle over the whole of it.
     *
     * <p>⚠️ On a <b>copy</b> of the imported rig ({@code <name>Rig}), not on the import: a re-export
     * rewrites what the importer produced, and a table added there would go with it. This is the same
     * thing the Animation Blueprint's Target Skeleton field tells an author to do by hand.
     */
    public static final String UPPER_BODY_PROFILE = "UpperBody";

    public static final float UPPER_BODY_BLEND_FACTOR = 0.4f;
    /** The heavy's blend in — long enough that {@value #UPPER_BODY_PROFILE} is visible on it. */
    static final float HEAVY_BLEND_IN = 0.3f;
    /**
     * How far before the automatic blend-out a queueable window closes — one tick and a little.
     *
     * <p>⚠️ A window that closed <i>on</i> the blend-out's trigger left its last instant and the
     * deadline on the same frame: a press there queues a link onto a montage that has just been
     * asked to fade, which revives it from whatever weight it had reached.
     */
    static final float QUEUE_GUARD = 0.06f;

    /** What {@link #install} produced, and what it could not. */
    public record Installed(
            ResourceLocation prefabRef,
            String blueprintRef,
            String armedSpaceRef,
            String skinMaterialRef,
            String drawMontageRef,
            String sheatheMontageRef,
            String lightMontageRef,
            @Nullable String heavyMontageRef,
            String dodgeMontageRef,
            boolean jumpStates,
            boolean finisher,
            List<String> missingClips,
            SwordInputExample.Built input) {}

    /**
     * Builds the whole example on {@code sourceName} and writes it into the project.
     *
     * @param sourceName    the source model's display name, as it appears in the Resources panel
     * @param set           which clip plays which role — see {@link SwordSet}
     * @param name          what to call the assets; {@code "HfMan"} gives {@code hfman.esprefab}
     * @param orientToMovement whether the body faces where it is going or where the camera is — see
     *                      {@link CharacterExample#install}
     * @throws IllegalStateException when the source is not in the library, or lacks a clip the
     *                               example cannot do without — the locomotion sets, the draw and
     *                               sheathe, the first light stage, the dodges. A missing optional
     *                               clip (a jump, the heavy, the finisher) drops its state or montage
     *                               and is reported in {@link Installed#missingClips}
     */
    public static Installed install(String sourceName, SwordSet set, String name, boolean orientToMovement) {
        return install(sourceName, set, name, orientToMovement, false);
    }

    /**
     * The same character, optionally as a <b>strafing</b> one.
     *
     * <p>⚠️ Strafing is not a setting on the graph — it is what happens when the body stops turning
     * to face its travel, which is {@code orientToMovement} off: the body faces the camera. That is a
     * property of the prefab's controls, so the two feels are two prefabs rather than two states of
     * one. Installing both and wearing them in turn is the only way to see what Orientation Warping
     * does, because what it fixes is only visible while strafing: without it the character slides
     * sideways with its legs still pointing at the camera.
     *
     * @param strafe Orientation Warping wired into the main graph — meant for a body that does not
     *               orient to its movement
     */
    public static Installed install(
            String sourceName, SwordSet set, String name, boolean orientToMovement, boolean strafe) {
        SourceModel source = CharacterExample.findSource(sourceName);
        String sourceRef = CharacterExample.refOf(SourceModelResource.INSTANCE, sourceName);
        Clips clips = new Clips(source.uuid(), set);

        String armedSpaceRef = CharacterExample.writeBlendSpace(armedSpace(name, clips), name + "Armed");
        // the built-in, not an asset this example writes: whoever wears the body is drawn in their
        // own skin, and a mob or a preview in the skin of the person looking
        String skinRef = MaterialData.PLAYER;
        boolean jumpStates = set.hasJump() && clips.hasAll(set.jumpUp(), set.jumpDown());

        AnimationBlueprint blueprint = buildBlueprint(sourceRef, clips, armedSpaceRef, jumpStates, strafe);
        String blueprintRef = writeAsset(
                AnimationBlueprintResource.INSTANCE,
                name + "Locomotion",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        // The example's vocabulary, as a table in the library: what the picker offers for these two
        // tags, and what a pack shipping this character would carry. Declared here as well, so a
        // library that lists the file later does not decide when the names become known.
        GameplayTagTable tags = new GameplayTagTable(
                List.of(
                        new GameplayTagTable.Entry(
                                COMBO_WINDOW.name(), "The next light stage or the finisher may be started"),
                        new GameplayTagTable.Entry(
                                CANCEL_WINDOW.name(), "The playing montage is willing to be cut short")),
                List.of());
        writeAsset(TagTableResource.INSTANCE, name + "Tags", TagTableDocument.of(tags));
        tags.applyTo("example:" + name);

        String drawRef = writeSingleMontage(name + DRAW, clips.require(set.draw(), DRAW), UPPER_BODY_SLOT, 0.1f, 0.2f);
        String sheatheRef =
                writeSingleMontage(name + SHEATHE, clips.require(set.sheathe(), SHEATHE), UPPER_BODY_SLOT, 0.1f, 0.2f);
        // ⚠️⚠️⚠️ <b>The swing's damage is an effect now, not a node in the script.</b> It used to be
        // eight nodes at the bottom of the input graph — On Hit, a Has Authority branch, a payload
        // read, an Apply Damage — and the amount was typed twice, once into the window's payload and
        // once into the node. Naming an effect in the window's actions makes the hit BE the gameplay
        // effect: the shipped formula reads the attacker's es:attack_power and the victim's es:armor,
        // the window's Set By Caller rows arrive in its spec, and the graph is not involved.
        String damageRef = writeAsset(EffectResource.INSTANCE, name + "SwingDamage", swingDamage());
        String lightRef = writeLightMontage(name, set, clips, damageRef);
        boolean heavy = set.hasHeavy() && clips.has(set.heavy());
        boolean finisher = heavy && set.hasFinisher() && clips.has(set.finisher());
        String heavyRef = heavy ? writeHeavyMontage(name, set, clips, finisher, damageRef) : null;
        String dodgeRef = writeDodgeMontage(name, set, clips);

        SwordInputExample.Built input = SwordInputExample.build(
                name,
                new SwordInputExample.Montages(
                        drawRef,
                        sheatheRef,
                        lightRef,
                        set.lightCombo().size(),
                        heavyRef,
                        finisher,
                        set.finisherWindow(),
                        dodgeRef));

        ResourceLocation prefabRef = CharacterExample.writePrefab(
                name,
                buildPrefab(
                        name,
                        source,
                        blueprintRef,
                        orientToMovement,
                        input,
                        set.bodyMesh(),
                        skinRef,
                        set.upperBodyRoot(),
                        set.bladeJoint()));

        if (!clips.missing.isEmpty()) {
            EntityStudio.LOGGER.warn(
                    "[es] the {} example was built without {} — what wanted them was left out", name, clips.missing);
        }
        return new Installed(
                prefabRef,
                blueprintRef,
                armedSpaceRef,
                skinRef,
                drawRef,
                sheatheRef,
                lightRef,
                heavyRef,
                dodgeRef,
                jumpStates,
                finisher,
                List.copyOf(clips.missing),
                input);
    }

    // ---- clips ----

    /**
     * Clip references for one source, by name, scoped to its cache folder (see
     * {@link CharacterExample.Clips} for why the scope matters).
     */
    static final class Clips {

        final Map<String, String> byName = new LinkedHashMap<>();
        final List<String> missing = new ArrayList<>();
        private final SwordSet set;

        Clips(String sourceUuid, SwordSet set) {
            this.set = set;
            String marker = "/" + sourceUuid + "/";
            for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
                if (entry.getKey().contains(marker)) {
                    // the name in the PATH — the listing renames a clip whose plain name another
                    // source claimed first, and a role asking for "walk" would find nothing
                    byName.putIfAbsent(AssetLookup.assetName(entry.getKey()), entry.getKey());
                }
            }
        }

        /**
         * The clip a role cannot do without.
         *
         * @param role what the clip is for, for the message
         * @throws IllegalStateException when the source has no such clip: this example is built
         *                               on one model and a missing walk is a wrong model, not a
         *                               state to fall back from
         */
        String require(String clip, String role) {
            String ref = byName.get(clip);
            if (ref == null) {
                throw new IllegalStateException("the source has no clip '" + clip + "' (" + role
                        + "), which the sword example cannot do without");
            }
            return ref;
        }

        /** Whether the source carries the clip, recording the miss when it does not. */
        boolean has(@Nullable String clip) {
            if (clip == null) {
                return false;
            }
            if (byName.containsKey(clip)) {
                return true;
            }
            if (!missing.contains(clip)) {
                missing.add(clip);
            }
            return false;
        }

        boolean hasAll(String... clips) {
            boolean all = true;
            for (String clip : clips) {
                all &= has(clip);
            }
            return all;
        }

        /** {@link #require} for a role already checked with {@link #has}. */
        String get(String clip, String role) {
            return require(clip, role);
        }
    }

    // ---- blend space, material ----

    /** Idle → walk → run over speed, the run again at sprint speed — the 1D shape of {@code CharacterExample}'s. */
    private static BlendSpace armedSpace(String name, Clips clips) {
        var speed = new BlendSpace.Axis(SPEED, 0f, SPRINT_SPEED, CharacterExample.AXIS_SMOOTHING);
        String idle = clips.require(clips.set.armedIdle(), "ArmedIdle");
        String walk = clips.require(clips.set.armedWalk(), "ArmedWalk");
        String run = clips.require(clips.set.armedRun(), "ArmedRun");
        return new BlendSpace(
                name + "Armed",
                speed,
                null,
                List.of(
                        new BlendSpace.Sample(idle, 0f, 0f),
                        new BlendSpace.Sample(walk, WALK_SPEED, 0f),
                        new BlendSpace.Sample(run, RUN_SPEED, 0f),
                        new BlendSpace.Sample(run, SPRINT_SPEED, 0f)));
    }

    // ---- montages ----

    private static float durationOf(String clipRef) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, clipRef);
        return clip == null || clip.duration() <= 0f ? 1f : clip.duration();
    }

    /** A Tag Window — the id is given once the montage's list is complete, see {@link #numbered}. */
    private static NotifyEvent tagWindow(float start, float length, GameplayTag tag) {
        return NotifyEvent.state(0, start, length, 0, new TagWindowNotify(tag));
    }

    /**
     * {@link #CANCEL_WINDOW} from {@code from} to {@code until}.
     *
     * <p>⚠️⚠️ <b>All the way to the end, and NOT shortened by the blend-out</b> — which is the opposite
     * of what {@link #QUEUE_GUARD} does to the combo window, on purpose. Queueing a link onto a montage
     * that has started fading revives something that was already leaving, so that window has to close
     * first; <b>cancelling</b> a montage that is fading is either a no-op or exactly what was wanted, so
     * closing early only narrows the window for no gain. It was shortened for one round and on the
     * sets' shorter clips that left a window of about a tenth of a second — a recovery that was
     * technically interruptible and practically not.
     */
    private static NotifyEvent cancelWindow(float from, float until) {
        float start = Math.max(0f, from);
        float end = Math.max(start + 0.05f, until);
        return tagWindow(start, end - start, CANCEL_WINDOW);
    }

    /**
     * How much of a dodge has to have played before it may be cut short.
     *
     * <p>⚠️ A fraction, unlike everything else in this example, and the reason is honesty: the sets
     * publish measured <b>hit</b> times ({@link SwordSet#HF_MAN}) and nothing about where a dodge's
     * travel ends. Two fifths in, the body has gone where it was going and the rest is the character
     * standing back up, which is the part a player resents waiting for.
     *
     * <p>⚠️ <b>Was 0.55 for one round.</b> hf's dodge sections are short — the back-flip is well under a
     * second — so 0.55 of one, minus a blend-out, was a window too narrow to press into on purpose.
     * The number that matters is "after the travel", and the travel is the first part of a dodge.
     */
    static final float DODGE_CANCEL_AFTER = 0.4f;

    /**
     * The warp target a light stage lunges onto — the name the script sets before it plays the
     * chain ({@code SwordInputExample.aim}) and the name every {@link #warpWindow} asks for.
     */
    public static final String WARP_TARGET = "target";

    /**
     * How far a warped lunge may stretch, as a multiple of the animation's own travel — Unreal's
     * {@code MaxSpeedClampRatio}. Three: a short stab may reach a target three times as far as it
     * was animated to, and no further; past that the body would slide rather than lunge.
     */
    public static final float WARP_MAX_SPEED_RATIO = 3f;

    /**
     * <b>A Motion Warping window from the stage's first frame to the moment its blade is fastest</b>:
     * the part of a stage that is the lunge, which the warp bends onto {@link #WARP_TARGET} — the
     * travel skewed so the body arrives at the target as the swing lands, the body turned to
     * <b>face</b> it ({@link WarpRotationType#FACING}) rather than to the target's own facing.
     * After the window the stage's travel is the animation's, as it should be: the recovery is not
     * aimed at anything.
     *
     * <p>Every stage carries one; the window does nothing on a body with no target of that name
     * (the stage travels as animated), so the montage does not have to know whether the script
     * found anything to lunge at.
     */
    private static NotifyEvent warpWindow(float sectionStart, float hit) {
        MotionWarpNotify warp = new MotionWarpNotify(WARP_TARGET)
                .setRotationType(WarpRotationType.FACING)
                .setMaxSpeedClampRatio(WARP_MAX_SPEED_RATIO);
        return NotifyEvent.state(0, sectionStart, Math.max(0.05f, hit), 0, warp);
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
     * One clip, one section, no notifies: the draw and the sheathe, on the {@link #UPPER_BODY_SLOT}
     * so the legs keep walking under them. Their travel stays in the pose.
     */
    private static String writeSingleMontage(
            String assetName, String clipRef, String slot, float blendIn, float blendOut) {
        float duration = durationOf(clipRef);
        Montage montage = new Montage(
                assetName,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(slot, List.of(new MontageSegment(clipRef, 0f, duration)))),
                List.of(new MontageSection("Default", 0f)),
                new MontageBlend(blendIn, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(blendOut, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0]);
        return writeAsset(MontageResource.INSTANCE, assetName, montage);
    }

    /**
     * A clip a <b>full-body</b> montage plays, written out with {@link #DISABLE_FOOT_IK} on it and
     * its root motion offered.
     *
     * <p>⚠️ An attack owns the legs: it steps, it pivots, it plants a foot where the animator put it.
     * Foot Placement locking those feet to the block under them, and Stride Warping widening their
     * stride, are both fighting the animation — and that fight is what a light attack looked like
     * before this (doc 36 §9.10). Unreal's answer is a curve on the animation and the controls
     * reading it; the slot accumulates a playing clip's curves weighted by the montage's own blend,
     * so the hand-over and the hand-back are as smooth as the montage's blend is, with nothing to
     * keep in step by hand.
     *
     * <p>The upper-body montages (draw, sheathe) deliberately do not get it: they never touch a leg,
     * and a character drawing a blade should still stand on the ground it is standing on.
     */
    private static String fullBodyMontageClip(String assetName, String ref, @Nullable Clip clip) {
        if (clip == null) {
            return ref;
        }
        Clip written = clip.rootMotion() != null ? clip.withRootMotionEnabled(true) : clip;
        written = written.withCurve(new com.lowdragmc.entitystudio.core.clip.ClipCurve(
                DISABLE_FOOT_IK,
                com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR,
                new float[] {0f, written.duration()},
                new float[] {1f, 1f}));
        return CharacterExample.writeAsset(ClipResource.INSTANCE, assetName, written);
    }

    /**
     * The light chain: <b>one montage, one section per stage, named {@code 1..n}</b>, none linked
     * to the next — a stage plays out and ends unless the script jumps to the next one. That is
     * Unreal's combo idiom ({@code Montage_JumpToSection} inside a notify window), and it is what
     * makes the chain one asset: the section in play <i>is</i> the stage, so the script keeps no
     * counter to drift.
     *
     * <p>Each stage but the last carries a {@link #COMBO_WINDOW} tag window from its cancel point to
     * its end, which is when the next stage's first frame matches the pose; every stage carries a
     * {@value #DAMAGE_WINDOW} around its blade's fastest moment, and a {@link #warpWindow Motion
     * Warping window} from its start to that moment, so the lunge lands on whatever the script aimed
     * it at. Each clip is an editable copy with root motion offered, because a stage lunges.
     */
    private static String writeLightMontage(String name, SwordSet set, Clips clips, String damageRef) {
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> sections = new ArrayList<>();
        List<NotifyEvent> notifies = new ArrayList<>();
        float at = 0f;
        int stages = set.lightCombo().size();
        for (int i = 0; i < stages; i++) {
            String stage = String.valueOf(i + 1);
            String ref = clips.require(set.lightCombo().get(i), LIGHT + stage);
            Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
            float duration = durationOf(ref);
            ref = fullBodyMontageClip(name + LIGHT + stage, ref, clip);
            segments.add(new MontageSegment(ref, at, duration));
            sections.add(new MontageSection(stage, at));
            boolean hasNext = i + 1 < stages || (i == 0 && set.hasFinisher());
            if (hasNext) {
                // from the cancel point to the start of the blend-out — not to the section's end:
                // once the montage is blending out nothing can be jumped, and a window that said
                // "open" for those last tenths was a click swallowed. The finisher's own, later,
                // moment is the script's to check against the playhead.
                float open = Math.max(0f, Math.min(set.comboWindows().get(i), duration - LIGHT_BLEND_OUT - 0.05f));
                notifies.add(tagWindow(at + open, duration - LIGHT_BLEND_OUT - open, COMBO_WINDOW));
            }
            notifies.add(warpWindow(at, set.lightHits().get(i)));
            notifies.add(hitWindow(at, duration, set.lightHits().get(i), LIGHT_DAMAGE, damageRef, 0f));
            at += duration;
        }
        Montage montage = new Montage(
                name + LIGHT,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                sections,
                new MontageBlend(0.1f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(LIGHT_BLEND_OUT, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                numbered(notifies));
        return writeAsset(MontageResource.INSTANCE, name + LIGHT, montage);
    }

    /**
     * <b>The window that actually hits</b> (doc 32): an {@code Attack Window} over the moment the
     * blade is fastest, sweeping the {@code es:attack} volume on the weapon joint through whatever
     * is in front of it.
     *
     * <p>What the hit does rides on the notify as its actions rather than in the script — the damage
     * effect, and the two numbers as Set By Caller rows — so each number sits beside the animation it
     * belongs to and a designer retuning a stage never opens a graph. {@code SwordInputExample} reads
     * the launch height back with {@code Get Hit Set By Caller}.
     *
     * <p>⚠️ It is still a montage notify window: an Attack Window broadcasts its Name to the
     * montage's listeners exactly as {@code MontageNotifyWindow} does, so everything that watched
     * {@value #DAMAGE_WINDOW} — the scenario's combo markers, a script's "the blade is live" — goes
     * on working.
     */
    private static NotifyEvent hitWindow(
            float sectionStart, float duration, float hit, float damage, String damageRef, float launch) {
        float start = Math.max(0f, hit - HIT_LEAD);
        float length = Math.min(HIT_LENGTH, Math.max(0.05f, duration - start));
        AttackNotify attack = new AttackNotify(DAMAGE_WINDOW);
        // ⚠️ The number is a Set By Caller row on the window: retuning a stage is still an edit on the
        // montage beside the animation rather than a hunt through a script, and one effect asset
        // serves all three stages.
        // written even when the launch is zero, so that a window which forgot to say is
        // indistinguishable from one that said "no launch" — the graph's fallback is 0 either way,
        // and an author reading the notify sees the knob rather than its absence
        attack.actions()
                .effect(damageRef)
                .setByCaller(CharacterExample.DAMAGE_TAG, damage)
                .setByCaller(CharacterExample.LAUNCH_TAG, launch);
        return NotifyEvent.state(0, sectionStart + start, length, 0, attack);
    }

    /**
     * <b>What a swing is</b>: one row naming the formula that ships.
     *
     * <p>⚠️ No modifiers and no components — the number is not in here, it is on each window. That
     * is the split the whole layer is for: this asset says "a hit is attack power against armour",
     * and the montage says how hard each of the three stages hits.
     */
    static com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument swingDamage() {
        var document = new com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument();
        var row = new com.lowdragmc.entitystudio.gui.editor.effects.EffectExecutionRow();
        row.calculation = com.lowdragmc.entitystudio.core.effects.DamageExecution.ID;
        document.executionRows().add(row);
        return document;
    }

    /** What each swing is worth, on the notify — see {@link #hitWindow}. */
    private static final float LIGHT_DAMAGE = 3f;

    private static final float HEAVY_DAMAGE = 6f;
    private static final float FINISHER_DAMAGE = 8f;

    /**
     * <b>How high the finisher throws what it hits</b>, in blocks — and only the finisher.
     *
     * <p>Two and a bit blocks is a body clearly off the ground and still on the screen. The light
     * stages and the heavy carry a zero, which is what makes the finisher read as the end of a
     * chain rather than as a fourth swing: every window carries the row, and this is the one that is
     * not nothing.
     */
    private static final float FINISHER_LAUNCH = 2.2f;

    /**
     * The heavy, and the finisher out of the first light stage when the set has one — two sections.
     *
     * <p>⚠️ The two sections are <b>not linked</b>, like the light chain's: a heavy on its own ends
     * after the heavy. What continues it is the script, and — unlike the light chain — it continues
     * it by <b>queueing the link</b> rather than by jumping: see {@link #COMBO_WINDOW} below.
     */
    private static String writeHeavyMontage(
            String name, SwordSet set, Clips clips, boolean finisher, String damageRef) {
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> sections = new ArrayList<>();
        List<NotifyEvent> notifies = new ArrayList<>();
        String heavyRef = clips.get(set.heavy(), HEAVY);
        float heavyDuration = durationOf(heavyRef);
        heavyRef = fullBodyMontageClip(
                name + HEAVY + "Clip", heavyRef, AssetLookup.findByRef(ClipResource.INSTANCE, heavyRef));
        segments.add(new MontageSegment(heavyRef, 0f, heavyDuration));
        sections.add(new MontageSection(HEAVY_SECTION, 0f));
        notifies.add(hitWindow(0f, heavyDuration, set.heavyHit(), HEAVY_DAMAGE, damageRef, 0f));
        if (finisher) {
            // ⚠️ The heavy's own combo window, which no light stage has: a second press inside it
            // QUEUES the finisher (Set Next Section) instead of cutting the heavy short, so the
            // heavy plays its recovery and the two run together at the section boundary — Unreal's
            // own relink idiom (doc 24 §4.16), and the other half of the light chain's "cancel it
            // now" (Jump To Section).
            //
            // ⚠️⚠️ It opens where the blade has passed and closes a frame's worth BEFORE the
            // automatic blend-out, not on it: the deadline is the blend-out, because nothing can be
            // queued on a montage that has started blending out (the API goes quiet, §4.17). Closing
            // exactly on it left a window whose last instant and the deadline were the same one, and
            // a press there revived a montage that was already fading.
            float deadline = Math.max(0f, heavyDuration - HEAVY_BLEND_OUT - QUEUE_GUARD);
            float open = Math.max(0f, Math.min(set.heavyHit(), deadline - 0.05f));
            notifies.add(tagWindow(open, Math.max(0.05f, deadline - open), COMBO_WINDOW));
            String finisherRef = clips.get(set.finisher(), FINISHER_SECTION);
            float finisherDuration = durationOf(finisherRef);
            finisherRef = fullBodyMontageClip(
                    name + FINISHER_SECTION + "Clip",
                    finisherRef,
                    AssetLookup.findByRef(ClipResource.INSTANCE, finisherRef));
            segments.add(new MontageSegment(finisherRef, heavyDuration, finisherDuration));
            sections.add(new MontageSection(FINISHER_SECTION, heavyDuration));
            notifies.add(hitWindow(
                    heavyDuration, finisherDuration, set.finisherHit(), FINISHER_DAMAGE, damageRef, FINISHER_LAUNCH));
            notifies.add(cancelWindow(heavyDuration + set.finisherHit(), heavyDuration + finisherDuration));
        }
        // the heavy's own recovery: from the moment the blade has passed to the end of whatever this
        // montage turned out to be. ⚠️ The heavy's section alone when there is a finisher — a window
        // spanning the boundary would still be open on a finisher that has its own.
        notifies.add(cancelWindow(set.heavyHit(), heavyDuration));
        Montage montage = new Montage(
                name + HEAVY,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                sections,
                // ⚠️ The one blend in this example that names a per-bone table, and the one that is
                // long enough to see it: the blade arrives in HEAVY_BLEND_IN × UPPER_BODY_BLEND_FACTOR
                // while the legs take the whole of it. The light chain deliberately keeps its own
                // 0.1 s, so the two sit side by side in one character.
                new MontageBlend(HEAVY_BLEND_IN, AlphaBlendOption.LINEAR, UPPER_BODY_PROFILE),
                new MontageBlend(HEAVY_BLEND_OUT, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                numbered(notifies));
        return writeAsset(MontageResource.INSTANCE, name + HEAVY, montage);
    }

    /** Forward and back, two sections — {@link CharacterExample#writeDodgeMontage}'s shape with two directions. */
    private static String writeDodgeMontage(String name, SwordSet set, Clips clips) {
        String forward = clips.require(set.dodgeForward(), DODGE + DODGE_F);
        String back = clips.require(set.dodgeBack(), DODGE + DODGE_B);
        float forwardDuration = durationOf(forward);
        float backDuration = durationOf(back);
        forward = fullBodyMontageClip(
                name + DODGE + DODGE_F, forward, AssetLookup.findByRef(ClipResource.INSTANCE, forward));
        back = fullBodyMontageClip(name + DODGE + DODGE_B, back, AssetLookup.findByRef(ClipResource.INSTANCE, back));
        // ⚠️ One window per section, not one across both: only one of the two sections ever plays (a
        // dodge starts at the one the script picked), and a window spanning the boundary would be open
        // through the whole of the other direction's clip.
        float blendOut = 0.15f;
        List<NotifyEvent> notifies = List.of(
                cancelWindow(forwardDuration * DODGE_CANCEL_AFTER, forwardDuration),
                cancelWindow(forwardDuration + backDuration * DODGE_CANCEL_AFTER, forwardDuration + backDuration));
        Montage montage = new Montage(
                name + DODGE,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT,
                        List.of(
                                new MontageSegment(forward, 0f, forwardDuration),
                                new MontageSegment(back, forwardDuration, backDuration)))),
                List.of(new MontageSection(DODGE_F, 0f), new MontageSection(DODGE_B, forwardDuration)),
                new MontageBlend(0.05f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(blendOut, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                numbered(notifies));
        return writeAsset(MontageResource.INSTANCE, name + DODGE, montage);
    }

    // ---- the blueprint ----

    private static AnimationBlueprint buildBlueprint(
            String sourceRef, Clips clips, String armedSpaceRef, boolean jumpStates, boolean strafe) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        // montages move the body; the loops are authored in place — see CharacterExample
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);

        CharacterExample.declare(blueprint, VarType.FLOAT, SPEED);
        CharacterExample.declare(blueprint, VarType.VECTOR, VELOCITY);
        CharacterExample.declare(blueprint, VarType.FLOAT, VERTICAL_SPEED);
        CharacterExample.declare(blueprint, VarType.BOOL, GROUNDED, 1f);
        CharacterExample.declare(blueprint, VarType.BOOL, FALLING);
        CharacterExample.declare(blueprint, VarType.BOOL, CROUCHING);
        CharacterExample.declare(blueprint, VarType.BOOL, SPRINTING);
        CharacterExample.declare(blueprint, VarType.FLOAT, FACING);
        CharacterExample.declare(blueprint, VarType.FLOAT, DIRECTION);
        // false: a character that has never been told otherwise stands with the blade away
        // ⚠️ Replicated, unlike everything else here. The sword script decides this on the server
        // (SwordInputExample's Set Anim Variable) and no amount of looking at the entity would tell
        // another player's client whether the blade is out — see CharacterExample#declareReplicated.
        CharacterExample.declareReplicated(blueprint, VarType.BOOL, ARMED);
        // 1, not 0: the preview and an un-driven instance walk at the clip's own speed
        CharacterExample.declare(blueprint, VarType.FLOAT, WALK_RATE, 1f);
        // 1, for the same reason: an un-driven instance walks at the stride the clip was authored with
        CharacterExample.declare(blueprint, VarType.FLOAT, STRIDE_SCALE, 1f);
        // 0: a body nobody is driving travels where it faces, so there is nothing to warp
        CharacterExample.declare(blueprint, VarType.FLOAT, LOCOMOTION_ANGLE, 0f);
        blueprint.refreshVariableTypedNodes();

        buildEventGraph(blueprint, clips.set.walkStrideSpeed());
        buildMainGraph(main, clips, armedSpaceRef, jumpStates, strafe);
        return blueprint;
    }

    /** {@code CharacterExample}'s readers, less the modes this set has no clips for, plus the walk rate. */
    private static void buildEventGraph(AnimationBlueprint blueprint, float walkStrideSpeed) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = CharacterExample.owningMovement(event, -1800, 0);
        NodeModel found = CharacterExample.found(event, mover, -1600, 0);
        // nothing is written when there is no mover to read — see CharacterExample.buildEventGraph
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-1400, -420));
        wire(event, found, "out", guard, "cond");
        wire(event, entry, "next", guard, "in");

        NodeModel velocity = CharacterExample.read(event, mover, MovementComponent.class, "getVelocity", -1100, -320);
        NodeModel last =
                CharacterExample.set(event, guard, "trueExec", VELOCITY, velocity, MemberNodes.RESULT, -820, -320);
        // ⚠️⚠️⚠️ <b>Speed leads the body by one acceleration ramp</b>, and it is the fix for the thing
        // that made walking out of a cancelled montage feel wrong: <i>"进入 cancel 区间…有一个很微妙
        // 短促的想站直的动画然后才接走路"</i>.
        //
        // The recovery is cut the moment the player asks to move, but at that instant the body's
        // measured speed is still ~0 (the dodge's root motion had stopped travelling, and the walk has
        // to accelerate from there). The armed blend space is an axis over SPEED whose sample at 0 is
        // the idle, so for the two or three ticks of the ramp it showed a body standing up straight —
        // over a character the player had already told to walk — and WALK_RATE, being speed over the
        // walk sample's speed, crawled to match.
        //
        // So SPEED is the larger of what the body HAS and what it is being ASKED for (a 0…1 stick
        // deflection scaled to the walk sample's speed). The request exists before the acceleration it
        // scales into and the acceleration before the velocity it produces — which is why it is the
        // earlier signal to pose from, and why the alternative is a pose that starts an acceleration
        // ramp late. It also makes an ordinary standing start read as walking on the frame the key
        // goes down.
        //
        // ⭐ The request is read as Get Movement Intent, which is what Unreal's Mover example graph
        // (MoverExamples ABP_Manny) gates on: the mode's decision, kept in the replicated state, so a
        // watching client poses this body the same way. Get Last Input Vector is the input itself, and
        // only the copy simulating the body has that.
        NodeModel speed = CharacterExample.read(event, mover, MovementComponent.class, "getGroundSpeed", -1100, -240);
        NodeModel asked =
                CharacterExample.read(event, mover, MovementComponent.class, "getMovementIntent", -1100, -300);
        NodeModel amount = addNode(event, VectorNodes.Length.class, new Vector2f(-1030, -300));
        wire(event, asked, MemberNodes.RESULT, amount, "in");
        NodeModel askedSpeed = addNode(event, MultiplyNode.class, new Vector2f(-960, -300));
        wire(event, amount, "out", askedSpeed, "in1");
        setInputConstant(askedSpeed, "in2", WALK_SPEED);
        NodeModel leading = addNode(event, MaxNode.class, new Vector2f(-900, -240));
        wire(event, speed, MemberNodes.RESULT, leading, "in1");
        wire(event, askedSpeed, "out", leading, "in2");
        last = CharacterExample.set(event, last, "next", SPEED, leading, "out", -820, -240);
        last = CharacterExample.setFrom(
                event, last, mover, CharacterMovementComponent.class, "isGrounded", GROUNDED, -1100, -160);
        last = CharacterExample.setFrom(
                event, last, mover, CharacterMovementComponent.class, "isFalling", FALLING, -1100, -80);
        last = CharacterExample.setFrom(
                event, last, mover, CharacterMovementComponent.class, "isCrouching", CROUCHING, -1100, 0);
        last = CharacterExample.setFrom(
                event, last, mover, CharacterMovementComponent.class, "isSprinting", SPRINTING, -1100, 80);
        last = CharacterExample.setFrom(event, last, mover, MovementComponent.class, "getActorYaw", FACING, -1100, 160);

        NodeModel breakVelocity = addNode(event, VectorNodes.Break.class, new Vector2f(-820, 300));
        wire(event, velocity, MemberNodes.RESULT, breakVelocity, "in");
        last = CharacterExample.set(event, last, "next", VERTICAL_SPEED, breakVelocity, "y", -520, 300);

        // the sheathed walk's play rate: the body's speed over the speed the walk sample is laid
        // out at (CharacterExample.WALK_SPEED, where the armed blend space's walk sits too), never
        // slower than 1 (the idle blend covers the start) and never faster than reads as walking.
        // Here rather than in the state, for the reason CharacterExample gives for ClimbRate:
        // every derived number in one place.
        NodeModel ratio = addNode(event, DivideNode.class, new Vector2f(-820, 420));
        wire(event, speed, MemberNodes.RESULT, ratio, "a");
        setInputConstant(ratio, "b", WALK_SPEED);
        NodeModel clamp = addNode(event, ClampNode.class, new Vector2f(-620, 420));
        wire(event, ratio, "out", clamp, "in");
        setInputConstant(clamp, "min", 1f);
        setInputConstant(clamp, "max", MAX_WALK_RATE);
        last = CharacterExample.set(event, last, "next", WALK_RATE, clamp, "out", -320, 420);

        // ⚠️ The play rate above is not enough on its own, and the measurement says why: the blend
        // space is laid out as though the walk sample travelled WALK_SPEED, and the clip's feet
        // actually travel walkStrideSpeed — 0.83 against 1.6 on hf_man. Whatever is left over comes
        // out as the planted foot sliding over the ground, 1.3 blocks a second of it at a walk, which
        // is above the speed Foot Placement will plant a foot at, so on flat ground it never planted
        // one at all (doc 36 §9.6). Stride Warping takes the rest: the stride is scaled by the body's
        // speed over what the animation covers at the rate it is being played, and the feet cover the
        // ground. Raising the play rate instead would keep the cadence of a sprint on a walk.
        NodeModel animationSpeed = addNode(event, MultiplyNode.class, new Vector2f(-620, 500));
        wire(event, clamp, "out", animationSpeed, "in1");
        setInputConstant(animationSpeed, "in2", walkStrideSpeed);
        NodeModel stride = addNode(event, DivideNode.class, new Vector2f(-460, 500));
        wire(event, speed, MemberNodes.RESULT, stride, "a");
        wire(event, animationSpeed, "out", stride, "b");
        last = CharacterExample.set(event, last, "next", STRIDE_SCALE, stride, "out", -320, 500);

        /*
         * ⭐ Direction, as Unreal's "Calculate Direction" gives it.
         *
         * ⚠️⚠️⚠️ This was the THIRD hand-built copy of the same six nodes — CharacterExample and
         * WitheredExample had the other two — and all three built the facing vector as
         * {@code (+sin, cos)} where Minecraft's is {@code (−sin, cos)}. Fixing two of them and
         * running their scenarios left this one untouched and still wrong, which is the argument
         * for the node in one sentence: arithmetic copied three times is arithmetic that is wrong
         * three times, and right in however many places somebody remembered to go back to.
         */
        NodeModel getFacing = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1020, 590));
        setOption(getFacing, "var", FACING);
        // about the body's up, as its facing is (doc 43) — Get Up Direction runs in the chain, as Unreal's does
        NodeModel up = CharacterExample.call(event, last, mover, MovementComponent.class, "getUpDirection", -1020, 690);
        NodeModel wrapped =
                CharacterExample.direction(event, velocity, MemberNodes.RESULT, getFacing, "out", up, -620, 590);
        last = CharacterExample.set(event, up, "next", DIRECTION, wrapped, MemberNodes.RESULT, 60, 620);
        // ⚠️ The same number under a second name, off the SAME node: DIRECTION is what a strafe set
        // blends on and LOCOMOTION_ANGLE is what Orientation Warping turns the lower body by, so
        // this file writes both and each variant reads one. Written for both variants, read by one —
        // on the ordinary character the mover turns the body to face its travel, so it sits at zero
        // and the warp does nothing, which is the honest reading rather than a bug to hide.
        //
        // ⚠️⚠️ A second Calculate Direction here would be the fourth hand-built copy this file's
        // comment above is about, with the added twist that the two could disagree.
        CharacterExample.set(event, last, "next", LOCOMOTION_ANGLE, wrapped, MemberNodes.RESULT, 260, 620);
    }

    /** Two state machines picked by {@code Armed}, then the slot the montages play through. */
    private static void buildMainGraph(
            AnimGraph main, Clips clips, String armedSpaceRef, boolean jumpStates, boolean strafe) {
        CustomGraphModelImpl model = main.graphModel;
        Machine sheathed = machine(model, SHEATHED_MACHINE, new Vector2f(-560, -160));
        buildSheathedMachine(sheathed.graph(), clips);
        Machine armed = machine(model, ARMED_MACHINE, new Vector2f(-560, 160));
        buildArmedMachine(armed.graph(), clips, armedSpaceRef, jumpStates);

        NodeModel pick = addNode(model, BlendByEditorNodes.ByBool.class, new Vector2f(-200, 0));
        // short, and only the legs show it: the arms and the blade are under the draw or sheathe
        // montage while the sets switch, and the two sets' legs differ by little more than a stance
        setOption(pick, "trueBlendTime", 0.15f);
        setOption(pick, "falseBlendTime", 0.15f);
        // the set that was not picked stood still while the other ran; it comes back from its
        // entry rather than from whatever state it was frozen in (airborne, say)
        setOption(
                pick,
                "childUpdateMode",
                com.lowdragmc.entitystudio.core.animgraph.BlendListChildUpdateMode.ResetChildOnActivate.name());
        wire(model, armed.node(), "pose", pick, "true");
        wire(model, sheathed.node(), "pose", pick, "false");
        NodeModel isArmed = addNode(model, GetVariableEditorNodes.GetBool.class, new Vector2f(-560, 0));
        setOption(isArmed, "var", ARMED);
        wire(model, isArmed, "out", pick, "active");

        // Unreal's ThirdPerson layout: the locomotion is cached once and read twice — as the base
        // and as the source of an UpperBody slot — and a Layered Blend Per Bone puts the slot's
        // pose on the bones under the set's upper-body root only. With nothing on that slot the
        // layer IS the base and the blend changes nothing; under a draw the arms and the blade take
        // the montage while the legs go on walking. (Read twice through the cache, not wired twice:
        // a pose graph advances what it updates, and a state machine reached by two wires would run
        // twice a frame.) The full-body slot after it is where the attacks and the dodges play —
        // they own everything and carry root motion.
        NodeModel save = addNode(model, CachedPoseEditorNodes.Save.class, new Vector2f(60, 0));
        setOption(save, "name", LOCOMOTION_CACHE);
        wire(model, pick, "pose", save, "pose");
        NodeModel base = addNode(model, CachedPoseEditorNodes.Use.class, new Vector2f(60, 160));
        setOption(base, "name", LOCOMOTION_CACHE);
        NodeModel upperSource = addNode(model, CachedPoseEditorNodes.Use.class, new Vector2f(60, 320));
        setOption(upperSource, "name", LOCOMOTION_CACHE);
        NodeModel upperBody = addNode(model, SlotEditorNode.class, new Vector2f(300, 320));
        setOption(upperBody, "slotName", UPPER_BODY_SLOT);
        wire(model, upperSource, "pose", upperBody, "source");
        NodeModel layered = addNode(model, LayeredBlendPerBoneEditorNode.class, new Vector2f(540, 160));
        setOption(
                layered,
                "filters",
                BranchFilters.write(
                        List.of(new BranchFilters.Entry(clips.set.upperBodyRoot(), BranchFilters.INCLUDE))));
        wire(model, base, "pose", layered, "base");
        wire(model, upperBody, "pose", layered, "blend0"); // weight0 stays at its default, 1

        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(780, 160));
        wire(model, layered, "pose", slot, "source");
        NodeModel last = slot;
        if (!clips.set.legs().isEmpty()) {
            // ⚠️ Stride Warping FIRST, Foot Placement after it, which is the order Unreal's own
            // sample runs them in: the first decides how far the feet reach, the second decides what
            // they land on. The other way round, the placement would be undone by the warp.
            last = addStrideWarping(model, slot, clips.set);
            // ⚠️ Between the two, which is where Unreal's own sample puts it: how far the feet reach
            // is decided first, then which way the lower body points, and only then what the feet
            // land on. Warping the orientation after the placement would swing the planted feet off
            // the ground they were just put on.
            if (strafe) {
                last = addOrientationWarping(model, last, clips.set);
            }
            last = addFootPlacement(model, last, clips.set);
        }
        wire(model, last, "pose", require(model, OutputPoseEditorNode.class), "result");
    }

    /**
     * <b>Orientation Warping</b>, driven by {@link #LOCOMOTION_ANGLE}: the lower body turned onto
     * the direction of travel while the spine turns back, so the one forward walk strafes.
     *
     * <p>⚠️ <b>Manual mode, like Stride Warping and for the same reason.</b> Graph mode measures the
     * angle between the animation's own root motion and the travel, and every locomotion clip here
     * is authored in place — there is no animated direction to measure against. The event graph
     * computes the angle instead, from the mover, with Unreal's own {@code CalculateDirection}.
     *
     * <p>⚠️⚠️ <b>{@code rootBone} is named rather than left empty.</b> Empty means joint 0, which is
     * what Unreal does and is right for a rig with one root; hf_man has several top-level bones and
     * the first of them is a helper nobody is skinned to. Left empty here the warp would turn that
     * helper and report success (doc 36 §9.16).
     */
    private static NodeModel addOrientationWarping(CustomGraphModelImpl model, NodeModel source, SwordSet set) {
        NodeModel warp = addNode(
                model,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OrientationWarpingEditorNode.class,
                new Vector2f(-310, 220));
        setOption(warp, "rootBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of(set.pelvisBone()));
        setOption(warp, "ikFootRootBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of(set.pelvisBone()));
        // ⚠️ This one turns the pelvis, the spine and both IK markers — every bone a full-body
        // montage claims — so it hands them over like the other three controls do. Left out, an
        // attack played while strafing keeps having its legs pulled onto the travel direction
        // underneath it, which is doc 36 §9.14 all over again on a second prefab.
        handOverTheLegsToFullBodyMontages(warp);
        // Root → Torso → Chest: the two bones above the pelvis share one whole counter-turn, so the
        // chest ends up facing the camera however far the hips came round
        StringBuilder spine = new StringBuilder();
        for (String bone : List.of(set.upperBodyRoot(), "Chest")) {
            var row = new com.lowdragmc.entitystudio.core.animgraph.control.WarpBoneRow();
            row.bone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(bone);
            if (!spine.isEmpty()) {
                spine.append(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RowListOption.SEPARATOR);
            }
            spine.append(com.lowdragmc.entitystudio.core.animgraph.control.WarpBoneRow.write(row));
        }
        setOption(warp, "spineBones", spine.toString());
        StringBuilder feet = new StringBuilder();
        for (SwordSet.LegBones leg : set.legs()) {
            var row = new com.lowdragmc.entitystudio.core.animgraph.control.WarpBoneRow();
            row.bone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(leg.marker());
            if (!feet.isEmpty()) {
                feet.append(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RowListOption.SEPARATOR);
            }
            feet.append(com.lowdragmc.entitystudio.core.animgraph.control.WarpBoneRow.write(row));
        }
        setOption(warp, "ikFootBones", feet.toString());
        NodeModel angle = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, 260));
        setOption(angle, "var", LOCOMOTION_ANGLE);
        wire(model, angle, "out", warp, "orientationAngle");
        wire(model, source, "pose", warp, "source");
        return warp;
    }

    /**
     * Stride Warping, driven by {@link #STRIDE_SCALE}: the feet made to cover the ground the body
     * covers, at the cadence the walk was authored with.
     *
     * <p>⚠️ <b>Manual mode</b>, not Graph. Graph mode divides the body's speed by the animation's own
     * root motion speed, and every locomotion clip here is authored in place — its root motion is
     * zero, and the node would hold at a scale of 1 for ever. The event graph divides instead, by a
     * number measured off the clip ({@link SwordSet#walkStrideSpeed()}).
     */
    private static NodeModel addStrideWarping(CustomGraphModelImpl model, NodeModel source, SwordSet set) {
        NodeModel warp = addNode(
                model,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.StrideWarpingEditorNode.class,
                new Vector2f(800, 320));
        setOption(warp, "pelvisBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of(set.pelvisBone()));
        // Unreal's own clamp on the scale: a body going faster than these assets can cover ends up
        // with a long stride rather than the splits, and the rest stays visible as sliding
        handOverTheLegsToFullBodyMontages(warp);
        setOption(warp, "strideScaleModifier/clampResult", true);
        // ⚠️ Never narrower than authored. SPEED is 0 while the character stands, and a ratio of
        // 0 clamped to a half would pull both feet towards the middle of a stance that is not
        // striding at all — a character standing to attention with its ankles together.
        setOption(warp, "strideScaleModifier/clampMin", 1f);
        // 2, measured: a player walks at 4.3 blocks a second and this walk covers 0.83 × the play
        // rate, which at the rate the blend space asks for wants 1.93. Clamped lower than that and
        // the difference stays on the floor as sliding; the right answer is a run clip, not a wider
        // clamp, and doc 36 §9.9 says so
        setOption(warp, "strideScaleModifier/clampMax", 2f);
        StringBuilder feet = new StringBuilder();
        for (SwordSet.LegBones leg : set.legs()) {
            var foot = new com.lowdragmc.entitystudio.core.animgraph.control.StrideWarpingFootDefinition();
            // the marker is both: read for where the animation put this foot, written as the goal
            foot.ikFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(leg.marker());
            foot.fkFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(leg.marker());
            foot.thighBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(leg.thigh());
            if (!feet.isEmpty()) {
                feet.append(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RowListOption.SEPARATOR);
            }
            feet.append(com.lowdragmc.entitystudio.core.animgraph.control.StrideWarpingFootDefinition.write(foot));
        }
        setOption(warp, "feet", feet.toString());
        NodeModel scale = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(600, 420));
        setOption(scale, "var", STRIDE_SCALE);
        wire(model, scale, "out", warp, "strideScale");
        wire(model, source, "pose", warp, "source");
        return warp;
    }

    /**
     * A skeletal control set to fade itself out while {@link #DISABLE_FOOT_IK} is up: its alpha is
     * that curve, scaled by −1 and biased by 1, so an absent curve reads as 1 (on) and a full-body
     * montage's 1 reads as 0 (off), with the montage's own blend doing the ramp at both ends.
     */
    private static void handOverTheLegsToFullBodyMontages(NodeModel control) {
        setOption(
                control,
                "alphaInputType",
                com.lowdragmc.entitystudio.core.animgraph.control.AlphaInputType.Curve.name());
        setOption(control, "alphaCurveName", DISABLE_FOOT_IK);
        setOption(control, "alphaScaleBiasClamp/scale", -1f);
        setOption(control, "alphaScaleBiasClamp/bias", 1f);
        setOption(control, "alphaScaleBiasClamp/clampResult", true);
        setOption(control, "alphaScaleBiasClamp/clampMin", 0f);
        setOption(control, "alphaScaleBiasClamp/clampMax", 1f);
    }

    /**
     * Unreal's foot IK in its own shape (doc 36 §3.1): a <b>Foot Placement</b> after the full-body
     * slot finds the ground under each foot, holds a planted foot where it landed and drops or
     * raises the pelvis so the legs can reach — writing the IK markers and the pelvis — and a
     * <b>Leg IK</b> after it bends each leg onto its marker. On hf_man a leg is a thigh and a shin
     * with the marker at the shin's tail, so both nodes name the shin as the lower bone
     * ({@link SwordSet.LegBones}). The speed that decides a plant is measured off the pose
     * ({@code Graph}): these clips carry no speed curves.
     *
     * @return the Leg IK, whose pose is the graph's output
     */
    private static NodeModel addFootPlacement(CustomGraphModelImpl model, NodeModel source, SwordSet set) {
        NodeModel feet = addNode(
                model,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode.class,
                new Vector2f(1020, 160));
        setOption(feet, "pelvisBone", com.lowdragmc.entitystudio.core.skeleton.BoneName.of(set.pelvisBone()));
        setOption(
                feet,
                "plantSpeedMode",
                com.lowdragmc.entitystudio.core.animgraph.control.WarpingEvaluationMode.Graph.name());
        handOverTheLegsToFullBodyMontages(feet);
        StringBuilder placed = new StringBuilder();
        StringBuilder bent = new StringBuilder();
        for (SwordSet.LegBones leg : set.legs()) {
            var placement = new com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition();
            placement.fkFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(leg.marker());
            placement.ikFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(leg.marker());
            placement.lowerBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(leg.shin());
            var ik = new com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition();
            ik.ikFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(leg.marker());
            ik.fkFootBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(leg.marker());
            ik.lowerBone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(leg.shin());
            // ⚠️ The knee's hinge, so the solver remembers which way the knee bends through the
            // frames the leg is too straight to say (heel strike): hf_man's thighs keep their local X
            // on the model's X in the bind pose, and the knee swings about it. Without it a straight
            // leg's noise picks the bend, and a knee that lands bent backwards is what that looks like.
            ik.hingeRotationAxis = com.lowdragmc.entitystudio.core.animgraph.control.BoneAxis.X;
            if (!placed.isEmpty()) {
                placed.append(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RowListOption.SEPARATOR);
                bent.append(com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RowListOption.SEPARATOR);
            }
            placed.append(
                    com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition.write(placement));
            bent.append(com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition.write(ik));
        }
        setOption(feet, "legs", placed.toString());
        wire(model, source, "pose", feet, "source");
        NodeModel legs = addNode(
                model,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode.class,
                new Vector2f(1260, 160));
        setOption(legs, "legs", bent.toString());
        // ⚠️⚠️⚠️ Leg IK hands the legs over too, and it is the one that MATTERS. Stride Warping and
        // Foot Placement decide where a foot should be; this node is what actually turns the thigh
        // and the shin to put it there. Left at full alpha while the other two faded out, it went
        // on bending both legs onto the IK marker bones every frame of an attack — and with Foot
        // Placement no longer writing those markers, the markers held whatever the attack clip
        // animated them to, which on hf_man is not the foot. That is the legs deforming and flying
        // about during a light attack: the user reported it after I had called this fixed, because
        // the check I wrote asked the two nodes I had wired whether they were wired.
        handOverTheLegsToFullBodyMontages(legs);
        wire(model, feet, "pose", legs, "source");
        return legs;
    }

    /** A state machine node in the main graph and the machine behind it. */
    private record Machine(NodeModel node, AnimStateMachineGraphModel graph) {}

    private static Machine machine(CustomGraphModelImpl model, String title, Vector2f position) {
        AnimStateMachineGraph machine = new AnimStateMachineGraph(true);
        model.addLocalSubgraph(machine.graphModel);
        NodeModel node = model.createNodeWithType(
                StateMachineNodeModel.class,
                title,
                position,
                null,
                n -> n.setLocalSubgraph(machine.graphModel),
                SpawnFlags.DEFAULT);
        node.defineNode();
        return new Machine(node, (AnimStateMachineGraphModel) machine.graphModel);
    }

    /**
     * Idle and walk, two clips: the walk's play rate follows the speed because there is no run
     * without the blade — see {@link SwordSet#HF_MAN}.
     */
    private static void buildSheathedMachine(AnimStateMachineGraphModel sm, Clips clips) {
        NodeModel idle = CharacterExample.clipState(
                sm, SHEATHED_IDLE, clips.require(clips.set.sheathedIdle(), SHEATHED_IDLE), true, -120, 0);
        NodeModel walk = CharacterExample.clipState(
                sm, SHEATHED_WALK, clips.require(clips.set.sheathedWalk(), SHEATHED_WALK), true, 240, 0, WALK_RATE);
        wire(sm, require(sm, EntryEditorNode.class), "out", idle, "in");
        floatRule(sm, idle, walk, SPEED, true, SHEATHED_WALK_SPEED, 0.15f);
        floatRule(sm, walk, idle, SPEED, false, SHEATHED_WALK_SPEED, 0.2f);
    }

    /**
     * The blend space on the ground, and — when the set has both halves of a jump — going up and
     * coming down.
     *
     * <p><b>Two air states, and no landing state at all</b>, because that is what the clips are: the
     * set's pair is "up" and "down" ({@link SwordSet#HF_MAN}), a rise and a descent. Neither of them
     * is a recovery, so the moment the feet touch, the ground blend space takes over.
     *
     * <p>⚠️⚠️ <b>It used to play the descent <i>after</i> touchdown</b> — the "down" clip was wired
     * into a state called {@code ArmedLand} that the machine entered on {@code Grounded} and held for
     * 70% of the clip. So the body stood on the floor for the better part of a second still falling
     * through the air, and could not walk out of it: exactly the "it landed and the jump is still
     * playing" this is here to stop. A landing recovery is a real thing to have, but it needs a clip
     * that <i>is</i> one; inventing it out of the descent is worse than not having one.
     *
     * <p>⚠️ <b>Order is priority</b> (the first rule whose condition holds wins), and each state has
     * its "I am back on the ground" rule <b>first</b>: a one-block hop that touches down during the
     * rise must not have to finish rising, and a descent must not wait for anything at all.
     */
    private static void buildArmedMachine(
            AnimStateMachineGraphModel sm, Clips clips, String armedSpaceRef, boolean jumpStates) {
        NodeModel ground = CharacterExample.blendSpaceState(sm, ARMED_GROUND, armedSpaceRef, false, -120, 0);
        wire(sm, require(sm, EntryEditorNode.class), "out", ground, "in");
        if (!jumpStates) {
            return;
        }
        NodeModel rising = CharacterExample.clipState(
                sm, ARMED_IN_AIR, clips.get(clips.set.jumpUp(), ARMED_IN_AIR), false, 240, -200);
        NodeModel falling = CharacterExample.clipState(
                sm, ARMED_FALL, clips.get(clips.set.jumpDown(), ARMED_FALL), false, 240, 200);

        CharacterExample.boolRule(sm, ground, rising, GROUNDED, false, 0.15f);

        // ⚠️ Back on the ground FIRST: a one-block hop touches down before the rise is over, and this
        // rule has to beat every reason to stay in the air.
        CharacterExample.boolRule(sm, rising, ground, GROUNDED, true, 0.12f);
        // ⚠️⚠️ The <b>vertical speed</b>, not {@code Falling}: our {@code Falling} is Unreal's
        // {@code MOVE_Falling} — the whole airborne mode, true on the way up as well — so a rule on it
        // would hand over to the descent on the frame the jump started. A little below zero rather
        // than at it, so the apex does not flicker between the two.
        floatRule(sm, rising, falling, VERTICAL_SPEED, false, -0.05f, 0.15f);
        // and if the rise runs out while the body is still going up, hand over anyway rather than
        // holding the last frame of a take-off for the rest of the flight
        CharacterExample.exitTimeRule(sm, rising, falling, 0.9f, 0.15f);

        // ⚠️ 0.12 s, not the 0.15 everything else uses: this is the one blend the player is looking
        // straight at when they ask why the character is still in the air.
        CharacterExample.boolRule(sm, falling, ground, GROUNDED, true, 0.12f);
    }

    /** {@code from → to} when {@code variable} is above (or below) {@code threshold}. */
    static void floatRule(
            AnimStateMachineGraphModel sm,
            NodeModel from,
            NodeModel to,
            String variable,
            boolean above,
            float threshold,
            float duration) {
        CustomGraphModelImpl rule = CharacterExample.ruleFor(sm, from, to);
        NodeModel result = require(rule, RuleResultEditorNode.class);
        NodeModel value = addNode(rule, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, 0));
        setOption(value, "var", variable);
        NodeModel compare =
                addNode(rule, above ? ExprEditorNodes.Gt.class : ExprEditorNodes.Lt.class, new Vector2f(-360, 0));
        wire(rule, value, "out", compare, "a");
        setInputConstant(compare, "b", threshold);
        wire(rule, compare, "out", result, "in");
        setOption(result, "duration", duration);
    }

    // ---- the prefab ----

    /**
     * {@link CharacterExample}'s prefab — the imported model with the four components that make it
     * playable — with one more step: the body mesh's material slot gets the skin material, so the
     * placeholder texture the file carries is never drawn.
     */
    private static ESObject buildPrefab(
            String name,
            SourceModel source,
            String blueprintRef,
            boolean orientToMovement,
            SwordInputExample.Built input,
            String bodyMesh,
            String skinRef,
            String upperBodyRoot,
            String bladeJoint) {
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), source);
        if (root == null) {
            throw new IllegalStateException("the importer produced nothing for " + source.fileName());
        }
        root.setParent(null, false);
        dress(root, source, bodyMesh, skinRef);

        AnimationComponent imported = root.getComponent(AnimationComponent.class);
        AnimationBlueprintComponent graph = new AnimationBlueprintComponent();
        if (imported != null) {
            // the example's own copy of the rig, carrying the per-bone table its heavy names
            graph.setSkeletonRef(writeRig(name, imported.skeletonRef(), upperBodyRoot));
            graph.copyRigFrom(imported);
            root.removeComponent(imported);
        }
        graph.setBlueprintRef(blueprintRef);
        // ⚠️⚠️ Without this the blade cannot hit anything, and nothing on screen says why: the attack
        // volume hangs on a joint, a joint has no place to be until something poses it, and a server
        // poses nothing by default (doc 24 §4.6). This is the setting that gives the server the
        // montage's own pose while a montage plays — Unreal's
        // OnlyTickMontagesAndRefreshBonesWhenPlayingMontages, and the one an author would never guess.
        graph.setServerPoseEvaluation(
                com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        root.addComponent(graph);

        CharacterMovementComponent mover = new CharacterMovementComponent();
        // ⭐⭐⭐ The turn generator slot, filled — Unreal's UWalkingMode::TurnGenerator, and this is
        // the example that shows what it is for. A body that faces where it is going turns a lot,
        // and the default rule turns it at a flat rate and stops dead on arrival; an exact damped
        // spring covers a fixed share of what is left every second, so the turn starts quickly and
        // eases in. On a character whose whole feel is its weight, that difference is the feature.
        //
        // ⚠️ Authored here rather than left empty. A slot no example fills is a slot an author does
        // not know exists, and the Inspector row that picks one (TurnGeneratorRows) has nothing to
        // show them what a filled one looks like.
        com.lowdragmc.entitystudio.core.movement.turn.ExactDampedTurnGenerator easing =
                new com.lowdragmc.entitystudio.core.movement.turn.ExactDampedTurnGenerator();
        easing.halfLifeSeconds = 0.12f;
        var walking = mover.findMode(
                com.lowdragmc.entitystudio.core.movement.MovementModes.WALKING,
                com.lowdragmc.entitystudio.core.movement.modes.WalkingMode.class);
        if (walking != null) {
            walking.setTurnGenerator(easing);
        }
        root.addComponent(mover);
        PlayerInputComponent playerInput = new PlayerInputComponent();
        playerInput.setOrientRotationToMovement(orientToMovement);
        root.addComponent(playerInput);
        // Unreal's AController: what a Look action turns, and what a cutscene locks.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
        // The gameplay funnel: what the tag windows on the montages hold, and what the script's
        // Has Tag reads. Without it every window opens on nothing and the script is never blocked.
        root.addComponent(new AbilitySystemComponent());
        // Where the light chain's lunges are aimed: the script sets the target here before it plays
        // the chain, and the montage's Motion Warping windows bend each stage's travel onto it.
        root.addComponent(new MotionWarpingComponent());
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(input.scriptRef());
        root.addComponent(script);
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(input.contextRef());
        root.addComponent(controls);
        // ⚠️ A second one, which is what the component allows several of for: the combat keys are only
        // live behind the shoulder and take vanilla's mouse with them while they are — see
        // SwordInputExample.combat. One context could not say that about half its bindings.
        InputContextComponent combat = new InputContextComponent();
        combat.setContextRef(input.combatContextRef());
        root.addComponent(combat);
        addBladeVolume(root, upperBodyRoot, bladeJoint);
        return root;
    }

    /**
     * The body mesh's material slot gets the skin material, so the placeholder texture the file carries
     * is never drawn — and the blade keeps its own.
     */
    static void dress(ESObject root, SourceModel source, String bodyMesh, String skinRef) {
        boolean dressed = false;
        for (SkinnedMeshRendererComponent renderer :
                root.getComponentsInChildren(SkinnedMeshRendererComponent.class, new ArrayList<>())) {
            if (renderer.owner() != null && bodyMesh.equals(renderer.owner().name())) {
                String[] materials = renderer.materials();
                if (materials.length == 0) {
                    materials = new String[] {""};
                }
                materials[0] = skinRef;
                renderer.setMaterials(materials);
                dressed = true;
            }
        }
        if (!dressed) {
            throw new IllegalStateException(
                    "no mesh called '" + bodyMesh + "' under " + source.fileName() + " to put the skin on");
        }
    }

    /** How far the blade's volume reaches from the joint it hangs on, in blocks — see {@link #addBladeVolume}. */
    static final float BLADE_REACH = 0.9f;

    /**
     * <b>The blade's attack volume</b> (doc 32 §3.8): an {@code es:attack} sphere on the weapon
     * joint. This is what the Damage Window sweeps, and the only thing on the prefab that makes the
     * character able to hurt anything.
     *
     * <p>⚠️ <b>A sphere, not a capsule down the blade, and that is a stated compromise.</b> A capsule
     * has an axis, and which of {@code Tool_R}'s local axes this export's katana runs along is a fact
     * about the model that nothing here has measured — a wrong guess is a hit box at right angles to
     * the sword, which looks like the whole system is broken. A sphere cannot be wrong about it. The
     * cost is that it reaches as far behind the hand as in front, so it is sized to the blade's
     * <i>reach</i> ({@value #BLADE_REACH} of a block) rather than to the blade. Open the prefab, look
     * at the gizmo, and give it a capsule and an offset — that is an Inspector edit, not a code one.
     *
     * <p>The volume is on the joint object itself, so the pose carries it: while a montage plays the
     * server evaluates that pose ({@link #buildPrefab}) and the volume is where the animation put it.
     */
    static void addBladeVolume(ESObject root, String upperBodyRoot, String bladeJoint) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        ESObject joint = byName.get(bladeJoint);
        if (joint == null) {
            throw new IllegalStateException("no joint called '" + bladeJoint + "' to hang the blade's "
                    + "attack volume on; the rig under '" + upperBodyRoot + "' has " + byName.keySet());
        }
        // an attack volume: dark until one of the sword's attack windows borrows it (doc 41 §7.1)
        joint.addComponent(ColliderComponent.attackVolume(EsShape.sphere(BLADE_REACH)));
    }

    /**
     * <b>The rig this character runs on</b>: the imported skeleton, plus
     * {@value #UPPER_BODY_PROFILE} — written as {@code <name>Rig} so a re-export of the model cannot
     * take the table with it (see {@link #UPPER_BODY_PROFILE}).
     *
     * <p>Identical joints and bind pose, so nothing about the skinning or the binding changes: a
     * per-bone table is the only thing added, and a montage's blend is the only thing that reads it.
     *
     * @return the copy's reference, or the import's own when there is nothing to copy — a character
     *         without the table still plays, it just blends every bone alike
     */
    static String writeRig(String name, String importedRef, String upperBodyRoot) {
        Skeleton imported = AssetLookup.findByRef(SkeletonResource.INSTANCE, importedRef);
        if (imported == null) {
            EntityStudio.LOGGER.warn(
                    "[es] {} could not read its imported rig ({}), so it carries no {} table",
                    name,
                    importedRef,
                    UPPER_BODY_PROFILE);
            return importedRef;
        }
        Map<String, BlendProfile> profiles = new LinkedHashMap<>(imported.profiles());
        profiles.put(
                UPPER_BODY_PROFILE,
                new BlendProfile(
                        UPPER_BODY_PROFILE,
                        BlendProfileMode.TIME_FACTOR,
                        // the root and everything under it: the whole upper body and both weapon joints
                        List.of(new BlendProfile.Entry(upperBodyRoot, UPPER_BODY_BLEND_FACTOR, true))));
        return writeAsset(SkeletonResource.INSTANCE, name + "Rig", imported.withProfiles(profiles));
    }
}
