// Shared vertex-factory include for KilaGraph Shader Graph materials on EntityStudio meshes (design doc 75).
// Selected at compile time via #define ES_RIGID / ES_SKINNED / ES_DEFORMED
// or their instanced counterparts ES_RIGID_INSTANCED / ES_SKINNED_INSTANCED / ES_DEFORMED_INSTANCED.

struct ESVertexData {
    vec3 Position;       // camera-relative world position
    vec3 Normal;         // world-space unit normal
    vec3 ObjectPosition; // mesh-local (post-skin/deform) position
    vec3 ObjectNormal;   // mesh-local (post-skin/deform) normal
    vec2 UV0;
    vec4 Color;
    ivec2 LightCoord;
    ivec2 OverlayCoord;
};

#if defined(ES_RIGID_INSTANCED) || defined(ES_SKINNED_INSTANCED) || defined(ES_DEFORMED_INSTANCED)
#define ES_INSTANCED 1
#endif

#if defined(ES_DEFORMED) || defined(ES_DEFORMED_INSTANCED)
layout(std430, binding = 4) readonly buffer ESDeformedGeometry {
    uvec4 deformed[];
};
#ifndef ES_INSTANCED
uniform int PoolBase;
#endif
#elif defined(ES_SKINNED) || defined(ES_SKINNED_INSTANCED)
in vec3 Position;
in vec3 Normal;
in uvec4 Joints;
in uvec4 Weights;
#ifndef ES_INSTANCED
const int ES_MAX_BONES = 256;
uniform vec4 Palette[ES_MAX_BONES * 3];
#endif
#else
in vec3 Position;
in vec3 Normal;
#endif

in vec2 UV0;
in vec4 Color;

#ifdef ES_INSTANCED
uniform samplerBuffer InstanceData;
uniform int InstanceStride;
const int ES_PALETTE_OFFSET = 5;

mat4 es_objectToWorld() {
    int base = gl_InstanceID * InstanceStride;
    vec4 m0 = texelFetch(InstanceData, base);
    vec4 m1 = texelFetch(InstanceData, base + 1);
    vec4 m2 = texelFetch(InstanceData, base + 2);
    return transpose(mat4(m0, m1, m2, vec4(0.0, 0.0, 0.0, 1.0)));
}
#else
uniform mat4 ModelMat;
uniform ivec2 LightCoord;
uniform ivec2 OverlayCoord;
uniform vec4 VertexColor;

mat4 es_objectToWorld() {
    return ModelMat;
}
#endif

mat4 es_worldToObject() {
    return inverse(es_objectToWorld());
}

