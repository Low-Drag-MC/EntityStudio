#version 150

// Lays Distant terrain, which another mod drew into a picture of its own (DistantTerrain), into the depth of the Level
// where that has nothing, as far as the projection of the level reaches.
uniform sampler2D Level;
uniform sampler2D Distant;
uniform float Nothing;
uniform mat4 DistantProjInverse;
uniform mat4 LevelProj;
uniform vec2 LevelSize;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec2 at = gl_FragCoord.xy / LevelSize;
    if (at.x > 1.0 || at.y > 1.0 || texelFetch(Level, ivec2(gl_FragCoord.xy), 0).r < 1.0) discard;
    float depth = texture(Distant, gl_FragCoord.xy / vec2(textureSize(Level, 0))).r;
    if (depth == Nothing) discard;
    vec4 seen = DistantProjInverse * vec4(vec3(at, depth) * 2.0 - 1.0, 1.0);
    vec4 clip = LevelProj * vec4(seen.xyz / seen.w, 1.0);
    float laid = clip.z / clip.w * 0.5 + 0.5;
    if (laid >= 1.0) discard;
    gl_FragDepth = laid;
    fragColor = vec4(0.0);
}
