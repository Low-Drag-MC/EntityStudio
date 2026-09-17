"""Mutation check for the renderer refactor: mesh streams, the deformation pipeline, OBJ import.

Applies one deliberate defect at a time, runs the suites that claim to cover it, and reports
whether they noticed. A mutation that SURVIVES is a claim the tests do not actually make.

Run from the repository root:  python tools/mutate_renderer.py

The GPU half cannot be reached from JUnit — a compute dispatch needs a context — so it has its own
table, driven through the scenarios that read the deformed vertices back and count which path each
draw took:

    python tools/mutate_renderer.py --uitest

Each uitest entry is one parallel run of es_deform_verify + es_static_mesh (~90 s).

⚠️ Two things are deliberately NOT in the uitest table, because a SURVIVED entry left in a table is
worse than no entry — it reads as "nobody covered this" when the truth is "nothing can".

1. **Removing the memory barrier.** The definitive example: a small mesh on a fast GPU finishes the
   dispatch long before the draw reads it, so the picture is right and stays right until somebody
   else's machine is slower. Called out in ComputeProgram's javadoc instead.

2. **Removing the editor's inline ``runQueuedWork()``** (MeshDrawing). Tried, SURVIVED, and the
   reason is worth writing down because it corrects the comment that used to be on that line: the
   level still renders behind an open screen, so the world's AFTER_ENTITIES handler flushes whatever
   the editor's viewport queued — one frame later. The inline call removes a frame of latency, it is
   not the only flush. On a still pose a frame of latency is the same picture; on a moving one there
   is no oracle to compare the preview against. So it is unobservable from here either way.

The runner (launcher, compile-failure guard, the JUnit runs, the sweep, ``--only``) is borrowed from
tools/mutate_notify.py, the way every other mutate_*.py in this directory does.
"""
import importlib.util
import pathlib
import subprocess
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

STREAMS = "src/main/java/com/lowdragmc/entitystudio/client/render/mesh/MeshStreams.java"
ALLOCATOR = "src/main/java/com/lowdragmc/entitystudio/client/render/deform/DeformAllocator.java"
REFERENCE = "src/main/java/com/lowdragmc/entitystudio/client/render/deform/DeformReference.java"
PATHS = "src/main/java/com/lowdragmc/entitystudio/client/render/RenderPaths.java"
OBJ = "src/main/java/com/lowdragmc/entitystudio/core/mesh/obj/ObjParser.java"
OBJ_IMPORT = "src/main/java/com/lowdragmc/entitystudio/gui/editor/importer/ObjImporter.java"
IMPORTERS = "src/main/java/com/lowdragmc/entitystudio/gui/editor/importer/ModelImporter.java"
IRIS_STREAM = "src/main/java/com/lowdragmc/entitystudio/client/render/iris/IrisExtraStream.java"

COMP = "src/main/resources/assets/entitystudio/shaders/es_skin.comp"
DRAWING = "src/main/java/com/lowdragmc/entitystudio/client/prefab/MeshDrawing.java"
POLICY = "src/main/java/com/lowdragmc/entitystudio/client/render/deform/DeformPolicy.java"
SKIN = "src/main/java/com/lowdragmc/entitystudio/client/render/deform/SkinDeform.java"
SORTED = "src/main/java/com/lowdragmc/entitystudio/client/render/mesh/SortedMeshes.java"
BUILDER = "src/main/java/com/lowdragmc/entitystudio/gui/editor/importer/PrefabBuilder.java"
MATERIAL = "src/main/java/com/lowdragmc/entitystudio/client/render/DrawMaterial.java"

