package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writePrefab;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.sequence.PlaySequenceTask;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceDemo;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayback;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.entitystudio.runtime.sequence.track.LifetimeTrack;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector2f;

/**
 * A finisher played from a script (doc 69 §17): the worked example for the sequence nodes. A dummy that, hurt by
 * somebody, plays a sequence on the two of them: the attacker in the attacker's slot, itself in the victim's, and the
 * attacker looking through the sequence's camera when it is a player.
 *
 * <pre>
 * Sequence  &lt;name&gt;           {@link SequenceDemo}'s finisher, with no animation on either slot, and a blade it spawns,
 *                            an event with data and a director ({@link #sequence})
 * Prefab    &lt;name&gt;Blade      the blade, with a light at its tip
 * Script    &lt;name&gt;Director   the sequence's director ({@link #director})
 * Script    &lt;name&gt;Script     On Any Damage ─► Branch(somebody did it) ─► Branch(Is Held By Sequence) ─false─►
 *                            Create Sequence Playback(the sequence)
 *                              ─► Lay Out Sequence Between("attacker", who did it, "victim", this body)
 *                              ─► Add Sequence Viewer(who did it) ─► Play Sequence
 * Prefab    &lt;name&gt;           two blocks drawn as a body and a head, and the script
 * Sequence  {@link #LURCH}  a camera move built in Java and registered, which the director plays at the blow
 * </pre>
 *
 * <p>No imported model, so it builds in an empty project (the sequence plays no animation anyway). The head is a
 * carved pumpkin so its face shows the sequence turning the victim towards the attacker.
 *
 * <p>Spawned as a living entity, not worn and not as a plain studio entity: the script waits to be damaged, and only a
 * living body is.
 *
 * <p>What the victim's track says at the blow ({@link SequenceDemo#KILL}) is heard by nobody here; the director's
 * {@code hit} does the damage. The dummy outlives its finisher and can be hit again; each hit still takes health as
 * usual, and so does each finisher's blow.
 */
public final class SequenceExample {

    /** Body height under the head, and head size; a living studio entity is 0.8 by 1.9. */
    static final float BODY_HEIGHT = 1.2f;

    static final float HEAD_SIZE = 0.6f;

    private SequenceExample() {}

    public record Installed(ResourceLocation prefabRef, String sequenceRef, String scriptRef, String directorRef) {}

    /** The object the sequence spawns: a blade in the attacker's hand for the blow. */
    public static final String BLADE = "blade";

    /** What the sequence says at the blow, to its director, with the damage it does. */
    public static final String HIT = "hit";

    public static final float HIT_DAMAGE = 4f;

    /** The blade is there from a little before the lunge until a little after the blow. */
    public static final float BLADE_FROM = 0.8f;

    public static final float BLADE_FOR = 1.6f;

    /** A camera move written in Java and registered under this name: the director plays it at the blow. */
    public static final String LURCH = "es:example_camera_lurch";

