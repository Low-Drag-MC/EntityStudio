#version 150

#moj_import <light.glsl>
#moj_import <fog.glsl>

in vec3 Position;
in vec3 Normal;
in vec2 UV0;
// per-vertex colour — see es_skinned.vsh; both paths have to agree about it or the batched crowd
// and the single editor subject would not look the same
in vec4 Color;
in uvec4 Joints;
// integer weights, scaled below — see es_skinned.vsh
in uvec4 Weights;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;

uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;

// Everything that used to be a per-draw uniform now lives here, one block per instance, so a whole
// crowd is one draw call. A buffer texture rather than an SSBO: SSBOs need GL 4.3 while Minecraft
// itself only requires 3.2, and samplerBuffer has been available since 3.1 — raising the hardware
// floor above the game's own buys nothing when the data is this small.
//
// Layout per instance, in RGBA32F texels:
//   0..2  model matrix, as three affine rows
//   3     tint colour
//   4     (lightU, lightV, overlayU, overlayV)
//   5..   bone palette, three affine rows per bone
uniform samplerBuffer InstanceData;
uniform int InstanceStride;

const int PALETTE_OFFSET = 5;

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

    int b0 = base + PALETTE_OFFSET + int(Joints.x) * 3;
    int b1 = base + PALETTE_OFFSET + int(Joints.y) * 3;
    int b2 = base + PALETTE_OFFSET + int(Joints.z) * 3;
    int b3 = base + PALETTE_OFFSET + int(Joints.w) * 3;

    vec4 w = vec4(Weights) * (1.0 / 255.0);
    vec4 r0 = texelFetch(InstanceData, b0) * w.x + texelFetch(InstanceData, b1) * w.y
            + texelFetch(InstanceData, b2) * w.z + texelFetch(InstanceData, b3) * w.w;
    vec4 r1 = texelFetch(InstanceData, b0 + 1) * w.x + texelFetch(InstanceData, b1 + 1) * w.y
            + texelFetch(InstanceData, b2 + 1) * w.z + texelFetch(InstanceData, b3 + 1) * w.w;
    vec4 r2 = texelFetch(InstanceData, b0 + 2) * w.x + texelFetch(InstanceData, b1 + 2) * w.y
            + texelFetch(InstanceData, b2 + 2) * w.z + texelFetch(InstanceData, b3 + 2) * w.w;

    vec4 bind = vec4(Position, 1.0);
    vec4 skinned = vec4(dot(r0, bind), dot(r1, bind), dot(r2, bind), 1.0);
    vec3 skinnedNormal = vec3(dot(r0.xyz, Normal), dot(r1.xyz, Normal), dot(r2.xyz, Normal));

    vec3 position = vec3(dot(m0, skinned), dot(m1, skinned), dot(m2, skinned));
    // the palette and the model matrix may both carry scale, so normalise once at the end
    vec3 normal = normalize(vec3(dot(m0.xyz, skinnedNormal), dot(m1.xyz, skinnedNormal),
                                 dot(m2.xyz, skinnedNormal)));

    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    vertexDistance = fog_distance(position, FogShape);
    vertexTint = tint * Color;
    materialTint = tint;
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, vertexTint);
    lightMapColor = texelFetch(Sampler2, ivec2(lightOverlay.xy) / 16, 0);
    overlayColor = texelFetch(Sampler1, ivec2(lightOverlay.zw), 0);
    texCoord0 = UV0;
}
