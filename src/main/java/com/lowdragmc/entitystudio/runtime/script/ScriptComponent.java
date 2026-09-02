package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.ScriptInputHost;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A script on a prefab — Unreal's Actor Blueprint, as a component.</b> Runs on both sides.
 *
 * <p>It holds one script asset and enters it from whichever of the script's entry nodes the moment
 * calls for (doc 24 §5.3):
 *
 * <table>
 *   <tr><th>entry</th><th>when</th><th>where</th></tr>
 *   <tr><td>{@code Begin Play}</td><td>the component starts running</td><td>both sides</td></tr>
 *   <tr><td>{@code End Play}</td><td>it stops</td><td>both sides</td></tr>
 *   <tr><td>{@code Tick}</td><td>every simulation tick</td><td>both sides</td></tr>
 *   <tr><td>{@code Input Action}</td><td>an action fires, on the frame</td><td>the client steering the body</td></tr>
 * </table>
 *
 * <p>The input entries are not run from here but from {@code PlayerInputComponent.updateFrame},
 * which owns the frame cache the handlers write into and the control rotation they accumulate —
 * Unreal's {@code UEnhancedInputComponent} binding actions to functions on the actor blueprint.
 * That component finds every script on its tree and asks each to {@link #runInput run what fired}.
 *
 * <h2>Why a second component rather than a script on the input component</h2>
 *
 * <p>The script used to live on {@code PlayerInputComponent}, which ran it on the client frame and
 * nowhere else. An attack needs the <b>server</b> to run an RPC entry and <b>both</b> sides to run
 * notify and montage callbacks, none of which is "input". A boss with a script and no keyboard
 * would have had to carry a component called player input; Unreal has a Character BP and an
 * EnhancedInputComponent as two things, and so does this.
 *
 * <h2>Nothing runs in the editor</h2>
 *
 * <p>A document open in the prefab editor is a tree with no entity, and Unreal runs neither
 * {@code BeginPlay} nor {@code Tick} on an actor that is being edited. {@link #runsHere} says no
 * for it; the notify handler path is separate and does fire in the clip editor's preview, because
 * lighting a notify up is what that preview is for.
 */
public class ScriptComponent extends ESComponent {

    public static final String TYPE = "script";

    /**
     * The graph. Empty means the component does nothing, which is what a freshly added one does
     * until somebody assigns a script.
     */
    @Configurable(name = "es.script.asset", tips = "es.script.asset.tips")
    @ESAssetRef(InspectorFields.AssetKind.SCRIPT)
    private AssetRef script = AssetRef.EMPTY;

    /** Rebuilt when the reference changes or the asset is saved over. */
    @Nullable
    private EsScriptRunner runner;
    private String resolvedScript = "";
    @Nullable
    private CompoundTag resolvedTag;

    private List<NodeModel> beginPlay = List.of();
    private List<NodeModel> endPlay = List.of();
    private List<NodeModel> tick = List.of();
    private List<InputEntry> input = List.of();

    /** Whether {@code Begin Play} has run and {@code End Play} is therefore owed. */
    private boolean begun;

    /** This moment's live entries. Reused — a run is one thread at a time. */
    private final List<NodeModel> live = new ArrayList<>();

    /** An {@code Input Action} entry and the action it waits on. */
    private record InputEntry(NodeModel node, String actionId) {
    }

    @Override
    public String type() {
        return TYPE;
    }

    public String scriptRef() {
        return script.ref();
    }

    public void setScriptRef(String ref) {
        this.script = AssetRef.of(ref);
    }

    // ---- lifecycle ----

    @Override
    public void onEnable() {
        beginIfDue();
    }

    @Override
    public void onDisable() {
        if (begun) {
            begun = false;
            EsScriptRunner active = runner;
            if (active != null && !endPlay.isEmpty()) {
                active.execute(context(0f, null), endPlay);
            }
        }
    }

    /**
     * Every simulation tick, on both sides. A script with no {@code Tick} entry costs one empty
     * check here; {@code Begin Play} is also delivered from here when the asset resolved late —
     * a server whose library answered on the second tick rather than the first.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        if (!runsHere()) {
            return;
        }
        beginIfDue();
        EsScriptRunner active = runner();
        if (active != null && !tick.isEmpty()) {
            active.execute(context(deltaSeconds, null), tick);
        }
    }

    private void beginIfDue() {
        if (begun || !runsHere()) {
            return;
        }
        EsScriptRunner active = runner();
        if (active == null) {
            return;   // no script, or none this side can read yet: begin when it arrives
        }
        begun = true;
        if (!beginPlay.isEmpty()) {
            active.execute(context(0f, null), beginPlay);
        }
    }

    /**
     * Whether this copy runs lifecycle and tick entries: a tree on an entity, not a document.
     * Every copy of an entity runs them — the server's, the driver's and every watcher's — as an
     * actor blueprint does on every machine that has the actor.
     */
    private boolean runsHere() {
        PrefabInstance tree = owner == null ? null : owner.tree();
        return tree != null && !tree.isEditor() && tree.host() != null;
    }

    // ---- input, driven by PlayerInputComponent ----

    /**
     * Runs every {@code Input Action} entry whose action did something this frame, with
     * {@code host} as what the nodes reach. Returns whether anything ran, so the caller knows
     * whether a control rotation could have been asked for.
     */
    public boolean runInput(ScriptInputHost host, float deltaSeconds) {
        EsScriptRunner active = runner();
        if (active == null || input.isEmpty()) {
            return false;
        }
        live.clear();
        ActionSource actions = ActionSource.Holder.get();
        for (int i = 0; i < input.size(); i++) {
            InputEntry entry = input.get(i);
            if (actions.state(entry.actionId()).event() != TriggerEvent.NONE) {
                live.add(entry.node());
            }
        }
        if (live.isEmpty()) {
            return false;
        }
        active.execute(context(deltaSeconds, host), live);
        return true;
    }

    /** Whether the script has any {@code Input Action} entry — what makes a body steerable. */
    public boolean hasInputEntries() {
        return runner() != null && !input.isEmpty();
    }

    private ScriptContext context(float deltaSeconds, @Nullable Object extra) {
        return ScriptContext.of(owner, this, deltaSeconds, extra);
    }

    // ---- the runner ----

    /** The runner, resolved or re-resolved. Null when there is no script this side can read. */
    @Nullable
    public EsScriptRunner runner() {
        String ref = script.ref();
        if (ref.isEmpty()) {
            if (runner != null) {
                drop();
            }
            return null;
        }
        if (owner == null || owner.tree() == null) {
            return runner;   // not on a tree yet: whatever was last resolved, or nothing
        }
        CompoundTag tag = assets().script(ref);
        // Identity, not equality: the library hands out a new tag when an asset is saved over, which
        // is how a component notices an edit without diffing anything. Same trick
        // AnimationBlueprintComponent uses on the blueprint's IR.
        if (!ref.equals(resolvedScript) || tag != resolvedTag) {
            resolvedScript = ref;
            resolvedTag = tag;
            runner = EsScriptRunner.of(tag);
            index(runner);
        }
        return runner;
    }

    private void drop() {
        runner = null;
        resolvedScript = "";
        resolvedTag = null;
        index(null);
    }

    private void index(@Nullable EsScriptRunner runner) {
        if (runner == null) {
            beginPlay = List.of();
            endPlay = List.of();
            tick = List.of();
            input = List.of();
            return;
        }
        EsScriptGraph graph = runner.graph();
        beginPlay = graph.entriesOf(EsScriptNodes.BeginPlay.class);
        endPlay = graph.entriesOf(EsScriptNodes.EndPlay.class);
        tick = graph.entriesOf(EsScriptNodes.Tick.class);
        // An entry naming no action is kept out: it would be asked about the empty id every frame,
        // and a silent action never fires. An author who has dropped the node in and not yet picked
        // an action has exactly that node.
        List<InputEntry> found = new ArrayList<>();
        for (NodeModel node : graph.entriesOf(EsInputNodes.InputActionEvent.class)) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsInputNodes.InputActionEvent event
                    && !event.actionId().isEmpty()) {
                found.add(new InputEntry(node, event.actionId()));
            }
        }
        input = List.copyOf(found);
    }

    @Override
    public String toString() {
        return "ScriptComponent{script=" + script.ref() + "}";
    }
}
