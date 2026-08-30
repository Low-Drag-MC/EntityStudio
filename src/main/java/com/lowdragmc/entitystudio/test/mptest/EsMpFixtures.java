package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import net.minecraft.resources.ResourceLocation;

/**
 * <b>The prefabs the multi-process scenarios run against, authored into whichever process asks.</b>
 *
 * <p>Each of the three processes in a {@code runMpTest} gets its own {@code runs/<name>} directory,
 * and they all start <b>empty</b>: no asset library, no prefabs, no editor layout. So the question
 * "who has the prefab" is not something to arrange around — it is the first thing the harness makes
 * you answer, and it has two possible answers:
 *
 * <ol>
 *   <li><b>Copy this machine's library into the run directories.</b> Rejected. The solo suite
 *       already leans on {@code runs/client/ldlib2} — a folder that is in nobody's clone but mine —
 *       and it has cost us once already: eight scenarios were green only because of an editor
 *       layout file that was not in the repository, and renaming a project type revealed that they
 *       would have failed on any other machine. A second test suite built the same way would be a
 *       second thing that passes here and nowhere else.</li>
 *   <li><b>Author it, in code, in every process.</b> What this class does. The tree is a handful of
 *       components and no geometry, so it is fully described by the code below and comes out
 *       byte-identical on all three sides. It goes through {@link PrefabLoader#write}, so what each
 *       side then loads is a <b>real {@code .esprefab} file resolved through the real mapping</b> —
 *       not an in-memory {@code PrefabAssets.Resolver} of the kind the GameTests install, which
 *       would route around the exact distribution question a dedicated server exists to ask.</li>
 * </ol>
 *
 * <p><b>Deliberately no mesh, no skeleton and no animation graph.</b> Those need a {@code .glb},
 * which is a binary nobody has checked in, and which is a second and much larger distribution
 * problem (see {@code ServerPrefabAssets}: geometry is client-only by design, prefab files are not).
 * What is under test here is where a body <i>points</i>, and a player's own vanilla model is turned
 * by {@code yBodyRot} — which our mover writes — so the visible evidence needs no assets at all.
 *
 * <p><b>The leash is authored, not set at runtime.</b> {@code MoveSettings.bodyLookLeash} rides
 * inside the component's persisted data, so writing two prefabs that differ only in that number is
 * how a scenario switches control schemes. Reaching into {@code mover.settings()} on one side (as
 * the solo scenario does, because it has only one side to reach into) would have the client
 * predicting a different rule from the one the server applies, and the symptom of that is a
 * correction every tick rather than anything about orientation.
 */
public final class EsMpFixtures {

    /**
     * Welded to the camera: the body never lags the look, so pressing A is a pure sideways step and
     * the strafe axis of a 2D blend space is fully reachable.
     */
    public static final ResourceLocation STRAFE_LOCKED = PrefabLoader.defaultId("mp_strafe_locked");

    /** Free: the body always turns to face where it is travelling, so pressing A turns the body. */
    public static final ResourceLocation STRAFE_FREE = PrefabLoader.defaultId("mp_strafe_free");

    /** The mount id the scenarios attach under. */
    public static final String MOUNT = "control";

    private EsMpFixtures() {
    }

    /**
     * Writes every fixture prefab into <b>this</b> process's library, replacing what is there.
     *
     * <p>Unconditionally, not "if absent": a run inherits the previous run's {@code runs/mpClientA}
     * directory, so an id that already exists is a file written by an older version of this class,
     * and silently keeping it is how a scenario ends up asserting against last week's tree.
     */
    public static void install() {
        write(STRAFE_LOCKED, 0f);
        write(STRAFE_FREE, 180f);
    }

    /**
     * The tree: a mover, a script that says what the keys mean, and which key set is live.
     *
     * <p>Three components is the whole of "this player is EntityStudio's now" — there is no player
     * class, no possession record and no special case anywhere in the movement code. It is the same
     * trio {@code EsFixtures.createPlayerPrefab} writes for the solo suite, and it is kept a
     * separate asset rather than shared with it because that one is authored by a client-only
     * fixture class the dedicated server cannot load.
     *
     * <p>⚠️ <b>The script reference is filled in on a client and left empty on the server</b>, and
     * that asymmetry is correct rather than a hole: a script runs on the machine producing input and
     * nowhere else, and the server simulates from the request it is sent. The component set is
     * identical on both, which is what the replication slots are keyed by.
     *
     * <p>⚠️ It is also the thing that broke first. An input component with no script contributes
     * nothing at all, so a fixture missing it mounts fine, predicts fine, reports a mover — and
     * never moves. Two multi-client scenarios went red on the <i>watcher</i> with "the driver is not
     * strafing", which reads as a replication fault and was an authoring one.
     */
    private static void write(ResourceLocation id, float bodyLookLeash) {
        ESObject root = new ESObject("PlayerControl");
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.settings().bodyLookLeash = bodyLookLeash;
        root.addComponent(mover);

        var input = clientInputAssets();
        PlayerInputComponent keys = new PlayerInputComponent();
        if (input != null) {
            keys.setScriptRef(input.scriptRef());
        }
        root.addComponent(keys);
        var controls = new com.lowdragmc.entitystudio.runtime.input.InputContextComponent();
        if (input != null) {
            // the example's own context — the built-in controls plus its extra key. Left at its
            // default (the built-in controls alone) when the example could not be written, which is
            // still a prefab whose W walks rather than one bound to nothing.
            controls.setContextRef(input.contextRef());
        }
        root.addComponent(controls);
        if (!PrefabLoader.write(id, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + id
                    + " into " + PrefabLoader.fileFor(id));
        }
        EntityStudio.LOGGER.info("[mptest] wrote {} (leash {}) to {}", id, bodyLookLeash,
                PrefabLoader.fileFor(id));
    }

    /**
     * The controls, on a client. Null on the server — see {@link #write}.
     *
     * <p>Behind a dist check and in a class of its own, because the writer goes through the editor's
     * asset library and this class is loaded by the dedicated server.
     */
    @org.jetbrains.annotations.Nullable
    private static com.lowdragmc.entitystudio.gui.editor.example.InputExample.Built
            clientInputAssets() {
        if (!net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            return null;
        }
        return com.lowdragmc.entitystudio.client.uitest.mp.MpInputAssets.get();
    }

    /**
     * Removes a fixture prefab from this process's library, so a scenario can ask what a side that
     * does <b>not</b> have an asset does about it.
     *
     * @return whether the file was there to remove
     */
    public static boolean uninstall(ResourceLocation id) {
        java.io.File file = PrefabLoader.fileFor(id);
        boolean removed = file.isFile() && file.delete();
        EntityStudio.LOGGER.info("[mptest] {} {}", removed ? "removed" : "did not have", file);
        return removed;
    }

    /** Whether this process's library holds {@code id} — the question, asked directly. */
    public static boolean has(ResourceLocation id) {
        return PrefabLoader.fileFor(id).isFile();
    }
}
