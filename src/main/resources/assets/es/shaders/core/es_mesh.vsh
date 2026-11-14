#version 150

#moj_import <light.glsl>
#moj_import <fog.glsl>

// Rigid geometry, one subject per draw.
//
// This is what a static mesh is drawn with — and, once the deformation pipeline lands, what a
// deformed one is drawn with too: a deformation writes the geometry stream, and a draw that reads
// an already-written geometry stream has nothing left to do that this does not already do. Unreal
// says the same thing structurally by having its GPU-skinning passthrough vertex factory inherit
// from the static mesh factory rather than from the skinned one.

in vec3 Position;
in vec3 Normal;
in vec2 UV0;
in vec4 Color;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;

// ⚠️ The object's own transform, SEPARATE from ModelViewMat, and the separation is the point.
// Folding it into ModelViewMat draws in the right place but leaves `Position` in the model's own
// space, and the fog distance is computed from exactly that — so a character a hundred blocks away
// was told it was one block from the camera and never faded into the distance at all. The instanced
// shader has always had the model matrix apart from the camera's and has always been right; this is
// the single-draw path agreeing with it, which is also what stops the editor preview from lying.
uniform mat4 ModelMat;

uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;

// per-draw, so uniforms here rather than the per-vertex attributes vanilla uses: this mesh is
// uploaded once and drawn for the life of the model, and baking a light level into it would freeze
// the entity's lighting at whatever it was when the model loaded
uniform ivec2 LightCoord;
uniform ivec2 OverlayCoord;
uniform vec4 VertexColor;

out float vertexDistance;
out vec4 vertexColor;
// the same colour unlit — what an unlit shader draws with (doc 48 §5.3)
out vec4 vertexTint;
out vec4 materialTint;
out vec4 lightMapColor;
out vec4 overlayColor;
out vec2 texCoord0;

// ⚠️ The same depth in every program built on this stage: a glint is drawn over the base pass with
// depth test EQUAL, by another program, and GLSL only promises two programs agree when this says so
invariant gl_Position;

void main() {
    // camera-relative, which is the space vanilla's fog and lighting helpers expect
    vec3 position = (ModelMat * vec4(Position, 1.0)).xyz;
    // the model matrix may carry scale, so the normal is renormalised after it
    vec3 normal = normalize(mat3(ModelMat) * Normal);

    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    vertexDistance = fog_distance(position, FogShape);
    vertexTint = VertexColor * Color;
    materialTint = VertexColor;
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, vertexTint);
    lightMapColor = texelFetch(Sampler2, LightCoord / 16, 0);
    overlayColor = texelFetch(Sampler1, OverlayCoord, 0);
    texCoord0 = UV0;
}
