// A normal posed by bones, the rows of their blended transform as the columns here. A bone scaled to 0 along it leaves
// it no length: the surface is flat then, and faces the way the cofactors turn it (esNormalToWorld).
vec3 esPosedNormal(mat3 rows, vec3 normal) {
    vec3 posed = normal * rows;
    float length2 = dot(posed, posed);
    if (length2 <= 1e-30) {
        posed = normal * mat3(cross(rows[1], rows[2]), cross(rows[2], rows[0]), cross(rows[0], rows[1]));
        length2 = dot(posed, posed);
    }
    // a point or a line faces no way
    return length2 > 1e-30 ? posed * inversesqrt(length2) : vec3(0.0, 1.0, 0.0);
}
