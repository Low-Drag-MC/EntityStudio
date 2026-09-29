package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementView;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.entitystudio.runtime.script.EsMovementTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What an Animation Blueprint may ask about its subject's <b>movement</b>.
 *
 * <p>The counterpart of Unreal's {@code Cast<AMyCharacter>(TryGetPawnOwner())->GetCharacterMovement()}
 * followed by dragging a property out. Nodes rather than a generic function-call node, because a
 * blueprint's extension point is a node — the same reasoning that removed the old {@code es.*}
 * native functions.
 *
 * <p><b>Pull, not push.</b> These are not pre-derived into the parameter block: {@code AnimContext}
 * publishes only the handful every graph reads, and everything else is asked for. This project
 * deleted a set of pre-derived values once already, and recorded why — computing them for everybody
 * decides on everybody's behalf which questions may be asked.
 *
 * <p><b>Every node tolerates no host.</b> The blueprint editor previews a graph with no entity
 * anywhere, and a mount on an entity with no mover has no movement to report. Both answer zero
 * rather than failing, because an author dragging a node into a preview should see a number.
 */
public final class EsMovementNodes {

    public static final String GROUP = "es_movement";

    private EsMovementNodes() {
    }

    /**
     * The mover this graph is about — what {@code es_get_owning_movement} publishes.
     *
     * <p><b>One step: the nearest mover above this graph in its own prefab tree</b>
     * ({@code AnimationBlueprintComponent.bindMovementSource}). A prefab that wants movement numbers
     * carries a movement component, exactly as it carries the blueprint that reads them.
     *
     * <p>It used to be three steps — the tree, then the host entity's mover, then an estimate
     * differenced from where the entity was observed to be. The first two are the same object
     * whenever both exist ({@code ESLevelRuntime.mover} finds it on a tree), so the fallback only
     * ever fired for a tree that has no mover — and answering that with a different object is a
     * silent downgrade: the graph reads something, so nothing looks broken, and which mover it read
     * depends on what happened to be attached. The estimate was redundant besides:
     * {@link com.lowdragmc.entitystudio.runtime.movement.SimulatedBackend} is handed the host's
     * velocity, facing and contact by vanilla's own replication, so a mover mounted on a pig reports
     * the pig first-hand instead of differencing its position.
     *
     * <p><b>Reached only through the node</b>, never as a pin's implicit default — see
     * {@link #target}. A graph that wants this asks for it.
     *
     * <p>Null when there is no mover in the tree, which includes every editor preview. Every node
     * takes the null and answers zero, because an author dragging a node into a preview should see a
     * number rather than a failure.
     *
     * <p>⚠️ <b>And null for a mover with no body</b>, which is not the same thing and had to be
     * learned. A prefab opened in the editor viewport <i>does</i> have its mover — it is on the tree
     * — but the tree is running on no entity, so the mover never ticks and reports the values it was
     * constructed with: mode {@code es:falling} (a fresh mover's table says to start airborne) and
     * no floor. That is a complete, consistent, entirely wrong description of a character standing
     * still, and a graph handed it writes it into its variables every frame. The character example
     * played in the editor sat in its airborne state for ever, with nothing wrong anywhere in the
     * state machine. <b>"Is there a mover" was the wrong question; "is there a mover about
     * something" is the right one.</b>
     */
    @Nullable
    private static MovementView owning(EvalContext ctx) {
        EsEvalEnvironment environment = EsEvalEnvironment.of(ctx.getExecutor());
        if (environment == null || environment.instance() == null) {
            return null;
        }
        return environment.instance().movementSource() instanceof MovementView mover
                && mover.hasBody() ? mover : null;
    }

    /**
     * What a node reads: whatever is wired into {@code target}, and <b>nothing</b> when nothing is.
     *
     * <p><b>The pin has no default.</b> It used to fall back to "the thing this graph animates" when
     * left unwired, which read well — it is what classic Animation Blueprints get for free by being
     * <i>about</i> an actor. What sank it is that the fallback fires on a {@code null} too, and once
     * a reference variable can feed this pin a {@code null} is a thing that happens: a rider whose
     * mount is gone. "Read my mount" would silently become "read myself" — a different, real,
     * entirely plausible object, with no error and no symptom except the animation being about the
     * wrong entity.
     *
     * <p>The alternative was to distinguish unwired from wired-and-null, which is knowable but only
     * from inside the executor. Not having a default at all removes the question instead of
     * answering it, and leaves one rule with no exception: <b>the pin says what to read; unsaid
     * means nothing to read.</b> A graph that wants the owning mover asks for it out loud, with
     * {@code es_get_owning_movement} — which is also what Unreal's newest framework does, where the
     * equivalent node takes {@code TObjectPtr<UMoverComponent>} as a plain input with no implicit
     * source (see design doc 14 §7.4).
     */
    @Nullable
    private static MovementView target(EvalContext ctx, @Nullable MovementView declared) {
        return ctx.getInput("target", MovementView.class, declared);
    }

