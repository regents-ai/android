# Regents Mobile Android ProGuard / R8 Rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Kotlinx Serialization
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-dontwarn kotlinx.serialization.**
-keep,includedescriptorclasses class com.regentslabs.mobile.**$$serializer { *; }
-keepclassmembers class com.regentslabs.mobile.** {
    *** Companion;
}
-keepclasseswithmembers class com.regentslabs.mobile.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Privy Android SDK
-keep class io.privy.** { *; }
-dontwarn io.privy.**

# Google LiteRT-LM On-Device Inference JNI
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn com.google.ai.edge.litertlm.**
-dontwarn com.google.ai.edge.litert.**

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