# (suites, label, path, old, new) — suites is one --tests pattern or a list of them
MUTATIONS = [
    # ---------------------------------------------------------------- what a mode discards
    # ⚠️ Shipped as a bug: a translucent pixel that is not discarded still writes depth, so the
    # invisible half of every quad hid the water and the shadow behind it.
    (["*DrawMaterialTest*"],
     "a blending material keeps its fully transparent pixels",
     MATERIAL,
     "            case TRANSLUCENT, ADDITIVE -> BLEND_FLOOR;\n",
     "            case TRANSLUCENT, ADDITIVE -> 0f;\n"),

    (["*DrawMaterialTest*"],
     "an opaque material throws pixels away like a cutout one",
     MATERIAL,
     "            case OPAQUE -> 0f;\n",
     "            case OPAQUE -> cutoff;\n"),

    # ---------------------------------------------------------------- the vertex streams
    (["*MeshStreamsTest*"],
     "a normal is packed without clamping, so a denormalised one wraps negative",
     STREAMS,
     "        return (byte) Math.round(Math.max(-1f, Math.min(1f, value)) * 127f);",
     "        return (byte) Math.round(value * 127f);"),

    (["*MeshStreamsTest*"],
     "weights are rounded independently, so four quarters sum to 256",
     STREAMS,
     "            float exact = Math.max(0f, source[offset + i]) / total * WEIGHT_ONE;\n"
     "            int floor = (int) exact;",
     "            float exact = Math.max(0f, source[offset + i]) / total * WEIGHT_ONE;\n"
     "            int floor = Math.round(exact);"),

    (["*MeshStreamsTest*"],
     "weights are not normalised first, so an unnormalised export skins four times as hard",
     STREAMS,
     "            float exact = Math.max(0f, source[offset + i]) / total * WEIGHT_ONE;",
     "            float exact = Math.max(0f, source[offset + i]) * WEIGHT_ONE;"),

    (["*MeshStreamsTest*"],
     "a static mesh allocates a skin stream it has no use for",
     STREAMS,
     "        return anySkinned ? vertexCount * SKIN_STRIDE : 0;",
     "        return vertexCount * SKIN_STRIDE;"),

    (["*MeshStreamsTest*"],
     "a mesh without vertex colours is written black instead of white",
     STREAMS,
     "                    out.put((byte) 0xFF).put((byte) 0xFF).put((byte) 0xFF).put((byte) 0xFF);",
     "                    out.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0xFF);"),

    (["*MeshStreamsTest*"],
     "indices are baked with their base vertex, so a shader pulling by vertex id disagrees",
     STREAMS,
     "            for (int index : mesh.submesh(s).indices()) {\n"
     "                out.putInt(index);",
     "            for (int index : mesh.submesh(s).indices()) {\n"
     "                out.putInt(index + sections[s].baseVertex());"),

    (["*MeshStreamsTest*"],
     "an unskinned submesh inside a rig is left with no influence at all",
     STREAMS,
     "                    out.put((byte) WEIGHT_ONE).put((byte) 0).put((byte) 0).put((byte) 0);",
     "                    out.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);"),

    (["*MeshStreamsTest*"],
     "the byte-order guard is dropped, so a big-endian buffer is written as garbage",
     STREAMS,
     "        if (out.order() != ByteOrder.nativeOrder()) {",
     "        if (false) {"),

    # ---------------------------------------------------------------- translucent ordering
    #
    # ⚠️ Every one of these still draws the model. What changes is which of its own surfaces you see
    # through which, from some angles — the kind of wrong a screenshot has to be interrogated for.
    (["*SortedMeshesTest*"],
     "triangles are ordered front to back, so the far surfaces blend over the near ones",
     SORTED,
     "            while (j >= 0 && keys[order[j]] < key) {",
     "            while (j >= 0 && keys[order[j]] > key) {"),

    (["*SortedMeshesTest*"],
     "a section is sorted from the front of the mesh, so every submesh but the first is ordered wrong",
     SORTED,
     "            int c = (firstTriangle + t) * 3;",
     "            int c = t * 3;"),

    (["*MeshStreamsTest*"],
     "a centroid is its triangle's first corner rather than its middle",
     STREAMS,
     "                out[at] = (positions[a] + positions[b] + positions[c]) / 3f;",
     "                out[at] = positions[a];"),

    # ---------------------------------------------------------------- the pool's bookkeeping
    (["*DeformAllocatorTest*"],
     "freed ranges are not coalesced, so churn fragments the pool into nothing",
     ALLOCATOR,
     "        if (at > 0 && free.get(at - 1).end() == start) {",
     "        if (false) {"),

    (["*DeformAllocatorTest*"],
     "a request larger than any free range is satisfied anyway",
     ALLOCATOR,
     "            if (range.size() < vertices) {\n                continue;\n            }",
     "            if (false) {\n                continue;\n            }"),

    (["*DeformAllocatorTest*"],
     "freeing does not give the space back, so a long session runs the pool dry",
     ALLOCATOR,
     "        used -= vertices;",
     "        used -= 0;"),

    # ---------------------------------------------------------------- the oracle itself
    #
    # ⚠️ The reference implementation is what the GPU is judged against, so a defect in IT reports
    # the GPU as wrong. These entries check that the suite notices when the judge is the broken one.
    (["*DeformReferenceTest*"],
     "the oracle unpacks a signed normal over 128 rather than 127",
     REFERENCE,
     "        return Math.max(-1f, Math.min(1f, value / 127f));",
     "        return Math.max(-1f, Math.min(1f, value / 128f));"),

    (["*DeformReferenceTest*"],
     "the oracle drops the translation row, so every bone becomes a rotation about the origin",
     REFERENCE,
     "            out[v * 4] = row0[0] * px + row0[1] * py + row0[2] * pz + row0[3];",
     "            out[v * 4] = row0[0] * px + row0[1] * py + row0[2] * pz;"),

    # ---------------------------------------------------------------- who takes which path
    #
    # ⚠️ Both paths draw the same picture, so a defect here is invisible: the frame is slower or the
    # VRAM is fuller and nothing else changes. That is the entire reason the rule was pulled out of
    # the GL-bound wrapper into a pure function.
    (["*DeformPolicyTest*"],
     "'disabled' is ignored, so an author who turned the cache off is overruled anyway",
     POLICY,
     "            case DISABLED -> false;",
     "            case DISABLED -> true;"),

    (["*DeformPolicyTest*"],
     "'enabled' is ignored, so the one setting that can ask for the cache cannot",
     POLICY,
     "            case ENABLED -> true;",
     "            case ENABLED -> false;"),

    # ⚠️ The default itself, which is the conclusion of a whole benchmark (doc 35 §6.5) expressed as
    # one word. Nothing about a frame looks different when it flips — it is just slower.
    (["*DeformPolicyTest*"],
     "the measured default is flipped back, so everything caches again",
     POLICY,
     "            case AUTO -> false;",
     "            case AUTO -> true;"),

    # ---------------------------------------------------------------- the tangent basis a pack reads
    #
    # ⚠️ A wrong tangent does not look broken. It looks like a normal map applied at the wrong angle,
    # which reads as the texture's fault — so none of these would be found by looking.
    (["*IrisExtraStreamTest*"],
     "the tangent is not orthogonalised against the normal, so the pack's basis leans out of the surface",
     IRIS_STREAM,
     "            tx -= nx * dot;\n            ty -= ny * dot;\n            tz -= nz * dot;",
     "            tx -= 0;\n            ty -= 0;\n            tz -= 0;"),

    (["*IrisExtraStreamTest*"],
     "handedness is inverted, so every normal-mapped surface is lit from the mirrored side",
     IRIS_STREAM,
     "cz * bitan[p + 2] < 0f ? -1f : 1f;",
     "cz * bitan[p + 2] < 0f ? 1f : -1f;"),

    (["*IrisExtraStreamTest*"],
     "a mesh with no unwrap gets a zero tangent, which makes the pack's bitangent NaN",
     IRIS_STREAM,
     "            if (length < 1e-8f) {",
     "            if (false) {"),

    (["*IrisExtraStreamTest*"],
     "the UV midpoint is summed and never averaged, so it leaves the texture entirely",
     IRIS_STREAM,
     "                sum[v * 2] /= hits[v];\n                sum[v * 2 + 1] /= hits[v];",
     "                sum[v * 2] /= 1;\n                sum[v * 2 + 1] /= 1;"),

    (["*IrisExtraStreamTest*"],
     "an unreferenced vertex reports the texture's origin instead of its own coordinate",
     IRIS_STREAM,
     "                sum[v * 2] = uv0[v * 2];\n                sum[v * 2 + 1] = uv0[v * 2 + 1];",
     "                sum[v * 2] = 0f;\n                sum[v * 2 + 1] = 0f;"),

    # ---------------------------------------------------------------- the instrument
    (["*RenderPathsTest*"],
     "the per-frame tally is never cleared, so it accumulates and reads as a growing scene",
     PATHS,
     "        System.arraycopy(THIS_FRAME, 0, LAST_FRAME, 0, PATHS);\n"
     "        Arrays.fill(THIS_FRAME, 0);",
     "        System.arraycopy(THIS_FRAME, 0, LAST_FRAME, 0, PATHS);"),

    (["*RenderPathsTest*"],
     "every path shares one counter",
     PATHS,
     "    public static void count(RenderPath path) {\n"
     "        TOTALS[path.ordinal()]++;\n"
     "        THIS_FRAME[path.ordinal()]++;",
     "    public static void count(RenderPath path) {\n"
     "        TOTALS[0]++;\n"
     "        THIS_FRAME[0]++;"),

    # ---------------------------------------------------------------- OBJ
    (["*ObjParserTest*"],
     "a negative index counts forwards, quietly building a different model from the right file",
     OBJ,
     "        return value > 0 ? value - 1 : count + value;",
     "        return value > 0 ? value - 1 : -value - 1;"),

    (["*ObjParserTest*", "*ObjImporterTest*"],
     "usemtl is ignored and everything merges into one group, the way Photon's parser does",
     OBJ,
     '                case "usemtl" -> current = groups.computeIfAbsent(rest, Group::new);',
     '                case "usemtl" -> current = groups.computeIfAbsent("", Group::new);'),

    (["*ObjParserTest*"],
     "an n-gon keeps only its first triangle",
     OBJ,
     "        for (int i = 1; i + 1 < corners.length; i++) {",
     "        for (int i = 1; i + 1 < Math.min(corners.length, 3); i++) {"),

    (["*ObjParserTest*"],
     "face vertices are welded on position alone, smearing one face's UVs across another",
     OBJ,
     "        Corner key = new Corner(position, uv, normal);",
     "        Corner key = new Corner(position, 0, 0);"),

    (["*ObjParserTest*"],
     "a file with no normals is given a constant up, so the whole model is one flat shade",
     OBJ,
     "        if (!anyMissing) {\n            return;\n        }",
     "        if (true) {\n            return;\n        }"),

    (["*ObjParserTest*"],
     "Tr is read as though it were d, making every transparent material solid",
     OBJ,
     '                case "Tr" -> alpha = 1f - Float.parseFloat(rest.split("\\\\s+")[0]);',
     '                case "Tr" -> alpha = Float.parseFloat(rest.split("\\\\s+")[0]);'),

    (["*ObjParserTest*"],
     "a map_Kd line's options are taken as the filename",
     OBJ,
     "        return tokens.length == 0 ? rest : tokens[tokens.length - 1];",
     "        return rest;"),

    (["*ObjImporterTest*"],
     "the import scale is not baked into a static mesh's vertices",
     OBJ_IMPORT,
     "        return bake.scale(scale);",
     "        return bake;"),

    (["*ObjImporterTest*"],
     "fitHeight is ignored, so a model asked for two blocks arrives at whatever it was authored",
     OBJ_IMPORT,
     "        if (settings.fitHeight() > 0f) {",
     "        if (false) {"),

    (["*ObjImporterTest*"],
     "the facing bake moves the vertices and leaves the normals pointing the old way",
     OBJ_IMPORT,
     "            bake.transformDirection(scratch);",
     "            scratch.set(scratch);"),

    (["*ObjImporterTest*"],
     "a missing material library is passed over in silence",
     OBJ_IMPORT,
     '            issues.add(ImportIssue.warning("mtl_missing", "The material library \'" + parsed.mtlLib()',
     '            if (false) issues.add(ImportIssue.warning("mtl_missing", "The material library \'" + parsed.mtlLib()'),

    (["*ObjImporterTest*"],
     "the extension match is case sensitive, so a file named .OBJ is not importable",
     IMPORTERS,
     "        String lower = fileName.toLowerCase(Locale.ROOT);",
     "        String lower = fileName;"),
]

