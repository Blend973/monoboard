# Keep native methods
-keepclassmembers class * {
    native <methods>;
}

# JNI_OnLoad registers native methods on these classes by name via RegisterNatives and
# fails to load the library if any class is missing, so anchor the classes themselves
# (not just their native methods) against shrinking.
-keep class com.android.inputmethod.latin.BinaryDictionary { native <methods>; }
-keep class com.android.inputmethod.latin.utils.BinaryDictionaryUtils { native <methods>; }
-keep class com.android.inputmethod.latin.DicTraverseSession { native <methods>; }
-keep class com.android.inputmethod.keyboard.ProximityInfo { native <methods>; }

# Keep classes that are used as a parameter type of methods that are also marked as keep
# to preserve changing those methods' signature.
-keep class com.monoboard.app.latin.dictionary.Dictionary
-keep class com.monoboard.app.latin.NgramContext
-keep class com.monoboard.app.latin.makedict.ProbabilityInfo

# after upgrading to gradle 8, stack traces contain "unknown source"
-keepattributes SourceFile,LineNumberTable
-dontobfuscate
