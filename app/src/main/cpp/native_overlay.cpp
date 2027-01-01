extern "C" JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_OverlayManager_nativeSetConfig(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jboolean aimBot,
    jboolean esp,
    jfloat fov
) {
    g_state.aimAssist = (aimBot == JNI_TRUE);
    g_state.espEnabled = (esp == JNI_TRUE);
    g_state.fov = fov;
}
