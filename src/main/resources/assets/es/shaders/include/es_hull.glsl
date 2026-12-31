// The way a vertex is pushed out so that a hull stays closed where the surface has a hard edge (HullGroups): the average
// of the normals in its place, as long as it takes for each of those faces to move out by one.

uniform isamplerBuffer HullGroups;

// what a sharp point is held to, which would else go out as far as it is sharp
const float ES_HULL_LONGEST = 2.0;
// a face turned farther from the average than this no length moves out; above 0, as normals are of 8 bits
const float ES_HULL_FACING = 0.05;

// The member's normal, posed.
vec3 es_hullMember(int member, int poolBase, mat3 rows) {
#ifdef ES_DEFORMATION
    int vertex = texelFetch(HullGroups, member).x;
    vec3 normal = unpackSnorm4x8(deformed[uint(poolBase + vertex)].w).xyz;
    float length2 = dot(normal, normal);
    // cloth can leave one none: it counts for nothing
    return length2 > 0.0 ? normal * inversesqrt(length2) : vec3(0.0);
#else
    int stored = texelFetch(HullGroups, member + 1).x;
    // each byte to the top and down again, for its sign
    return esPosedNormal(rows, vec3(ivec3(stored << 24, stored << 16, stored << 8) >> 24));
#endif
}

vec3 es_hullNormal(vec3 own, int poolBase, mat3 rows) {
    int group = texelFetch(HullGroups, gl_VertexID).x;
    if (group == 0) {
        return own;
    }
    bool follows = group < 0;
    group = abs(group);
    int count = texelFetch(HullGroups, group).x;
    vec3 sum = vec3(0.0);
    for (int i = 0; i < count; i++) {
        sum += es_hullMember(group + 1 + i * 2, poolBase, rows);
    }
    // back to back, as a sheet's two sides: packed to 8 bits, and in the pool once more, they leave up to 4e-4
    if (dot(sum, sum) < 5e-4) {
        return follows ? vec3(0.0) : own;
    }
    vec3 along = normalize(sum);
    float least = 1.0;
    float most = -1.0;
    for (int i = 0; i < count; i++) {
        float facing = dot(along, es_hullMember(group + 1 + i * 2, poolBase, rows));
        least = facing < ES_HULL_FACING ? least : min(least, facing);
        most = max(most, facing);
    }
    // the edge of a blade, or a needle's tip: not one of its faces can move out by one
    if (most * ES_HULL_LONGEST < 1.0) {
        return along * ES_HULL_LONGEST;
    }
    // where one box stands on another, the faces between them: along the average they would slide out from there, and
    // along their own normals their edges would stay on the sides of the body, where a pass drawn a little nearer shows
    if (!follows && dot(along, own) < ES_HULL_FACING) {
        return normalize(own - along);
    }
    return along * min(1.0 / least, ES_HULL_LONGEST);
}
