#version 150

#moj_import <fog.glsl>

// es:glint — vanilla's rendertype_armor_entity_glint, drawn over a mesh as an overlay (doc 48
// §5.6). The texture matrix is vanilla's own animated one (setupGlintTexturing), applied to the
// mesh's UVs here rather than in the vertex stage, which is the framework's.
uniform sampler2D BaseColor;
uniform vec4 BaseColorRect;
uniform mat4 TextureMat;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
// the Glint Strength accessibility option
uniform float GlintAlpha;

in float vertexDistance;
// the material's tint alone: vanilla's glint has no vertex colour, so a mesh's baked shading must not dim it
in vec4 materialTint;
in vec2 texCoord0;

out vec4 fragColor;

void main() {
    vec2 uv = (TextureMat * vec4(texCoord0, 0.0, 1.0)).xy;
    vec4 color = texture(BaseColor, mix(BaseColorRect.xy, BaseColorRect.zw, uv)) * materialTint * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
    float fade = linear_fog_fade(vertexDistance, FogStart, FogEnd) * GlintAlpha;
    fragColor = vec4(color.rgb * fade, color.a);
}