    /**
     * Writes the sequence, its blade's prefab, its director, the dummy's script and the dummy; registers the camera
     * move the director plays.
     *
     * @param name the prefab's name; the sequence takes it too, and the rest are named after it
     */
    public static Installed install(String name) {
        // a sequence built in Java, in the library's "registered" folder: what a script picks it from
        if (!Sequences.defined().containsKey(LURCH)) {
            Sequences.define(LURCH, SequenceDemo.clip());
        }
        // The dummy stands in for both roles in the editor's preview, which shows nobody for a role with no prefab.
        // Its id is worked out before it is written: the prefab needs the script, and the script the sequence.
        String path = PrefabLoader.nameFrom(name);
        String standIn = path == null ? "" : PrefabLoader.defaultId(path).toString();
        ResourceLocation bladeRef = writePrefab(name + "Blade", blade(name + "Blade"));
        String directorRef = writeAsset(ScriptResource.INSTANCE, name + "Director", director());
        String sequenceRef = writeAsset(SequenceResource.INSTANCE, name, sequence(standIn, bladeRef, directorRef));
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "Script", script(sequenceRef));
        ResourceLocation prefabRef = writePrefab(name, body(name, scriptRef));
        return new Installed(prefabRef, sequenceRef, scriptRef, directorRef);
    }

    /**
     * {@link SequenceDemo}'s finisher, and what it does besides:
     *
     * <ul>
     *   <li>a <b>spawned prefab</b>, the blade: made as it comes into the attacker's hand and taken away after the blow
     *       (its <b>Lifetime</b>), carried there by an <b>Attach</b> to the attacker, swung by its own keys, which are
     *       measured from the attacker's hand-high place while it is attached;
     *   <li>a <b>component of it keyed</b>: the light at the blade's tip, by where it is on the blade ({@code Tip}),
     *       flaring at the blow;
     *   <li>an <b>event with data</b> at the blow, {@code hit} carrying {@code damage}, which its <b>director</b> hears
     *       as its custom event of that name: the damage fills the parameter of that name, and the parameters named as
     *       the sequence's two roles take their bodies.
     * </ul>
     */
    public static Sequence sequence(String standIn, ResourceLocation bladeRef, String directorRef) {
        CompoundTag hit = new CompoundTag();
        hit.putFloat("damage", HIT_DAMAGE);
        return SequenceDemo.builder("", "", standIn, standIn)
                .spawn(BLADE, bladeRef.toString(), blade -> blade.lifetime(
                                new LifetimeTrack.Section(BLADE_FROM, BLADE_FOR))
                        .attach(AttachTrack.Section.of(BLADE_FROM, BLADE_FOR, SequenceDemo.ATTACKER))
                        // right of the attacker, at the hand; raised behind as it lunges, brought down at the blow
                        .transform(keys -> keys.at(BLADE_FROM, 0.45f, 1.0f, 0.3f)
                                .facing(BLADE_FROM, 0f, -30f)
                                .facing(1.2f, 0f, -80f)
                                .facing(SequenceDemo.KILL_TIME, 0f, 60f)
                                .facing(BLADE_FROM + BLADE_FOR, 0f, 40f)
                                .smooth())
                        .property(new ComponentPath(TIP, LightComponent.TYPE, 0), "intensity", keys -> keys.key(
                                        BLADE_FROM, 0f)
                                .key(1.3f, 0f)
                                .key(SequenceDemo.KILL_TIME, 14f)
                                .key(2.1f, 0f)))
                .event(SequenceDemo.KILL_TIME, HIT, hit)
                .director(directorRef)
                .build();
    }

    private static final String TIP = "Tip";

    /** A blade drawn in blocks, standing up from its hilt: a steel blade, a dark hilt, a light at its tip (off). */
    public static ESObject blade(String name) {
        ESObject root = new ESObject(name);
        root.addChild(PhysicsAssetExample.block("Hilt", Blocks.DARK_OAK_PLANKS, 0f, 0.1f, 0f, 0.1f, 0.25f, 0.1f));
        root.addChild(PhysicsAssetExample.block("Guard", Blocks.GOLD_BLOCK, 0f, 0.25f, 0f, 0.3f, 0.06f, 0.1f));
        root.addChild(PhysicsAssetExample.block("Edge", Blocks.IRON_BLOCK, 0f, 0.7f, 0f, 0.1f, 0.85f, 0.04f));
        ESObject tip = new ESObject(TIP);
        tip.transform().localPosition(0f, 1.15f, 0f);
        LightComponent light = new LightComponent();
        light.intensity = 0f;
        light.range = 5f;
        light.color = 0xFF9FD4FF;
        tip.addComponent(light);
        root.addChild(tip);
        return root;
    }

    /**
     * The sequence's director: one of it runs on the server for each playing.
     *
     * <pre>
     * hit(damage, attacker, victim)  ─► Apply Damage(victim, damage, from attacker)
     *                                ─► Create Sequence Playback(the camera move registered in Java)
     *                                ─► Set Sequence Origin(attacker) ─► Add Sequence Viewer(attacker) ─► Play Sequence
     * </pre>
     *
     * <p>Its {@code hit} is the sequence's event of that name: {@code damage} is the event's data entry of that name,
     * {@code attacker} and {@code victim} are bodies, and so take the bodies of the sequence's objects of those names.
     */
    public static CompoundTag director() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel hit = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(hit, "name", HIT);
        GraphAuthoring.setOption(
                hit,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param("damage", TypeHandles.FLOAT),
                        new EventParams.Param(SequenceDemo.ATTACKER, KGTypeHandles.ENTITY),
                        new EventParams.Param(SequenceDemo.VICTIM, KGTypeHandles.ENTITY))));

        NodeModel damage = addFunction(model, CombatLibrary.class, "applyDamage", new Vector2f(400, 0));
        wire(model, hit, "next", damage, "trigger");
        wire(model, hit, EventParams.portId(2), damage, "damagedActor");
        wire(model, hit, EventParams.portId(0), damage, "baseDamage");
        wire(model, hit, EventParams.portId(1), damage, "eventInstigator");

        NodeModel create = addFunction(model, Sequences.class, "createSequencePlayback", new Vector2f(800, 0));
        // as the library's picker spells a sequence registered in Java
        setInputConstant(create, "sequence", Sequences.pickerRef(LURCH));
        wire(model, damage, "next", create, "trigger");
        NodeModel origin = addFunction(model, SequencePlayback.class, "setSequenceOrigin", new Vector2f(1100, 0));
        wire(model, create, "next", origin, "trigger");
        wire(model, create, MemberNodes.RESULT, origin, ScriptTargets.PORT);
        wire(model, hit, EventParams.portId(1), origin, "entity");
        NodeModel viewer = addFunction(model, SequencePlayback.class, "addSequenceViewer", new Vector2f(1400, 0));
        wire(model, origin, "next", viewer, "trigger");
        wire(model, origin, MemberNodes.RESULT, viewer, ScriptTargets.PORT);
        wire(model, hit, EventParams.portId(1), viewer, "player");
        NodeModel play = addFunction(model, PlaySequenceTask.class, "playSequence", new Vector2f(1700, 0));
        wire(model, viewer, "next", play, "trigger");
        wire(model, viewer, MemberNodes.RESULT, play, "playback");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * The script from the class comment; {@code sequenceRef} must have {@link SequenceDemo#ATTACKER} and
     * {@link SequenceDemo#VICTIM} slots.
     *
     * <p>Two checks come first. Somebody did it: world damage (a fall, a cactus) has no attacker, and Lay Out Sequence
     * Between given none fills no slot, so the sequence would play on nobody from the level's origin. No sequence holds
     * this body yet: it is not protected while one plays, so a second hit would start a second finisher over the first.
     *
     * <p>Every node runs on the server, where damage and playbacks are.
     */
    public static CompoundTag script(String sequenceRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel damaged = GraphAuthoring.addEvent(model, Body.ON_ANY_DAMAGE, new Vector2f(0, 0));
        NodeModel somebody = addNode(model, NotNullNode.class, new Vector2f(0, 300));
        wire(model, damaged, "attacker", somebody, "in");
        NodeModel bySomebody = addNode(model, BranchNode.class, new Vector2f(300, 0));
        wire(model, damaged, "next", bySomebody, "in");
        wire(model, somebody, "out", bySomebody, "cond");
        // its entity pin left unwired: the script's own body
        NodeModel held = addFunction(model, Sequences.class, "isHeldBySequence", new Vector2f(300, 300));
        NodeModel ifHeld = addNode(model, BranchNode.class, new Vector2f(600, 0));
        wire(model, bySomebody, "trueExec", ifHeld, "in");
        wire(model, held, MemberNodes.RESULT, ifHeld, "cond");

        NodeModel create = addFunction(model, Sequences.class, "createSequencePlayback", new Vector2f(900, 0));
        setInputConstant(create, "sequence", sequenceRef);
        wire(model, ifHeld, "falseExec", create, "trigger");

        NodeModel self = addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(900, 300));
        NodeModel between = addFunction(model, SequencePlayback.class, "layOutSequenceBetween", new Vector2f(1200, 0));
        setInputConstant(between, "attackerRole", SequenceDemo.ATTACKER);
        setInputConstant(between, "victimRole", SequenceDemo.VICTIM);
        wire(model, create, "next", between, "trigger");
        wire(model, create, MemberNodes.RESULT, between, ScriptTargets.PORT);
        wire(model, damaged, "attacker", between, "attacker");
        wire(model, self, MemberNodes.RESULT, between, "victim");

        // the node ignores anything but a player: a mob that hurt it gets the finisher with no shots
        NodeModel viewer = addFunction(model, SequencePlayback.class, "addSequenceViewer", new Vector2f(1500, 0));
        wire(model, between, "next", viewer, "trigger");
        wire(model, between, MemberNodes.RESULT, viewer, ScriptTargets.PORT);
        wire(model, damaged, "attacker", viewer, "player");

        NodeModel play = addFunction(model, PlaySequenceTask.class, "playSequence", new Vector2f(1800, 0));
        wire(model, viewer, "next", play, "trigger");
        wire(model, viewer, MemberNodes.RESULT, play, "playback");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The dummy's tree, not yet written: {@link #look} plus a script running {@code scriptRef}. */
    public static ESObject body(String name, String scriptRef) {
        ESObject root = look(name);
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
        return root;
    }

    /**
     * The dummy's looks only, a hay bale body and a carved pumpkin head standing on the entity's feet: enough to stand
     * in for a role wherever one has to be seen.
     */
    public static ESObject look(String name) {
        ESObject root = new ESObject(name);
        root.addChild(PhysicsAssetExample.block(
                "Body", Blocks.HAY_BLOCK, 0f, BODY_HEIGHT / 2, 0f, HEAD_SIZE, BODY_HEIGHT, HEAD_SIZE * 2 / 3));
        // a carved pumpkin's face is to the north, a prefab's −Z, which is the way its body faces
        root.addChild(PhysicsAssetExample.block(
                "Head", Blocks.CARVED_PUMPKIN, 0f, BODY_HEIGHT + HEAD_SIZE / 2, 0f, HEAD_SIZE, HEAD_SIZE, HEAD_SIZE));
        return root;
    }
}
