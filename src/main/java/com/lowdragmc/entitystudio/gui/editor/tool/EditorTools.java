package com.lowdragmc.entitystudio.gui.editor.tool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * The tools every editor's Tools menu lists, in the order they were registered, and the settings each keeps for the
 * session.
 *
 * <p>Settings for the session and no longer: a tool keeps nothing of its own, yet reopening one should not undo the
 * choices made a minute ago. Unreal keeps a tool's properties the same way, in a cache in a transient package that is
 * gone when the editor closes ({@code UInteractiveTool::SaveProperties}).
 */
public final class EditorTools {

    private static final List<EditorTool> TOOLS = new ArrayList<>();
    private static final Map<String, Object> SETTINGS = new ConcurrentHashMap<>();

    private EditorTools() {}

    /** Adds {@code tool} to every editor's Tools menu; a second tool under the same id is refused. */
    public static synchronized void register(EditorTool tool) {
        if (byId(tool.id()) != null) {
            throw new IllegalArgumentException("a tool is already registered as " + tool.id());
        }
        TOOLS.add(tool);
    }

    public static synchronized List<EditorTool> all() {
        return Collections.unmodifiableList(new ArrayList<>(TOOLS));
    }

    @Nullable
    public static synchronized EditorTool byId(String id) {
        for (EditorTool tool : TOOLS) {
            if (tool.id().equals(id)) {
                return tool;
            }
        }
        return null;
    }

    /**
     * The settings {@code tool} keeps for the session: the same object every time it is asked in this game session,
     * made by {@code fresh} the first time.
     */
    @SuppressWarnings("unchecked")
    public static <T> T settings(EditorTool tool, Supplier<T> fresh) {
        return (T) SETTINGS.computeIfAbsent(tool.id(), id -> fresh.get());
    }
}
