package com.lowdragmc.entitystudio.client.material;

import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The GLSL reading the drawn object's custom primitive data (design doc 77 §9), for a shader graph's variables and a
 * plain shader's parameters alike.
 *
 * <p>A plain shader's fragment stage declares such a parameter as it declares any other, {@code uniform vec4 Glow;}:
 * which parameters are the object's is said on the Java side. The source compiled has each of their declarations
 * replaced by an import of {@link #fragmentInclude}, which defines the name as the read, so the GLSL is the same
 * whichever of its parameters are read from there (doc 77 §9.10).
 */
public final class CustomDataGlsl {

    /** The flat varying the fragment stage reads the data at: the drawn instance's row (es_custom_data.glsl). */
    public static final String ROW = "es_customDataRow";

    /** What a plain fragment stage imports in place of such a declaration: served while its program is built. */
    static final String INCLUDE = "es:generated/custom_data_reads.glsl";

    private static final String LANES = "xyzw";

    /**
     * A line declaring one uniform and nothing else but a comment: the only form replaced, so a stage keeps its line
     * count and never loses the rest of a line.
     */
    private static final Pattern DECLARATION = Pattern.compile(
            "(?m)^[ \\t]*uniform[ \\t]+(?:(?:lowp|mediump|highp)[ \\t]+)?\\w+[ \\t]+(\\w+)[ \\t]*;[ \\t]*(?://[^\\r\\n]*)?$");

    private static final Pattern VERSION = Pattern.compile("(?m)^[ \\t]*#version[^\\r\\n]*\\r?\\n");

    private CustomDataGlsl() {}

    /**
     * {@code components} floats from {@code index}, as a {@code type}, of the instance at {@code row}: 0 for any past
     * the {@code readable} floats the program declares, as Unreal reads one.
     */
    public static String read(String row, int index, String type, int components, int readable) {
        if (index >= readable) {
            return type + "(0.0)";
        }
        int texel = index / 4;
        if ((index + components - 1) / 4 == texel && index + components <= readable) {
            int lane = index % 4;
            return "es_customData(" + row + ", " + texel + ")." + LANES.substring(lane, lane + components);
        }
        String[] floats = new String[components];
        for (int i = 0; i < components; i++) {
            int at = index + i;
            floats[i] = at < readable ? "es_customData(" + row + ", " + at / 4 + ")." + LANES.charAt(at % 4) : "0.0";
        }
        return type + "(" + String.join(", ", floats) + ")";
    }

    /** The GLSL type a parameter read from custom primitive data has. */
    static String glslType(MaterialParamType type) {
        return switch (type) {
            case FLOAT -> "float";
            case VEC2 -> "vec2";
            case VEC3 -> "vec3";
            case VEC4, COLOR -> "vec4";
            default -> throw new IllegalArgumentException(type + " is not read from custom primitive data");
        };
    }

    /**
     * A variant's vertex stage with the count defined after its {@code #version}, so {@code es_vertex_main.glsl} lays
     * the instance out by it and passes the row down.
     */
    static String vertexStage(String source, int texels) {
        Matcher version = VERSION.matcher(source);
        int at = version.find() ? version.end() : 0;
        return source.substring(0, at) + "#define ES_CUSTOM_DATA_TEXELS " + texels + "\n" + source.substring(at);
    }

    /**
     * The source with each line declaring one of {@code names} made an import of {@link #INCLUDE}, line for line so an
     * error still names the author's line; the names replaced are added to {@code replaced}. Vanilla imports a file
     * once a stage, so the first such line brings in every read and the rest nothing.
     */
    static String declarationsReplaced(String source, Set<String> names, Set<String> replaced) {
        Matcher declaration = DECLARATION.matcher(source);
        StringBuilder out = new StringBuilder();
        while (declaration.find()) {
            String name = declaration.group(1);
            if (names.contains(name)) {
                replaced.add(name);
                declaration.appendReplacement(out, Matcher.quoteReplacement("#moj_import <" + INCLUDE + ">"));
            }
        }
        declaration.appendTail(out);
        return out.toString();
    }

    /**
     * {@link #INCLUDE} for one program: the count and the variant {@code es_custom_data.glsl} lays the data out by, the
     * row, and each parameter's name defined as its read.
     */
    static String fragmentInclude(int texels, String variantDefine, List<MaterialParam> params) {
        int readable = Math.min(texels * 4, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS);
        StringBuilder include = new StringBuilder()
                .append("#define ES_CUSTOM_DATA_TEXELS ")
                .append(texels)
                .append("\n#define ES_CUSTOM_DATA_FRAGMENT\n#define ")
                .append(variantDefine)
                .append("\n#moj_import <es:es_custom_data.glsl>\nflat in int ")
                .append(ROW)
                .append(";\n");
        for (MaterialParam param : params) {
            String read = read(
                    ROW,
                    param.primitiveDataIndex(),
                    glslType(param.type()),
                    param.type().floats(),
                    readable);
            include.append("#define ")
                    .append(param.name())
                    .append(" (")
                    .append(read)
                    .append(")\n");
        }
        return include.toString();
    }
}
