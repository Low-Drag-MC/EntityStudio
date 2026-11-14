#version 150

#moj_import <light.glsl>
#moj_import <fog.glsl>

// 256 matches doc 02's bone limit.
//
// Stored as three vec4 ROWS per bone rather than as a matrix type. A bone transform is affine, so
// its fourth row is always (0,0,0,1) and need not be shipped — but declaring the array as mat4x3
// does not save anything: drivers pad each matrix column to a full vec4 register, so 256 mat4x3
// occupies the same 1024 registers as 256 mat4 and blows the limit outright (measured: "Constant
// register limit exceeded ... more than 1024 registers needed"). Packing the rows by hand is the
// only form that actually costs 3 registers per bone.
const int MAX_BONES = 256;

in vec3 Position;
in vec3 Normal;
in vec2 UV0;
// per-vertex colour, multiplied into the per-draw tint. It was missing from the format this shader
// used to read, so a model with COLOR_0 looked one way through the CPU submission path and another
// here — and here is where everybody is.
in vec4 Color;
in uvec4 Joints;
// ⚠️ Integer, not a normalised float. Weights are four bytes summing to 255, and the only vertex
// usage vanilla normalises four components through is COLOR, of which a format may declare one.
// Declaring them honestly and scaling here beats a declaration that lies about its own type.
in uvec4 Weights;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;

// ⚠️ The subject's own transform, SEPARATE from ModelViewMat — see es_mesh.vsh. Folded in, it drew
// in the right place but left the fog distance measured in the rig's own space, so a character a
// hundred blocks off was told it was one block away and never faded.
uniform mat4 ModelMat;

uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;

// per-entity, so uniforms here rather than the per-vertex attributes vanilla uses: this mesh is
// uploaded once and drawn for the life of the model
uniform ivec2 LightCoord;
uniform ivec2 OverlayCoord;
uniform vec4 VertexColor;

// set with a raw glUniform4fv — vanilla's Uniform cannot express an array this large
uniform vec4 Palette[MAX_BONES * 3];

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
    vec4 w = vec4(Weights) * (1.0 / 255.0);
    // rows blend just as well as matrices do, and a row applied to a point is one dot product
    vec4 r0 = Palette[Joints.x * 3u] * w.x + Palette[Joints.y * 3u] * w.y
            + Palette[Joints.z * 3u] * w.z + Palette[Joints.w * 3u] * w.w;
    vec4 r1 = Palette[Joints.x * 3u + 1u] * w.x + Palette[Joints.y * 3u + 1u] * w.y
            + Palette[Joints.z * 3u + 1u] * w.z + Palette[Joints.w * 3u + 1u] * w.w;
    vec4 r2 = Palette[Joints.x * 3u + 2u] * w.x + Palette[Joints.y * 3u + 2u] * w.y
            + Palette[Joints.z * 3u + 2u] * w.z + Palette[Joints.w * 3u + 2u] * w.w;

    vec4 p = vec4(Position, 1.0);
    vec4 skinned = vec4(dot(r0, p), dot(r1, p), dot(r2, p), 1.0);
    vec3 skinnedNormal = vec3(dot(r0.xyz, Normal), dot(r1.xyz, Normal), dot(r2.xyz, Normal));

    // then into camera-relative space, which is where fog and the lighting helpers want it
    vec3 position = (ModelMat * skinned).xyz;
    // the palette and the model matrix may both carry scale, so normalise once at the end — the
    // instanced shader does exactly this, and the two agreeing is what stops a preview from lying
    vec3 normal = normalize(mat3(ModelMat) * skinnedNormal);

    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    vertexDistance = fog_distance(position, FogShape);
    vertexTint = VertexColor * Color;
    materialTint = VertexColor;
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, vertexTint);
    lightMapColor = texelFetch(Sampler2, LightCoord / 16, 0);
    overlayColor = texelFetch(Sampler1, OverlayCoord, 0);
    texCoord0 = UV0;
}
