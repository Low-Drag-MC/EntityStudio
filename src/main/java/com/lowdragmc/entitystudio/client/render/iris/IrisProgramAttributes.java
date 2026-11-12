package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.EntityStudio;
import java.nio.IntBuffer;
import java.util.HashSet;
import java.util.Set;
import org.lwjgl.opengl.GL20;
import org.lwjgl.system.MemoryStack;

/**
 * What vertex attributes a shader pack's program actually declares — asked, not assumed.
 *
 * <p>⚠️⚠️⚠️ <b>This exists because assuming cost a whole debugging round.</b> Binding an attribute by
 * name is the seam between our buffers and the pack's program, and a name that does not exist fails
 * in the most expensive way available: {@code glGetAttribLocation} answers -1, the pointer is quietly
 * not set, the draw is issued, every counter says the path was taken — and nothing appears on
 * screen. There is no error, no warning and no pixel to look at.
 *
 * <p>The names are also not knowable by reading: Iris rewrites the pack's source, and the
 * transformer renames {@code vaPosition} to {@code iris_Position} while its program creator binds
 * {@code "Position"}, so two parts of the same codebase say different things. The linked program is
 * the only authority.
 */
public final class IrisProgramAttributes {

    private static final Set<Integer> DESCRIBED = new HashSet<>();

    private IrisProgramAttributes() {}

    /** Logs a program's active attributes the first time it is seen. Once, not per mesh per frame. */
    public static void describeOnce(int program) {
        if (!DESCRIBED.add(program)) {
            return;
        }
        StringBuilder out = new StringBuilder();
        int count = GL20.glGetProgrami(program, GL20.GL_ACTIVE_ATTRIBUTES);
        for (int i = 0; i < count; i++) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer size = stack.mallocInt(1);
                IntBuffer type = stack.mallocInt(1);
                String name = GL20.glGetActiveAttrib(program, i, 128, size, type);
                out.append(out.isEmpty() ? "" : ", ")
                        .append(name)
                        .append('@')
                        .append(GL20.glGetAttribLocation(program, name));
            }
        }
        EntityStudio.LOGGER.info("[Iris compat] program {} declares {} attribute(s): {}", program, count, out);
    }

    /**
     * The location of the first of {@code aliases} the program declares, or -1.
     *
     * <p>⚠️⚠️⚠️ <b>Aliases, because one name is not enough and the codebase that owns them disagrees
     * with itself.</b> Iris's GLSL transformer renames the vanilla inputs to {@code iris_Position},
     * {@code iris_Color}, {@code iris_UV0}… — measured, by asking a linked Complementary program —
     * while its own {@code ProgramCreator} binds the plain {@code "Position"} and {@code "UV0"}, and
     * the pre-transform source calls them {@code vaPosition}. All three spellings are live in Iris
     * 1.8.12 depending on which program you got, so the lookup tries them in order rather than
     * betting on one.
     */
    public static int locate(int program, String... aliases) {
        for (String alias : aliases) {
            int location = GL20.glGetAttribLocation(program, alias);
            if (location >= 0) {
                return location;
            }
        }
        return -1;
    }

    /** Forgets what has been described — GL recycles program names. */
    public static void reset() {
        DESCRIBED.clear();
    }
}
