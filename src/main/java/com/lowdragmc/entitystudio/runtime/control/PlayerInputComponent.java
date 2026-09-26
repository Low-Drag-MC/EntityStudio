package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.input.ActionInstance;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import java.util.function.Supplier;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.movement.MoveInputType;
import com.lowdragmc.entitystudio.core.movement.OrientationPolicy;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.ScriptInputHost;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;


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
 *   <tr><th>here</th><th>Unreal 5.8</th></tr>
 *   <tr><td>{@code ESInputRuntime}</td><td>{@code UEnhancedInputLocalPlayerSubsystem} — owns the
 *       context stack and evaluates every action any pushed context mentions</td></tr>
 *   <tr><td>{@link #indexEntries}</td><td>{@code BindAction} — the binding table, built once when
 *       the script loads rather than once per tick</td></tr>
 *   <tr><td>the filter in {@link #produceInput}</td><td>{@code ProcessInputStack} — dispatch to the
 *       bindings whose action fired</td></tr>
 *   <tr><td><b>{@code InputContextComponent}, not this class</b></td>
 *       <td>{@code APlayerController::DefaultMappingContexts} + {@code AddMappingContext}</td></tr>
 *   <tr><td><b>{@link ControllerComponent}, not this class</b></td>
 *       <td>{@code AController} — the control rotation and the two input locks</td></tr>
 *   <tr><td>{@link #produceInput} filling a {@code MoveIntentBuilder}</td>
 *       <td>{@code OnProduceInput} filling an {@code FMoverInputCmdContext}</td></tr>
 * </table>
 *
 * <p>So "it just runs the input action nodes in a script" is accurate, and it is what the engine
 * this is modelled on does — a blueprint's {@code K2Node_EnhancedInputAction} <i>compiles</i> to a
 * {@code BindAction} call, and its exec pins are the delegate.
 *
 * <h2>⚠️ Which keys are live is NOT decided here</h2>
 *
 * <p>There was a {@code context} field on this class for exactly one commit, justified by a claim
 * about Unreal that <b>the engine's own source contradicts</b>. In UE 5.8
 * ({@code Templates/TP_ThirdPerson/.../TP_ThirdPersonPlayerController.h}) the mapping contexts are
 * a {@code TArray} on the <b>PlayerController</b> — whose class comment is literally "Manages input
 * mappings" — pushed from {@code SetupInputComponent()}, and
 * {@code ATP_ThirdPersonCharacter::SetupPlayerInputComponent} does nothing but {@code BindAction}.
 * <b>The thing that binds actions never pushes a context.</b>
 *
 * <p>⚠️ <b>Nor does it go on {@link ControllerComponent} now that one exists.</b> Unreal's default
 * list does live on the controller, but {@code AddMappingContext} is callable by anything, and here
 * anything is what wants it: a weapon prefab mounted on a hand, an ability, a vehicle. None of those
 * is "the thing steering the body". One rule instead: <b>a context is declared by an
 * {@code input_context} component</b>, however many of them, and this class only ever says what an
 * action <i>means</i>. Adding this component brings one along
 * ({@code ESComponentType#companions}) so that a fresh prefab still walks.
 *
 * <p>The one thing that is not the script's and <i>is</i> stated here: the control rotation, put on
 * every request unconditionally, because a request is a level and the frame its forward is measured
 * in has to travel with it. <b>Owning</b> that rotation — accumulating asks, clamping the pitch,
 * turning the entity, refusing to when the look is locked — is {@link ControllerComponent}'s, and
 * was this class's until it existed.
 *
 * <p>And the second: <b>which way the body is asked to face</b>, from the two flags Unreal keeps on
 * its example character ({@link #orientRotationToMovement}, {@link #maintainLastInputOrientation}),
 * applied after the script so a script's own {@code Orient To} wins.
 *
 * <h2>Extending it from Java</h2>
 *
 * <p>Subclass it, and register the subclass under its own id with {@link #declare}. Then override
 * the narrowest of:
 * <ul>
 *   <li>{@link #produceOrientation} — face some other way; everything else is still gathered;</li>
 *   <li>{@link #onProduceInput} — Unreal's {@code OnProduceInput}: call super and change what it
 *       gathered, or gather it yourself;</li>
 *   <li>{@link #onSteeringInterrupted} — forget whatever your own rule remembers.</li>
 * </ul>
 * <p>{@link #produceInput} is final, as Unreal's entry is marked "do not override".
 *
 * <h2>Not persisted, not replicated — except the authoring</h2>
 *
 * <p>The script reference and the declared flags are the prefab; what was pressed a tick ago is not.
 * The one place a press has to travel — client to server — has a channel of its own
 * ({@code MovePayloads.Input}) carrying the sanitised, sequenced, redundantly-repeated form a
 * rollback can be indexed by. Replicating the keys as component state as well would be the same
 * information twice, arriving a tick apart, with nothing saying which is authoritative.
 */
public class PlayerInputComponent extends InputProducerComponent implements ScriptInputHost, ESEvent.Timed {

    public static final String TYPE = "player_input";

    /**
     * <b>A steered frame, as the scripts on this prefab hear it</b> — Unreal's {@code UEnhancedInputComponent}
     * binding actions to functions on the actor blueprint. Every frame this body is steered, each script's
     * {@code Input Action} entries run whose action did something; the firing is this component, which owns
     * the frame cache the handlers write into and the control rotation they accumulate.
     *
     * <p>⚠️ <b>The script is not here.</b> It is a {@code ScriptComponent} — Unreal's actor blueprint — which
     * also runs on the server and answers to montages and hits, none of which is input. This component is only
     * the binding.
     */
    public static final ESEvent<PlayerInputComponent, PlayerInputComponent> ON_INPUT_ACTION = ESEvent
            .builder("entitystudio:player_input/input_action", "es.event.player_input.input_action",
                    PlayerInputComponent.class, PlayerInputComponent.class)
            .category("es.event.category.input")
            .providedBy("es.event.provider.player_input")
            .side(ESEvent.Side.LOCAL)
            .delegate(input -> input.steeredFrame)
            .locator(ESEventLocators.inTree(PlayerInputComponent.class))
            .filter(EsInputNodes.ACTION_OPTION, "es.node.option.action",
                    EsAssetTypeHandles.of(ESAssetKinds.INPUT_ACTION),
                    (action, input) -> input.action(action).event() != TriggerEvent.NONE)
            .build();

    private final transient MulticastDelegate<PlayerInputComponent> steeredFrame = new MulticastDelegate<>();
    /** The frame being run — what the handlers' run reports as its delta. */
    private float frameDeltaSeconds;


    @Override
    public String type() {
        return TYPE;
    }

    /**
     * <b>The component type a player input component is declared with</b> — this class's, and the
     * one a subclass registers under its own id:
     *
     * <pre>{@code
     * ESComponents.register(PlayerInputComponent.declare("mymod:lock_on_input", LockOnInput::new));
     * }</pre>
     *
     * <p>⚠️⚠️ Through here rather than {@code ESComponents.register(id, factory)}, because what is
     * declared is not decoration. {@code FrameVisibility.ALWAYS} is what runs the scripts in first
     * person at all (nothing draws the local player's own tree, so the default visibility would
     * never call {@link #updateFrame} for the person holding the mouse), and the companions are what
     * make a freshly added component actually bind a key. A subclass registered the short way
     * would lose both, silently.
     *
     * <p>The subclass must answer its own id from {@link #type()}; that is checked here, on a sample,
     * because a subclass that inherits this class's answer saves as {@code player_input} and loads
     * back as this class — with every override gone and nothing to say so.
     */
    public static ESComponentType declare(String id, Supplier<? extends PlayerInputComponent> factory) {
        String answered = factory.get().type();
        if (!id.equals(answered)) {
            throw new IllegalStateException("a player input component declared as '" + id
                    + "' answers '" + answered + "' from type(); override type() to return its own"
                    + " id, or it will save as the base component and load back as one");
        }
        return ESComponentType.of(id, factory)
                .category(ESComponentType.CONTROL)
                .frameVisibility(ESComponentType.FrameVisibility.ALWAYS)
                .companions(InputContextComponent.TYPE, ControllerComponent.TYPE);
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
    //
    // ⭐ Three layers, in Unreal's shape (MoverExamplesCharacter.h:60-68, .cpp:138-146):
    //
    //   produceInput          final. ProduceInput_Implementation, "Do not override". Bookkeeping that
    //                         has to hold however a subclass produces: noticing interrupted steering.
    //   onProduceInput        protected. OnProduceInput, "override for native types". The whole of
    //                         what this component asks for; call super and change what it gathered,
    //                         or don't and gather it yourself.
    //   produceOrientation    protected. The orientation block of that same method
    //                         (MoverExamplesCharacter.cpp:221-246), split out so a subclass that only
    //                         faces differently does not have to take the rest of the method with it.
    //
    // ⚠️ The third layer is ours. Unreal's example has the block inline and a subclass that wants a
    // different facing overrides OnProduceInput and overwrites OrientationIntent after Super — which
    // still works here, since the builder's facing is last-writer-wins.

    /**
     * <b>The entry, not the extension point</b> — override {@link #onProduceInput} instead.
     *
     * <p>Final because what it does has to hold for every subclass: it notices a tick this component
     * had nothing to say for, and tells {@link #onSteeringInterrupted} before the next one it does.
     * "Had nothing to say" is measured on the builder ({@link MoveIntentBuilder#contributions()})
     * rather than asked of the subclass, so an override cannot get it wrong by forgetting to report.
     */
    @Override
    public final void produceInput(int simTick, MoveIntentBuilder out) {
        if (simTick != lastProducedTick + 1 && !interruptionReported) {
            // A gap in the ticks this answered for is steering that was interrupted — a driver who
            // got off, a prediction session that restarted its numbering, a tick nothing was asked.
            // Anything remembered belongs to the request that ended. ONCE per gap, however long
            // the gap is: a component with no script is silent every tick, and a hook promised
            // "steering stopped" should not hear it twenty times a second.
            onSteeringInterrupted();
            interruptionReported = true;
        }
        int before = out.contributions();
        onProduceInput(simTick, out);
        if (out.contributions() != before) {
            lastProducedTick = simTick;
            interruptionReported = false;
        }
    }

    /**
     * <b>What this component asks for, this tick.</b> Unreal's {@code OnProduceInput}. Override to
     * change it: call {@code super} and then change what was gathered — {@link MoveIntentBuilder}
     * is last-writer-wins for the facing and the look, additive for the push — or do not, and
     * gather it yourself.
     *
     * <p>The default states where the controller is looking, runs whichever input events fired, and
     * then asks for a facing ({@link #produceOrientation}). The two halves answer two different
     * questions and only one of them belongs in a graph:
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
     *
     * <p>⚠️ With no script listening and nothing asked from outside, this says nothing at all —
     * which is also a tick of interrupted steering as far as {@link #produceInput} is concerned. A
     * subclass that produces from Java, with no script, overrides this and does not call super.
     */
    protected void onProduceInput(int simTick, MoveIntentBuilder out) {
        boolean external = externalCache.touched();
        if (!anyScriptListens() && !external) {
            // no script, no opinion — which is what a component nobody has finished configuring
            // should be, rather than a thing that actively asks for zero. Unless somebody else's
            // script asked this body for something since the last tick: that is an opinion too.
            return;
        }
        out.look(controlYaw(), controlPitch());
        drainInto(out);
        if (external) {
            // after the body's own handlers, so a script that reaches in from outside has the
            // last word on the levels; the flags union either way
            drain(externalCache, true, out);
            externalCache.reset(controlYaw(), controlPitch());
        }
        // Last, over everything gathered: the facing is read off the push, so it runs after the
        // push is complete — for the same reason it comes last in Unreal's method.
        produceOrientation(out);
        // and then, when the body stands on something that moves, everything re-expressed in the
        // frame of that something — last of all, as in Unreal's method, because it re-expresses
        // whatever came before it
        if (useBaseRelativeMovement) {
            relativeToMovementBase(out);
        }
    }

    /**
     * Re-expresses the request relative to the movement base the body stands on, if it stands on
     * one — see {@link #useBaseRelativeMovement}.
     */
    private void relativeToMovementBase(MoveIntentBuilder out) {
        Entity host = hostEntity();
        MovementComponent mover = host != null ? ESEntityRuntime.drivingMover(host)
                : owner() == null ? null : owner().getComponentInParent(MovementComponent.class);
        if (mover == null) {
            return;
        }
        int baseId = mover.state().movementBaseId();
        if (baseId == com.lowdragmc.entitystudio.core.movement.MoveState.NO_BASE) {
            return;
        }
        float baseYaw = mover.movementBaseYaw(baseId);
        if (!Float.isNaN(baseYaw)) {
            out.relativeToBase(baseId, baseYaw);
        }
    }

    /**
     * <b>Which way to ask the body to face</b>, given everything gathered this tick. The orientation
     * block of Unreal's {@code AMoverExamplesCharacter::OnProduceInput}
     * ({@code MoverExamplesCharacter.cpp:221-246}): the push, or the control rotation, and the last
     * of those after the push stops — {@link #orientRotationToMovement} and
     * {@link #maintainLastInputOrientation} choose.
     *
     * <p>Override to face some other way — a lock-on that faces its target, a vehicle that faces
     * its velocity. Write the answer with {@link MoveIntentBuilder#orientTo} or
     * {@link MoveIntentBuilder#orientToYaw}; {@link MoveIntentBuilder#orientToNothing} asks for no
     * turn at all. Everything to decide from is readable on {@code out}: the push
     * ({@link MoveIntentBuilder#peekCharacter()}), the look ({@link MoveIntentBuilder#yaw()},
     * {@link MoveIntentBuilder#pitch()}), whether anyone is looking at all
     * ({@code MoveFlags.LOOK} in {@link MoveIntentBuilder#flags()}).
     *
     * <p>⚠️ <b>{@link MoveIntentBuilder#orientationDecided()} is true when a script's
     * {@code Orient To} already spoke this tick.</b> The default leaves that alone; an override
     * should too, unless overruling the script is the point.
     *
     * <p>A rule with a memory keeps it in its own fields and forgets it in
     * {@link #onSteeringInterrupted} — the default's is {@link OrientationPolicy}'s.
     */
    protected void produceOrientation(MoveIntentBuilder out) {
        orientation.apply(out, orientRotationToMovement, maintainLastInputOrientation);
    }

    /**
     * <b>Steering stopped</b> — a tick went by that this component asked nothing for. Called by
     * {@link #produceInput} <b>once per gap</b>, on the first tick that does not follow the last
     * one this component spoke for, and always before anything is produced for it — so a memory
     * cleared here is never used again. (Also once before the very first tick: there was no
     * steering before it either.)
     *
     * <p>The default forgets the direction {@link #maintainLastInputOrientation} would otherwise
     * resume: it belongs to the request that ended, and resuming it turns the body toward wherever
     * somebody was heading minutes ago. Ours, not Unreal's — its example never forgets
     * {@code LastAffirmativeOrientationIntent}, and has no rollback session to restart.
     */
    protected void onSteeringInterrupted() {
        orientation.forget();
    }

    // ---- facing: Unreal's two flags, on the producer where Unreal has them ----

    /**
     * <b>Face the way you move</b>, or else face where the camera looks while moving. Unreal's
     * {@code bOrientRotationToMovement}, which is a field on its example <i>character</i>
     * ({@code MoverExamplesCharacter.h:95}) — the thing producing input — and nowhere in the Mover
     * plugin. It was on the shared settings here until the settings were aligned, which put a
     * producer's decision where only the mover could see it.
     *
     * <p>Only decides <i>where</i> the body is asked to face. How fast it gets there is the mode's
     * turn rate or turn generator, and a {@code LeashedTurnGenerator} is what makes "face the camera"
     * drag the body round while standing still, as vanilla does.
     */
    @Configurable(name = "es.player_input.orient_to_movement",
            tips = "es.player_input.orient_to_movement.tips")
    private boolean orientRotationToMovement = true;

    /**
     * <b>Keep turning toward the last direction after the push stops</b> — "this makes the character
     * finish orienting after a quick stick flick" ({@code MoverExamplesCharacter.h:98-102}).
     *
     * <p>⚠️ <b>On by default, which Unreal's is not</b> ({@code = false}). Off, a body that was half
     * way through a turn when the key came up stops half way round — reads as an animation fault at
     * Minecraft's turn rates, and was the behaviour every prefab here was authored against.
     */
    @Configurable(name = "es.player_input.maintain_last_orientation",
            tips = "es.player_input.maintain_last_orientation.tips")
    private boolean maintainLastInputOrientation = true;

    /**
     * <b>Say what is asked for relative to the platform the body stands on</b>, rather than to the
     * world — Unreal's example producer's {@code bUseBaseRelativeMovement}, default and all
     * ({@code MoverExamplesCharacter.h:87-89}).
     *
     * <p>A request is simulated later than it is made — on the server a round trip later, again on
     * every replay — and a platform that turned in between would carry a world-space "walk that
     * way" off at an angle. Relative to the platform it means the same thing whenever it is run.
     * Off, requests stay in world space whatever the body stands on.
     */
    @Configurable(name = "es.player_input.base_relative_movement",
            tips = "es.player_input.base_relative_movement.tips")
    private boolean useBaseRelativeMovement = true;

    public boolean useBaseRelativeMovement() {
        return useBaseRelativeMovement;
    }

    public void setUseBaseRelativeMovement(boolean useBaseRelativeMovement) {
        this.useBaseRelativeMovement = useBaseRelativeMovement;
    }

    /** Where the body is asked to face, and the memory that makes releasing a key not spring back. */
    private final OrientationPolicy orientation = new OrientationPolicy();

    /** The last tick this component said something for — a gap is interrupted steering. */
    private int lastProducedTick = Integer.MIN_VALUE;

    /** Whether the gap since {@link #lastProducedTick} has been reported already. */
    private boolean interruptionReported;

    public boolean orientRotationToMovement() {
        return orientRotationToMovement;
    }

    public void setOrientRotationToMovement(boolean orientRotationToMovement) {
        this.orientRotationToMovement = orientRotationToMovement;
    }

    public boolean maintainLastInputOrientation() {
        return maintainLastInputOrientation;
    }

    public void setMaintainLastInputOrientation(boolean maintainLastInputOrientation) {
        this.maintainLastInputOrientation = maintainLastInputOrientation;
    }

    /**
     * <b>Hands the frame cache to the request, once per simulation tick.</b> Unreal's
     * {@code OnProduceInput}, which does exactly this and nothing else.
     *
     * <p>Two different questions, and they are drained differently:
     *
     * <ul>
     *   <li><b>Levels</b> — the push, the reference frame, the facing. Read from
     *       {@link #frameCache}, which holds <b>the last frame's</b> answer. "How far is the stick
     *       pushed" has one true answer at the moment the tick is taken, and summing frames would
     *       make it depend on the frame rate.</li>
     *   <li><b>Edges</b> — the flags. Read from {@link #accumulatedFlags}, the <b>union</b> of every
     *       frame in the gap. A tap shorter than a tick set a flag on some frame in the middle, and
     *       losing it would be losing the press.</li>
     * </ul>
     *
     * <p>Unreal splits the same way and for the same reason — {@code CachedMoveInputIntent} is
     * assigned per frame while {@code bIsJumpPressed} and {@code bIsJumpJustPressed} are separate
     * fields with their own lifetimes ({@code MoverExamplesCharacter.cpp:307, 332}).
     *
     * <p>⚠️ On a server this drains nothing, and that is right rather than defensive: nothing there
     * ever runs {@link #updateFrame}, so the cache is empty. What the server acts on arrived over
     * the wire.
     */
    private void drainInto(MoveIntentBuilder out) {
        // the frame cache's edges do not come from here: they are the union in accumulatedFlags
        drain(frameCache, false, out);
        if (accumulatedFlags != MoveFlags.NONE) {
            out.flag(accumulatedFlags, true);
            accumulatedFlags = MoveFlags.NONE;
        }
    }

    /**
     * The levels of one cache into the request — and its edges too when {@code withEdges}, which
     * is the external cache's case: nothing resets it between ticks, so the flags it holds are
     * already the union since the last one.
     */
    private static void drain(MoveIntentBuilder cache, boolean withEdges, MoveIntentBuilder out) {
        CharacterIntentBlock cached = cache.peekCharacter();
        if (cached == null) {
            return;
        }
        if (cached.forward != 0f || cached.strafe != 0f) {
            out.move(cached.forward, cached.strafe);
        }
        if (cached.moveInputType == MoveInputType.VELOCITY) {
            // a script's Set Velocity Input — a level, like the push, so the last frame's
            out.moveVelocity(cached.velocity.x, cached.velocity.y, cached.velocity.z);
        }
        if (!cached.suggestedMovementMode.isEmpty()) {
            out.suggestMode(cached.suggestedMovementMode);
        }
        if ((cached.flags & MoveFlags.LOOK) != 0) {
            // a Set Move Reference ran; it overrides the camera stated above
            out.look(cached.yaw, cached.pitch);
        }
        if (cache.orientationDecided()) {
            // a script's Orient To, either way round — a zero here is "deliberately do not turn",
            // which the policy below must not overrule
            Vector3f facing = cached.orientationIntent;
            out.orientTo(facing.x, facing.y, facing.z);
        }
        int edges = cached.flags & ~MoveFlags.LOOK;
        if (withEdges && edges != MoveFlags.NONE) {
            out.flag(edges, true);
        }
    }

    /**
     * <b>Runs the author's graph — all of it, every frame, whenever an action did something.</b>
     *
     * <p>This is the <b>only</b> place a script runs. An action's events are raised by the
     * evaluation that happens once per rendered frame, so this is simply "the handler runs when the
     * event happens" — there is nothing else for an author to know, and nothing to choose.
     *
     * <p>What a handler writes goes into {@link #frameCache}, not into the request: the request is
     * per simulation tick and is assembled from this cache by {@link #drainInto}. That indirection
     * is Unreal's ({@code CachedMoveInputIntent} written by the Enhanced Input handlers, spent by
     * {@code OnProduceInput}) and it is what lets there be one clock up here.
     *
     * <p>⚠️ <b>The cache is reset even when nothing fired.</b> Letting go of a key stops the
     * character because this frame's cache is empty, not because a release handler wrote a zero —
     * that is the same "the request is a level, rebuilt from nothing" rule as before, moved one
     * layer out. Which is also why the reset is above the {@code isEmpty} return.
     *
     * <p>⚠️ <b>A frame that never happens keeps the previous one's answer.</b> Below about 20 fps a
     * simulation tick can contain no frame at all; the cache still holds the last frame's push, so
     * the tick reads a held key as held rather than as released.
     *
     * <p>⚠️⚠️ <b>Only for the body this client is steering</b> — see {@link #steeredHere}, asked
     * first both for correctness and because at most one entity on a client answers yes, which is
     * what keeps this hook off every other entity's asset lookup.
     */
    @Override
    public void updateFrame(float deltaSeconds) {
        if (!steeredHere() || steeredFrame.isEmpty()) {
            return;
        }
        frameCache.reset(controlYaw(), controlPitch());
        frameDeltaSeconds = deltaSeconds;
        steeredFrame.broadcast(this);
        // ⚠️ Here rather than from a frame hook on the controller itself. The handlers above ask
        // for turns and this spends them, so the two have to happen in that order — and two
        // components each with their own hook would settle the order by document position.
        // Unreal has the same single caller for the same reason: TickActor runs
        // ProcessPlayerInput and then UpdateRotation (which asks nothing of a frame nobody turned).
        ControllerComponent controller = controller();
        if (controller != null) {
            controller.updateRotation();
        }
        // ⚠️ The edges, taken before the next reset can drop them, and WITHOUT the bit that
        // qualifies an angle rather than requesting anything. LOOK is a level — it describes this
        // frame's reference frame — so carrying it across frames would make one frame's Set Move
        // Reference stick until the next tick. The same mask MoveIntent.applyTo uses.
        accumulatedFlags |= frameCache.flags() & ~MoveFlags.LOOK;
    }

    /**
     * <b>What the author's graph wrote this frame.</b> Unreal's {@code CachedMoveInputIntent}.
     *
     * <p>Reset at the top of every frame and read once per simulation tick. It is a
     * {@link MoveIntentBuilder} rather than a hand-rolled struct so that every node writing into it
     * is writing the same API it wrote before this indirection existed — the nodes did not change.
     */
    private final MoveIntentBuilder frameCache = new MoveIntentBuilder();

    /**
     * <b>What other objects' scripts asked of this body</b> since the last simulation tick — see
     * {@link ScriptInputHost#externalIntent()}. Never reset by a frame; taken and emptied by
     * {@link #produceInput}, so it works the same on a server (a script there steering an entity
     * it does not ride) as on the steering client.
     */
    private final MoveIntentBuilder externalCache = new MoveIntentBuilder();

    /**
     * Every flag raised on any frame since the last simulation tick took them.
     *
     * <p>⚠️ The one thing that cannot be read off the last frame alone. A press shorter than a tick
     * happens on some frame in the middle; by the time the tick is taken, that frame's cache has
     * been reset twice over. This replaces {@code ActionInstance.firedSinceSnapshot}, which was the
     * same union taken one layer lower — and covered only whether an action <i>fired</i>, not what
     * the handler decided to do about it.
     */
    private int accumulatedFlags = MoveFlags.NONE;

    /**
     * The controller of the body these handlers are steering, or null.
     *
     * <p>⚠️⚠️⚠️ <b>Turning the view used to be this class's own job</b> — an accumulator, a pitch
     * clamp and an {@code Entity.turn} — and that was {@code AController}'s work living on
     * {@code UEnhancedInputComponent}, which in the engine holds nothing but a table of
     * {@code BindAction}s. It moved to {@link ControllerComponent}; this is how the handlers still
     * reach it.
     *
     * <p>Found per frame rather than cached: the tree is editable while
     * it runs, and at most one entity on a client gets this far ({@link #steeredHere}).
     */
    @Nullable
    private ControllerComponent controller() {
        return ControllerComponent.of(ControllerComponent.searchRoot(tree(), owner()));
    }

    /**
     * <b>Whether the person at this keyboard is the one steering this body.</b>
     *
     * <p>⚠️⚠️ <b>The tick side never needed to ask and the frame side does, and that asymmetry is
     * the bug this exists for.</b> {@link #produceInput} is <i>pulled</i> by a mover, and a mover
     * only pulls when it is the copy doing the predicting — so a component riding a prefab on
     * somebody else's player is simply never asked. {@code updateFrame} is <i>pushed</i>, by the
     * frame driver, over every tree on every tracked entity, with nothing in between.
     *
     * <p>So without this, on a client watching four other players wearing this prefab: each of their
     * components reads {@link ActionSource}, which is <b>this machine's</b> keyboard and has exactly
     * one instance because there is exactly one keyboard, and turns <b>their</b> body. Moving the
     * mouse would swing every other player on screen. It is invisible in single player, it needs a
     * second client and a mouse to see, and nothing about it would point here.
     *
     * <p>{@link MovementRole#simulates()} rather than "is the host the local player", because that
     * is the sentence: a copy that <b>decides</b> what its body does, as against one that is told.
     * On a client the only such copy is the one this person is driving ({@code AUTONOMOUS}), which
     * is what makes this the right gate; the same words are also true of a server's, so nothing that
     * calls this hook directly on an authority has to know about the distinction. A tree with no
     * host at all — a document open in the editor — answers no, which is also what
     * {@link #produceInput} does there.
     */
    private boolean steeredHere() {
        Entity host = hostEntity();
        if (host == null) {
            return false;
        }
        MovementComponent mover = ESEntityRuntime.drivingMover(host);
        return mover != null && mover.role().simulates();
    }

    /**
     * Hands the ask to the controller — Unreal's {@code AddYawInput} / {@code AddPitchInput}, which
     * is where the look lock is checked and where the accumulation happens.
     *
     * <p>⚠️⚠️⚠️ <b>And turns the body itself when there is no controller</b>, which is not
     * belt-and-braces: it is the whole of what keeps prefabs authored before that component existed
     * working. They are files on disk — {@code PrefabLoader.write} — so re-running an example does
     * not reach the one already in somebody's project, and the companion that brings a controller
     * along only fires when a human clicks Add Component. <b>The first version of this returned
     * silently, and the symptom was a camera that had stopped moving at all</b>: the prefab claims
     * the mouse (its context binds the axes), so vanilla stays out of the way, and then nothing
     * turned the view. Reported from a world, one commit after the refactor.
     *
     * <p>⚠️ The fallback applies at once instead of accumulating, and the result is the same number:
     * {@code Entity.turn} is itself additive, so two handlers turning in one frame compose whether
     * they are summed first or applied one after the other. What is genuinely lost is the
     * <b>locks</b> — with no controller there is nothing holding a counter — and that is Unreal's
     * own answer too: {@code APawn::IsMoveInputIgnored} is <i>"{@code GetController() != nullptr
     * && ...}"</i>, so an unpossessed pawn is never ignored.
     */
    @Override
    public void addControlRotation(float yaw, float pitch) {
        ControllerComponent controller = controller();
        if (controller != null) {
            controller.addYawInput(yaw);
            controller.addPitchInput(pitch);
            return;
        }
        turnWithoutAController(yaw, pitch);
    }

    /**
     * The no-controller path, said once — see {@link #addControlRotation}.
     *
     * <p>Through {@code ControllerComponent.turn}, not a second copy of it: the pitch limit a
     * prefab's camera declares is part of what turning the view means, and a fallback that forgot
     * it would let an old prefab look straight up through a camera that says it may not.
     */
    private void turnWithoutAController(float yaw, float pitch) {
        Entity host = hostEntity();
        if (host == null) {
            return;
        }
        com.lowdragmc.entitystudio.core.util.WarnOnce.warn("player-input-no-controller",
                "[es] a prefab is turning the view with no Controller component on it — it still "
                        + "works, but nothing can lock its camera or its walk. Add one (Add "
                        + "Component -> Controller) to get those.");
        ControllerComponent.turn(host, yaw, pitch);
    }

    /**
     * Whether any script on the tree has an {@code Input Action} entry to run — whether anything listens to
     * {@link #ON_INPUT_ACTION}. ⚠️ A switched-off script does not claim the body: it lets go of what it listened
     * to when it stops, and "deaf but steering" would be a stop.
     */
    private boolean anyScriptListens() {
        return !steeredFrame.isEmpty();
    }

    @Override
    public float deltaSeconds() {
        return frameDeltaSeconds;
    }

    // ---- what the script may reach ----

    @Override
    public ActionInstance action(String actionId) {
        return ActionSource.Holder.get().state(actionId);
    }

    /**
     * ⚠️ <b>The frame cache, not the request.</b> A node writing here is writing what this frame
     * asked for; {@link #drainInto} turns that into the tick's request. Non-null whenever there is
     * a host at all, which is what lets every writing node work from one clock.
     */
    @Override
    public MoveIntentBuilder intent() {
        return frameCache;
    }

    @Override
    public MoveIntentBuilder externalIntent() {
        return externalCache;
    }

    @Override
    public void addExternalControlRotation(float yaw, float pitch) {
        ControllerComponent controller = controller();
        if (controller == null) {
            turnWithoutAController(yaw, pitch);
            return;
        }
        controller.addYawInput(yaw);
        controller.addPitchInput(pitch);
        // at once, rather than at the end of a frame this host may not be running
        controller.updateRotation();
    }

    /**
     * Where the controller is looking, taken from the host entity.
     *
     * <p>The entity's own angles, which for the local player is exactly the camera — vanilla applies
     * the mouse to them every frame. Reading them rather than intercepting the mouse is what keeps
     * cinematic smoothing, spyglass sensitivity and inverted-Y working; see
     * {@code client/input/ClientLookDelta} for the same decision made once more.
     *
     * <p>⚠️ <b>Read here rather than through {@link ControllerComponent#controlYaw()}, even though
     * that is the same number from the same place.</b> A request has to state the frame its forward
     * is measured in whether or not this prefab carries a controller, and a prefab authored before
     * that component existed carries none: routing the read through it would leave every such prefab
     * stating a control rotation of zero, which is not "no opinion" — it is a body walking towards
     * world north whatever the camera does. {@link #addControlRotation} keeps such a prefab working
     * the other way round, by turning the host itself when there is no controller to accumulate on.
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

    @Override
    public String toString() {
        return "PlayerInputComponent{}";
    }
}
