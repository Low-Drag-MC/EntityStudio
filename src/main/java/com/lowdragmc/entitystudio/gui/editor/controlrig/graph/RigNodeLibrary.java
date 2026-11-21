package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitFactory;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.ItemLibrary;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.ItemLibraryItem;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.NodeModelLibraryItem;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * What a rig graph's Add Node menu offers: an entry for every node of the node library under its category, one for
 * each of the graph's own (the branch, the loops, the events), and one to read or set each variable and to call
 * each function the rig has. Every entry makes the one node class there is ({@link RigGraphNode}) and tells it what
 * it is.
 *
 * <p>Read from the tables each time a graph is loaded, so a node somebody registers is in the menu with nothing
 * written for it, and a variable added since is too.
 */
public final class RigNodeLibrary {

    private RigNodeLibrary() {}

    private static final String FLOW = "Flow Control";
    private static final String EVENTS = "Events";
    private static final String VARIABLES = "Variables";
    private static final String FUNCTIONS = "Functions";

    /** Adds every entry to a library's node tree, for a node placed in {@code graph}. */
    public static void addTo(ItemLibrary library, RigEditorGraph graph) {
        TreeNode<ItemLibraryItem, Void> root = library.nodeTree.getRoot();
        if (root == null) {
            return;
        }
        List<RigUnitInfo> units = new ArrayList<>(RigUnits.all());
        units.sort(Comparator.comparing(RigUnitInfo::category).thenComparing(RigUnitInfo::name));
        for (RigUnitInfo unit : units) {
            if (unit.isDeprecated()) {
                continue;
            }
            entry(
                    folder(root, unit.category()),
                    "unit:" + unit.id(),
                    RigGraphNode.unitName(unit.id()),
                    unit.name() + " " + unit.keywords() + " " + unit.id(),
                    RigNodeKinds.UNIT,
                    unit.id(),
                    0);
        }
        List<RigUnitFactory> families = new ArrayList<>(RigUnits.factories());
        families.sort(Comparator.comparing(RigUnitFactory::category).thenComparing(RigUnitFactory::name));
        for (RigUnitFactory family : families) {
            // not yet told a type: the node shows the choice, and has its pins once it is made
            entry(
                    folder(root, family.category()),
                    "unit:" + family.id(),
                    RigGraphNode.unitName(family.id()),
                    family.name() + " " + family.id(),
                    RigNodeKinds.UNIT,
                    family.id(),
                    0);
        }

        TreeNode<ItemLibraryItem, Void> flow = folder(root, FLOW);
        own(flow, RigNodeKinds.BRANCH, 0, "if then else condition");
        own(flow, RigNodeKinds.SEQUENCE, 2, "then order");
        own(flow, RigNodeKinds.FOR_LOOP, 0, "loop repeat count");
        own(flow, RigNodeKinds.FOR_EACH, 0, "loop array element");
        own(flow, RigNodeKinds.BREAK, 0, "loop leave stop");
        own(flow, RigNodeKinds.CONTINUE, 0, "loop next skip");
        own(flow, RigNodeKinds.IF, 0, "choose value condition");
        own(flow, RigNodeKinds.SELECT, 2, "choose value index");
        own(flow, RigNodeKinds.SWITCH, 2, "case index enum");
        own(flow, RigNodeKinds.RUN_ONCE, 0, "first time once");
        own(flow, RigNodeKinds.TIMER, 0, "time duration count");
        own(flow, RigNodeKinds.MAKE_ARRAY, 2, "list values");

        TreeNode<ItemLibraryItem, Void> events = folder(root, EVENTS);
        for (String event : List.of(
                RigEvents.CONSTRUCTION,
                RigEvents.POST_CONSTRUCTION,
                RigEvents.PRE_FORWARDS_SOLVE,
                RigEvents.FORWARDS_SOLVE,
                RigEvents.POST_FORWARDS_SOLVE,
                RigEvents.BACKWARDS_SOLVE,
                RigEvents.INTERACTION)) {
            entry(
                    events,
                    "event:" + event,
                    RigGraphNode.eventName(event),
                    event + " event",
                    RigNodeKinds.EVENT,
                    event,
                    0);
        }
        if (graph.function().isEmpty()) {
            entry(
                    events,
                    "event:custom",
                    Component.translatable("es.rig.node.custom_event"),
                    "custom user event",
                    RigNodeKinds.EVENT,
                    "My Event",
                    0);
        }
        entry(
                events,
                "invoke",
                Component.translatable("es.rig.node.invoke"),
                "run event invoke",
                RigNodeKinds.INVOKE,
                "",
                0);

        addOwn(root, graph);
        library.nodeTree.setRoot(root);
    }

    /**
     * Makes the entries that are the rig's own, a node to read and one to set each variable and one to call each
     * function, what the rig has now. The rest of the menu is the node library's and does not change while the game
     * runs; these change whenever the author adds, renames or removes one.
     */
    public static void refresh(ItemLibrary library, RigEditorGraph graph) {
        TreeNode<ItemLibraryItem, Void> root = library.nodeTree.getRoot();
        if (root == null) {
            return;
        }
        for (String own : List.of(VARIABLES, FUNCTIONS)) {
            TreeNode<ItemLibraryItem, Void> folder = folder(root, own);
            for (TreeNode<ItemLibraryItem, Void> child : List.copyOf(folder.getChildren())) {
                folder.removeChild(child);
            }
        }
        addOwn(root, graph);
        library.nodeTree.setRoot(root);
    }