# uitest-only: (label, path, old, new). Each entry is one parallel run of the two render scenarios.
UITEST_MUTATIONS = [
    ("the compute kernel swaps two skin weights",
     COMP,
     "    vec4 weights = unpackUnorm4x8(influence.y);",
     "    vec4 weights = unpackUnorm4x8(influence.y).yxzw;"),

    ("the compute kernel reads the wrong palette row for the middle axis",
     COMP,
     "    vec4 r1 = palette[b0 + 1u] * weights.x + palette[b1 + 1u] * weights.y\n"
     "            + palette[b2 + 1u] * weights.z + palette[b3 + 1u] * weights.w;",
     "    vec4 r1 = palette[b0 + 2u] * weights.x + palette[b1 + 2u] * weights.y\n"
     "            + palette[b2 + 2u] * weights.z + palette[b3 + 2u] * weights.w;"),

    ("the compute kernel writes at the front of the pool instead of at its own offset",
     COMP,
     "    deformed[outputBase + vertex] = uvec4(",
     "    deformed[vertex] = uvec4("),

    ("the compute kernel ignores its y index, so a whole crowd deforms as its first member",
     COMP,
     "    ivec2 subject = subjects[SubjectBase + int(gl_GlobalInvocationID.y)];",
     "    ivec2 subject = subjects[SubjectBase];"),

    ("the compute kernel leaves the skinned normal unnormalised",
     COMP,
     "    vec3 skinnedNormal = normalize(vec3(dot(r0.xyz, normal), dot(r1.xyz, normal), dot(r2.xyz, normal)));",
     "    vec3 skinnedNormal = vec3(dot(r0.xyz, normal), dot(r1.xyz, normal), dot(r2.xyz, normal));"),

    ("a subject's row loses its palette offset, so every subject skins with the first one's bones",
     SKIN,
     "        subjectTable[subjectInts++] = outputBase;\n"
     "        subjectTable[subjectInts++] = paletteBase;",
     "        subjectTable[subjectInts++] = outputBase;\n"
     "        subjectTable[subjectInts++] = 0;"),

    ("the dispatch ignores where its own run starts, so a mesh reads another's subjects",
     SKIN,
     '        compute.setInt("SubjectBase", subjectBase);',
     '        compute.setInt("SubjectBase", 0);'),

    ("the sort mode never reaches the draw, so a translucent prop keeps the file's order",
     DRAWING,
     "                && renderer.sortMode() == MeshSortMode.DISTANCE",
     "                && renderer.sortMode() != MeshSortMode.DISTANCE"),

    ("the renderer's instancing switch is ignored, so turning batching off does nothing",
     DRAWING,
     "            if (gpuMesh != null && !morphed && renderer.allowsInstancing()",
     "            if (gpuMesh != null && !morphed && (renderer.allowsInstancing() || true)"),

    ("nothing ever asks for a deformation slot, so the compute path is never taken",
     DRAWING,
     "                && DeformPolicy.wants(renderer)",
     "                && !DeformPolicy.wants(renderer)"),

    # ⚠️ The plumbing, not the rule: the rule has JUnit entries above, and they would all still pass
    # with the component's setting never reaching it. This is the half only a running client sees.
    ("the renderer's setting never reaches the rule, which decides as if it were always automatic",
     POLICY,
     "        return decide(renderer.deformCacheUsage());",
     "        return decide(DeformCacheUsage.AUTO);"),

    # ⚠️ Only a client with a shader pack can see this one, so it lives in the --uitest table's
    # spirit even though the edit is here: a pack's entity program has no bones, and a skinned
    # subject that reaches it without a pool slot is drawn as its bind pose or not at all.
    ("a shader pack no longer forces the deformation cache on, so skinned subjects reach the pack's "
     "program with no deformed vertices",
     POLICY,
     "        if (IrisCompat.isUsingShaderPack()) {\n            return true;\n        }",
     "        if (false) {\n            return true;\n        }"),

    ("the forced-off switch is ignored, so the fallback path is never exercised",
     POLICY,
     "        if (override != null) {\n            return override;\n        }",
     "        if (false) {\n            return override;\n        }"),

    ("the importer hands a static model a skinned renderer, the way it always did",
     BUILDER,
     "        if (imported == null || imported.isSkinned()) {",
     "        if (true) {"),
]


