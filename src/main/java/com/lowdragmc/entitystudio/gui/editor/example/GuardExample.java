package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.notify.CollisionWindowNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import com.lowdragmc.entitystudio.runtime.script.EsAnimVariableNodes;
import com.lowdragmc.entitystudio.runtime.script.EsCombatNodes;
import com.lowdragmc.entitystudio.runtime.script.EsMontageNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

import java.util.List;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>A guard that parries</b> — the other half of doc 41 C3's gate: an hf_man NPC standing in guard
 * with a shield raised, which answers a blow its shield stops by countering.
 *
 * <pre>
 * Montage  &lt;name&gt;Guard     防御IDLE, looped, a Collision Window lighting the Shield over all of it
 *          &lt;name&gt;Counter   防反, an Attack Window over its thrust
 * Script   Begin Play ─► (server) Armed = true ─► Play Montage(Guard)
 *          On Take Hit ─► Blocked? ─► (server) Play Montage(Counter) ─► blend out ─► Play Montage(Guard)
 * Prefab   the sword example's body and blueprint + a Shield in front of the chest (dark until the
 *          guard's window lights it) + the blade + an ability system to land the counter's effect
 * </pre>
 *
 * <p>⭐ Everything about the parry is declared on the two montages: the shield is up for exactly as long
 * as the guard is playing, and it goes down the moment the counter takes over, without the script
 * saying so — the Collision Window gives its borrow back however the guard montage ends.
 *
 * <p>⚠️ The shield is on the <b>body</b>, not on a bone: it has to be where the guard is facing whether
 * or not the server poses anything, and a guard's arms are not a shield's shape. The blade is on
 * {@code Tool_R}, as the sword character's is, which is why the server poses montages here too.
 */
public final class GuardExample {

    private GuardExample() {
    }

    /** The asset suffix and section of the guard stance. */
    public static final String GUARD = "Guard";
    /** The asset suffix and section of the counter. */
    public static final String COUNTER = "Counter";
    /** The object the shield volume is on, and what the guard's Collision Window names. */
    public static final String SHIELD = "Shield";
    public static final String GUARD_CLIP = "防御IDLE";
    public static final String COUNTER_CLIP = "防反";
    /**
     * How many times the stance clip plays inside the guard's one section: a minute of guard before the
     * section's own link starts it again.
     *
     * <p>⚠️⚠️ <b>Looped inside the section rather than by the section alone</b>, and it is not tidiness.
     * A section that links to itself <i>places</i> the playhead back at its start, and a window whose
     * edges sit on a section's edges is crossed by nothing on the way round — so a guard that looped
     * its 1.3 s section would drop its shield for a tick every 1.3 s, and a blow landing on that tick
     * would go straight through. Once a minute, for {@link #GUARD_EDGE} either side, is the price.
     */
    static final int GUARD_LOOPS = 45;
    /** How far inside the guard section its Collision Window starts and stops — off the section's edges. */
    static final float GUARD_EDGE = 0.05f;
    /**
     * The counter's thrust, in clip seconds: {@code Tool_R} measured off the file drives forward from
     * 0.90 to 1.20 s to 1.8 blocks in front of the body (0.05–0.25 s before it is the sweep that turns
     * the blow aside, and hits nothing).
     */
    static final float THRUST_FROM = 0.85f;
    static final float THRUST_TO = 1.25f;
    /** What the counter is worth. */
    public static final float COUNTER_DAMAGE = 4f;
    /** Where the shield stands on the body, and its half size: a board in front of the chest. */
    static final float SHIELD_FORWARD = 0.45f;
    static final float SHIELD_HEIGHT = 1.1f;

    /** What {@link #install} produced. */
    public record Installed(ResourceLocation prefabRef, String guardMontageRef, String counterMontageRef,
                            String scriptRef, String damageEffectRef) {
    }