    /** The legged half, when the target has one. Null for a lift, a projectile, a glider. */
    @Nullable
    private static CharacterMovementView legs(EvalContext ctx, @Nullable MovementView declared) {
        return target(ctx, declared) instanceof CharacterMovementView view ? view : null;
    }

    /**
     * <b>Whether the mover's body holds a tag</b> — Unreal's {@code HasGameplayTag} on the mover, which
     * its own animation blueprints ask ({@code ABP_MannyExtended} asks for the crouch). What a state
     * machine keyed on "in the air" should read rather than a mode id: a mode added later carries the
     * tag and the graph goes on working.
     */
    @NodeAttribute(name = "es_movement_has_tag", group = GROUP, graphTypes = EsEventGraph.class)
    public static class MoverHasTag extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;
        /** That very tag, not it or a child of it. */
        @InputPort
        public boolean exact;
        @OutputPort
        public boolean out;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort("tag", EsTagTypeHandles.TAG)
                    .withDisplayName(net.minecraft.network.chat.Component.translatable("kg.pin.tag"))
                    .withDefaultValue("").build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            GameplayTag tag = GameplayTag.tryOf(ctx.getInput("tag", String.class, ""));
            ctx.setOutput("out", view != null && tag != null
                    && view.hasGameplayTag(tag, Boolean.TRUE.equals(ctx.getInput("exact", Boolean.class, false))));
        }
    }

    /** Velocity in blocks per second, world space — first-hand from the mover. */
    @NodeAttribute(name = "es_get_velocity", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetVelocity extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public Vector3f out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            ctx.setOutput("out", view == null ? new Vector3f() : view.velocity(new Vector3f()));
        }
    }

    // ---- Calculate Direction: NOT HERE.
    //
    // ⚠️⚠️⚠️ There was a `CalculateDirection` here reading its velocity and yaw off a MovementView,
    // and {@link EsEventNodes.CalculateDirection} takes them as pins. Both were registered as
    // `es_calculate_direction`, in the same graph type, so one silently shadowed the other and
    // whichever the author picked from the palette they got the other one's pins — every graph
    // built with this one read a velocity nobody had wired and answered 0. Two GameTests caught it
    // and a third passed, because it asserted 0.
    //
    // It is gone rather than renamed: it was `Get Velocity` + `Get Body Yaw` + the node above, and
    // a fourth copy of that arithmetic is what the node above exists to stop being written. The
    // composition is what SwordCharacterExample writes now.

    /**
     * <b>What is being asked of the mover</b> — Unreal's {@code GetLastInputVector()}, the vector its
     * acceleration is scaled from, and the thing a locomotion graph needs beside speed rather than
     * instead of it.
     *
     * <p>Non-zero on the very frame a direction is pressed, while the body still has no velocity; zero
     * while a body coasts with plenty of it. That difference is what lets a walk start on the frame the
     * key goes down instead of an acceleration ramp later, and a graph that has only speed to go on
     * shows an idle pose over a body that is already moving.
     *
     * <p>{@code amount} is the magnitude, {@code 0…1} — a stick deflection, so it is the natural thing
     * to multiply a walk speed by. {@code move} is the same thing as a world-space direction.
     */
    @NodeAttribute(name = "es_get_requested_move", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetRequestedMove extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public Vector3f move;
        @OutputPort
        public float amount;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            Vector3f requested = view == null ? new Vector3f() : view.requestedMove(new Vector3f());
            ctx.setOutput("move", requested);
            ctx.setOutput("amount", requested.length());
        }
    }

    /** Horizontal speed — what a locomotion blend space is normally driven by. */
    @NodeAttribute(name = "es_get_speed", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetSpeed extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            ctx.setOutput("out", view == null ? 0f : view.horizontalSpeed());
        }
    }

    /**
     * <b>Which way is up for the body</b> — Unreal's {@code UMoverComponent::GetUpDirection}: its
     * override, else away from its gravity, else the world's up. Never zero (doc 43).
     *
     * <p>What {@code es_calculate_direction} measures a facing about, and what any graph that means
     * "up" should read rather than assume: a body's yaw, pitch and roll are all relative to this.
     */
    @NodeAttribute(name = "es_get_up_direction", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetUpDirection extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public Vector3f out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            ctx.setOutput("out", view == null ? new Vector3f(0f, 1f, 0f) : view.upDirection(new Vector3f()));
        }
    }

    /**
     * <b>What the body falls under</b>, blocks per second squared — Unreal's
     * {@code UMoverComponent::GetGravityAcceleration}: its override, zero included, or the world's
     * pull straight down.
     */
    @NodeAttribute(name = "es_get_gravity", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetGravity extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public Vector3f out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            ctx.setOutput("out", view == null ? new Vector3f() : view.gravityAcceleration(new Vector3f()));
        }
    }

    /**
     * The current mode's speed ceiling.
     *
     * <p>Dividing speed by this is how a walk cycle keeps its feet planted at any max speed: the
     * result is a normalised 0..1 that a blend space axis can take directly, so changing a
     * profile's walk speed does not mean re-authoring the blend space.
     */
    @NodeAttribute(name = "es_get_max_speed", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetMaxSpeed extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            ctx.setOutput("out", view == null ? 0f : view.maxSpeed());
        }
    }

    @NodeAttribute(name = "es_is_grounded", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsGrounded extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            CharacterMovementView view = legs(ctx, target);
            ctx.setOutput("out", view != null && view.isGrounded());
        }
    }

    @NodeAttribute(name = "es_is_falling", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsFalling extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            CharacterMovementView view = legs(ctx, target);
            ctx.setOutput("out", view != null && view.isFalling());
        }
    }

    /**
     * In a fluid under its own power.
     *
     * <p>Separate from {@code es_is_movement_mode("es:swimming")} on purpose: this asks what the
     * mode <i>is</i>, so a dragon whose river-swim carries its own id still answers yes. Comparing
     * the id would make every graph that used it break the day somebody renamed a mode.
     */
    @NodeAttribute(name = "es_is_swimming", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsSwimming extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            CharacterMovementView view = legs(ctx, target);
            ctx.setOutput("out", view != null && view.isSwimming());
        }
    }

    /**
     * Free flight with gravity switched off — a creative-mode player.
     *
     * <p>Not the elytra: see {@link IsGliding}. One cannot fall and the other is a controlled fall,
     * and they want different poses.
     */
    @NodeAttribute(name = "es_is_flying", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsFlying extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            CharacterMovementView view = legs(ctx, target);
            ctx.setOutput("out", view != null && view.isFlying());
        }
    }

    /** Gliding on a wing — an open elytra, trading height for speed. */
    @NodeAttribute(name = "es_is_gliding", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsGliding extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            CharacterMovementView view = legs(ctx, target);
            ctx.setOutput("out", view != null && view.isGliding());
        }
    }

    /**
     * Hauling itself up a ladder, a vine or a scaffold.
     *
     * <p>Asks the <b>mode</b>, not the world: a body standing in a ladder block with no climbing
     * mode on its table answers no, which is the truth about what it is doing.
     */
    @NodeAttribute(name = "es_is_climbing", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsClimbing extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            CharacterMovementView view = legs(ctx, target);
            ctx.setOutput("out", view != null && view.isClimbing());
        }
    }

    /**
     * Crouching — the stance, not the key.
     *
     * <p>⚠️ True underwater too, exactly as vanilla's {@code isShiftKeyDown()} is. Rank swimming
     * above it in the graph, the way {@code Player.updatePlayerPose} does.
     */
    @NodeAttribute(name = "es_is_crouching", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsCrouching extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            CharacterMovementView view = legs(ctx, target);
            ctx.setOutput("out", view != null && view.isCrouching());
        }
    }

    /** Sprinting, and only while actually asking to move — a key held while standing is not one. */
    @NodeAttribute(name = "es_is_sprinting", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsSprinting extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            CharacterMovementView view = legs(ctx, target);
            ctx.setOutput("out", view != null && view.isSprinting());
        }
    }

    /**
     * Whether the mover is in the named mode.
     *
     * <p>A predicate taking the id, rather than a node returning the mode as a number.
     * The parameter block holds fixed-width numbers only, so a mode would have to be mapped to an
     * int — and there is nowhere for that mapping to live that both sides agree on: registration
     * order differs with mod load order, and an index that disagreed between client and server
     * would silently animate an entity as something else. Naming the mode makes the author state
     * the mapping, in the graph, where it is visible.
     */
    @NodeAttribute(name = "es_is_movement_mode", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsMovementMode extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public boolean out;

        /** Which mode — picked from the modes the movers have ({@link EsMovementTypeHandles}), not typed in. */
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort("mode", EsMovementTypeHandles.MOVEMENT_MODE)
                    .withDisplayName(net.minecraft.network.chat.Component.translatable("kg.pin.mode"))
                    .withDefaultValue(MovementModes.WALKING).build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            String wanted = ctx.getInput("mode", String.class, MovementModes.WALKING);
            ctx.setOutput("out", view != null && view.modeId().equals(wanted));
        }
    }

    /** Contact normal of the floor — what a foot-IK or a lean would align to. */
    @NodeAttribute(name = "es_get_ground_normal", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetGroundNormal extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public Vector3f out;

        @Override
        public void evaluate(EvalContext ctx) {
            CharacterMovementView view = legs(ctx, target);
            ctx.setOutput("out", view == null
                    ? new Vector3f(0f, 1f, 0f) : view.groundNormal(new Vector3f()));
        }
    }

    /** Where the body faces, in degrees. */
    @NodeAttribute(name = "es_get_actor_yaw", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetActorYaw extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            ctx.setOutput("out", view == null ? 0f : view.yaw());
        }
    }

    /**
     * How far the body is pitched, in degrees, positive nose-down.
     *
     * <p>Not the look pitch: this is the <b>body</b>, which is level for anything that walks and is
     * the thing a diving or climbing creature tilts. The aim offset an upper body plays is the
     * difference between this and {@link GetControlPitch}.
     */
    @NodeAttribute(name = "es_get_actor_pitch", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetActorPitch extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            ctx.setOutput("out", view == null ? 0f : view.pitch());
        }
    }

    /**
     * How far the body is banked, in degrees, positive right-side-down.
     *
     * <p><b>The axis a Minecraft entity does not have.</b> There is no {@code zRot}, so this is
     * readable from a mover and nowhere else — which is exactly why it is worth a node: a graph that
     * wants to blend a banked pose has no other way to ask, and the alternative (deriving it from
     * velocity) is a guess that lags the turn it is describing.
     */
    @NodeAttribute(name = "es_get_actor_roll", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetActorRoll extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            ctx.setOutput("out", view == null ? 0f : view.roll());
        }
    }

    /**
     * Where the controller is looking, in degrees.
     *
     * <p>Its difference from {@link GetActorYaw} is the aim offset, and the reason the two are
     * separate quantities all the way down from the movement component.
     */
    @NodeAttribute(name = "es_get_control_yaw", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetControlYaw extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            ctx.setOutput("out", view == null ? 0f : view.controlYaw());
        }
    }

    /** Where the controller is looking, vertically — the other half of an aim offset. */
    @NodeAttribute(name = "es_get_control_pitch", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetControlPitch extends AnnotatedNode {
        /** Which mover to read. Unwired means nothing to read — see {@link #target}. */
        @InputPort
        public MovementView target;

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = target(ctx, target);
            ctx.setOutput("out", view == null ? 0f : view.controlPitch());
        }
    }

    /**
     * The mover this graph is about, as a value, <b>and whether there is one</b>.
     *
     * <p>Unreal's {@code TryGetPawnOwner()} — the thing you cast and read properties off. <b>The
     * only way to reach it</b>: no pin above defaults to it, so a graph that wants to read its own
     * movement wires this into the ones it wants, and the resolution happens once and is visibly the
     * same mover in all of them.
     *
     * <p><b>{@code found} is not a convenience.</b> There are two ordinary situations with no mover
     * — the editor's preview, where the graph runs against a rig and no entity at all, and any
     * prefab that simply has no movement component — and in both, every reader above returns its
     * zero. A graph that writes those zeros into its variables every update is a graph whose
     * preview says "speed 0, not grounded" for ever, no matter what the author types into the
     * preview panel: the values are overwritten a frame later. Branch on this and the writes stop,
     * and the authored defaults stand.
     *
     * <p>That is exactly Unreal's arrangement, and it is worth spelling out because it looks like
     * Persona must be suppressing something. It is not: {@code UAnimInstance::UpdateAnimation} calls
     * {@code BlueprintUpdateAnimation} unconditionally, preview included. What makes preview values
     * editable there is that the preview's owner is an {@code AAnimationEditorPreviewActor}, which
     * extends {@code AActor} and <b>not</b> {@code APawn} — so {@code TryGetPawnOwner()} returns
     * null and the {@code Cast to Character} every template opens with fails, and the whole update
     * is skipped. Epic ships no switch for this; the guard is the pattern.
     */
    @NodeAttribute(name = "es_get_owning_movement", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetOwningMovement extends AnnotatedNode {

        @OutputPort
        public MovementView out;

        /** Whether {@link #out} is anything. False in the editor preview and on a prefab with no mover. */
        @OutputPort
        public boolean found;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementView view = owning(ctx);
            ctx.setOutput("out", view);
            ctx.setOutput("found", view != null);
        }
    }
}
