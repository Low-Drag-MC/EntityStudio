package com.lowdragmc.entitystudio.gui.editor;

/**
 * The editor's global simulation gate — Unreal's Play-In-Editor line, drawn across the Scene.
 *
 * <p>Before this existed every {@code AnimationBlueprintComponent} and {@code AnimationComponent}
 * in the open prefab advanced itself every frame, forever, with no way to stop: a hierarchy with
 * several animated objects was just several animations running at once and no notion of "the
 * scene is not running". Unreal's level viewport does not tick Animation Blueprints until you
 * Simulate/PIE, and this is the same idea: <b>stopped is the editing state</b>, so the default is
 * off and the scene shows the bind pose.
 *
 * <p>Deliberately NOT applied to the blueprint editor's own preview — that viewport is Persona's,
 * it owns its own transport and is always live while open.
 */
public final class ESPlayback {

    private static boolean playing;

    private ESPlayback() {
    }

    /** Whether the Scene should be advancing animation this frame. */
    public static boolean isPlaying() {
        return playing;
    }

    public static void setPlaying(boolean playing) {
        ESPlayback.playing = playing;
    }

    public static void toggle() {
        playing = !playing;
    }
}
