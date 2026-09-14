package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Gameplay tags in a script</b> — Unreal's {@code Blueprint Gameplay Tag Library} and the
 * ability-system tag functions ({@code HasMatchingGameplayTag}, {@code AddLooseGameplayTag},
 * {@code RegisterGameplayTagEvent}), as nodes.
 *
 * <p>Three families:
 * <ul>
 *   <li><b>Pure, over values</b> — does this tag match that one, does this set hold this tag, does
 *       this query hold for this set. No body involved.</li>
 *   <li><b>Pure, over a body</b> — {@code Has Tag}, {@code Has Any}, {@code Has All},
 *       {@code Tag Query}, {@code Get Tag Count}, {@code Get Owned Tags}: the {@code target}'s ability
 *       system component ({@link AbilitySystems#of}), unwired the script's owner.</li>
 *   <li><b>Writes and the event</b> — {@code Add / Remove Loose Tag} on a body, and
 *       {@code On Tag Changed}, an entry the script's component runs when the owner's tags move.</li>
 * </ul>
 *
 * <p>Every tag pin is a {@link EsTagTypeHandles} pin: a name underneath, the picker on top. A body
 * with no ability system component answers every question with "no" and every write with a
 * warning, once — which is the answer that makes a prefab missing the component visible without
 * making a graph crash.
 */
public final class EsTagNodes {

    public static final String GROUP = "es_tags";

    public static final String TAG_PIN = "tag";
    public static final String TAGS_PIN = "tags";
    public static final String OTHER_PIN = "other";
    public static final String QUERY_PIN = "query";

    private EsTagNodes() {
    }

    public static void init() {
    }

    /** What {@code On Tag Changed} carries into its run. */
    public record TagEvent(GameplayTag tag, int count, int previousCount) {
    }

    /** What every tag entry answers, so the component can index it. */
    public interface TagEntry {
        /** The tag this entry is limited to — hierarchically; empty hears every tag. */
        String filter();
    }

    // ---- helpers ----

    private static GameplayTag tag(String name) {
        GameplayTag tag = GameplayTag.tryOf(name);
        return tag == null ? GameplayTag.NONE : tag;
    }

    private static GameplayTag tagInput(EvalContext ctx, String pin) {
        return tag(ctx.getInput(pin, String.class, ""));
    }

    private static GameplayTag tagInput(ExecContext ctx, String pin) {
        return tag(ctx.getInput(pin, String.class, ""));
    }

    private static GameplayTagContainer containerInput(EvalContext ctx, String pin) {
        return GameplayTagContainer.parse(ctx.getInput(pin, String.class, ""));
    }

    @Nullable
    private static AbilitySystemComponent systemOf(EvalContext ctx, String node) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        ESTarget target = ScriptTargets.aimedAt(ctx, context, node);
        AbilitySystemComponent system = AbilitySystems.of(target);
        if (system == null) {
            warnNoSystem(node, target);
        }
        return system;
    }

    @Nullable
    private static AbilitySystemComponent systemOf(ExecContext ctx, String node) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        ESTarget target = ScriptTargets.aimedAt(ctx, context, node);
        AbilitySystemComponent system = AbilitySystems.of(target);
        if (system == null) {
            warnNoSystem(node, target);
        }
        return system;
    }

    private static void warnNoSystem(String node, @Nullable ESTarget target) {
        Object object = target == null ? null : target.targetObject();
        ESRpc.warnOnce("tag-node-no-asc:" + node + ":" + System.identityHashCode(object),
                "{} asked a body with no Ability System component about its tags; it has none — "
                        + "add the component to the prefab", node);
    }

    private static void defineTagInput(IPortDefinitionContext ctx, String pin) {
        ctx.addInputPort(pin, EsTagTypeHandles.TAG).withDefaultValue("").build();
    }

    private static void defineContainerInput(IPortDefinitionContext ctx, String pin) {
        ctx.addInputPort(pin, EsTagTypeHandles.TAG_CONTAINER).withDefaultValue("").build();
    }

    // ---- pure, over values ----

    /** {@code MatchesTag} / {@code MatchesTagExact}: whether {@code tag} is {@code other} or under it. */
    @NodeAttribute(name = "es_tag_matches", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class TagMatches extends AnnotatedNode {
        /** Identity rather than hierarchy. */
        @InputPort
        public boolean exact;
        @OutputPort
        public boolean matches;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineTagInput(ctx, TAG_PIN);
            defineTagInput(ctx, OTHER_PIN);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            GameplayTag tag = tagInput(ctx, TAG_PIN);
            GameplayTag other = tagInput(ctx, OTHER_PIN);
            boolean exactly = ctx.getInput("exact", Boolean.class, false);
            ctx.setOutput("matches", exactly ? tag.matchesExact(other) : tag.matches(other));
        }
    }

    /** {@code RequestGameplayTagDirectParent}: the tag one level up, and how deep this one is. */
    @NodeAttribute(name = "es_tag_parent", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class TagParent extends AnnotatedNode {
        @OutputPort
        public int depth;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineTagInput(ctx, TAG_PIN);
            ctx.addOutputPort("parent", EsTagTypeHandles.TAG).build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            GameplayTag tag = tagInput(ctx, TAG_PIN);
            GameplayTag parent = tag.parent();
            ctx.setOutput("parent", parent == null ? "" : parent.name());
            ctx.setOutput("depth", tag.depth());
        }
    }

    /** {@code HasTag} on a container value. */
    @NodeAttribute(name = "es_tag_container_has", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ContainerHasTag extends AnnotatedNode {
        @InputPort
        public boolean exact;
        @OutputPort
        public boolean has;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineContainerInput(ctx, TAGS_PIN);
            defineTagInput(ctx, TAG_PIN);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            GameplayTagContainer tags = containerInput(ctx, TAGS_PIN);
            GameplayTag tag = tagInput(ctx, TAG_PIN);
            boolean exactly = ctx.getInput("exact", Boolean.class, false);
            ctx.setOutput("has", exactly ? tags.hasTagExact(tag) : tags.hasTag(tag));
        }
    }

    /** {@code HasAny}: false for an empty {@code other}. */
    @NodeAttribute(name = "es_tag_container_has_any", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ContainerHasAny extends AnnotatedNode {
        @InputPort
        public boolean exact;
        @OutputPort
        public boolean has;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineContainerInput(ctx, TAGS_PIN);
            defineContainerInput(ctx, OTHER_PIN);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            GameplayTagContainer tags = containerInput(ctx, TAGS_PIN);
            GameplayTagContainer other = containerInput(ctx, OTHER_PIN);
            boolean exactly = ctx.getInput("exact", Boolean.class, false);
            ctx.setOutput("has", exactly ? tags.hasAnyExact(other) : tags.hasAny(other));
        }
    }

    /** {@code HasAll}: true for an empty {@code other}. */
    @NodeAttribute(name = "es_tag_container_has_all", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ContainerHasAll extends AnnotatedNode {
        @InputPort
        public boolean exact;
        @OutputPort
        public boolean has;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineContainerInput(ctx, TAGS_PIN);
            defineContainerInput(ctx, OTHER_PIN);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            GameplayTagContainer tags = containerInput(ctx, TAGS_PIN);
            GameplayTagContainer other = containerInput(ctx, OTHER_PIN);
            boolean exactly = ctx.getInput("exact", Boolean.class, false);
            ctx.setOutput("has", exactly ? tags.hasAllExact(other) : tags.hasAll(other));
        }
    }

    /** {@code MatchesQuery} on a container value. An empty query matches nothing. */
    @NodeAttribute(name = "es_tag_query_matches", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class QueryMatches extends AnnotatedNode {
        @OutputPort
        public boolean matches;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineContainerInput(ctx, TAGS_PIN);
            ctx.addInputPort(QUERY_PIN, EsTagTypeHandles.TAG_QUERY).withDefaultValue("").build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            GameplayTagContainer tags = containerInput(ctx, TAGS_PIN);
            GameplayTagQuery query = GameplayTagQuery.tryParse(ctx.getInput(QUERY_PIN, String.class, ""));
            ctx.setOutput("matches", query != null && query.matches(tags));
        }
    }

    // ---- pure, over a body ----

    /** {@code HasMatchingGameplayTag}: the body holds the tag, or anything under it. */
    @NodeAttribute(name = "es_has_tag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class HasTag extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean exact;
        @OutputPort
        public boolean has;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineTagInput(ctx, TAG_PIN);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Has Tag");
            GameplayTag tag = tagInput(ctx, TAG_PIN);
            boolean exactly = ctx.getInput("exact", Boolean.class, false);
            ctx.setOutput("has", system != null && (exactly ? system.hasTagExact(tag) : system.hasTag(tag)));
        }
    }

    /** {@code HasAnyMatchingGameplayTags}. */
    @NodeAttribute(name = "es_has_any_tags", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class HasAnyTags extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean exact;
        @OutputPort
        public boolean has;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineContainerInput(ctx, TAGS_PIN);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Has Any Tags");
            GameplayTagContainer tags = containerInput(ctx, TAGS_PIN);
            boolean exactly = ctx.getInput("exact", Boolean.class, false);
            ctx.setOutput("has", system != null && (exactly ? system.hasAnyExact(tags) : system.hasAny(tags)));
        }
    }

    /** {@code HasAllMatchingGameplayTags}: true for an empty set — no requirement. */
    @NodeAttribute(name = "es_has_all_tags", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class HasAllTags extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean exact;
        @OutputPort
        public boolean has;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineContainerInput(ctx, TAGS_PIN);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Has All Tags");
            GameplayTagContainer tags = containerInput(ctx, TAGS_PIN);
            boolean exactly = ctx.getInput("exact", Boolean.class, false);
            ctx.setOutput("has", system != null && (exactly ? system.hasAllExact(tags) : system.hasAll(tags)));
        }
    }

    /** {@code MatchesGameplayTagQuery} on a body. */
    @NodeAttribute(name = "es_tag_query", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class TagQuery extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public boolean matches;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort(QUERY_PIN, EsTagTypeHandles.TAG_QUERY).withDefaultValue("").build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Tag Query");
            GameplayTagQuery query = GameplayTagQuery.tryParse(ctx.getInput(QUERY_PIN, String.class, ""));
            ctx.setOutput("matches", system != null && query != null && system.matches(query));
        }
    }

    /** {@code GetTagCount}: how many times the body holds the tag, children included. */
    @NodeAttribute(name = "es_get_tag_count", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetTagCount extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public int count;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineTagInput(ctx, TAG_PIN);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Get Tag Count");
            ctx.setOutput("count", system == null ? 0 : system.tagCount(tagInput(ctx, TAG_PIN)));
        }
    }

    /** {@code GetOwnedGameplayTags}: everything the body holds, as a set. */
    @NodeAttribute(name = "es_get_owned_tags", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetOwnedTags extends AnnotatedNode {
        @InputPort
        public ESTarget target;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addOutputPort(TAGS_PIN, EsTagTypeHandles.TAG_CONTAINER).build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Get Owned Tags");
            ctx.setOutput(TAGS_PIN, system == null ? "" : system.ownedTags().write());
        }
    }

    // ---- writes ----

    /**
     * {@code AddLooseGameplayTag}: holds the tag on this copy of the body — or, with
     * {@code replicated}, on the authority for every watcher (refused on a client, see
     * {@link AbilitySystemComponent#addReplicatedTag}).
     */
    @NodeAttribute(name = "es_add_loose_tag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AddLooseTag extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public int count = 1;
        /** The server's tag, told to everyone — rather than this copy's alone. */
        @InputPort
        public boolean replicated;
        @OutputPort
        public boolean ok;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineTagInput(ctx, TAG_PIN);
        }

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Add Loose Tag");
            GameplayTag tag = tagInput(ctx, TAG_PIN);
            int times = Math.max(1, ctx.getInput("count", Integer.class, 1));
            boolean done = false;
            if (system != null && !tag.isNone()) {
                if (ctx.getInput("replicated", Boolean.class, false)) {
                    done = system.addReplicatedTag(tag, times);
                } else {
                    system.addLooseTag(tag, times);
                    done = true;
                }
            }
            ctx.setOutput("ok", done);
            ctx.flow("next");
        }
    }

    /** {@code RemoveLooseGameplayTag}: the inverse of {@link AddLooseTag}, never below zero. */
    @NodeAttribute(name = "es_remove_loose_tag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RemoveLooseTag extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public int count = 1;
        @InputPort
        public boolean replicated;
        @OutputPort
        public boolean ok;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineTagInput(ctx, TAG_PIN);
        }

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Remove Loose Tag");
            GameplayTag tag = tagInput(ctx, TAG_PIN);
            int times = Math.max(1, ctx.getInput("count", Integer.class, 1));
            boolean done = false;
            if (system != null && !tag.isNone()) {
                if (ctx.getInput("replicated", Boolean.class, false)) {
                    done = system.removeReplicatedTag(tag, times);
                } else {
                    system.removeLooseTag(tag, times);
                    done = true;
                }
            }
            ctx.setOutput("ok", done);
            ctx.flow("next");
        }
    }

    // ---- the event ----

    /**
     * <b>Runs when the owner's tag count moves</b> — Unreal's {@code RegisterGameplayTagEvent} with
     * {@code AnyCountChange}, as an entry.
     *
     * <p>{@code tag} narrows it hierarchically: an entry on {@code state} hears {@code state.stunned}
     * coming and going, with {@code state}'s own count. Empty hears every tag. The pins carry which
     * tag moved, its count now, and whether it is held at all — so "on stunned" and "on no longer
     * stunned" are one entry and a Branch.
     *
     * <p>Runs on every copy for what that copy holds: a window a montage opened here, a replicated
     * tag that arrived here. A client hears the server's decisions when they arrive, not when they
     * were made.
     */
    @NodeAttribute(name = "es_on_tag_changed", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnTagChanged extends AnnotatedNode implements TagEntry {
        public static final String FILTER_OPTION = "tag";

        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @OutputPort
        public int count;
        /** Whether the tag is held at all now — false on the change that let go of the last one. */
        @OutputPort
        public boolean held;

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
            TagEvent event = context == null ? null : context.extra(TagEvent.class);
            // Null is normal: the editor pulls the pins to draw them before anything moved.
            ctx.setOutput(TAG_PIN, event == null ? "" : event.tag().name());
            ctx.setOutput("count", event == null ? 0 : event.count());
            ctx.setOutput("held", event != null && event.count() > 0);
            ctx.flow("next");
        }
    }
}