def run_uitest(_entry=None):
    """One parallel run of the two render scenarios; None when they passed (SURVIVED).

    ⚠️ Through runParTest and not a bare ``runClient -PldTest=…``: the two runners disagree, and the
    one the suite is verified with is the one a sweep has to use.

    ⚠️⚠️ Over SSH, prefix the whole sweep with ``LDLIB2_TEST_EARLY_WINDOW=false``: LDLib2 decides
    whether to open FML's early window by asking AWT whether there is a display, and AWT says yes on
    a machine nobody is sitting at — the client then hangs on ``glfwGetPrimaryMonitor failed`` behind
    a dialog that cannot be clicked. The environment variable is the only way through, because a
    ``-P`` property does not reach the child Gradle builds a parallel run forks.

    ⚠️ Closing the early window drops the context from 4.6 to 3.2, and that is FINE — measured on
    this machine, a 3.2 core context still reports ``compute=true ssbo=true``, compiles a
    ``#version 430`` kernel, and agrees with the CPU oracle bit for bit. The version string is the
    context's, not the driver's ceiling. (An earlier note here said the opposite; it was wrong.)
    """
    proc = subprocess.run(
        _mod.launcher() + ["runParTest", "verifyParTest",
                           "-PldTest=es_deform_verify,es_static_mesh",
                           "-PldTestJobs=2", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                           "--console=plain"],
        capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=1800)
    text = proc.stdout + proc.stderr
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = pathlib.Path("build/ldlib2-uitest-par/report.txt")
    said = report.read_text(encoding="utf-8", errors="replace") if report.is_file() else ""
    if proc.returncode == 0 and "PASS (2/2" in said:
        return None
    lines = [line.strip() for line in said.splitlines()
             if "FAIL" in line or "ERROR" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


IRIS = "src/main/java/com/lowdragmc/entitystudio/client/render/iris/IrisMeshData.java"

# ⚠️⚠️⚠️ A table of its own, because the only client that can observe any of it is one with Iris AND
# a shader pack — `runClientIris -PesIris`, which is a different run configuration from every other
# test in this project (Sodium replaces the terrain renderer, so it must never be in the ordinary
# sweep). Run with:  python tools/mutate_renderer.py --iris
#
# What these exist to prove is narrower than usual and was learned the hard way: es_iris passed with
# every counter green while the screen was empty, because nothing was bound and a draw with no
# attributes still counts as a draw. So the entries below break the BINDING, not the arithmetic —
# if the scenario survives them, its pixel assertions are worthless.
IRIS_MUTATIONS = [
    ("attributes are looked up by vanilla's names only, which is the bug that shipped an empty "
     "screen with every counter green",
     IRIS,
     '            position = IrisProgramAttributes.locate(program, "iris_Position", "Position", "vaPosition");',
     '            position = IrisProgramAttributes.locate(program, "Position");'),

    # ⚠️⚠️ DELIBERATELY NOT IN THE TABLE: "the geometry pointer ignores the subject's offset into the
    # deformation pool" (`long base = (long) geometryVertex * MeshStreams.GEOMETRY_STRIDE;` -> `= 0`).
    # It survived, and it survived for a reason that is about the fixture rather than the assertion:
    # es_iris has ONE skinned subject, so its slot offset is zero and reading from zero is correct.
    # Making it observable needs a second skinned subject with a DIFFERENT mesh holding the front of
    # the pool, and the only second character on this machine comes out of the asset library — which
    # would make the scenario machine-dependent, the one property the render suite does not have.
    # The compute side of the same arithmetic IS covered: es_deform_verify puts two decoy slots in
    # front of the subject under test precisely so an ignored output offset cannot pass (doc 35
    # §2.15). What is uncovered is one line of pointer arithmetic in IrisMeshData. Doc 37 Q7.

    ("the light constant is never set, so the pack lights every mesh as if it were in the dark",
     IRIS,
     "        constant(locations.uv2, packedLight & 0xFFFF, packedLight >> 16 & 0xFFFF, 0);",
     "        constant(locations.uv2, 0, 0, 0);"),
]


def run_iris(_entry=None):
    """One run of es_iris on the Iris client; None when it passed (SURVIVED).

    ⚠️ `-PesIris` is what puts Iris and Sodium on the run classpath at all, and `runClientIris` is
    guarded to refuse without it — see build.gradle. A pack has to be selected in
    runs/clientIris/config/iris.properties; the scenario fails rather than skips when none is.
    """
    proc = subprocess.run(
        _mod.launcher() + ["runClientIris", "-PesIris", "-PldTest=es_iris",
                           "-PldTestWindow=1920x1080", "--console=plain"],
        capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=1800)
    text = proc.stdout + proc.stderr
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    if proc.returncode == 0 and "scenario 'es_iris' PASS" in text:
        return None
    lines = [line.strip() for line in text.splitlines()
             if "CHECK FAILED" in line or "[FAIL]" in line or "ERROR in" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


def main_iris(only=None):
    table = _mod.select(IRIS_MUTATIONS, only, 0)
    if not table:
        print("no iris mutation label contains", repr(only))
        return
    fails = run_iris()
    if fails:
        print("ABORTED: es_iris does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, run_iris, lambda entry: entry)


def main(only=None):
    table = _mod.select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({p for suites, *_ in table
                    for p in (suites if isinstance(suites, list) else [suites])})
    fails = _mod.run_tests(every)
    if fails:
        print("ABORTED: the suites do not pass unmutated, so nothing below would mean anything:",
              *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: _mod.run_tests(entry[0]), lambda entry: entry[1:])


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 0)
    if not table:
        print("no uitest mutation label contains", repr(only))
        return
    fails = run_uitest()
    if fails:
        print("ABORTED: the render scenarios do not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, run_uitest, lambda entry: entry)


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--iris" in sys.argv:
        main_iris(only)
    elif "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main(only)
