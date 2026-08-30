package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.runtime.input.ActionInstance;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.InputContextSource;
import com.lowdragmc.entitystudio.runtime.input.ScriptInputHost;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;


/**
 * <b>A person's controls, as a component — and the script that says what they mean.</b>
 *
 * <p>Put this on a prefab, mount that prefab on a player with a policy that drives them, and the
 * player's movement is EntityStudio's: the mover simulates locally the tick the key goes down, sends
 * the request upstream, and rolls back if the server disagrees. Take it off and the player is a
 * vanilla player again.
 *
 * <p><b>What changed, and it is the point of the whole refactor:</b> this used to hold five numbers
 * a sampler wrote into it — forward, strafe, two angles and a fixed set of flag bits — so the answer
 * to "make holding C go prone" was "edit the sampler, the flags, the request, the wire format". Now
 * it runs a {@linkplain #script script}: the graph reads whatever actions are bound and writes
 * whatever the request can carry, and neither this class nor anything under it knows what any key
 * means.
 *
 * <p><b>Still no client imports.</b> The graph asks {@link ActionSource} what an action is worth,
 * and the client installs the answerer. Reading a {@code KeyMapping} happens in
 * {@code client/input}, on the one side that has a keyboard. That split is what lets a dedicated
 * server load a prefab containing this rather than silently dropping the component and everything
 * under it.
 *
 * <p>On a server, or on a client that is not the one this player is sitting at, every action reads
 * as silent and the script contributes nothing. That is correct rather than defensive: the server is
 * told what was asked for over the wire, and another client has no business guessing.
 *
 * <h2>What it is, in Unreal's names</h2>
 *
 * <p>It is {@code UEnhancedInputComponent}, and that class has no behaviour of its own either — its
 * entire content is a list of {@code FEnhancedInputActionEventBinding}, built by {@code BindAction}
 * and dispatched by {@code UEnhancedPlayerInput::ProcessInputStack}. Line for line:
 *
 * <table>
 *   <tr><th>here</th><th>Unreal</th></tr>
 *   <tr><td>{@code ESInputRuntime}</td><td>{@code UEnhancedInputLocalPlayerSubsystem} — evaluates
 *       every action of every pushed context</td></tr>
 *   <tr><td>{@link #indexEntries}</td><td>{@code BindAction} — the binding table, built once when
 *       the script loads rather than once per tick</td></tr>
 *   <tr><td>the filter in {@link #produceInput}</td><td>{@code ProcessInputStack} — dispatch to the
 *       bindings whose action fired</td></tr>
 *   <tr><td>{@link #context}</td><td>{@code DefaultMappingContext} + {@code AddMappingContext}</td>
 *       </tr>
 *   <tr><td>{@link #produceInput} filling a {@code MoveIntentBuilder}</td>
 *       <td>{@code OnProduceInput} filling an {@code FMoverInputCmdContext}</td></tr>
 * </table>
 *
 * <p>So "it just runs the input action nodes in a script" is accurate, and it is what the engine
 * this is modelled on does — a blueprint's {@code K2Node_EnhancedInputAction} <i>compiles</i> to a
 * {@code BindAction} call, and its exec pins are the delegate. The two things that are <b>not</b>
 * the script's are here rather than in the graph: {@linkplain #context which keys are live}, and the
 * control rotation, which is stated unconditionally because a request is a level and the frame its
 * forward is measured in has to travel with it.
 *
 * <h2>Not persisted, not replicated — except the authoring</h2>
 *
 * <p>The script reference and the declared flags are the prefab; what was pressed a tick ago is not.
 * The one place a press has to travel — client to server — has a channel of its own
 * ({@code MovePayloads.Input}) carrying the sanitised, sequenced, redundantly-repeated form a
 * rollback can be indexed by. Replicating the keys as component state as well would be the same
 * information twice, arriving a tick apart, with nothing saying which is authoritative.
 */
