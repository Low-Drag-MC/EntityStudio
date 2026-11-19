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
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.sequence.PlaySequenceTask;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceDemo;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayback;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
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
 * Sequence  &lt;name&gt;         {@link SequenceDemo}'s finisher, with no animation on either slot
 * Script    &lt;name&gt;Script   On Any Damage ─► Branch(somebody did it) ─► Branch(Is Held By Sequence) ─false─►
 *                          Create Sequence Playback(the sequence)
 *                            ─► Lay Out Sequence Between("attacker", who did it, "victim", this body)
 *                            ─► Add Sequence Viewer(who did it) ─► Play Sequence
 * Prefab    &lt;name&gt;         two blocks drawn as a body and a head, and the script
 * </pre>
 *
 * <p>No imported model, so it builds in an empty project (the sequence plays no animation anyway). The head is a
 * carved pumpkin so its face shows the sequence turning the victim towards the attacker.
 *
 * <p>Spawned as a living entity, not worn and not as a plain studio entity: the script waits to be damaged, and only a
 * living body is.
 *
 * <p>What the sequence says at the blow ({@link SequenceDemo#KILL}) is heard by nobody here. The dummy outlives its
 * finisher and can be hit again; each hit still takes health as usual.
 */
public final class SequenceExample {

    /** Body height under the head, and head size; a living studio entity is 0.8 by 1.9. */
    static final float BODY_HEIGHT = 1.2f;

    static final float HEAD_SIZE = 0.6f;

    private SequenceExample() {}

    public record Installed(ResourceLocation prefabRef, String sequenceRef, String scriptRef) {}

    /**
     * Writes the sequence, the script and the prefab.
     *
     * @param name the prefab's name; the sequence takes it too, and the script is named after it
     */
    public static Installed install(String name) {
        // The dummy stands in for both roles in the editor's preview, which shows nobody for a role with no prefab.
        // Its id is worked out before it is written: the prefab needs the script, and the script the sequence.
        String path = PrefabLoader.nameFrom(name);
        String standIn = path == null ? "" : PrefabLoader.defaultId(path).toString();
        String sequenceRef = writeAsset(SequenceResource.INSTANCE, name, SequenceDemo.build("", "", standIn, standIn));
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "Script", script(sequenceRef));
        ResourceLocation prefabRef = writePrefab(name, body(name, scriptRef));
        return new Installed(prefabRef, sequenceRef, scriptRef);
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
