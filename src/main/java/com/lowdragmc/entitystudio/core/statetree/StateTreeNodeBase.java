package com.lowdragmc.entitystudio.core.statetree;

import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What every node of a state tree is</b> — Unreal's {@code FStateTreeNodeBase} ({@code StateTreeNodeBase.h}): the node
 * itself, which a compiled tree shares between every entity running it and so must not change while running, plus the
 * classes of the per-run data it keeps.
 *
 * <ul>
 *   <li><b>Instance data</b> ({@link #getInstanceDataType}): made from the tree's defaults each time the node's state is
 *       entered as a new instance, kept while the state is re-selected; read in callbacks with
 *       {@link StateTreeExecutionContext#getInstanceData}. Its fields are the node's properties — bindable by
 *       {@link StateTreeProperty} category.</li>
 *   <li><b>Execution runtime data</b> ({@link #getExecutionRuntimeDataType}): from Start to Stop, kept while the node is
 *       inactive ({@code StateTreeNodeBase.h:99-108}).</li>
 * </ul>
 *
 * <p>Java API first (doc 52 §2.2): a task, condition or evaluator is a subclass; the editor and graph-written nodes sit on
 * top of the same classes.
 */
public abstract class StateTreeNodeBase {

    /** Its name, which logs and the debugger show; the compiler sets it from the editor node. */
    public String name = "";

    /** Its index in the compiled tree's nodes; set by the compiler. */
    int nodeIndex = -1;
    /** Its input bindings, or -1; set by the compiler. */
    int bindingsBatch = -1;
    /** Its output bindings, or -1; set by the compiler. */
    int outputBindingsBatch = -1;

    public String getName() {
        return name;
    }

    /**
     * What the node is called when it has no name of its own, or null for its registered type's name. Unreal's
     * {@code FStateTreeEditorNode::GetName} ({@code StateTreeEditorNode.cpp:201-234}) answers a Blueprint node with its
     * Blueprint class's display name; a node written as a graph answers with its graph's.
     */
    @Nullable
    public String getTypeName() {
        return null;
    }

    /**
     * What the editor says of the node's type under its name ({@link #getTypeName}) — Unreal's class tooltip on a node's
     * type line; null for the type's own tips.
     */
    @Nullable
    public StateTreeText getTypeTooltip() {
        return null;
    }

    /**
     * What the node is made from besides itself, as it is now — a node written as a graph answers its graph as the library
     * holds it, which a save replaces — for an open editor to notice it saved and follow, as Unreal's editor follows a
     * Blueprint node's class reinstanced by a compile. Compared by identity; null for a node made of nothing else.
     */
    @Nullable
    public Object getSourceAsset() {
        return null;
    }

    /**
     * What the node keeps of its own that comes from what it is made from, brought up to it as it is now — Unreal's
     * reinstancing of a Blueprint node's object as its class compiles ({@code KismetReinstanceUtilities.cpp:3332},
     * {@code bDoDelta}): what no author changed from the defaults it last followed takes the new ones. Validation calls it
     * on every node; nothing for a node made of nothing else. Its instance data bag follows apart
     * ({@link StateTreePropertyBag#reconcile}).
     */
    public void followSourceAsset() {}

    /**
     * The class of its per-run data, or null for none. Must have a public no-argument constructor — or be
     * {@link StateTreePropertyBag}, for a node whose properties are not a class's fields: {@link #getInstanceDataBag} then.
     */
    @Nullable
    public Class<?> getInstanceDataType() {
        return null;
    }

    /**
     * A node whose instance data is a {@link StateTreePropertyBag} — Unreal's Blueprint node, whose instance data is an
     * object of the Blueprint's class ({@code StateTreeTaskBlueprintBase.h:173-207}): the bag a new instance starts as (a copy
     * is taken), each property's usage with it. ⚠️ A property's id must stay the same from one call to the next — it is what
     * the node's data and the bindings follow it by through renames — so a layout made on each call takes its ids from
     * something kept (a graph's variable). Null when its layout cannot be told now (what it is made from cannot be read): the
     * bag it has is kept as it is and the tree does not compile. Only asked of a node whose {@link #getInstanceDataType} is
     * {@link StateTreePropertyBag}.
     */
    @Nullable
    public StateTreePropertyBag getInstanceDataBag() {
        return null;
    }

    /**
     * Whether the node fills its Context property {@code property} itself when nothing is bound to it — rather than its being
     * bound to the context item of its class, or an error when there is none. ⚠️ Not Unreal's: a node written as a graph
     * finds a component-typed Context variable on the owner as a Java node's external data is found (doc 52 §4.1.1,
     * ruling 1); Unreal's Blueprint node can be handed only the context's own objects.
     */
    public boolean findsContext(String property) {
        return false;
    }

    /**
     * Whether the editor shows the Parameter {@code property} of the node's data bag — an Input, an Output or a Context is
     * always shown. Every one by default; a node written as a graph shows the variables its graph shows in the tree, as
     * Unreal's Blueprint node shows its instance-editable ones ({@code StateTreeEditorNodeDetails.cpp:1135-1178}).
     */
    public boolean showsParameter(String property) {
        return true;
    }

    /** The class of its Start-to-Stop data, or null for none. */
    @Nullable
    public Class<?> getExecutionRuntimeDataType() {
        return null;
    }

    /**
     * Unreal's {@code Link}: asks the linker for the external data it reads — components of the owner, a log — each a
     * handle to read with {@link StateTreeExecutionContext#getExternalData}. False fails the tree's link.
     */
    public boolean link(StateTreeLinker linker) {
        return true;
    }

    /**
     * Unreal's {@code Compile} ({@code StateTreeNodeBase.h:129-132}): checks the node's settings while the tree compiles, its
     * messages errors when the result is {@link ValidationResult#INVALID} and warnings otherwise.
     */
    public ValidationResult compile(CompileContext context) {
        return ValidationResult.NOT_VALIDATED;
    }

    /** Unreal's {@code EDataValidationResult}. */
    public enum ValidationResult {
        INVALID,
        VALID,
        NOT_VALIDATED
    }

    /** Unreal's {@code ICompileNodeContext}. */
    public interface CompileContext {
        void addValidationError(String message);

        /** The node's instance data as it will be compiled. */
        @Nullable
        Object getInstanceData();

        boolean hasBindingForProperty(String propertyName);
    }

    // =====================================================================================================================
    // what the editor shows of it
    // =====================================================================================================================

    /** Unreal's {@code UE::StateTree::Colors::Grey} (#949494) — a task's icon. */
    public static final int GREY = 0xFF949494;
    /** Unreal's {@code DarkGrey}, Grey darkened to 60% (#585858) — every other node's icon. */
    public static final int DARK_GREY = 0xFF585858;

    /** Icon names the editor draws; a mod may register its own with the editor. */
    public static final String ICON_TASK = "es:task";

    public static final String ICON_TIME = "es:time";
    public static final String ICON_TEXT = "es:text";
    public static final String ICON_MOVEMENT = "es:movement";
    public static final String ICON_TAG = "es:tag";

    /**
     * Unreal's {@code GetDescription} ({@code StateTreeNodeBase.h:144-158}): what the node says it does, its settings and
     * bindings filled in — the title the editor shows when the node has no name of its own. Null (or empty) for none: the
     * editor shows the type's name.
     */
    @Nullable
    public StateTreeText getDescription(DescriptionContext context) {
        return null;
    }

    /** Unreal's {@code GetIconName}: the name of the icon the editor draws for it, blank for none. */
    public String getIconName() {
        return "";
    }

    /** Unreal's {@code GetIconColor} (ARGB). */
    public int getIconColor() {
        return DARK_GREY;
    }

    /** What a description may read — Unreal's {@code GetDescription} arguments. */
    public interface DescriptionContext {
        /** The node's id. */
        UUID id();

        /** Its instance data as edited, or null for none. */
        @Nullable
        Object instanceData();

        /**
         * Unreal's {@code GetBindingSourceDisplayName}: where the instance data's property at {@code path} is bound from
         * ({@code Source.path}), or null when it is not bound.
         */
        @Nullable
        StateTreeText boundTo(String path);

        /**
         * Unreal's {@code Formatting} argument: how the asker shows what it is told. Rich text — our editor draws every part
         * in its style — so only a node that answers in its own words reads it (a graph's Get Description).
         */
        default StateTreeTypes.NodeFormatting formatting() {
            return StateTreeTypes.NodeFormatting.RICH_TEXT;
        }
    }

    /**
     * Unreal's {@code OnBindingChanged} ({@code StateTreeNodeBase.h}, editor only): a binding to one of this node's properties
     * was made ({@code source} its source) or removed ({@code source} the empty path), so a node can follow what it is bound
     * to, as Enum Compare takes on the bound enum. {@code instanceData} is the node's data as edited.
     */
    public void onBindingChanged(
            UUID id,
            @Nullable Object instanceData,
            PropertyBindingPath source,
            PropertyBindingPath target,
            BindingLookup lookup) {}

    /** Unreal's {@code IStateTreeBindingLookup}: what an edited tree says of a binding's source. */
    public interface BindingLookup {
        /** The type at the end of {@code path}, or null when it does not lead anywhere — Unreal's leaf property. */
        @Nullable
        StateTreePropertyType leafType(PropertyBindingPath path);
    }

    public int nodeIndex() {
        return nodeIndex;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "(" + name + ")";
    }
}