    /**
     * Builds the guard on {@code sourceName} — the hf_man model — using the sword character's blueprint.
     *
     * @param sword what {@link SwordCharacterExample#install} produced on the same model: its locomotion
     *              blueprint drives the body underneath the two montages, so its Armed set is what the
     *              guard stands in between them
     */
    public static Installed install(String sourceName, SwordSet set, String name,
                                    SwordCharacterExample.Installed sword) {
        SourceModel source = CharacterExample.findSource(sourceName);
        SwordCharacterExample.Clips clips = new SwordCharacterExample.Clips(source.uuid(), set);

        String damageRef = writeAsset(EffectResource.INSTANCE, name + "CounterDamage",
                SwordCharacterExample.swingDamage());
        String guardRef = writeGuardMontage(name, clips.require(GUARD_CLIP, GUARD));
        String counterRef = writeCounterMontage(name, clips.require(COUNTER_CLIP, COUNTER), damageRef);
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "Script", script(guardRef, counterRef));

        ESObject root = buildPrefab(name, source, set, sword, scriptRef);
        ResourceLocation prefabRef = CharacterExample.writePrefab(name, root);
        return new Installed(prefabRef, guardRef, counterRef, scriptRef, damageRef);
    }

    private static float durationOf(String clipRef) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, clipRef);
        return clip == null || clip.duration() <= 0f ? 1f : clip.duration();
    }

    // ---- the two montages ----

    private static String writeGuardMontage(String name, String clipRef) {
        float cycle = durationOf(clipRef);
        float length = cycle * GUARD_LOOPS;
        CollisionWindowNotify shield = new CollisionWindowNotify(SHIELD);
        Montage montage = new Montage(name + GUARD, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment(clipRef, 0f, 0f, cycle, 1f, GUARD_LOOPS)))),
                // the section's own link: when the minute is up the guard goes on rather than dropping
                List.of(new MontageSection(GUARD, 0f, GUARD)),
                new MontageBlend(0.2f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.2f, AlphaBlendOption.LINEAR, ""),
                -1f, true, "", 0,
                new NotifyEvent[]{NotifyEvent.state(1, GUARD_EDGE, length - 2f * GUARD_EDGE, 0, shield)});
        return writeAsset(MontageResource.INSTANCE, name + GUARD, montage);
    }

    private static String writeCounterMontage(String name, String clipRef, String damageRef) {
        float duration = durationOf(clipRef);
        AttackNotify thrust = new AttackNotify(COUNTER);
        // the prefab's attack volumes — the blade on Tool_R — and the same formula every blow uses
        thrust.setSourceChannel(CollisionChannels.ATTACK_ID);
        thrust.actions().effect(damageRef).setByCaller(CharacterExample.DAMAGE_TAG, COUNTER_DAMAGE);
        Montage montage = new Montage(name + COUNTER, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment(clipRef, 0f, duration)))),
                List.of(new MontageSection(COUNTER, 0f)),
                // ⚠️ fast in: the counter IS the answer to the blow, and a guard that eases into it
                // reads as one that did not see it coming
                new MontageBlend(0.05f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.CUBIC, ""),
                -1f, true, "", 0,
                new NotifyEvent[]{NotifyEvent.state(1, THRUST_FROM, THRUST_TO - THRUST_FROM, 0, thrust)});
        return writeAsset(MontageResource.INSTANCE, name + COUNTER, montage);
    }

    // ---- the script ----

    /**
     * <pre>
     * Begin Play ─► Switch Has Authority ─► Set Anim Variable(Armed = true) ─► Play Montage(Guard)
     * On Take Hit ─► Branch(Blocked) ─► Switch Has Authority ─► Play Montage(Counter)
     *                                                            └ On Blend Out ─► Play Montage(Guard)
     * </pre>
     *
     * <p>⚠️ <b>Every play is the server's.</b> A guard is nobody's to predict: the server plays it and
     * the montage reaches every copy by replication, the shield's window with it — so each copy lights
     * its own shield for the same stretch and the parry is the same fact everywhere.
     */
    private static CompoundTag script(String guardRef, String counterRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(260, 0));
        wire(model, begin, "next", server, "trigger");
        // the blade in hand between the two montages, rather than at the waist: the sword character's
        // blueprint stands in its sheathed set until told otherwise
        NodeModel armed = addNode(model, EsAnimVariableNodes.SetAnimVariable.class, new Vector2f(520, 0));
        setInputConstant(armed, EsAnimVariableNodes.VAR_PIN, SwordCharacterExample.ARMED);
        setOption(armed, EsAnimVariableNodes.TYPE_OPTION, EsAnimVariableNodes.VarKind.BOOL);
        setInputConstant(armed, "value", true);
        wire(model, server, "authority", armed, "trigger");
        NodeModel stand = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, guardRef, 800, 0);
        wire(model, armed, "next", stand, "trigger");

        NodeModel struck = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addEvent(model,
                com.lowdragmc.entitystudio.runtime.collision.Body.ON_TAKE_HIT, new Vector2f(0, 400));
        NodeModel blocked = addNode(model, BranchNode.class, new Vector2f(260, 400));
        wire(model, struck, "next", blocked, "in");
        wire(model, struck, "blocked", blocked, "cond");
        NodeModel side = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(520, 400));
        wire(model, blocked, "trueExec", side, "trigger");
        NodeModel counter = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, counterRef,
                800, 400);
        wire(model, side, "authority", counter, "trigger");
        // and back on guard as the counter lets go of the body — which lights the shield again
        NodeModel again = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, guardRef,
                1100, 400);
        wire(model, counter, "onBlendOut", again, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the prefab ----

    private static ESObject buildPrefab(String name, SourceModel source, SwordSet set,
                                        SwordCharacterExample.Installed sword, String scriptRef) {
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), source);
        if (root == null) {
            throw new IllegalStateException("the importer produced nothing for " + source.fileName());
        }
        root.setParent(null, false);
        SwordCharacterExample.dress(root, source, set.bodyMesh(), sword.skinMaterialRef());

        AnimationComponent imported = root.getComponent(AnimationComponent.class);
        AnimationBlueprintComponent graph = new AnimationBlueprintComponent();
        if (imported != null) {
            graph.setSkeletonRef(SwordCharacterExample.writeRig(name, imported.skeletonRef(), set.upperBodyRoot()));
            graph.copyRigFrom(imported);
            root.removeComponent(imported);
        }
        graph.setBlueprintRef(sword.blueprintRef());
        // the blade is on a joint, and a joint has no place to be on a server until something poses it
        graph.setServerPoseEvaluation(ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        root.addComponent(graph);

        root.addComponent(new AbilitySystemComponent());
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
        SwordCharacterExample.addBladeVolume(root, set.upperBodyRoot(), set.bladeJoint());
        root.addChild(shield());
        return root;
    }

    /**
     * <b>The shield</b>: a board in front of the chest on the {@code Shield} preset — it blocks
     * {@code es:attack}, so a blade swept into it stops there and the hit says Blocked — switched off, so
     * it is only there while the guard's Collision Window has it borrowed.
     *
     * <p>⚠️ Switched off in the asset makes it Custom rather than Shield, as it would in Unreal (a
     * preset with its collision changed is a custom one); the rest of the preset's table is untouched.
     */
    private static ESObject shield() {
        ESObject carrier = new ESObject(SHIELD);
        // −Z is forward on this model (SwordSet.HF_MAN), so the board stands at −Z
        carrier.transform().localPosition().set(0f, SHIELD_HEIGHT, -SHIELD_FORWARD);
        ColliderComponent board = ColliderComponent.shield(EsShape.box(0.55f, 0.7f, 0.15f));
        board.setCollisionEnabled(false);
        carrier.addComponent(board);
        return carrier;
    }
}