public class PlayerInputComponent extends InputProducerComponent
        implements ScriptInputHost, InputContextSource {

    public static final String TYPE = "player_input";

    /**
     * The graph that turns actions into a request — see {@code EsInputNodes}.
     *
     * <p>Empty means the component contributes nothing, which is what a freshly added one does until
     * somebody assigns a script. Deliberately not defaulted to something that walks: a component
     * that moves a character before it has been told to is a surprise, and the surprise arrives on
     * whoever mounted the prefab to look at it.
     */
    @Configurable(name = "es.input.script", tips = "es.input.script.tip")
    @ESAssetRef(InspectorFields.AssetKind.SCRIPT)
    private AssetRef script = AssetRef.EMPTY;

    /**
     * <b>Which keys this component reads.</b> Unreal's {@code DefaultMappingContext} — the
     * {@code EditAnywhere} property on the Third Person template's character, handed to
     * {@code AddMappingContext} in {@code BeginPlay}.
     *
     * <p>⚠️ <b>Defaulted to the built-in controls, and that is the difference between this component
     * working and not.</b> Without it, adding "a person's controls" to a prefab bound no keys at all:
     * the actions a script names were never evaluated, so nothing fired, so the graph never ran — and
     * the fix was to know that a <i>second</i> component existed and to point it at
     * {@code es:default_controls}. Nothing on screen said so.
     *
     * <p>Safe as a default because a context is only bindings: it costs the evaluation of the actions
     * some active context mentions, and with no script assigned nothing reads them. Clearing it is
     * how a prefab says "my controls come from somewhere else" — an overlay stack of
     * {@code InputContextComponent}s, which is still how anything <i>other</i> than the keyboard's
     * owner contributes.
     */
    @Configurable(name = "es.input.context", tips = "es.input.default_context.tip")
    @ESAssetRef(InspectorFields.AssetKind.INPUT_CONTEXT)
    private AssetRef context = AssetRef.of(BuiltinInputs.DEFAULT_CONTROLS);

    @Override
    public String contextRef() {
        return context.ref();
    }

    public void setContextRef(String ref) {
        this.context = AssetRef.of(ref);
    }

    /** Rebuilt when the reference changes or the asset is saved over. */
    @Nullable
    private EsScriptRunner runner;
    private String resolvedScript = "";
    @Nullable
    private CompoundTag resolvedTag;

    /** Non-null only while {@link #produceInput} is running — see {@link ScriptInputHost#intent()}. */
    @Nullable
    private MoveIntentBuilder building;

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

    /**
     * The bit a registered name claimed, or 0 for a name nothing registered.
     *
     * <p>⚠️ <b>This used to be a list of names on this component, numbered by their order in it.</b>
     * That was wrong in two ways at once. Inserting a name in the middle renumbered every name after
     * it, so a world already running would decode a crouch as somebody's aim flag — and worse,
     * nothing in {@code core} could read it, which is the half that has to: a movement mode is where
     * a flag turns into behaviour, and a mode may not hold a lookup. {@link MoveFlags#register} is
     * the same registry shape every other extension point here uses, and a mode holds its bit in a
     * {@code static final int}.
     */
    @Override
    public int customFlagBit(String name) {
        return MoveFlags.bit(name);
    }

    // ---- producing ----

    /**
     * <b>States where the controller is looking, then runs whichever input events fired.</b>
     *
     * <p>The two halves answer two different questions and only one of them belongs in a graph:
     *
     * <ul>
     *   <li><b>The look, and that there is a controller at all, is said here</b> — unconditionally,
     *       every tick. A request is a <i>level</i>: it states this tick completely, and the frame
     *       forward and strafe are measured in has to travel with them or the push cannot be
     *       reconstructed. It is also what raises {@code MoveFlags.LOOK}, which is how everything
     *       downstream tells "somebody is aiming here" from "this is just where the body faces".
     *       None of that is a decision an author makes, so none of it is a node an author can
     *       forget to wire.</li>
     *   <li><b>Everything else is an event.</b> Hold W and Move's {@code Triggered} fires every
     *       tick, so Set Move Input runs every tick. Let go and nothing fires, so the request says
     *       "steering, asking for nothing" — which <i>is</i> a stop, because the builder is reset
     *       each tick and an absent flag is an unset flag. No release handler, no per-tick entry.
     *       </li>
     * </ul>
     *
     * <p>⚠️ <b>Nothing pressed costs one {@code isEmpty()}.</b> That is the whole point of the shape
     * this replaced: there was a fixed {@code On Produce Input} entry that walked the entire graph
     * twenty times a second to discover that no key was down.
     */
    @Override
    public void produceInput(int simTick, MoveIntentBuilder out) {
        EsScriptRunner active = runner();
        if (active == null) {
            // no script, no opinion — which is what a component nobody has finished configuring
            // should be, rather than a thing that actively asks for zero
            return;
        }
        out.look(controlYaw(), controlPitch());

        live.clear();
        ActionSource actions = ActionSource.Holder.get();
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (actions.state(entry.actionId()).event() != TriggerEvent.NONE) {
                live.add(entry.node());
            }
        }
        if (live.isEmpty()) {
            return;
        }

        building = out;
        try {
            active.execute(this, 1f / 20f, live);
        } finally {
            // ⚠️ Cleared however the run ended. The builder belongs to the mover and is reset and
            // reused every tick; a script that kept hold of it through an exception would be writing
            // into next tick's request from a run that failed.
            building = null;
        }
    }

    /**
     * One entry node and the action it waits on.
     *
     * <p>Resolved when the script is loaded rather than per tick: the action id is a node option, and
     * reading an option goes through a map probe and a coercion. Twenty times a second per entry per
     * driven player is not much, and it is also not nothing, and it never changes between reloads.
     */
    private record Entry(NodeModel node, String actionId) {
    }

    /** Rebuilt with the runner. */
    private List<Entry> entries = List.of();

    /** This tick's live entries. Reused — {@code produceInput} runs once per tick per player. */
    private final List<NodeModel> live = new ArrayList<>();

    @Nullable
    private EsScriptRunner runner() {
        String ref = script.ref();
        if (ref.isEmpty()) {
            runner = null;
            resolvedScript = "";
            resolvedTag = null;
            return null;
        }
        CompoundTag tag = assets().script(ref);
        // Identity, not equality: the library hands out a new tag when an asset is saved over, which
        // is how a component notices an edit without diffing anything. Same trick
        // AnimationBlueprintComponent uses on the blueprint's IR.
        if (!ref.equals(resolvedScript) || tag != resolvedTag) {
            resolvedScript = ref;
            resolvedTag = tag;
            runner = EsScriptRunner.of(tag);
            entries = indexEntries(runner);
        }
        return runner;
    }

    /**
     * Every {@code InputActionEvent} in the graph, paired with the action it waits on.
     *
     * <p>An entry naming no action is kept out: it would be asked about the empty id every tick, and
     * a silent action never fires, so it is work that cannot produce anything. An author who has
     * dropped the node in and not yet picked an action has exactly that node.
     */
    private static List<Entry> indexEntries(@Nullable EsScriptRunner runner) {
        if (runner == null) {
            return List.of();
        }
        List<NodeModel> nodes = runner.graph().entriesOf(EsInputNodes.InputActionEvent.class);
        List<Entry> found = new ArrayList<>(nodes.size());
        for (NodeModel node : nodes) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsInputNodes.InputActionEvent event
                    && !event.actionId().isEmpty()) {
                found.add(new Entry(node, event.actionId()));
            }
        }
        return List.copyOf(found);
    }

    // ---- what the script may reach ----

    @Override
    public ActionInstance action(String actionId) {
        return ActionSource.Holder.get().state(actionId);
    }

    @Nullable
    @Override
    public MoveIntentBuilder intent() {
        return building;
    }

    /**
     * Where the controller is looking, taken from the host entity.
     *
     * <p>The entity's own angles, which for the local player is exactly the camera — vanilla applies
     * the mouse to them every frame. Reading them rather than intercepting the mouse is what keeps
     * cinematic smoothing, spyglass sensitivity and inverted-Y working; see
     * {@code client/input/ClientLookDelta} for the same decision made once more.
     */
    @Override
    public float controlYaw() {
        Entity host = hostEntity();
        return host == null ? 0f : host.getYRot();
    }

    @Override
    public float controlPitch() {
        Entity host = hostEntity();
        return host == null ? 0f : host.getXRot();
    }

    @Nullable
    private Entity hostEntity() {
        var tree = tree();
        return tree == null ? null : tree.host();
    }

    @Override
    public String toString() {
        return "PlayerInputComponent{script=" + script.ref() + "}";
    }
}
