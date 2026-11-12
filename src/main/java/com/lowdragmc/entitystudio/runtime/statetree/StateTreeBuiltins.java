package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeGameplayTagConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctionBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceText;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.script.member.MemberTargets;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import net.minecraft.core.BlockPos;
import net.minecraft.locale.Language;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * <b>What a state tree file can name, and how its values behave</b> (doc 52 §3.4), registered at common setup on both
 * sides — explicitly, as every type registry here is: a node type a file names before its class was touched would load as
 * an unknown node and the tree would not compile.
 *
 * <ul>
 *   <li>The schema of a {@code state_tree} component, and Unreal's built-in nodes — its property functions too — in the order
 *       a menu offers them.</li>
 *   <li>The object types: what a binding treats as a reference to something living on its own (Unreal's object
 *       pointers) — nulled when the way to it is gone, never copied, never saved in a file.</li>
 *   <li>Copies of mutable game values, so two runs of a tree never share one (Unreal copies every struct).</li>
 * </ul>
 */
public final class StateTreeBuiltins {

    /** The schema id of the {@code state_tree} component's trees — Unreal's {@code StateTreeComponentSchema}. */
    public static final String COMPONENT_SCHEMA = "es:component";

    /** Unreal's node categories ({@code Category} metadata): where the node picker files the built-in nodes. */
    public static final String CATEGORY_AI_ACTION = "es.state_tree.category.ai|es.state_tree.category.action";

    public static final String CATEGORY_GAMEPLAY_TAGS = "es.state_tree.category.gameplay_tags";
    public static final String CATEGORY_OBJECT = "es.state_tree.category.object";
    public static final String CATEGORY_LOGIC = "es.state_tree.category.logic";
    public static final String CATEGORY_MATH_FLOAT = "es.state_tree.category.math|es.state_tree.category.float";
    public static final String CATEGORY_MATH_INTEGER = "es.state_tree.category.math|es.state_tree.category.integer";

    /** The node types of graphs ({@link StateTreeGraphNodes}). */
    public static final String GRAPH_TASK = "es:graph_task";

    public static final String GRAPH_CONDITION = "es:graph_condition";
    public static final String GRAPH_EVALUATOR = "es:graph_evaluator";
    public static final String GRAPH_CONSIDERATION = "es:graph_consideration";

    private static boolean done;

    private StateTreeBuiltins() {}

