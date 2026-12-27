#version 150

// How far away the bodies seen from afar are told to be (FarAsNear), where With them in it the depth is another than
// Without: as it is up to half of the distance they are told Within, and only a little more the further away it is.
uniform sampler2D Without;
uniform sampler2D With;
uniform mat4 LevelProj;
uniform mat4 LevelProjInverse;
uniform vec2 LevelSize;
uniform float Within;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    ivec2 texel = ivec2(gl_FragCoord.xy);
    float depth = texelFetch(With, texel, 0).r;
    if (depth == texelFetch(Without, texel, 0).r) discard;
    vec4 seen = LevelProjInverse * vec4(vec3(gl_FragCoord.xy / LevelSize, depth) * 2.0 - 1.0, 1.0);
    vec3 at = seen.xyz / seen.w;
    float share = length(at) / Within;
    fragColor = vec4(0.0);
    if (share <= 0.5) {
        gl_FragDepth = depth;
        return;
    }
    vec4 clip = LevelProj * vec4(at * ((0.6 - 0.05 / share) / share), 1.0);
    gl_FragDepth = clip.z / clip.w * 0.5 + 0.5;
}
