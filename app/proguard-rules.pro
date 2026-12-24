# ProGuard rules for PhenoGuard
# Keep line numbers for Play Console crash reports.
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations
-renamesourcefileattribute SourceFile

# TensorFlow Lite (interpreter + Java API)
-keep class org.tensorflow.lite.** { *; }
-keepclassmembers class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**

# ML Kit Face Detection / bundled native helpers
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_face.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.internal.mlkit_vision_face.**

# CameraX
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# Room entities/DAOs/database (reflection/annotation generated adapters)
-keep class androidx.room.** { *; }
-keep @androidx.room.* class * { *; }
-keep class com.phenoguard.app.data.local.entity.** { *; }
-keep class com.phenoguard.app.data.local.dao.** { *; }
-keep class com.phenoguard.app.data.local.database.** { *; }

# Firebase / Google services models used by SDK reflection
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# App model/data classes serialized or reflected by JSON/Firebase/report transfer.
-keep class com.phenoguard.app.domain.** { *; }
-keep class com.phenoguard.app.data.transfer.** { *; }
-keep class com.phenoguard.app.remote.** { *; }

# Keep enums used by persisted names.
-keepclassmembers enum * { *; }