    public static synchronized void bootstrap() {
        if (done) {
            return;
        }
        done = true;
        // an unnamed node goes by its type's name in the compiler's messages: the game's language has it on either side
        StateTreeNodeTypes.setNames(
                key -> Language.getInstance().has(key) ? Language.getInstance().getOrDefault(key) : null);
        StateTreeSchemas.register(COMPONENT_SCHEMA, StateTreeComponentSchema.class, StateTreeComponentSchema::new);

        // tasks — Unreal's StateTreeModule ones, then GameplayStateTree's
        StateTreeNodeTypes.register("es:delay", StateTreeDelayTask.class, StateTreeDelayTask::new);
        StateTreeNodeTypes.register("es:debug_text", StateTreeDebugTextTask.class, StateTreeDebugTextTask::new);
        StateTreeNodeTypes.register(
                "es:move_to", StateTreeMoveToTask.class, StateTreeMoveToTask::new, CATEGORY_AI_ACTION);
        // conditions — Unreal's StateTreeCommonConditions, gameplay tag and object conditions, in their order
        StateTreeNodeTypes.register(
                "es:compare_int",
                StateTreeCommonConditions.CompareInt.class,
                StateTreeCommonConditions.CompareInt::new);
        StateTreeNodeTypes.register(
                "es:compare_float",
                StateTreeCommonConditions.CompareFloat.class,
                StateTreeCommonConditions.CompareFloat::new);
        StateTreeNodeTypes.register(
                "es:compare_bool",
                StateTreeCommonConditions.CompareBool.class,
                StateTreeCommonConditions.CompareBool::new);
        StateTreeNodeTypes.register(
                "es:compare_enum",
                StateTreeCommonConditions.CompareEnum.class,
                StateTreeCommonConditions.CompareEnum::new);
        StateTreeNodeTypes.register(
                "es:compare_distance",
                StateTreeCommonConditions.CompareDistance.class,
                StateTreeCommonConditions.CompareDistance::new);
        StateTreeNodeTypes.register(
                "es:compare_name",
                StateTreeCommonConditions.CompareName.class,
                StateTreeCommonConditions.CompareName::new);
        StateTreeNodeTypes.register(
                "es:random", StateTreeCommonConditions.Random.class, StateTreeCommonConditions.Random::new);
        StateTreeNodeTypes.register(
                "es:matches_tag",
                StateTreeGameplayTagConditions.MatchesTag.class,
                StateTreeGameplayTagConditions.MatchesTag::new,
                CATEGORY_GAMEPLAY_TAGS);
        StateTreeNodeTypes.register(
                "es:has_tag",
                StateTreeGameplayTagConditions.HasTag.class,
                StateTreeGameplayTagConditions.HasTag::new,
                CATEGORY_GAMEPLAY_TAGS);
        StateTreeNodeTypes.register(
                "es:has_tags",
                StateTreeGameplayTagConditions.HasTags.class,
                StateTreeGameplayTagConditions.HasTags::new,
                CATEGORY_GAMEPLAY_TAGS);
        StateTreeNodeTypes.register(
                "es:matches_tag_query",
                StateTreeGameplayTagConditions.MatchesQuery.class,
                StateTreeGameplayTagConditions.MatchesQuery::new,
                CATEGORY_GAMEPLAY_TAGS);
        StateTreeNodeTypes.register(
                "es:object_is_valid",
                StateTreeObjectConditions.IsValid.class,
                StateTreeObjectConditions.IsValid::new,
                CATEGORY_OBJECT);
        StateTreeNodeTypes.register(
                "es:object_equals",
                StateTreeObjectConditions.Equals.class,
                StateTreeObjectConditions.Equals::new,
                CATEGORY_OBJECT);
        StateTreeNodeTypes.register(
                "es:object_class_is",
                StateTreeObjectConditions.ClassIs.class,
                StateTreeObjectConditions.ClassIs::new,
                CATEGORY_OBJECT);
        // considerations
        StateTreeNodeTypes.register(
                "es:constant",
                StateTreeCommonConsiderations.Constant.class,
                StateTreeCommonConsiderations.Constant::new);
        StateTreeNodeTypes.register(
                "es:float_input",
                StateTreeCommonConsiderations.FloatInput.class,
                StateTreeCommonConsiderations.FloatInput::new);
        StateTreeNodeTypes.register(
                "es:enum_input",
                StateTreeCommonConsiderations.EnumInput.class,
                StateTreeCommonConsiderations.EnumInput::new);
        // a curve's keys are edited in place: each copy of a node its own, as Unreal's curve is a struct
        StateTreeStructs.registerCopier(RichCurve.class, RichCurve::copy);
        // property functions — Unreal's StateTreeModule ones, then GameplayStateTree's; their icon the colour of the
        // pin of
        // what they work out
        StateTreePropertyFunctionBase.setTypeColors(type -> {
            TypeHandle handle = EsVarTypes.handleFor(type);
            return handle == null ? null : handle.getTypeColor();
        });
        StateTreeNodeTypes.register(
                "es:bool_and",
                StateTreePropertyFunctions.And.class,
                StateTreePropertyFunctions.And::new,
                CATEGORY_LOGIC);
        StateTreeNodeTypes.register(
                "es:bool_or", StateTreePropertyFunctions.Or.class, StateTreePropertyFunctions.Or::new, CATEGORY_LOGIC);
        StateTreeNodeTypes.register(
                "es:bool_xor",
                StateTreePropertyFunctions.XOr.class,
                StateTreePropertyFunctions.XOr::new,
                CATEGORY_LOGIC);
        StateTreeNodeTypes.register(
                "es:bool_not",
                StateTreePropertyFunctions.Not.class,
                StateTreePropertyFunctions.Not::new,
                CATEGORY_LOGIC);
        StateTreeNodeTypes.register(
                "es:add_float",
                StateTreePropertyFunctions.AddFloat.class,
                StateTreePropertyFunctions.AddFloat::new,
                CATEGORY_MATH_FLOAT);
        StateTreeNodeTypes.register(
                "es:subtract_float",
                StateTreePropertyFunctions.SubtractFloat.class,
                StateTreePropertyFunctions.SubtractFloat::new,
                CATEGORY_MATH_FLOAT);
        StateTreeNodeTypes.register(
                "es:multiply_float",
                StateTreePropertyFunctions.MultiplyFloat.class,
                StateTreePropertyFunctions.MultiplyFloat::new,
                CATEGORY_MATH_FLOAT);
        StateTreeNodeTypes.register(
                "es:divide_float",
                StateTreePropertyFunctions.DivideFloat.class,
                StateTreePropertyFunctions.DivideFloat::new,
                CATEGORY_MATH_FLOAT);
        StateTreeNodeTypes.register(
                "es:invert_float",
                StateTreePropertyFunctions.InvertFloat.class,
                StateTreePropertyFunctions.InvertFloat::new,
                CATEGORY_MATH_FLOAT);
        StateTreeNodeTypes.register(
                "es:absolute_float",
                StateTreePropertyFunctions.AbsoluteFloat.class,
                StateTreePropertyFunctions.AbsoluteFloat::new,
                CATEGORY_MATH_FLOAT);
        StateTreeNodeTypes.register(
                "es:add_int",
                StateTreePropertyFunctions.AddInt.class,
                StateTreePropertyFunctions.AddInt::new,
                CATEGORY_MATH_INTEGER);
        StateTreeNodeTypes.register(
                "es:subtract_int",
                StateTreePropertyFunctions.SubtractInt.class,
                StateTreePropertyFunctions.SubtractInt::new,
                CATEGORY_MATH_INTEGER);
        StateTreeNodeTypes.register(
                "es:multiply_int",
                StateTreePropertyFunctions.MultiplyInt.class,
                StateTreePropertyFunctions.MultiplyInt::new,
                CATEGORY_MATH_INTEGER);
        StateTreeNodeTypes.register(
                "es:divide_int",
                StateTreePropertyFunctions.DivideInt.class,
                StateTreePropertyFunctions.DivideInt::new,
                CATEGORY_MATH_INTEGER);
        StateTreeNodeTypes.register(
                "es:invert_int",
                StateTreePropertyFunctions.InvertInt.class,
                StateTreePropertyFunctions.InvertInt::new,
                CATEGORY_MATH_INTEGER);
        StateTreeNodeTypes.register(
                "es:absolute_int",
                StateTreePropertyFunctions.AbsoluteInt.class,
                StateTreePropertyFunctions.AbsoluteInt::new,
                CATEGORY_MATH_INTEGER);
        StateTreeNodeTypes.register(
                "es:make_interval",
                StateTreePropertyFunctions.MakeInterval.class,
                StateTreePropertyFunctions.MakeInterval::new);
        StateTreeNodeTypes.register(
                "es:make_transform",
                StateTreePropertyFunctions.MakeTransform.class,
                StateTreePropertyFunctions.MakeTransform::new);
        StateTreeNodeTypes.register(
                "es:break_transform",
                StateTreePropertyFunctions.BreakTransform.class,
                StateTreePropertyFunctions.BreakTransform::new);
        StateTreeNodeTypes.register(
                "es:get_actor_location",
                StateTreeActorPropertyFunctions.GetActorLocation.class,
                StateTreeActorPropertyFunctions.GetActorLocation::new);
        // nodes written as graphs (doc 52 §4.1): one hidden type each — Unreal's Blueprint wrappers, which its picker
        // never
        // lists; their graphs become its entries (doc 52 §4.5 #5)
        StateTreeNodeTypes.register(GRAPH_TASK, StateTreeGraphTask.class, StateTreeGraphTask::new, "", true);
        StateTreeNodeTypes.register(
                GRAPH_CONDITION, StateTreeGraphCondition.class, StateTreeGraphCondition::new, "", true);
        StateTreeNodeTypes.register(
                GRAPH_EVALUATOR, StateTreeGraphEvaluator.class, StateTreeGraphEvaluator::new, "", true);
        StateTreeNodeTypes.register(
                GRAPH_CONSIDERATION, StateTreeGraphConsideration.class, StateTreeGraphConsideration::new, "", true);
        StateTreeNodeTypes.registerEntries(
                GRAPH_TASK,
                type -> StateTreeGraphNodes.entries(type, StateTreeNodeTypes.Kind.TASK, StateTreeGraphTask::of));
        StateTreeNodeTypes.registerEntries(
                GRAPH_CONDITION,
                type -> StateTreeGraphNodes.entries(
                        type, StateTreeNodeTypes.Kind.CONDITION, StateTreeGraphCondition::of));
        StateTreeNodeTypes.registerEntries(
                GRAPH_EVALUATOR,
                type -> StateTreeGraphNodes.entries(
                        type, StateTreeNodeTypes.Kind.EVALUATOR, StateTreeGraphEvaluator::of));
        StateTreeNodeTypes.registerEntries(
                GRAPH_CONSIDERATION,
                type -> StateTreeGraphNodes.entries(
                        type, StateTreeNodeTypes.Kind.CONSIDERATION, StateTreeGraphConsideration::of));
        // their functions: Send Event and Request Transition in every node graph, Finish Task in a task's — the run's,
        // as Unreal offers a Blueprint's own functions to that Blueprint alone
        MemberTargets.register(
                StateTreeGraphNodeRun.class,
                MemberTargets.onlyIn(
                        EsStateTreeNodeGraph.class,
                        MemberTargets.fromRun(
                                context -> context.latent() instanceof StateTreeGraphNodeRun run ? run : null, true)));
        MemberTargets.register(
                StateTreeGraphNodeRun.TaskRun.class,
                MemberTargets.onlyIn(
                        EsStateTreeNodeGraph.Task.class,
                        MemberTargets.fromRun(
                                context -> context.latent() instanceof StateTreeGraphNodeRun.TaskRun run ? run : null,
                                true)));

        StateTreeStructs.registerObjectType(Entity.class);
        StateTreeStructs.registerObjectType(Level.class);
        StateTreeStructs.registerObjectType(ESObject.class);
        StateTreeStructs.registerObjectType(ESComponent.class);
        // how the debugger's trace writes them in a node's data (doc 55): by name, not by toString's whole line
        StateTreeTraceText.registerFormatter(
                Entity.class, entity -> entity.getName().getString() + "#" + entity.getId());
        StateTreeTraceText.registerFormatter(
                Level.class, level -> level.dimension().location().toString());

        StateTreeStructs.registerCopier(ItemStack.class, ItemStack::copy);
        StateTreeStructs.registerIdentical(ItemStack.class, ItemStack::matches);
        // a block position may be a mutable one: the copy is the immutable position it stands at
        StateTreeStructs.registerCopier(BlockPos.class, BlockPos::immutable);
        StateTreeStructs.registerCopier(Tag.class, Tag::copy);
        // what a component's override of an object or a component parameter keeps (StateTreeComponent): mutable, so a
        // copy
        // is a new one
        StateTreeStructs.registerCopier(ESObjectRef.class, ESObjectRef::copy);
        StateTreeStructs.registerCopier(ESComponentRef.class, ESComponentRef::copy);
    }
}
