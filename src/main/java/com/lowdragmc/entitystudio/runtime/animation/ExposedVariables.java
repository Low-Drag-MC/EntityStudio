package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.runtime.eventgraph.EsVariableDeclarationModel;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.TypeConstant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The blueprint's exposed variables, as the component needs to see them — design doc 39 §6.
 *
 * <p>A component that has been given a blueprint wants to offer the author a row per variable it
 * may override: a name, a type, and what the value is when nobody overrides it. It wants that
 * before anything is running — in the prefab editor, with no entity, no skeleton and no graph
 * instance — which rules out reading it off a live {@code AnimGraphInstance}, the way the
 * component's live-poke rows do.
 *
 * <p>A projection, not a second variable table (the ABP's old {@code variables} list was deleted
 * for being one beside the blackboard): like the {@code ir} segment to the graphs, it is written by
 * the editor from the blackboard on every save, never edited, never read back into the document.
 * The blackboard stays the single place a variable is declared.
 *
 * <p>Rejected: reading the declarations off the Event Graph's model, which does carry them. That
 * makes an author's Inspector rows depend on deserialising a whole graph — and on that graph having
 * loaded at all, a state the runtime already tolerates and logs.
 *
 * <p>Not carried: the float defaults and the parameter-block layout are the {@code ir} segment's.
 * This is read by the Inspector and the override applier, not by the compiler.
 */
public final class ExposedVariables {

    /**
     * The key this projection is stored under, and the asset type that stores it. Here rather than
     * only on {@code AnimationBlueprintResource}, because a dedicated server has to read the segment
     * and cannot load the editor's resource classes at all.
     */
    public static final String SEGMENT = "exposed";

    public static final String ASSET_TYPE = "es_abp";

    private static final String NAME = "name";
    private static final String TYPE = "type";
    private static final String DEFAULT = "default";
    /** Whether the author ticked "Instance Editable" — {@link VariableScope#EXPOSED}. */
    private static final String EXPOSED = "exposed";
    /** Whether the author ticked "Replicate" (design doc 39 §7). Absent means no. */
    private static final String REPLICATED = "replicated";

    private ExposedVariables() {}

    /**
     * The names an author asked to replicate — empty when nobody asked, which is the default.
     *
     * <p>Off unless ticked, for every variable, whatever the asset's age — Unreal's rule: a variable
     * is the graph's own until an author says otherwise. A fallback for assets without the projection
     * ("every number goes") was removed because it made the default depend on when the asset was last
     * saved: a regenerated blueprint and one from an older file disagreed side by side in one editor,
     * with nothing on screen to say why.
     *
     * <p>Independent of {@link #EXPOSED}. Scope says who may edit a variable from outside;
     * replication says who needs to be told its value. A sword's {@code Armed} is nobody's to edit
     * and still has to reach the other client, because only the server knows the blade came out.
     */
    public static Set<String> replicatedNames(@Nullable ListTag list) {
        Set<String> names = new LinkedHashSet<>();
        if (list == null) {
            return names;
        }
        for (int i = 0; i < list.size(); i++) {
            if (!(list.get(i) instanceof CompoundTag tag)) {
                continue;
            }
            String name = tag.getString(NAME);
            if (!name.isEmpty() && tag.getBoolean(REPLICATED)) {
                names.add(name);
            }
        }
        return names;
    }

    /**
     * Writes every declaration, in blackboard order, each carrying its own scope.
     *
     * <p>All of them, not only the exposed ones — the two flags are orthogonal and this segment
     * carries both. A variable is local until an author says otherwise, so skipping local ones would
     * take their Replicate tick out of the file with them: a sword's {@code Armed} is local — nothing
     * outside the graph sets it — and still has to reach the other client.
     *
     * <p>Who reads what: {@link #read} filters to exposed, because that is the Inspector's question;
     * {@link #replicatedNames} ignores scope entirely, because that is the wire's.
     */
    public static ListTag write(List<? extends VariableDeclarationModelBase> declarations) {
        ListTag list = new ListTag();
        for (VariableDeclarationModelBase declaration : declarations) {
            CompoundTag tag = new CompoundTag();
            tag.putBoolean(EXPOSED, declaration.getScope() == VariableScope.EXPOSED);
            tag.putString(NAME, declaration.getName());
            tag.putString(TYPE, declaration.getDataTypeHandle().getIdentification());
            // Written whether true or false; an absent key also reads as false (replicatedNames).
            tag.putBoolean(
                    REPLICATED,
                    EsVariableDeclarationModel.isReplicated(declaration)
                            && EsVarTypes.canReplicate(declaration.getDataTypeHandle()));
            Constant initial = declaration.getInitializationModel();
            if (initial != null) {
                // May fail for a type with no codec, a normal outcome rather than an error: such a
                // variable has no authored default, as it has no Inspector row. The declaration
                // still travels, so the graph still has the slot.
                try {
                    tag.put(DEFAULT, TypeConstant.serializeConstant(initial, ESRegistries.lookup()));
                } catch (Exception ignored) {
                    // no authored default; the type's own default stands
                }
            }
            list.add(tag);
        }
        return list;
    }

    /**
     * Rebuilds the {@link VariableScope#EXPOSED} declarations, detached from any graph.
     *
     * <p>The filter is here rather than in {@link #write}: the file carries every variable so the
     * Replicate ticks survive, and this is the half of it the Inspector asks for. A row for a local
     * variable would be an offer to break the graph from outside.
     *
     * <p>Real {@link VariableDeclarationModel}s rather than a shape of our own, because
     * {@code ScriptVariableKinds} — which already knows how to store, save, resolve and draw a value
     * of any type LDLib2 knows — takes one. A parallel description here would be the fourth
     * reimplementation of that registry (doc 39 §4.4), the previous three deleted for exactly that.
     *
     * <p>A declaration with no graph model is fine: the only things asked of it are its name, its
     * type handle and its initialization value, all of which are plain fields.
     */
    public static List<VariableDeclarationModelBase> read(ListTag list) {
        List<VariableDeclarationModelBase> declarations = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            if (!(list.get(i) instanceof CompoundTag tag)) {
                continue;
            }
            if (!tag.getBoolean(EXPOSED)) {
                continue;
            }
            String name = tag.getString(NAME);
            String typeId = tag.getString(TYPE);
            if (name.isEmpty() || typeId.isEmpty()) {
                continue;
            }
            TypeHandle handle = TypeHandle.create(typeId);
            if (!handle.isValid()) {
                continue;
            }
            VariableDeclarationModel declaration = new VariableDeclarationModel();
            declaration.setName(name);
            // Handle first: setDataTypeHandle clears the initialization model, so seeding the value
            // before the type would throw it away and leave every row on the type's own zero.
            declaration.setDataTypeHandle(handle);
            declaration.setScope(VariableScope.EXPOSED);
            declaration.setInitializationModel(defaultOf(tag, handle));
            declarations.add(declaration);
        }
        return declarations;
    }

    private static Constant defaultOf(CompoundTag tag, TypeHandle handle) {
        Tag saved = tag.get(DEFAULT);
        if (saved instanceof CompoundTag compound) {
            try {
                Constant constant = TypeConstant.deserializeConstant(compound, ESRegistries.lookup());
                if (constant != null) {
                    return constant;
                }
            } catch (Exception ignored) {
                // the mod that defined the type is gone, or its codec changed shape
            }
        }
        // No authored default, or one nothing can decode: the type's own. Never null — the row
        // reads its value straight off this, and LDLib2's accessors dereference what they are given.
        Constant constant = new TypeConstant();
        constant.init(handle);
        return constant;
    }
}
