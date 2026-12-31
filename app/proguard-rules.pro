# Proguard rules for Offish Scanner
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn com.google.android.gms.**
-dontwarn com.google.mlkit.**

# Keep domain models and serialized classes
-keep class com.offish.app.domain.model.** { *; }
-keep class com.offish.app.data.repository.** { *; }
-keep class com.offish.app.engine.** { *; }

# Keep Compose runtime annotations
-keepclassmembers class * {
    @androidx.compose.runtime.Composable *;
    @androidx.compose.runtime.ReadOnlyComposable *;
}
