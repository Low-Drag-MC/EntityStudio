#version 150

#moj_import <fog.glsl>

// es:lit — the fragment stage of the built-in lit shader (doc 48 §5.3). Its uniforms are its
// parameters by name: the program around it is put together from the shader's parameter list.
uniform sampler2D BaseColor;
uniform vec4 BaseColorRect;
uniform sampler2D Emission;
uniform vec4 EmissionRect;
uniform vec4 EmissionColor;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

// The alpha a pixel has to reach to survive — the material's, not a constant: its cutoff, 0.1 for a
// blending mode (vanilla's floor), zero for opaque. Which is why this stage never learns what a blend mode is.
uniform float AlphaCutoff;

// Where the emission goes: with the rest (0), by itself (1) for the pass that adds it over a surface drawn without, by a
// shader pack or by this one told to leave it out (-1).
uniform int EmissionMode;

in float vertexDistance;
in vec4 vertexColor;
in vec4 vertexColorBack;
in vec4 lightMapColor;
in vec4 overlayColor;
in vec2 texCoord0;

out vec4 fragColor;

// rendertype_entity_cutout_no_cull, with the emission added after the light: our meshes sit in the
// same light as every vanilla entity, so this must not be a bespoke lighting model.
void main() {
    vec4 color = texture(BaseColor, mix(BaseColorRect.xy, BaseColorRect.zw, texCoord0));
    if (color.a < AlphaCutoff) {
        discard;
    }
    color *= (gl_FrontFacing ? vertexColor : vertexColorBack) * ColorModulator;
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    color *= lightMapColor;
    if (EmissionMode > 0) {
        color.rgb = vec3(0.0);
    }
    if (EmissionMode >= 0) {
        // unlit by the world: a glow is as bright in a cave as at noon
        color.rgb += texture(Emission, mix(EmissionRect.xy, EmissionRect.zw, texCoord0)).rgb * EmissionColor.rgb;
    }
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}
