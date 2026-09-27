package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import java.util.List;

/**
 * <b>UI a component puts over the viewport while its object is selected</b> — a camera's picture in
 * picture, and whatever else a component has to show the author that is a panel rather than a line
 * in the scene.
 *
 * <p>Unity's transient Scene view overlays ({@code ITransientOverlay}: drawn only while something
 * asks for it, such as a component being selected) and Unreal's actor previews
 * ({@code UActorComponent::GetEditorPreviewInfo} / {@code GetCustomEditorPreviewWidget}, shown by
 * {@code SLevelViewport::PreviewSelectedCameraActors}) are the same idea: the component supplies the
 * content, the viewport decides when it is on screen, where it goes and what frames it.
 *
 * <p>The fourth layer of the split {@link IComponentGizmo} describes, and on the same side of it:
 *
 * <pre>
 * runtime/prefab/ESComponent             data. Both sides. Names no client type.
 * client/prefab/IComponentDrawer         how it looks IN THE GAME.
 * gui/editor/prefab/IComponentGizmo      what it draws in the scene FOR THE AUTHOR, and what a click hits.
 * gui/editor/prefab/IComponentOverlay    what it puts OVER the scene for the author, while selected.
 * </pre>
 *
 * <p>Registered against a component type in {@link ComponentOverlays} — an add-on's component gets
 * an overlay by registering one, with nothing here or in the viewport to edit. Stateless like the
 * gizmos: {@link #create} is called once per overlay shown, and whatever it builds is that one
 * overlay's own.
 *
 * @param <T> the component type this overlays
 */
public interface IComponentOverlay<T extends ESComponent> {

    /**
     * Builds what goes in the frame, for one component on one object in one viewport.
     *
     * <p>Called when the overlay comes on screen — its object selected, or its frame pinned — and the
     * element is removed when it goes. The viewport provides the frame around it: the object's name
     * and the pin. ⚠️ So the content should read the component on every frame rather than copy it
     * now: it stays up while the author edits.
     */
    UIElement create(T component, ESObject owner, OverlayContext context);

    /**
     * Switches of this overlay's own, listed under its entry in the viewport's Overlays menu next to
     * the one that shows or hides it. Preferences, like the gizmos' — about how an author works, not
     * about one prefab.
     */
    default List<PreviewOptionsMenu.Option> options() {
        return List.of();
    }
}
