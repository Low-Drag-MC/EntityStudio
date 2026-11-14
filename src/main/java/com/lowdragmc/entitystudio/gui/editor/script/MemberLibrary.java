package com.lowdragmc.entitystudio.gui.editor.script;

import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.MemberProperty;
import com.lowdragmc.entitystudio.runtime.script.member.MemberStruct;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.ItemLibrary;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.ItemLibraryItem;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.NodeModelLibraryItem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * One menu entry per script member — Unreal's action database, which makes a spawner for every callable function and a
 * Get and a Set for every visible property ({@code AddClassFunctionActions}, {@code AddClassPropertyActions}), all of
 * them the same few node classes. Each entry places a {@code Call Function}, {@code Get} or {@code Set} already pointed
 * at its member, so the node arrives with its pins.
 *
 * <p>Entries go into the folder their member names — the same folders the hand-written nodes are in, so a
 * collider's functions sit beside the collision nodes. Dragging a wire off a pin offers the entries whose
 * target takes it, which the library works out from the entries themselves; nothing here has to.
 */
public final class MemberLibrary {

    private MemberLibrary() {}

    /** Adds the entries of every member a graph of {@code graphType} can place to the library's node tree. */
    public static void addTo(ItemLibrary library, Class<?> graphType) {
        TreeNode<ItemLibraryItem, Void> root = library.nodeTree.getRoot();
        if (root == null) {
            return;
        }
        for (Map.Entry<String, List<Member>> category :
                ScriptMembers.byCategory(graphType).entrySet()) {
            Class<?> owner = category.getValue().getFirst().owner();
            // a class that names no folder has one of its own, called what the class is called
            Component className =
                    category.getKey().equals(ScriptMembers.defaultCategory(owner)) ? MemberDocs.name(owner) : null;
            TreeNode<ItemLibraryItem, Void> folder = folder(root, category.getKey(), className);
            List<Entry> entries = entries(category.getValue());
            // two members of one title in one folder — Get Overlapping Actors on a volume and on a body — are told
            // apart by what they are called on, as Unreal's menu says "Target is …"
            Map<String, Integer> titles = new HashMap<>();
            for (Entry entry : entries) {
                titles.merge(entry.title().getString(), 1, Integer::sum);
            }
            for (Entry entry : entries) {
                Component shown = titles.get(entry.title().getString()) > 1
                        ? entry.title()
                                .copy()
                                .append(" (")
                                .append(MemberDocs.name(entry.member().owner()))
                                .append(")")
                        : entry.title();
                NodeModelLibraryItem item = new NodeModelLibraryItem(
                        entry.member().ref(), data -> MemberNodes.create(data, entry.member(), entry.set()));
                item.setDisplayName(shown);
                item.setSearchableName(MemberDocs.searchTerms(entry.member(), shown));
                folder.createChild(item);
            }
        }
        library.nodeTree.setRoot(root);
    }

    private record Entry(Member member, boolean set, Component title) {}

    private static List<Entry> entries(List<Member> members) {
        List<Entry> out = new ArrayList<>();
        for (Member member : members) {
            switch (member) {
                case MemberFunction function -> out.add(new Entry(function, false, MemberDocs.title(function)));
                case MemberProperty property -> {
                    out.add(new Entry(property, false, MemberDocs.getTitle(property)));
                    if (!property.readOnly()) {
                        out.add(new Entry(property, true, MemberDocs.setTitle(property)));
                    }
                }
                case MemberStruct struct -> out.add(new Entry(struct, false, MemberDocs.breakTitle(struct)));
            }
        }
        return out;
    }

    /**
     * The folder for {@code category} — {@code a/b} is a folder in a folder — made when the tree has none yet.
     * Found by the path LDLib2 gives the hand-written nodes' folders ({@code ItemLibrary.getNodeGroupPath}, which is
     * private): the two must stay the same, or a member lands in a second folder of the same name.
     *
     * @param className what the last folder is called when it is a class's own, not a lang key
     */
    private static TreeNode<ItemLibraryItem, Void> folder(
            TreeNode<ItemLibraryItem, Void> root, String category, @Nullable Component className) {
        TreeNode<ItemLibraryItem, Void> at = root;
        StringBuilder path = new StringBuilder();
        String[] parts = category.split("/");
        for (int i = 0; i < parts.length; i++) {
            String segment = parts[i].strip();
            if (segment.isEmpty()) {
                continue;
            }
            if (!path.isEmpty()) {
                path.append('/');
            }
            path.append(segment);
            String wanted = path.toString();
            Component shown = className != null && i == parts.length - 1 ? className : Component.translatable(segment);
            TreeNode<ItemLibraryItem, Void> found = null;
            for (TreeNode<ItemLibraryItem, Void> child : at.getChildren()) {
                if (wanted.equals(child.getKey().getPath())) {
                    found = child;
                    break;
                }
            }
            if (found == null) {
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
