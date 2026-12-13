// The level's light around the camera, for a mesh lit where each of its vertices is (design doc 82): what
// LevelLightVolume keeps, read as LightWindow reads it on the CPU. Change one, change the other.

// A section of the window: 0 where none is kept, otherwise its brick plus one. Axes x, z, y.
uniform usampler3D ESLightPages;
// A block: block light << 4 | sky light, sixteen cubed a section, axes x, z, y as a DataLayer orders them.
uniform usampler3D ESLightBricks;
// The camera's place in the window, in blocks from the window's lowest corner.
uniform vec3 ESLightOrigin;

// Set in the block half of a packed light: this mesh is lit where each vertex is (LevelLightVolume.PER_VERTEX).
const int ES_LIGHT_PER_VERTEX = 32768;

// A block's packed light, from the window's lowest corner; -1 where none is kept.
int esLightCell(ivec3 block) {
    ivec3 pages = textureSize(ESLightPages, 0);
    if (any(lessThan(block, ivec3(0)))) {
        return -1;
    }
    ivec3 section = block >> 4;
    if (section.x >= pages.x || section.z >= pages.y || section.y >= pages.z) {
        return -1;
    }
    int page = int(texelFetch(ESLightPages, ivec3(section.x, section.z, section.y), 0).r);
    if (page == 0) {
        return -1;
    }
    int brick = page - 1;
    int side = textureSize(ESLightBricks, 0).x >> 4;
    ivec3 corner = ivec3(brick % side, brick / side % side, brick / (side * side)) << 4;
    ivec3 inside = block & 15;
    return int(texelFetch(ESLightBricks, corner + ivec3(inside.x, inside.z, inside.y), 0).r);
}

// The light coordinates (block * 16, sky * 16, with sixteen steps between levels) at a camera-relative point on a
// surface facing `normal`; `fallback` where none of the blocks around it are kept. Half a block out along the normal,
// blended between the eight blocks around that point; one 0 on both counts takes no part (a solid block stores 0, and
// vanilla's smooth lighting takes the face's neighbour in its place rather than darken a face beside a wall).
ivec2 esLightAt(vec3 position, vec3 normal, ivec2 fallback) {
    vec3 at = position + ESLightOrigin + normal * 0.5 - 0.5;
    vec3 floored = floor(at);
    vec3 f = at - floored;
    ivec3 base = ivec3(floored);
    vec2 sum = vec2(0.0);
    float weight = 0.0;
    bool known = false;
    for (int i = 0; i < 8; i++) {
        ivec3 corner = ivec3(i & 1, (i >> 1) & 1, i >> 2);
        int v = esLightCell(base + corner);
        if (v < 0) {
            continue;
        }
        known = true;
        if (v == 0) {
            continue;
        }
        vec3 w = mix(vec3(1.0) - f, f, vec3(corner));
        float w3 = w.x * w.y * w.z;
        sum += w3 * vec2(float(v >> 4), float(v & 15));
        weight += w3;
    }
    if (!known) {
        return fallback;
    }
    return weight > 0.0 ? ivec2(round(sum / weight * 16.0)) : ivec2(0);
}