ESVertexData getESVertexData() {
    vec3 localPos;
    vec3 localNorm;
#ifdef ES_INSTANCED
    int base = gl_InstanceID * InstanceStride;
    vec4 m0 = texelFetch(InstanceData, base);
    vec4 m1 = texelFetch(InstanceData, base + 1);
    vec4 m2 = texelFetch(InstanceData, base + 2);
    vec4 tint = texelFetch(InstanceData, base + 3);
    vec4 lightOverlay = texelFetch(InstanceData, base + 4);
#if defined(ES_DEFORMED_INSTANCED)
    int poolBase = int(texelFetch(InstanceData, base + 5).x);
    uvec4 stored = deformed[uint(poolBase + gl_VertexID)];
    localPos = vec3(uintBitsToFloat(stored.x), uintBitsToFloat(stored.y), uintBitsToFloat(stored.z));
    localNorm = unpackSnorm4x8(stored.w).xyz;
#elif defined(ES_SKINNED_INSTANCED)
    int b0 = base + ES_PALETTE_OFFSET + int(Joints.x) * 3;
    int b1 = base + ES_PALETTE_OFFSET + int(Joints.y) * 3;
    int b2 = base + ES_PALETTE_OFFSET + int(Joints.z) * 3;
    int b3 = base + ES_PALETTE_OFFSET + int(Joints.w) * 3;
    vec4 w = vec4(Weights) * (1.0 / 255.0);
    vec4 r0 = texelFetch(InstanceData, b0) * w.x + texelFetch(InstanceData, b1) * w.y
            + texelFetch(InstanceData, b2) * w.z + texelFetch(InstanceData, b3) * w.w;
    vec4 r1 = texelFetch(InstanceData, b0 + 1) * w.x + texelFetch(InstanceData, b1 + 1) * w.y
            + texelFetch(InstanceData, b2 + 1) * w.z + texelFetch(InstanceData, b3 + 1) * w.w;
    vec4 r2 = texelFetch(InstanceData, b0 + 2) * w.x + texelFetch(InstanceData, b1 + 2) * w.y
            + texelFetch(InstanceData, b2 + 2) * w.z + texelFetch(InstanceData, b3 + 2) * w.w;
    vec4 p = vec4(Position, 1.0);
    localPos = vec3(dot(r0, p), dot(r1, p), dot(r2, p));
    localNorm = vec3(dot(r0.xyz, Normal), dot(r1.xyz, Normal), dot(r2.xyz, Normal));
#else
    localPos = Position;
    localNorm = Normal;
#endif
    ESVertexData d;
    d.ObjectPosition = localPos;
    d.ObjectNormal = normalize(localNorm);
    vec4 lp = vec4(localPos, 1.0);
    d.Position = vec3(dot(m0, lp), dot(m1, lp), dot(m2, lp));
    d.Normal = normalize(vec3(dot(m0.xyz, localNorm), dot(m1.xyz, localNorm), dot(m2.xyz, localNorm)));
    d.UV0 = UV0;
    d.Color = tint * Color;
    d.LightCoord = ivec2(lightOverlay.xy);
    d.OverlayCoord = ivec2(lightOverlay.zw);
    return d;
#else
#if defined(ES_DEFORMED)
    uvec4 stored = deformed[uint(PoolBase + gl_VertexID)];
    localPos = vec3(uintBitsToFloat(stored.x), uintBitsToFloat(stored.y), uintBitsToFloat(stored.z));
    localNorm = unpackSnorm4x8(stored.w).xyz;
#elif defined(ES_SKINNED)
    vec4 w = vec4(Weights) * (1.0 / 255.0);
    vec4 r0 = Palette[Joints.x * 3u] * w.x + Palette[Joints.y * 3u] * w.y
            + Palette[Joints.z * 3u] * w.z + Palette[Joints.w * 3u] * w.w;
    vec4 r1 = Palette[Joints.x * 3u + 1u] * w.x + Palette[Joints.y * 3u + 1u] * w.y
            + Palette[Joints.z * 3u + 1u] * w.z + Palette[Joints.w * 3u + 1u] * w.w;
    vec4 r2 = Palette[Joints.x * 3u + 2u] * w.x + Palette[Joints.y * 3u + 2u] * w.y
            + Palette[Joints.z * 3u + 2u] * w.z + Palette[Joints.w * 3u + 2u] * w.w;
    vec4 p = vec4(Position, 1.0);
    localPos = vec3(dot(r0, p), dot(r1, p), dot(r2, p));
    localNorm = vec3(dot(r0.xyz, Normal), dot(r1.xyz, Normal), dot(r2.xyz, Normal));
#else
    localPos = Position;
    localNorm = Normal;
#endif
    ESVertexData d;
    d.ObjectPosition = localPos;
    d.ObjectNormal = normalize(localNorm);
    d.Position = (ModelMat * vec4(localPos, 1.0)).xyz;
    d.Normal = normalize(mat3(ModelMat) * localNorm);
    d.UV0 = UV0;
    d.Color = VertexColor * Color;
    d.LightCoord = LightCoord;
    d.OverlayCoord = OverlayCoord;
    return d;
#endif
}
