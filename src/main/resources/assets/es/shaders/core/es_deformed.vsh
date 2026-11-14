#version 430

#moj_import <light.glsl>
#moj_import <fog.glsl>

// Geometry that was already deformed this frame, one subject per draw.
//
// ⚠️ Position and normal are NOT vertex attributes here. They are fetched from the deformation pool
// by gl_VertexID, and the reason is instancing: every subject's deformed vertices live at its own
// offset in one shared buffer, and an attribute pointer cannot be moved per instance while an index
// can. The instanced sibling of this shader depends on that; this one keeps the same fetch so the
// two cannot drift, and so the editor preview and the world produce the same pixels.
//
// glDrawElementsBaseVertex adds the section's base vertex to gl_VertexID as well as to the attribute
// fetch, so the id here is already the mesh-local vertex number — the same one the compute pass
// wrote at.

layout(std430, binding = 4) readonly buffer DeformedGeometry {
    // 16 bytes a vertex: three floats of position, then a normal packed as four signed bytes —
    // the same layout MeshStreams writes, because a deformation produces a geometry stream and not
    // a special kind of data
    uvec4 deformed[];
};

uniform int PoolBase;

in vec2 UV0;
in vec4 Color;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 ModelMat;
uniform int FogShape;

uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;

uniform ivec2 LightCoord;
uniform ivec2 OverlayCoord;
uniform vec4 VertexColor;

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
    // ⚠️ not `packed` — that is a reserved word in GLSL, and the compiler's complaint is a
    // syntax error on the '=' that follows it, which reads as anything but a name clash
    uvec4 stored = deformed[uint(PoolBase + gl_VertexID)];
    vec4 local = vec4(uintBitsToFloat(stored.x), uintBitsToFloat(stored.y),
                      uintBitsToFloat(stored.z), 1.0);
    vec3 localNormal = unpackSnorm4x8(stored.w).xyz;

    vec3 position = (ModelMat * local).xyz;
    vec3 normal = normalize(mat3(ModelMat) * localNormal);

    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    vertexDistance = fog_distance(position, FogShape);
    vertexTint = VertexColor * Color;
    materialTint = VertexColor;
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, vertexTint);
    lightMapColor = texelFetch(Sampler2, LightCoord / 16, 0);
    overlayColor = texelFetch(Sampler1, OverlayCoord, 0);
    texCoord0 = UV0;
}
