#version 430

#moj_import <light.glsl>
#moj_import <fog.glsl>

// Geometry that was already deformed this frame, a whole crowd per draw.
//
// ⭐ This is the shader the refactor exists for. A thousand separately-animated characters go out in
// one call, and their per-instance data is SIX texels — a transform, a tint, a light and an offset —
// where the vertex-shader-skinned path uploads five texels PLUS three per bone, per instance, every
// frame. For a twenty-five bone rig that is 6 texels against 80.
//
// It works because the deformation wrote every subject's vertices into one pool, so the only thing
// that varies per instance is where in it to start reading. An attribute pointer cannot be moved
// per instance; an index can.

layout(std430, binding = 4) readonly buffer DeformedGeometry {
    uvec4 deformed[];
};

in vec2 UV0;
in vec4 Color;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;

uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;

// Layout per instance, in RGBA32F texels:
//   0..2  model matrix, as three affine rows
//   3     tint colour
//   4     (lightU, lightV, overlayU, overlayV)
//   5     (poolBase, unused, unused, unused)
uniform samplerBuffer InstanceData;
uniform int InstanceStride;

out float vertexDistance;
out vec4 vertexColor;
out vec4 vertexTint;
out vec4 materialTint;
out vec4 lightMapColor;
out vec4 overlayColor;
out vec2 texCoord0;

// the same depth in every program built on this stage — see es_mesh.vsh
invariant gl_Position;

void main() {
    int base = gl_InstanceID * InstanceStride;
    vec4 m0 = texelFetch(InstanceData, base);
    vec4 m1 = texelFetch(InstanceData, base + 1);
    vec4 m2 = texelFetch(InstanceData, base + 2);
    vec4 tint = texelFetch(InstanceData, base + 3);
    vec4 lightOverlay = texelFetch(InstanceData, base + 4);
    int poolBase = int(texelFetch(InstanceData, base + 5).x);

    // ⚠️ not `packed` — that is a reserved word in GLSL, and the compiler's complaint is a
    // syntax error on the '=' that follows it, which reads as anything but a name clash
    uvec4 stored = deformed[uint(poolBase + gl_VertexID)];
    vec4 local = vec4(uintBitsToFloat(stored.x), uintBitsToFloat(stored.y),
                      uintBitsToFloat(stored.z), 1.0);
    vec3 localNormal = unpackSnorm4x8(stored.w).xyz;

    vec3 position = vec3(dot(m0, local), dot(m1, local), dot(m2, local));
    vec3 normal = normalize(vec3(dot(m0.xyz, localNormal), dot(m1.xyz, localNormal),
                                 dot(m2.xyz, localNormal)));

    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    vertexDistance = fog_distance(position, FogShape);
    vertexTint = tint * Color;
    materialTint = tint;
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, vertexTint);
    lightMapColor = texelFetch(Sampler2, ivec2(lightOverlay.xy) / 16, 0);
    overlayColor = texelFetch(Sampler1, ivec2(lightOverlay.zw), 0);
    texCoord0 = UV0;
}
