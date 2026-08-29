package com.lowdragmc.entitystudio.client.uitest.mp;

import com.lowdragmc.entitystudio.gui.editor.example.InputExample;
import org.jetbrains.annotations.Nullable;

/**
 * The controls the multi-client fixtures point at, written into <b>this client's</b> library.
 *
 * <p>⚠️ <b>A class of its own, and client-only, because {@code EsMpFixtures} is loaded by the
 * dedicated server too.</b> {@link InputExample} writes through the editor's asset library, which
 * only a client has; naming it from a class the server loads would resolve on the server and fail.
 * The fixture reaches this behind a dist check, so the reference is never executed there.
 *
 * <p>⚠️ <b>And the server not having them is correct, not a gap.</b> A script runs on the machine
 * producing input and nowhere else — the server simulates from the request it is sent. So the
 * server's copy of the fixture prefab carries an empty script reference and never notices.
 */
public final class MpInputAssets {

    private static InputExample.Built built;

    private MpInputAssets() {
    }

    /**
     * The actions, context and script, built once per process.
     *
     * <p>Memoised because the fixtures are installed once per scenario and each build writes new
     * assets into the library — five scenarios would otherwise leave five copies of everything,
     * under names the library has disambiguated, and the prefab would point at whichever was last.
     */
    @Nullable
    public static InputExample.Built get() {
        if (built == null) {
            built = InputExample.build("MpControls");
        }
        return built;
    }
}
