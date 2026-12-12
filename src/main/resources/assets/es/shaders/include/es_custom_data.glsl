// The drawn object's custom primitive data, for a shader graph or a plain shader reading some of it (design doc 77 §9):
// ES_CUSTOM_DATA_TEXELS texels of four floats, Unreal's CustomPrimitiveData. Nothing for any other program.
//
// Batched, it is each instance's own, the last texels of its block (es_vertex.glsl's layout), so objects that differ
// in it are still one draw. Alone, it is a uniform array. The fragment stage reads it at the row the vertex stage
// passed down as a flat varying, rather than as values: those would take up to 36 of the 64 vertex output components
// GL 3.2 promises, on top of the graph's own varyings.
//
// The vertex stage has it through es_vertex.glsl; the fragment stage defines ES_CUSTOM_DATA_FRAGMENT, the count and
// the variant before importing it (a plain shader's through CustomDataGlsl's include).

#if ES_CUSTOM_DATA_TEXELS > 0

#if defined(ES_RIGID_INSTANCED) || defined(ES_SKINNED_INSTANCED) || defined(ES_DEFORMED_INSTANCED)
#ifdef ES_CUSTOM_DATA_FRAGMENT
uniform samplerBuffer InstanceData;
#else
int es_customRow() {
    return InstanceBase + (gl_InstanceID + 1) * InstanceStride - ES_CUSTOM_DATA_TEXELS;
}
#endif
vec4 es_customData(int row, int texel) {
    return texelFetch(InstanceData, row + texel);
}
#else
uniform vec4 CustomData[ES_CUSTOM_DATA_TEXELS];
#ifndef ES_CUSTOM_DATA_FRAGMENT
int es_customRow() {
    return 0;
}
#endif
vec4 es_customData(int row, int texel) {
    return CustomData[texel];
}
#endif

#endif
