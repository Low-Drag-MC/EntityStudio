// Where a vertex of ours comes from: the one vertex stage every program drawing our meshes is built on — the six
// built-in ones (es_mesh.vsh and the rest, a define and a few lines each) and every shader graph's (design doc 77
// §3.3; what Unreal calls a vertex factory). The includer defines how the vertex is fetched:
//
//   ES_RIGID / ES_SKINNED / ES_DEFORMED                               one subject per draw
//   ES_RIGID_INSTANCED / ES_SKINNED_INSTANCED / ES_DEFORMED_INSTANCED a crowd per draw
//
// and declares ProjMat and ModelViewMat, which es_clipPosition reads.

#if defined(ES_RIGID_INSTANCED) || defined(ES_SKINNED_INSTANCED) || defined(ES_DEFORMED_INSTANCED)
#define ES_INSTANCED
#endif
#if defined(ES_SKINNED) || defined(ES_SKINNED_INSTANCED)
#define ES_SKINNING
#endif
#if defined(ES_DEFORMED) || defined(ES_DEFORMED_INSTANCED)
#define ES_DEFORMATION
#endif
// Texels of the drawn object's custom primitive data the program reads (es_custom_data.glsl): a program reading some
// defines it, every other program reads none.
#ifndef ES_CUSTOM_DATA_TEXELS
#define ES_CUSTOM_DATA_TEXELS 0
#endif

// The same depth in every program built on this stage: a glint is drawn over the base pass with depth test EQUAL, by
// another program, and GLSL only promises two programs agree when gl_Position is invariant and computed by the same
// expression. A macro rather than a function: ProjMat and ModelViewMat are the includer's, and a shader graph declares
// them only when it uses this.
invariant gl_Position;
#define es_clipPosition(position) (ProjMat * ModelViewMat * vec4((position), 1.0))

#ifdef ES_DEFORMATION
// Position and normal are not attributes: they are fetched from the deformation pool by gl_VertexID. Every subject's
// deformed vertices live at its own offset in one shared buffer, and an attribute pointer cannot be moved per instance
// while an index can. 16 bytes a vertex: three floats of position, then a normal packed as four signed bytes — the
// layout MeshStreams writes, because a deformation produces a geometry stream and not a special kind of data.
//
// glDrawElementsBaseVertex adds the section's base vertex to gl_VertexID as well as to the attribute fetch, so the id
// is already the mesh-local vertex number — the one the compute pass wrote at.
layout(std430, binding = 4) readonly buffer DeformedGeometry {
    uvec4 deformed[];
};
#else
in vec3 Position;
in vec3 Normal;
#endif
in vec2 UV0;
// per-vertex colour, multiplied into the per-draw tint
in vec4 Color;
#ifdef ES_SKINNING
in uvec4 Joints;
// Integer, not a normalised float. Weights are four bytes summing to 255, and the only vertex usage vanilla
// normalises four components through is COLOR, of which a format may declare one.
in uvec4 Weights;
#endif

#ifdef ES_INSTANCED
// Everything that would otherwise be a per-draw uniform, one block per instance, so a whole crowd is one draw. A buffer
// texture rather than an SSBO: SSBOs need GL 4.3 while Minecraft itself only requires 3.2.
//
// Layout per instance, in RGBA32F texels:
//   0..2  model matrix, as three affine rows
//   3     tint colour
//   4     (lightU, lightV, overlayU, overlayV)
//   5     deformed: (poolBase, unused, unused, unused); skinned: the bone palette, three affine rows per bone, from here
//   last ES_CUSTOM_DATA_TEXELS: the object's custom primitive data (es_custom_data.glsl), none for every program but
//         one reading some. Last, so nothing before it moves: es:lit, drawn in place of a program that did not build,
//         reads its bones where they always are
uniform samplerBuffer InstanceData;
uniform int InstanceStride;
// Where this draw's instances start: one buffer holds every draw of a flush, each draw's block after the one before,
// so it is uploaded once a flush rather than once a draw (design doc 79 §4.1).
uniform int InstanceBase;
#else
// The subject's own transform, SEPARATE from ModelViewMat, and the separation is the point. Folded in, it draws in
// the right place but leaves the position in the model's own space, and the fog distance is computed from exactly
// that — so a character a hundred blocks away was told it was one block from the camera and never faded.
uniform mat4 ModelMat;
// per-draw, so uniforms rather than the per-vertex attributes vanilla uses: a mesh is uploaded once and drawn for the
// life of the model, and baking a light level into it would freeze the subject's lighting at load
uniform ivec2 LightCoord;
uniform ivec2 OverlayCoord;
uniform vec4 VertexColor;
#ifdef ES_DEFORMATION
uniform int PoolBase;
#endif
#ifdef ES_SKINNING
// doc 02's bone limit, three affine rows a bone (why rows: MeshDrawCall)
const int ES_MAX_BONES = 256;
uniform vec4 Palette[ES_MAX_BONES * 3];
#endif
#endif
#moj_import <es:es_custom_data.glsl>
#moj_import <es:es_light_volume.glsl>

// A normal goes through the inverse transpose of the transform, as the light-pack path and vanilla's pose do: the
// transform itself tilts a slanted normal the wrong way under a non-uniform scale. The cofactor matrix is the inverse
// transpose times the determinant, so its direction once the determinant's sign keeps a mirrored transform's normals
// facing out. A transform flattening the normal's whole plane leaves nothing to normalise; that one keeps the old way.
vec3 esNormalToWorld(mat3 m, vec3 n) {
    vec3 c0 = cross(m[1], m[2]);
    vec3 v = mat3(c0, cross(m[2], m[0]), cross(m[0], m[1])) * n;
    float length2 = dot(v, v);
    if (length2 > 1e-30) {
        return v * (dot(m[0], c0) < 0.0 ? -inversesqrt(length2) : inversesqrt(length2));
    }
    return normalize(m * n);
}

