package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The mover's gameplay tags, from a script</b> — Unreal's {@code UMoverComponent} tag functions
 * ({@code MoverComponent.h:364-745}), each a thin wrapper over its {@link MovementComponent}
 * namesake: what the body holds, the tags added from outside, ending features by tag, and the two
 * events.
 *
 * <p>Aimed like every movement node: the {@code target} pin, else the target of the hit this run
 * answers, else the script's own body ({@link EsMovementNodes#victim}).
 */
public final class EsMoverTagNodes {

    public static final String GROUP = EsMovementNodes.GROUP;
    static final String TAG_PIN = "tag";
    static final String TAGS_PIN = "tags";

    private EsMoverTagNodes() {
    }

    public static void init() {
    }

    @Nullable
    private static MovementComponent moverOf(@Nullable Entity entity) {
        return entity == null ? null : DrivenEntities.drivingMover(entity);
    }

    private static GameplayTag tag(@Nullable String name) {
        return EsTagNodes.tag(name);
    }

    private static void tagPin(IPortDefinitionContext ctx) {
        ctx.addInputPort(TAG_PIN, EsTagTypeHandles.TAG).withDefaultValue("").build();
    }

    private static void tagsPin(IPortDefinitionContext ctx) {
        ctx.addInputPort(TAGS_PIN, EsTagTypeHandles.TAG_CONTAINER).withDefaultValue("").build();
    }

    // ---- asking ----

