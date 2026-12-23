/*
 * Copyright (C) 2012 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package com.monoboard.app.latin.utils;

public final class JniUtils {
    private static final String TAG = JniUtils.class.getSimpleName();
    public static final String JNI_LIB_NAME = "jni_latinime";
    public static final String JNI_LIB_NAME_GOOGLE = "jni_latinimegoogle";

    // The bundled gesture library (libjni_latinimegoogle.so in jniLibs) registers the
    // gesture suggest policy. If it cannot be loaded, fall back to the built-in library
    // built from the open-source JNI code, which has no gesture support.
    public static boolean sHaveGestureLib = false;
    static {
        try {
            System.loadLibrary(JNI_LIB_NAME_GOOGLE);
            sHaveGestureLib = true;
        } catch (UnsatisfiedLinkError ue) {
            Log.e(TAG, "Could not load native library " + JNI_LIB_NAME_GOOGLE, ue);
            try {
                System.loadLibrary(JNI_LIB_NAME);
            } catch (UnsatisfiedLinkError ule) {
                Log.e(TAG, "Could not load native library " + JNI_LIB_NAME, ule);
            }
        }
    }

    private JniUtils() {
    }

    public static void loadNativeLibrary() {
        // Ensures the static initializer is called
    }
}