struct ESVertexData {
    // camera-relative, which is the space vanilla's fog and lighting helpers expect
    vec3 Position;
    // unit length: the model matrix and the palette may both carry scale
    vec3 Normal;
    // in the mesh's own space, after skinning or deformation
    vec3 ObjectPosition;
    vec3 ObjectNormal;
    mat4 ObjectToWorld;
    vec2 UV0;
    // the material's tint times the vertex colour
    vec4 Color;
    // the material's tint alone
    vec4 Tint;
    ivec2 LightCoord;
    ivec2 OverlayCoord;
};

ESVertexData getESVertexData() {
#ifdef ES_INSTANCED
    int base = InstanceBase + gl_InstanceID * InstanceStride;
    vec4 m0 = texelFetch(InstanceData, base);
    vec4 m1 = texelFetch(InstanceData, base + 1);
    vec4 m2 = texelFetch(InstanceData, base + 2);
    vec4 tint = texelFetch(InstanceData, base + 3);
    vec4 lightOverlay = texelFetch(InstanceData, base + 4);
    mat4 objectToWorld = transpose(mat4(m0, m1, m2, vec4(0.0, 0.0, 0.0, 1.0)));
    ivec2 lightCoord = ivec2(lightOverlay.xy);
    ivec2 overlayCoord = ivec2(lightOverlay.zw);
#else
    mat4 objectToWorld = ModelMat;
    vec4 tint = VertexColor;
    ivec2 lightCoord = LightCoord;
    ivec2 overlayCoord = OverlayCoord;
#endif

#if defined(ES_DEFORMATION)
#ifdef ES_INSTANCED
    int poolBase = int(texelFetch(InstanceData, base + 5).x);
#else
    int poolBase = PoolBase;
#endif
    // not `packed`: that is a reserved word in GLSL, and the compiler's complaint is a syntax error on the '='
    // that follows it, which reads as anything but a name clash
    uvec4 stored = deformed[uint(poolBase + gl_VertexID)];
    vec4 local = vec4(uintBitsToFloat(stored.x), uintBitsToFloat(stored.y), uintBitsToFloat(stored.z), 1.0);
    vec3 localNormal = unpackSnorm4x8(stored.w).xyz;
#elif defined(ES_SKINNING)
    vec4 w = vec4(Weights) * (1.0 / 255.0);
    // rows blend just as well as matrices do, and a row applied to a point is one dot product
#ifdef ES_INSTANCED
    int b0 = base + 5 + int(Joints.x) * 3;
    int b1 = base + 5 + int(Joints.y) * 3;
    int b2 = base + 5 + int(Joints.z) * 3;
    int b3 = base + 5 + int(Joints.w) * 3;
    vec4 r0 = texelFetch(InstanceData, b0) * w.x + texelFetch(InstanceData, b1) * w.y
            + texelFetch(InstanceData, b2) * w.z + texelFetch(InstanceData, b3) * w.w;
    vec4 r1 = texelFetch(InstanceData, b0 + 1) * w.x + texelFetch(InstanceData, b1 + 1) * w.y
            + texelFetch(InstanceData, b2 + 1) * w.z + texelFetch(InstanceData, b3 + 1) * w.w;
    vec4 r2 = texelFetch(InstanceData, b0 + 2) * w.x + texelFetch(InstanceData, b1 + 2) * w.y
            + texelFetch(InstanceData, b2 + 2) * w.z + texelFetch(InstanceData, b3 + 2) * w.w;
#else
    vec4 r0 = Palette[Joints.x * 3u] * w.x + Palette[Joints.y * 3u] * w.y
            + Palette[Joints.z * 3u] * w.z + Palette[Joints.w * 3u] * w.w;
    vec4 r1 = Palette[Joints.x * 3u + 1u] * w.x + Palette[Joints.y * 3u + 1u] * w.y
            + Palette[Joints.z * 3u + 1u] * w.z + Palette[Joints.w * 3u + 1u] * w.w;
    vec4 r2 = Palette[Joints.x * 3u + 2u] * w.x + Palette[Joints.y * 3u + 2u] * w.y
            + Palette[Joints.z * 3u + 2u] * w.z + Palette[Joints.w * 3u + 2u] * w.w;
#endif
    vec4 bind = vec4(Position, 1.0);
    vec4 local = vec4(dot(r0, bind), dot(r1, bind), dot(r2, bind), 1.0);
    vec3 localNormal = vec3(dot(r0.xyz, Normal), dot(r1.xyz, Normal), dot(r2.xyz, Normal));
#else
    vec4 local = vec4(Position, 1.0);
    vec3 localNormal = Normal;
#endif

    ESVertexData d;
    d.ObjectPosition = local.xyz;
    d.ObjectNormal = normalize(localNormal);
    d.ObjectToWorld = objectToWorld;
#ifdef ES_INSTANCED
    d.Position = vec3(dot(m0, local), dot(m1, local), dot(m2, local));
#else
    d.Position = (ModelMat * local).xyz;
#endif
    d.Normal = esNormalToWorld(mat3(objectToWorld), localNormal);
    d.UV0 = UV0;
    d.Color = tint * Color;
    d.Tint = tint;
    // a mesh lit where each vertex is: the light there, the one place's where none is kept (doc 82)
    if (lightCoord.x >= ES_LIGHT_PER_VERTEX) {
        lightCoord = esLightAt(d.Position, d.Normal, ivec2(lightCoord.x - ES_LIGHT_PER_VERTEX, lightCoord.y));
    }
    d.LightCoord = lightCoord;
    d.OverlayCoord = overlayCoord;
    return d;
}