    /** <b>Whether the body holds a tag</b> — Unreal's {@code HasGameplayTag} on the mover. */
    @NodeAttribute(name = "es_mover_has_tag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MoverHasTag extends AnnotatedNode {
        @InputPort
        public Entity target;
        /** That very tag, not it or a child of it. */
        @InputPort
        public boolean exact;
        @OutputPort
        public boolean has;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            tagPin(ctx);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MovementComponent mover = moverOf(EsMovementNodes.victim(ctx));
            GameplayTag tag = tag(ctx.getInput(TAG_PIN, String.class, ""));
            ctx.setOutput("has", mover != null && tag.isValid()
                    && mover.hasGameplayTag(tag, Boolean.TRUE.equals(ctx.getInput("exact", Boolean.class, false))));
        }
    }

    /** <b>Every tag the body holds</b> — Unreal's {@code GetGameplayTags} on the mover. */
    @NodeAttribute(name = "es_get_mover_tags", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetMoverTags extends AnnotatedNode {
        @InputPort
        public Entity target;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addOutputPort(TAGS_PIN, EsTagTypeHandles.TAG_CONTAINER).build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MovementComponent mover = moverOf(EsMovementNodes.victim(ctx));
            ctx.setOutput(TAGS_PIN, mover == null ? "" : mover.getGameplayTags().write());
        }
    }

    /**
     * <b>Whether a layered move or modifier carries a tag</b>, running or queued — Unreal's
     * {@code HasFeaturesWithTag}.
     */
    @NodeAttribute(name = "es_has_features_with_tag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class HasFeaturesWithTag extends AnnotatedNode {
        @InputPort
        public Entity target;
        @InputPort
        public boolean exact;
        @OutputPort
        public boolean has;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            tagPin(ctx);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            MovementComponent mover = moverOf(EsMovementNodes.victim(ctx));
            GameplayTag tag = tag(ctx.getInput(TAG_PIN, String.class, ""));
            ctx.setOutput("has", mover != null && tag.isValid()
                    && mover.hasFeaturesWithTag(tag, Boolean.TRUE.equals(ctx.getInput("exact", Boolean.class, false))));
        }
    }

    // ---- doing ----

    /**
     * <b>Ends every layered move and modifier carrying a tag</b> — Unreal's
     * {@code CancelFeaturesWithTag}, and what a cleanse is: the thing that removes a debuff is
     * usually not the thing that applied it, and every slow that wants to be clearable says so by
     * being tagged. Never the mode.
     *
     * <p>On the copy it runs on, as Unreal's: what it ends is in the replicated state, so on a
     * predicted body it holds when both copies do it — which a script running on both does — and a
     * proxy refuses. ⚠️ {@code cancelled} is ours; Unreal's returns nothing.
     */
    @NodeAttribute(name = "es_cancel_features_with_tag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CancelFeaturesWithTag extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public Entity target;
        @InputPort
        public boolean exact;
        /** Whether anything carried it. */
        @OutputPort
        public boolean cancelled;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            tagPin(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            MovementComponent mover = moverOf(EsMovementNodes.victim(ctx));
            GameplayTag tag = tag(ctx.getInput(TAG_PIN, String.class, ""));
            ctx.setOutput("cancelled", mover != null && tag.isValid()
                    && mover.cancelFeaturesWithTag(tag, Boolean.TRUE.equals(ctx.getInput("exact", Boolean.class, false))));
            ctx.flow("next");
        }
    }

    /**
     * <b>Gives the body a tag from outside the simulation</b> — Unreal's {@code AddGameplayTag}.
     *
     * <p>⚠️ Unreal's, down to what it does not do: this copy's alone, not replicated, not rolled back,
     * not counted. So the landing does not read it — {@code mover.disable_landing} counts only from a
     * mode, modifier or layered move, which are in the state: queue a modifier carrying it. Two
     * readers do see it, as in Unreal — the jump ({@code mover.is_on_ground}) and root motion's
     * vertical — so on a predicted body add those on both copies.
     */
    @NodeAttribute(name = "es_add_mover_tag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AddMoverTag extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public Entity target;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            tagPin(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            MovementComponent mover = moverOf(EsMovementNodes.victim(ctx));
            if (mover != null) {
                mover.addGameplayTag(tag(ctx.getInput(TAG_PIN, String.class, "")));
            }
            ctx.flow("next");
        }
    }

    /** <b>Takes off a tag {@code Add Mover Tag} put on</b> — Unreal's {@code RemoveGameplayTag}. */
    @NodeAttribute(name = "es_remove_mover_tag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RemoveMoverTag extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public Entity target;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            tagPin(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            MovementComponent mover = moverOf(EsMovementNodes.victim(ctx));
            if (mover != null) {
                mover.removeGameplayTag(tag(ctx.getInput(TAG_PIN, String.class, "")));
            }
            ctx.flow("next");
        }
    }

    /** {@code Add Mover Tag} for a set of them — Unreal's {@code AddGameplayTags}. */
    @NodeAttribute(name = "es_add_mover_tags", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AddMoverTags extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public Entity target;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            tagsPin(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            MovementComponent mover = moverOf(EsMovementNodes.victim(ctx));
            if (mover != null) {
                mover.addGameplayTags(GameplayTagContainer.parse(ctx.getInput(TAGS_PIN, String.class, "")));
            }
            ctx.flow("next");
        }
    }

    /** {@code Remove Mover Tag} for a set of them — Unreal's {@code RemoveGameplayTags}. */
    @NodeAttribute(name = "es_remove_mover_tags", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RemoveMoverTags extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public Entity target;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            tagsPin(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            MovementComponent mover = moverOf(EsMovementNodes.victim(ctx));
            if (mover != null) {
                mover.removeGameplayTags(GameplayTagContainer.parse(ctx.getInput(TAGS_PIN, String.class, "")));
            }
            ctx.flow("next");
        }
    }

    // ---- the events ----

    /** What a tag event carries — {@code MovementComponent.GameplayTagListener}'s arguments. */
    public record MoverTagEvent(GameplayTag tag, boolean external, boolean causedByRollback) {
    }

    /** What both tag entries answer, so the component can index them. */
    public interface MoverTagEntry extends ScriptHostedEntry {
        /** The tag this entry is limited to — it or a child of it; empty hears every tag. */
        String filter();
    }

    /** The shared half of the two entries. */
    abstract static class MoverTagEvents extends AnnotatedNode implements MoverTagEntry {
        public static final String FILTER_OPTION = "filter";

        @ExecOutputPort
        public ExecutionFlow next;
        /** Added with {@code Add Mover Tag} rather than by the simulation. */
        @OutputPort
        public boolean external;
        /**
         * This copy was rewound and replayed since the last round, so this may be a prediction taken
         * back rather than anything new — see {@code MovementComponent.MoverEventContext}.
         */
        @OutputPort
        public boolean causedByRollback;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addOutputPort(TAG_PIN, EsTagTypeHandles.TAG).build();
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(FILTER_OPTION, EsTagTypeHandles.TAG).withDefaultValue("").build();
        }

        @Override
        public String filter() {
            return optionValue(FILTER_OPTION, String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            MoverTagEvent event = context == null ? null : context.extra(MoverTagEvent.class);
            // null is normal: the editor pulls the pins to draw them before anything happened
            ctx.setOutput(TAG_PIN, event == null ? "" : event.tag().name());
            ctx.setOutput("external", event != null && event.external());
            ctx.setOutput("causedByRollback", event != null && event.causedByRollback());
            ctx.flow("next");
        }
    }

    /**
     * <b>The body started holding a tag</b> — Unreal's {@code OnGameplayTagAdded} on the mover:
     * landing is {@code mover.is_on_ground} arriving, leaving the ground is it going. Heard on every
     * copy that runs the body, after each tick it runs — a correction's replay in a round of its own
     * — and at once for a tag added from outside; see {@code MovementComponent.GameplayTagListener}.
     * The mover is the one driving the body the script rides, as the tag nodes aim.
     */
    @NodeAttribute(name = "es_on_mover_tag_added", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMoverTagAdded extends MoverTagEvents {
    }

    /** <b>The body stopped holding a tag</b> — Unreal's {@code OnGameplayTagRemoved} on the mover. */
    @NodeAttribute(name = "es_on_mover_tag_removed", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMoverTagRemoved extends MoverTagEvents {
    }
}
