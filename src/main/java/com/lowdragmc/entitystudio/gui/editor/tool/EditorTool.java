package com.lowdragmc.entitystudio.gui.editor.tool;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;

/**
 * One kind of tool in the editor's Tools menu: something that works on what is open and selected and keeps nothing
 * of its own — the colliders it generates are written into the document, as any edit is, and its settings live for
 * the session only ({@link EditorTools#settings}). Unreal's interactive tools (a builder that says whether it can run
 * on the selection, a tool that does its work and is gone) and Unity's editor tools are the same idea.
 *
 * <p>Registered once ({@link EditorTools#register}); every editor's Tools menu lists every registered tool.
 */
public interface EditorTool {

    /** Unique among tools, {@code namespace:path}; also its view's name, which is what a saved layout docks it by. */
    String id();

    /** The lang key of its name, in the menu and on its tab. */
    String name();

    IGuiTexture icon();

    /**
     * Whether it has anything to work on in {@code context}: one it cannot open is listed dimmed, so that it is seen
     * to exist (Unreal's {@code CanBuildTool}). Asked again whenever the menu opens; an open tool that stops having
     * anything to work on says so in its view rather than closing.
     */
    boolean canOpen(ToolContext context);

    /** Its view, made each time it is opened. */
    ToolView open(ToolContext context);
}
