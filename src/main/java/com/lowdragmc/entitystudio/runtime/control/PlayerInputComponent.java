package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.IntentFrames;
import com.lowdragmc.entitystudio.core.movement.MoveInputLocks;
import com.lowdragmc.entitystudio.core.movement.MoveInputType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.OrientationPolicy;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.input.ActionInstance;
import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.ScriptInputHost;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A person's controls, and the scripts that say what they mean. Mounted on a player with a driving policy, it makes
 * the player's movement EntityStudio's: predicted locally, sent upstream, rolled back if the server disagrees.
 *
 * <p>Neither this class nor anything under it knows what a key means: the scripts read whatever actions are bound and
 * write whatever a request can carry. (It used to hold five numbers a sampler filled, so every new control meant
 * editing the sampler, the flags, the request and the wire format.)
 *
 * <p>No client imports: actions are read through {@link ActionSource}, which the client installs, so a dedicated
 * server loads a prefab carrying this instead of dropping it. Off the steering client every action reads as silent,
 * which is correct: the server is told what was asked for over the wire.
 *
 * <p>In Unreal's terms this is {@code UEnhancedInputComponent}, which has no behaviour of its own either: the binding
 * table ({@code BindAction}, here the listeners of {@link #ON_INPUT_ACTION}) and the dispatch to the bindings whose
 * action fired ({@code ProcessInputStack}, here that event's action filter). The context stack is
 * {@code ESInputRuntime}'s, the control rotation and the locks {@link ControllerComponent}'s, and
 * {@link #produceInput} filling a {@link MoveIntentBuilder} is {@code OnProduceInput} filling an
 * {@code FMoverInputCmdContext}.
 *
 * <p>Which keys are live is not decided here. In Unreal's template the character only binds actions and the
 * PlayerController pushes the contexts, so they do not belong on the binding component. They are not on
 * {@link ControllerComponent} either, which is a deliberate deviation: {@code AddMappingContext} is callable by
 * anything, and here what pushes contexts is a weapon on a hand, an ability, a vehicle — none of them the thing
 * steering the body. So a context is declared by an {@code input_context} component, however many. Adding this
 * component brings one along ({@code ESComponentType#companions}) so a fresh prefab still walks.
 *
 * <p>Two things are stated here rather than by a script: the control rotation, on every request, because a request is
 * a level and the frame its push is measured in has to travel with it; and the facing, from Unreal's two flags
 * ({@link #orientRotationToMovement}, {@link #maintainLastInputOrientation}), applied after the script so a script's
 * Orientation Intent wins.
 *
 * <p>To extend from Java, subclass, register with {@link #declare}, and override the narrowest of
 * {@link #produceOrientation}, {@link #onProduceInput} and {@link #onSteeringInterrupted}.
 *
 * <p>The authored flags are saved; what was pressed is neither saved nor replicated. Presses reach the server on
 * their own channel ({@code MovePayloads.Input}), sanitised and sequenced so a rollback can index them; replicating
 * the keys as component state as well would be the same information twice, a tick apart, with nothing saying which
 * is authoritative.
 */
public class PlayerInputComponent extends InputProducerComponent implements ScriptInputHost, ESEvent.Timed {

    public static final String TYPE = "player_input";

    /**
     * A steered frame, as this prefab's scripts hear it: each {@code Input Action} entry whose action did something
     * runs. Unreal's {@code BindAction}. The scripts are not here: they are {@code ScriptComponent}s (the actor
     * blueprint), which also run on the server and answer montages and hits; this is only the binding.
     */
    public static final ESEvent<PlayerInputComponent, PlayerInputComponent> ON_INPUT_ACTION = ESEvent.builder(
                    "es:player_input/input_action",
                    "es.event.player_input.input_action",
                    PlayerInputComponent.class,
                    PlayerInputComponent.class)
            .category("es.event.category.input")
            .providedBy("es.event.provider.player_input")
            .side(ESEvent.Side.LOCAL)
            .delegate(input -> input.steeredFrame)
            .locator(ESEventLocators.inTree(PlayerInputComponent.class))
            .filter(
                    EsInputNodes.ACTION_OPTION,
                    "es.node.option.action",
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
     * The component type a player input component is declared with — this class's, and a subclass's under its own
     * id:
     *
     * <pre>{@code
     * ESComponents.register(PlayerInputComponent.declare("mymod:lock_on_input", LockOnInput::new));
     * }</pre>
     *
     * <p>Not {@code ESComponents.register(id, factory)}, which would silently lose two things:
     * {@code FrameVisibility.ALWAYS}, without which nothing runs the scripts in first person (nothing draws the local
     * player's own tree, so {@link #updateFrame} would never be called), and the companions that make a new component
     * bind a key. A subclass must also answer its own id from {@link #type()}, or it saves as {@code player_input} and
     * loads back as this class with every override gone.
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
                .disallowMultiple()
                .frameVisibility(ESComponentType.FrameVisibility.ALWAYS)
                .companions(InputContextComponent.TYPE, ControllerComponent.TYPE);
    }

    // ---- producing ----
    //
    // Unreal's layers (MoverExamplesCharacter): produceInput is final ("do not override"), onProduceInput is
    // OnProduceInput, and produceOrientation is ours: its orientation block split out, so a subclass that only faces
    // differently need not take the rest. Unreal's way still works here too (override OnProduceInput and overwrite the
    // facing after super), since the builder's facing is last-writer-wins.

    /**
     * The entry; override {@link #onProduceInput} instead. Final so that a gap in steering reaches
     * {@link #onSteeringInterrupted} for every subclass, measured on the builder rather than reported by the
     * subclass, so an override cannot get it wrong by forgetting.
     */
    @Override
    public final void produceInput(int simTick, MoveIntentBuilder out) {
        if (simTick != lastProducedTick + 1 && !interruptionReported) {
            // a gap in the ticks answered for is interrupted steering (a driver got off, a prediction session
            // restarted its numbering). Once per gap: a component with no script is silent every tick, and should not
            // be told "steering stopped" twenty times a second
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
     * What this component asks for this tick — Unreal's {@code OnProduceInput}. Override to change it: call super and
     * change what was gathered ({@link MoveIntentBuilder} is last-writer-wins for the facing and the look, additive
     * for the push), or gather it yourself.
     *
     * <p>The look, and that there is a controller at all, is stated here every tick: a request is a level, the frame
     * its push is measured in has to travel with it, and it raises {@code MoveFlags.LOOK}, which is how everything
     * downstream tells "somebody is aiming" from "this is where the body faces". None of that is an author's decision,
     * so none of it is a node an author could forget to wire. Everything else comes from input events: nothing fired
     * means the request asks for nothing, which is a stop, with no release handler needed.
     *
     * <p>Nothing pressed costs one {@code isEmpty()}; the shape this replaced walked the whole graph twenty times a
     * second to find no key down.
     *
     * <p>With no script listening and nothing asked from outside, this says nothing, which {@link #produceInput}
     * counts as interrupted steering. A subclass producing from Java overrides this without calling super.
     */
    protected void onProduceInput(int simTick, MoveIntentBuilder out) {
        boolean external = outside.touched();
        if (!anyScriptListens() && !external) {
            // no opinion, rather than asking for zero: a component nobody finished configuring stays out of the way
            return;
        }
        out.look(controlYaw(), controlPitch());
        // what the handlers cached: the last frame's levels, every frame's buttons (IntentFrames)
        var character = out.peekCharacter();
        float forwardBefore = character == null ? 0f : character.forward;
        float strafeBefore = character == null ? 0f : character.strafe;
        own.drainInto(out);
        // only this body's own handlers are a person's keys, whose release and press is vanilla's sprint double tap
        // (MoveFlags.TAPPED); an outside script's push or another producer's is not — a path follower's stop and go
        // is no double tap
        character = out.peekCharacter();
        if (character != null && (character.forward != forwardBefore || character.strafe != strafeBefore)) {
            out.tapped();
        }
        if (external) {
            // after the own handlers, so an outside script has the last word on the levels; then forgotten — what
            // nobody asks again by the next tick is not asked
            outside.drainInto(out);
            outside.clear(controlYaw(), controlPitch());
        }
        // the facing is read off the push, so after it, as in Unreal's method
        produceOrientation(out);
        // last, as in Unreal's method: everything above re-expressed relative to the platform underfoot
        if (useBaseRelativeMovement) {
            relativeToMovementBase(out);
        }
    }

    /** The mover this component's requests go to: the one driving its host, else the one above it in the tree. */
    @Nullable
    private MovementComponent steeredMover() {
        Entity host = hostEntity();
        return host != null
                ? ESEntityRuntime.drivingMover(host)
                : owner() == null ? null : owner().getComponentInParent(MovementComponent.class);
    }

    @Override
    @Nullable
    public Set<MoveIntentBlockType<?>> inputBlocksRead() {
        MovementComponent mover = steeredMover();
        return mover == null ? null : mover.liveInputBlocksRead();
    }

    /**
     * Re-expresses the request relative to the movement base the body stands on, if it stands on
     * one — see {@link #useBaseRelativeMovement}.
     */
    private void relativeToMovementBase(MoveIntentBuilder out) {
        MovementComponent mover = steeredMover();
        if (mover == null) {
            return;
        }
        var state = mover.state();
        if (!state.hasMovementBase()) {
            return;
        }
        int kind = state.movementBaseKind();
        long key = state.movementBaseKey();
        int part = state.movementBasePart();
        float baseYaw = mover.movementBaseYaw(kind, key, part);
        if (!Float.isNaN(baseYaw)) {
            out.relativeToBase(kind, key, part, baseYaw);
        }
    }

    /**
     * Which way to ask the body to face — the orientation block of Unreal's {@code OnProduceInput}, chosen by
     * {@link #orientsToMovementNow()} and {@link #maintainLastInputOrientation}. Override to face some other way (a
     * lock-on, a vehicle facing its velocity), writing with {@link MoveIntentBuilder#orientTo} and its siblings.
     *
     * <p>{@link MoveIntentBuilder#orientationDecided()} is true when a script's Orientation Intent already spoke this
     * tick; leave it alone unless overruling the script is the point. A rule with a memory forgets it in
     * {@link #onSteeringInterrupted}, as the default's ({@link OrientationPolicy}) does.
     */
    protected void produceOrientation(MoveIntentBuilder out) {
        MovementComponent mover = steeredMover();
        var state = mover == null ? null : mover.state();
        if (state == null || !state.isCarriedByBase()) {
            orientation.apply(out, orientsToMovementNow(), maintainLastInputOrientation);
            return;
        }
        // the direction kept for Finish Turns turns with the deck, as the body it faces on does
        int kind = state.movementBaseKind();
        long key = state.movementBaseKey();
        int part = state.movementBasePart();
        orientation.apply(
                out,
                orientsToMovementNow(),
                maintainLastInputOrientation,
                kind,
                key,
                part,
                mover.movementBaseYaw(kind, key, part));
    }

    /**
     * Whether the body faces the way it moves right now: {@link #orientRotationToMovementFirstPerson} while this
     * machine looks through first person, {@link #orientRotationToMovement} otherwise.
     *
     * <p>Decided where the request is made, and the request carries the answer: the server and every replay see the
     * facing, never the perspective, so the player's F5 needs no wire and cannot make the two ends disagree. A request
     * a server makes itself (a script steering through {@link #externalIntent()}) is third person's: a server has no
     * perspective, and in single player the holder the perspective is read from is the host's, shared by both threads.
     */
    public boolean orientsToMovementNow() {
        Entity host = hostEntity();
        boolean onAServer = host != null && !host.level().isClientSide();
        boolean firstPerson = !onAServer && ActionSource.viewPerspective().isFirstPerson();
        return firstPerson ? orientRotationToMovementFirstPerson : orientRotationToMovement;
    }

    /**
     * Steering stopped: called once per gap in the ticks this component spoke for (and before the first), before
     * anything is produced for the next. The default forgets the direction {@link #maintainLastInputOrientation}
     * would resume: it belongs to the request that ended, and resuming it turns the body toward wherever somebody
     * was heading minutes ago. Ours, not Unreal's — its example never forgets it, having no rollback session to
     * restart.
     */
    protected void onSteeringInterrupted() {
        orientation.forget();
    }

    /** The last direction pushed is forgotten: the body faced as a Turn Window said, not toward it. */
    @Override
    public void onOrientationOverridden() {
        orientation.forget();
    }

    // ---- facing: Unreal's two flags, on the producer where Unreal has them ----

    /**
     * Face the way you move, or else face where the camera looks while moving. In third person, and wherever there is
     * no camera; first person has a setting of its own.
     *
     * <p>Only decides where the body is asked to face. How fast it gets there is the mode's
     * turn rate or turn generator, and the Leashed To Look generator is what makes "face the camera"
     * drag the body round while standing still, as vanilla does.
     *
     * <p>Read where the input is made, on the controlling player's own machine: a script that turns it
     * off to strafe while aiming has to set it there.
     *
     * @implNote Unreal's {@code bOrientRotationToMovement}, a setting of its example character (the thing
     * producing input) rather than of the Mover plugin: a field of {@code AMoverExamplesCharacter}, read in
     * {@code ProduceInput}. It was on
     * the shared settings here until the settings were aligned, which put a producer's decision where only the
     * mover could see it.
     */
    @Configurable(name = "es.player_input.orient_to_movement", tips = "es.player_input.orient_to_movement.tips")
    @ScriptProperty(
            name = "orientToMovement",
            getter = "orientRotationToMovement",
            setter = "setOrientRotationToMovement",
            category = "es_input",
            keywords = {"orient rotation to movement", "strafe", "aim"})
    private boolean orientRotationToMovement = true;

    /**
     * The same choice while the player looks through first person. Off by default: looking out of the body's eyes, it
     * faces where they look as it moves, so a body or arms drawn for first person stay in front of the camera when
     * stepping sideways.
     *
     * @implNote Unreal's first-person template leaves its character turning with the view (ACharacter's
     * {@code bUseControllerRotationYaw}), where the third-person template orients to movement; they are two
     * characters there, as Unreal has no perspective to switch. Here it is one body the player switches with F5, so
     * the producer keeps an answer for each.
     */
    @Configurable(
            name = "es.player_input.orient_to_movement_first_person",
            tips = "es.player_input.orient_to_movement_first_person.tips")
    @ScriptProperty(
            name = "orientToMovementFirstPerson",
            getter = "orientRotationToMovementFirstPerson",
            setter = "setOrientRotationToMovementFirstPerson",
            category = "es_input",
            keywords = {"orient rotation to movement", "first person", "strafe"})
    private boolean orientRotationToMovementFirstPerson = false;

    /**
     * Keep turning toward the last direction after the push stops, so a quick tap or stick flick still
     * finishes the turn.
     *
     * <p>On by default. Off, a body that was half way through a turn when the key came up stops half way
     * round, which reads as an animation fault at Minecraft's turn rates.
     *
     * @implNote Unreal's {@code AMoverExamplesCharacter::bMaintainLastInputOrientation} ("this makes the
     * character finish orienting after a quick stick flick"), which is off by default there. On by default
     * here because it was the behaviour every prefab here was authored against.
     */
    @Configurable(
            name = "es.player_input.maintain_last_orientation",
            tips = "es.player_input.maintain_last_orientation.tips")
    @ScriptProperty(
            name = "finishTurns",
            getter = "maintainLastInputOrientation",
            setter = "setMaintainLastInputOrientation",
            category = "es_input",
            keywords = "maintain last input orientation")
    private boolean maintainLastInputOrientation = true;

    /**
     * Say what is asked for relative to the platform the body stands on, rather than to the
     * world.
     *
     * <p>A request is simulated later than it is made — on the server a round trip later, again on
     * every replay — and a platform that turned in between would carry a world-space "walk that
     * way" off at an angle. Relative to the platform it means the same thing whenever it is run.
     * Off, requests stay in world space whatever the body stands on.
     *
     * @implNote Unreal's example producer's {@code bUseBaseRelativeMovement}, default and all.
     */
    @Configurable(name = "es.player_input.base_relative_movement", tips = "es.player_input.base_relative_movement.tips")
    @ScriptProperty(
            name = "baseRelativeMovement",
            getter = "useBaseRelativeMovement",
            setter = "setUseBaseRelativeMovement",
            category = "es_input",
            keywords = "use base relative movement")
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

    public boolean orientRotationToMovementFirstPerson() {
        return orientRotationToMovementFirstPerson;
    }

    public void setOrientRotationToMovementFirstPerson(boolean orientRotationToMovementFirstPerson) {
        this.orientRotationToMovementFirstPerson = orientRotationToMovementFirstPerson;
    }

    public boolean maintainLastInputOrientation() {
        return maintainLastInputOrientation;
    }

    public void setMaintainLastInputOrientation(boolean maintainLastInputOrientation) {
        this.maintainLastInputOrientation = maintainLastInputOrientation;
    }

    /**
     * Runs the scripts' input entries, every frame an action did something — the only place they run. The handlers
     * write into {@link #own}, a frame cache {@link #onProduceInput} spends per tick (Unreal's
     * {@code CachedMoveInputIntent}).
     *
     * <p>A frame begins even when nothing fired: letting go stops the character because the frame asked for nothing,
     * not because a release handler wrote a zero. Below about 20 fps a tick can hold no frame; the last frame's
     * answer stands, so a held key reads as held ({@link IntentFrames}).
     *
     * <p>Only for the body this client steers ({@link #steeredHere}), asked first: at most one entity on a client
     * answers yes, which keeps this hook off every other entity's asset lookup.
     *
     * <p>The controller's turns are spent every such frame, whether or not a script listens: Unreal's
     * {@code PlayerTick} runs {@code UpdateRotation} unconditionally, and Java asking for a turn with
     * {@link ControllerComponent#addYawInput} on a body no script steers was once never turned at all.
     */
    @Override
    public void updateFrame(float deltaSeconds) {
        if (!steeredHere()) {
            // the frames a body steered from here wrote are not what it is asked now that it is not
            handlersRan = false;
            return;
        }
        if (handledFirst) {
            handledFirst = false;
        } else {
            runHandlers(deltaSeconds);
        }
        // after the handlers that asked for turns: one caller fixes the order, as Unreal's TickActor does
        ControllerComponent controller = controller();
        if (controller != null) {
            controller.updateRotation();
        }
    }

    private void runHandlers(float deltaSeconds) {
        if (!steeredFrame.isEmpty()) {
            inputFrame++;
            own.beginFrame(controlYaw(), controlPitch());
            frameDeltaSeconds = deltaSeconds;
            handlersRan = true;
            steeredFrame.broadcast(this);
        }
    }

    /** Whether this frame's handlers ran ahead of the frame pass ({@link #handleKeysFirst}). */
    private transient boolean handledFirst;

    /**
     * Whether the handlers have run a frame for the body as it is steered from here now — what {@link #pendingPush}
     * reads is theirs only then.
     */
    private transient boolean handlersRan;

    /**
     * Runs this frame's input handlers of whatever {@code player} steers — their body, or what they ride and steer —
     * as soon as the keys are evaluated, ahead of the frame pass, so a move a key starts in the same frame
     * ({@code AbilitySystemComponent.abilityInputTagPressed}) finds the push that frame's keys made
     * ({@link #pendingPush}): Unreal's order, where Enhanced Input runs every action's handlers before the pawn's
     * abilities take the frame's presses (Lyra's {@code ProcessAbilityInput}, in {@code PostProcessInput}). The frame
     * pass's own {@link #updateFrame} then runs them no second time. Called once a frame, on the client.
     *
     * <p>Only components the frame pass would run ({@link #isActive}, {@link #isFrameEnabled}): one switched off
     * keeps its handlers off ahead of the pass too. The lookup is kept while the body's shape stays
     * ({@link ESEntityRuntime#findAllCached}), not walked every frame.
     */
    public static void handleKeysFirst(@Nullable Entity player, ToDoubleFunction<Entity> deltaSeconds) {
        for (Entity body = player; body != null; body = body.getVehicle()) {
            ESEntityRuntime runtime = ESEntityRuntime.of(body);
            if (runtime == null) {
                continue;
            }
            // a list kept whole, so a handler that changes the tree changes nothing being walked here
            List<PlayerInputComponent> inputs = runtime.findAllCached(PlayerInputComponent.class);
            for (int i = 0; i < inputs.size(); i++) {
                PlayerInputComponent input = inputs.get(i);
                // not "unless already handled": a mark a frame pass never took (it skipped the tree that frame)
                // must not cost the next frame its handlers
                if (input.isActive() && input.isFrameEnabled() && input.steeredHere()) {
                    input.handledFirst = true;
                    input.runHandlers((float) deltaSeconds.applyAsDouble(body));
                }
            }
        }
    }

    /**
     * This frame's push, world space and never longer than 1, as the handlers wrote it; nothing when they asked for no
     * walk, or the walk is locked. A velocity asked for is its direction.
     *
     * <p>Only on the client whose keys steer the body, once its handlers have run a frame: a server has no frames
     * (what it is asked arrives with each tick's request, so its pending input is its last, a round trip behind the
     * keys), and a component no script listens to writes no frames either. Everywhere else this has none, and the
     * mover answers with the last request. A subclass making its push from Java ({@link #onProduceInput}) overrides
     * this too, if a key's same-frame direction is to be its.
     */
    @Override
    public boolean pendingPush(Vector3f dest, MoveInputLocks locks) {
        Entity host = hostEntity();
        if (host == null || !host.level().isClientSide() || !handlersRan || !anyScriptListens() || !steeredHere()) {
            return false;
        }
        CharacterIntentBlock asked = own.current().peekCharacter();
        if (asked == null) {
            dest.zero();
        } else if (asked.moveInputType == MoveInputType.VELOCITY) {
            dest.set(asked.velocity);
            if (locks.isLocked(CharacterIntentBlock.VELOCITY)) {
                dest.zero();
            } else if (dest.lengthSquared() > 1e-12f) {
                dest.normalize();
            }
        } else if (locks.isLocked(CharacterIntentBlock.MOVE)) {
            dest.zero();
        } else {
            MovementUtils.clampIntent(asked.worldPush(dest), dest);
        }
        return true;
    }

    /**
     * What the scripts wrote, frame by frame since the last tick — Unreal's {@code CachedMoveInputIntent}. Written
     * through the same {@link MoveIntentBuilder} a producer writes a request with, so a node does not know which of
     * the two it writes.
     */
    private final IntentFrames own = new IntentFrames();

    /**
     * What other objects' scripts asked of this body since the last tick ({@link ScriptInputHost#externalIntent()}).
     * Works the same on a server, where a script may steer an entity it does not ride.
     */
    private final IntentFrames outside = new IntentFrames();

    /**
     * The frames this client's handlers have run in — what an outside write is filed under. Only the
     * render thread counts or reads it: a server has no frames ({@link #externalIntent()}).
     */
    private static int inputFrame;

    /**
     * The controller of the body these handlers steer, or null. Turning the view used to be done here, which was
     * {@code AController}'s work on the binding component; it is {@link ControllerComponent}'s now. Found per frame:
     * the tree is editable while it runs.
     */
    @Nullable
    ControllerComponent controller() {
        return ControllerComponent.of(ControllerComponent.searchRoot(tree(), owner()));
    }

    /**
     * Whether the person at this keyboard steers this body.
     *
     * <p>Needed by the frame side only: {@link #produceInput} is pulled by a mover, and only the predicting copy
     * pulls, but {@code updateFrame} is pushed to every tree. Without this, every other player wearing the prefab
     * would read this machine's keyboard and turn with its mouse — invisible in single player.
     *
     * <p>Asked as {@link MovementRole#simulates()} — a copy that decides what its body does — rather than "is the host
     * the local player": on a client only the copy this person drives does, the same words hold on a server, and a
     * tree with no host (the editor) answers no, as {@link #produceInput} does there. Public for the debugger.
     */
    public boolean steeredHere() {
        return steeredHere(hostEntity());
    }

    /** {@link #steeredHere()} of a body. The input debuggers ask this too ({@code InputMadeOn.of}), so they agree. */
    public static boolean steeredHere(@Nullable Entity host) {
        if (host == null) {
            return false;
        }
        MovementComponent mover = ESEntityRuntime.drivingMover(host);
        if (mover == null) {
            return false;
        }
        // a riding body's mover gives way to what it rides and predicts nothing, but the person riding still acts
        // through their own keys, as in a vanilla boat (doc 80 §4.1.3)
        return mover.role().simulates() || host.isPassenger() && ESEntityRuntime.isLocallyControlled(host);
    }

    /**
     * How long an action has been going — ongoing and triggered, the whole attempt: what a charge bar reads, and what
     * a "hold longer for a bigger jump" rule reads. Kept by the action rather than the script, so two scripts asking
     * get the same answer — the Input Action event's {@code Elapsed Seconds}, for an action other than its own.
     *
     * @param action the input action
     * @return seconds; 0 for an action doing nothing
     */
    @ScriptCallable(pure = true, category = "es_input")
    public float getActionElapsedSeconds(@ScriptPin(kind = "asset:" + ESAssetKinds.INPUT_ACTION_ID) String action) {
        return action(action).elapsedSeconds();
    }

    /**
     * How long an action has been firing — triggered only: the Input Action event's {@code Triggered Seconds}, for an
     * action other than its own.
     *
     * @param action the input action
     * @return seconds; 0 for an action not firing
     */
    @ScriptCallable(pure = true, category = "es_input")
    public float getActionTriggeredSeconds(@ScriptPin(kind = "asset:" + ESAssetKinds.INPUT_ACTION_ID) String action) {
        return action(action).triggeredSeconds();
    }

    /**
     * Whether any script has an {@code Input Action} entry to run. A switched-off script lets go of what it listened
     * to: "deaf but steering" would be a stop.
     */
    private boolean anyScriptListens() {
        return !steeredFrame.isEmpty();
    }

    // ---- for the debugger: reads of what is already here ----

    /**
     * How many {@code Input Action} entries listen. Zero is the silent failure the debugger names: the mover is asked
     * for nothing unless another object's script writes to this body.
     */
    public int inputListenerCount() {
        return steeredFrame.size();
    }

    /** The last simulation tick this component asked something for; {@link Integer#MIN_VALUE} before the first. */
    public int lastProducedTick() {
        return lastProducedTick;
    }

    /**
     * Whether the steering has stopped since {@link #lastProducedTick} — a tick went by that asked for nothing,
     * and {@link #onSteeringInterrupted} has been told.
     */
    public boolean steeringInterrupted() {
        return interruptionReported;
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
     * This frame's cache, not the request: {@link #onProduceInput} turns the frames into the tick's request.
     * Non-null whenever there is a host, so every writing node works from one clock.
     */
    @Override
    public MoveIntentBuilder intent() {
        return own.current();
    }

    /**
     * Filed under the frame the write arrives in ({@link IntentFrames#at}), so a script pushing every frame pushes as
     * far at 30 fps as at 144. A server has no frames: everything between two ticks is one.
     */
    @Override
    public MoveIntentBuilder externalIntent() {
        Entity host = hostEntity();
        boolean client = host != null && host.level().isClientSide();
        return outside.at(client ? inputFrame : 0, controlYaw(), controlPitch());
    }

    /**
     * Where the controller looks: the host's own angles, which for the local player are the camera (vanilla applies
     * the mouse to them, keeping smoothing, spyglass sensitivity and inverted-Y; {@code ClientLookDelta} decides the
     * same).
     *
     * <p>Read here rather than through {@link ControllerComponent#controlYaw()}, though it is the same number: a prefab
     * authored before that component existed carries none, and would state a look of zero — walking towards world
     * north whatever the camera does.
     *
     * <p>On a body a player steers by riding it, that player's look ({@link ControllerComponent#lookOf}): a dragon flies
     * where its rider looks.
     */
    @Override
    public float controlYaw() {
        Entity host = hostEntity();
        return host == null ? 0f : ControllerComponent.lookOf(host).getYRot();
    }

    @Override
    public float controlPitch() {
        Entity host = hostEntity();
        return host == null ? 0f : ControllerComponent.lookOf(host).getXRot();
    }

    @Override
    public String toString() {
        return "PlayerInputComponent{}";
    }
}
