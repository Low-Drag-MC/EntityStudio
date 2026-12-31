// A normal posed by bones, the rows of their blended transform as the columns here. A bone scaled to 0 along it leaves
// it only what its 8 bits are off by: the surface is flat then, and faces the way the cofactors turn it
// (esNormalToWorld). CpuSkinner.poseNormal is the same.
vec3 esPosedNormal(mat3 rows, vec3 normal) {
    vec3 posed = normal * rows;
    float length2 = dot(posed, posed);
    float size2 = dot(rows[0], rows[0]) + dot(rows[1], rows[1]) + dot(rows[2], rows[2]);
    float most2 = size2 * dot(normal, normal);
    // between the most 8 bits are off by, 4.7e-5, and a bone scaled to a hundredth, thin and not flat, from 5e-5 on
    if (length2 > 4.8e-5 * most2) {
        return posed * inversesqrt(length2);
    }
    vec3 facing = normal * mat3(cross(rows[1], rows[2]), cross(rows[2], rows[0]), cross(rows[0], rows[1]));
    float facing2 = dot(facing, facing);
    // a point or a line faces no way
    if (facing2 <= 1e-12 * size2 * most2) {
        return vec3(0.0, 1.0, 0.0);
    }
    facing *= inversesqrt(facing2);
    // mirrored; nearer to 0 than this it is rounding, and of either sign
    return dot(posed, facing) < -1e-5 * sqrt(most2) ? -facing : facing;
}
