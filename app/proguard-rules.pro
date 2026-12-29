-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keep @kotlinx.serialization.Serializable class * { *; }
-keepclassmembers class **$$serializer { *; }
-keepclassmembers class homes.snaix.app.yank.domain.schema.** {
    *** Companion;
}
-keepclasseswithmembers class homes.snaix.app.yank.domain.schema.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ONNX Runtime calls Java classes and constructors by name through JNI.
-keep class ai.onnxruntime.** { *; }

# ML Kit discovers these via manifest metadata and calls getDeclaredConstructor().
# The SDK's class-only keep rule does not preserve the constructor in R8 full mode.
-keep class com.google.mlkit.** implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
