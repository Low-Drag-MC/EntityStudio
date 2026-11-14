#version 150

#moj_import <light.glsl>
#moj_import <fog.glsl>

// Rigid geometry, a whole crowd per draw.
//
// The same instance-data layout the skinned instanced shader uses, minus the palette: a batch of
// static props and a batch of characters differ in whether their geometry needed deforming, which
// is decided before the draw and is nothing this stage has to know.

in vec3 Position;
in vec3 Normal;
in vec2 UV0;
in vec4 Color;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;

uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;

// Everything that would otherwise be a per-draw uniform, one block per instance. A buffer texture
// rather than an SSBO: SSBOs need GL 4.3 while Minecraft itself only requires 3.2, and samplerBuffer
// has been available since 3.1 — a static mesh has no reason to raise the floor above the game's.
//
// Layout per instance, in RGBA32F texels:
//   0..2  model matrix, as three affine rows
//   3     tint colour
//   4     (lightU, lightV, overlayU, overlayV)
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

    vec4 local = vec4(Position, 1.0);
    vec3 position = vec3(dot(m0, local), dot(m1, local), dot(m2, local));
    // the model matrix may carry scale, so the normal is renormalised after it
    vec3 normal = normalize(vec3(dot(m0.xyz, Normal), dot(m1.xyz, Normal), dot(m2.xyz, Normal)));

    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    vertexDistance = fog_distance(position, FogShape);
    vertexTint = tint * Color;
    materialTint = tint;
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, vertexTint);
    lightMapColor = texelFetch(Sampler2, ivec2(lightOverlay.xy) / 16, 0);
    overlayColor = texelFetch(Sampler1, ivec2(lightOverlay.zw), 0);
    texCoord0 = UV0;
}