    /**
     * What the rig's own entries depend on, as something to compare: a menu made for one is the menu for another
     * that is equal to it.
     */
    public static Object ownEntries(RigEditorGraph graph) {
        List<String> functions = new ArrayList<>();
        for (RigGraph.Function function : graph.host().functions()) {
            functions.add(function.name());
        }
        List<String> variables = new ArrayList<>();
        for (RigVariables.Variable variable : graph.host().variables()) {
            variables.add(variable.name());
        }
        return List.of(variables, functions, graph.function());
    }

    private static void addOwn(TreeNode<ItemLibraryItem, Void> root, RigEditorGraph graph) {
        TreeNode<ItemLibraryItem, Void> variables = folder(root, VARIABLES);
        for (RigVariables.Variable variable : graph.host().variables()) {
            entry(
                    variables,
                    "get:" + variable.name(),
                    Component.translatable("es.rig.node.get_variable.named", variable.name()),
                    "get " + variable.name(),
                    RigNodeKinds.GET_VARIABLE,
                    variable.name(),
                    0);
            entry(
                    variables,
                    "set:" + variable.name(),
                    Component.translatable("es.rig.node.set_variable.named", variable.name()),
                    "set " + variable.name(),
                    RigNodeKinds.SET_VARIABLE,
                    variable.name(),
                    0);
        }

        TreeNode<ItemLibraryItem, Void> functions = folder(root, FUNCTIONS);
        for (RigGraph.Function function : graph.host().functions()) {
            // a function may not reach itself
            if (!function.name().equals(graph.function())) {
                entry(
                        functions,
                        "call:" + function.name(),
                        Component.literal(function.name()),
                        "call " + function.name(),
                        RigNodeKinds.CALL,
                        function.name(),
                        0);
            }
        }
    }

    /**
     * A menu entry for one node a drop makes ({@link RigDropNodes}), to put it down with as a node chosen from the
     * menu is put down: the canvas's own command, which its Undo takes back. What the drop names is on the node's
     * pin when the node is made.
     */
    public static NodeModelLibraryItem itemFor(RigDropNodes.Offer offer) {
        NodeModelLibraryItem item = new NodeModelLibraryItem("drop:" + offer.kind() + ":" + offer.ref(), data -> {
            var made = CustomGraphModelImpl.createNodeFromData(data, RigGraphNode.class);
            if (made instanceof NodeModel node) {
                RigGraphAuthoring.describe(node, offer.kind(), offer.ref(), List.of(), 0);
                if (offer.pin() != null && offer.value() != null) {
                    RigGraphAuthoring.setPin(node, offer.pin(), offer.value());
                }
            }
            return made;
        });
        item.setDisplayName(offer.label());
        return item;
    }

    private static void own(TreeNode<ItemLibraryItem, Void> folder, String kind, int count, String keywords) {
        Component name = Component.translatable("es.rig.node." + kind);
        entry(folder, "kind:" + kind, name, kind.replace('_', ' ') + " " + keywords, kind, "", count);
    }

    private static void entry(
            TreeNode<ItemLibraryItem, Void> folder,
            String id,
            Component name,
            String search,
            String kind,
            String ref,
            int count) {
        NodeModelLibraryItem item = new NodeModelLibraryItem(id, data -> {
            var made = CustomGraphModelImpl.createNodeFromData(data, RigGraphNode.class);
            if (made instanceof NodeModel node) {
                RigGraphAuthoring.describe(node, kind, ref, List.of(), count);
            }
            return made;
        });
        item.setDisplayName(name);
        item.setSearchableName(name.getString() + " " + search);
        folder.createChild(item);
    }

    /**
     * The folder for a category, made when the tree has none yet: {@code Math|Vector} is a folder in a folder.
     * Named for the category as it is written, or in the language being read when somebody has written it there.
     */
    private static TreeNode<ItemLibraryItem, Void> folder(TreeNode<ItemLibraryItem, Void> root, String category) {
        TreeNode<ItemLibraryItem, Void> at = root;
        StringBuilder path = new StringBuilder();
        for (String part : category.split("[|/]")) {
            String segment = part.strip();
            if (segment.isEmpty()) {
                continue;
            }
            if (!path.isEmpty()) {
                path.append('/');
            }
            path.append(segment);
            String wanted = path.toString();
            TreeNode<ItemLibraryItem, Void> found = null;
            for (TreeNode<ItemLibraryItem, Void> child : at.getChildren()) {
                if (wanted.equals(child.getKey().getPath())) {
                    found = child;
                    break;
                }
            }
            if (found == null) {
                Component shown = Component.translatableWithFallback(
                        "es.rig.category."
                                + wanted.toLowerCase().replace(' ', '_').replace('/', '.'),
                        segment);
                found = at.createChild(new ItemLibraryItem()
                        .setPath(wanted)
                        .setIcon(Icons.FOLDER)
                        .setDisplayName(shown)
                        .setSearchableName(shown.getString() + " " + segment));
            }
            at = found;
        }
        return at;
    }
}
