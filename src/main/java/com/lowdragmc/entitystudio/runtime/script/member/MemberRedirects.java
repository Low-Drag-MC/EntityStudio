package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.TypeConstant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>A saved node of a class this build no longer has, loaded as the script member that replaced it</b> —
 * Unreal's core redirects ({@code CoreRedirects.h}: a class redirect for the node, pin redirects for what its
 * pins are called now), applied to the saved graph before it is read.
 *
 * <p>Without one the node is lost: LDLib2 finds no class by the saved name and builds nothing
 * ({@code GraphModel.deserializeAdditionalNBT}), and its wires and typed-in values go with it. With one it loads
 * as the {@code Call Function}, {@code Get} or {@code Set} node of the member, and its values and wires carry
 * over pin by pin — renamed where the member calls a pin something else. A wired pin the member has no
 * counterpart for (an old node's {@code Found}, say) keeps its wire on a placeholder, which the canvas shows,
 * and is said once.
 *
 * <p>Another mod retiring nodes of its own registers where they went the same way ({@link #register}).
 */
public final class MemberRedirects {

    /** Where one retired node class went. */
    public static final class Redirect {
        private final Class<?> owner;
        private final String member;
        private boolean set;
        private final Map<String, String> pins = new HashMap<>();

        private Redirect(Class<?> owner, String member) {
            this.owner = owner;
            this.member = member;
        }

        /** To a property's Set node, rather than its Get node. */
        public Redirect set() {
            set = true;
            return this;
        }

        /** The pin the old node called {@code old} is {@code now} on the member's node. */
        public Redirect pin(String old, String now) {
            pins.put(old, now);
            return this;
        }

        String pinNow(String old) {
            return pins.getOrDefault(old, old);
        }

        @Nullable
        Member resolve() {
            String ref = ScriptMembers.ref(owner, member);
            Member found = ScriptMembers.function(ref);
            return found != null ? found : ScriptMembers.property(ref);
        }
    }

    private static final Map<String, Redirect> REDIRECTS = new ConcurrentHashMap<>();

    private MemberRedirects() {
    }

    /**
     * Says that saved nodes of {@code nodeClass} — the binary name a graph stored — are the node of {@code owner}'s
     * script member {@code member} now. Pins keep their ids unless {@link Redirect#pin} says otherwise.
     */
    public static Redirect register(String nodeClass, Class<?> owner, String member) {
        Redirect redirect = new Redirect(owner, member);
        REDIRECTS.put(nodeClass, redirect);
        return redirect;
    }

    /**
     * Every registered redirect that goes nowhere, with why: a member this build does not have, a renamed pin its
     * node does not have, a Set of a property that has none — or a class that still exists, whose live nodes a
     * redirect would take over. Empty is the only right answer.
     */
    public static List<String> unresolved() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Redirect> entry : REDIRECTS.entrySet()) {
            String nodeClass = entry.getKey();
            Redirect redirect = entry.getValue();
            if (classExists(nodeClass)) {
                out.add(nodeClass + ": the class still exists");
            }
            Member member = redirect.resolve();
            if (member == null) {
                out.add(nodeClass + ": no member " + ScriptMembers.ref(redirect.owner, redirect.member));
                continue;
            }
            boolean set = redirect.set && member instanceof MemberProperty;
            if (redirect.set && !(member instanceof MemberProperty property && !property.readOnly())) {
                out.add(nodeClass + ": " + member.ref() + " cannot be set");
            }
            MemberNodes.Shape shape = MemberNodes.shapeOf(member, set);
            for (String now : redirect.pins.values()) {
                if (!shape.has(now)) {
                    out.add(nodeClass + ": " + member.ref() + " has no pin '" + now + "'");
                }
            }
        }
        out.sort(null);
        return out;
    }

    private static boolean classExists(String name) {
        try {
            Class.forName(name, false, MemberRedirects.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /**
     * A saved graph with every retired node — its local functions' included — rewritten as its member's; the
     * graph itself when it names none. Never changes the tag it is given, which may be a cached asset's.
     */
    public static CompoundTag apply(CompoundTag graph, HolderLookup.Provider provider) {
        if (REDIRECTS.isEmpty() || !namesRetired(graph)) {
            return graph;
        }
        CompoundTag copy = graph.copy();
        rewrite(copy, provider);
        return copy;
    }

    /** A graph's own lists sit one level down, under the serializer's {@code _additional}. */
    private static CompoundTag body(CompoundTag graph) {
        return graph.contains("_additional", Tag.TAG_COMPOUND) ? graph.getCompound("_additional") : graph;
    }

    private static boolean namesRetired(CompoundTag graph) {
        CompoundTag body = body(graph);
        ListTag nodes = body.getList("nodes", Tag.TAG_COMPOUND);
        for (int i = 0; i < nodes.size(); i++) {
            if (REDIRECTS.containsKey(nodes.getCompound(i).getString("nodeClass"))) {
                return true;
            }
        }
        ListTag functions = body.getList("localSubGraphs", Tag.TAG_COMPOUND);
        for (int i = 0; i < functions.size(); i++) {
            if (namesRetired(functions.getCompound(i))) {
                return true;
            }
        }
        return false;
    }

    /** A rewritten node: what it was, and what it is now. */
    private record Moved(String oldClass, Redirect redirect, Member member, MemberNodes.Shape shape) {
    }

    private static void rewrite(CompoundTag graph, HolderLookup.Provider provider) {
        CompoundTag body = body(graph);
        Map<UUID, Moved> moved = new HashMap<>();
        ListTag nodes = body.getList("nodes", Tag.TAG_COMPOUND);
        for (int i = 0; i < nodes.size(); i++) {
            CompoundTag node = nodes.getCompound(i);
            String oldClass = node.getString("nodeClass");
            Redirect redirect = REDIRECTS.get(oldClass);
            if (redirect == null) {
                continue;
            }
            Member member = redirect.resolve();
            if (member == null) {
                WarnOnce.warn("member-redirect-missing:" + oldClass, "a saved script uses {}, which was replaced by "
                                + "{}#{} — a member this build does not have, so the node is dropped",
                        simpleName(oldClass), redirect.owner.getName(), redirect.member);
                continue;
            }
            boolean set = member instanceof MemberProperty && redirect.set;
            Class<?> nodeClass = member instanceof MemberFunction ? MemberNodes.CallFunction.class
                    : set ? MemberNodes.SetProperty.class : MemberNodes.GetProperty.class;
            node.putString("nodeClass", nodeClass.getName());
            CompoundTag constants = child(child(node, "_additional"), "inputConstants");
            CompoundTag renamed = new CompoundTag();
            for (String key : constants.getAllKeys()) {
                renamed.put(redirect.pinNow(key), constants.get(key));
            }
            // an option is saved as the value of its own pin, which LDLib2 names with a prefix
            renamed.put(NodeOption.PORT_ID_PREFIX + MemberNodes.MEMBER_OPTION, memberConstant(member.ref(), provider));
            node.getCompound("_additional").put("inputConstants", renamed);
            UUID uid = uidOf(node);
            if (uid != null) {
                moved.put(uid, new Moved(oldClass, redirect, member, MemberNodes.shapeOf(member, set)));
            }
        }
        if (!moved.isEmpty()) {
            ListTag wires = body.getList("wires", Tag.TAG_COMPOUND);
            for (int i = 0; i < wires.size(); i++) {
                CompoundTag wire = wires.getCompound(i);
                if (wire.contains("_additional", Tag.TAG_COMPOUND)) {
                    // a wire finds its ends again by node and pin id when the pin's uid no longer matches, which
                    // it will not where the type changed — so the id is the one to rename
                    renameEnd(wire.getCompound("_additional"), "from", moved);
                    renameEnd(wire.getCompound("_additional"), "to", moved);
                }
            }
        }
        ListTag functions = body.getList("localSubGraphs", Tag.TAG_COMPOUND);
        for (int i = 0; i < functions.size(); i++) {
            rewrite(functions.getCompound(i), provider);
        }
    }

    private static void renameEnd(CompoundTag wire, String side, Map<UUID, Moved> moved) {
        if (!wire.hasUUID(side + "NodeUid")) {
            return;
        }
        Moved node = moved.get(wire.getUUID(side + "NodeUid"));
        if (node == null) {
            return;
        }
        String old = wire.getString(side + "PortId");
        String now = node.redirect().pinNow(old);
        wire.putString(side + "PortId", now);
        if (!node.shape().has(now)) {
            WarnOnce.warn("member-redirect-pin:" + node.oldClass() + ":" + old, "a saved script's {} node is {} now, "
                            + "which has no '{}' pin — its wire is kept on a placeholder to connect elsewhere",
                    simpleName(node.oldClass()), node.member().ref(), old);
        }
    }

    private static CompoundTag child(CompoundTag parent, String key) {
        if (!parent.contains(key, Tag.TAG_COMPOUND)) {
            parent.put(key, new CompoundTag());
        }
        return parent.getCompound(key);
    }

    /** A node's uid, which the serializer writes as text. */
    @Nullable
    private static UUID uidOf(CompoundTag node) {
        if (node.hasUUID("uid")) {
            return node.getUUID("uid");
        }
        try {
            return UUID.fromString(node.getString("uid"));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The member option, saved as the node would save it. */
    private static CompoundTag memberConstant(String ref, HolderLookup.Provider provider) {
        TypeConstant constant = new TypeConstant();
        constant.init(TypeHandles.STRING);
        constant.setValue(ref);
        return TypeConstant.serializeConstant(constant, provider);
    }

    private static String simpleName(String binaryName) {
        return binaryName.substring(Math.max(binaryName.lastIndexOf('.'), binaryName.lastIndexOf('$')) + 1);
    }
}
