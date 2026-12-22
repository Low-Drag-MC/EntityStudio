// The drawn object, for a shader graph's code in a shader pack's program (design doc 85): both stages'. Names no pack
// has, and nothing before them defines anything: this goes into the pack's program as it is.
//
// Batched, each object has a row of es_SubjectStride texels in es_SubjectData: its transform's three affine rows (object to
// camera-relative), its normal matrix's three, then its custom primitive data. Drawn alone, the same are uniforms.

uniform samplerBuffer es_SubjectData;
uniform int es_SubjectStride;
// as many texels as MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS takes
uniform vec4 es_CustomData[9];

vec4 es_customData(int row, int texel) {
    return row < 0 ? es_CustomData[texel] : texelFetch(es_SubjectData, row + texel);
}
