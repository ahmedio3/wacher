# R8 rules for the release build.
#
# The release APK is shrunk and optimised, so every class that is reached
# through reflection (Moshi generated adapters, Retrofit interfaces, Firestore
# documents, Room) has to be named here explicitly.

# Readable stack traces from crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault

# ---------------------------------------------------------------- Moshi
# Moshi resolves the generated adapter of a @JsonClass model by name at runtime
# (<Model>JsonAdapter), so both sides must keep their original names.
-keep @com.squareup.moshi.JsonClass class * { *; }
-keepnames @com.squareup.moshi.JsonClass class ** { *; }
-keep class **JsonAdapter {
    <init>(...);
    <fields>;
}
-keep @com.squareup.moshi.JsonQualifier interface *
-keepclasseswithmembers class * {
    @com.squareup.moshi.* <methods>;
}
-dontwarn org.codehaus.moshi.**
-dontwarn javax.annotation.**

# The TMDB / MovieBox / EzVid payload models are parsed by field name.
-keep class com.aistudio.cinemios.fxtyr.data.remote.** { *; }

# ---------------------------------------------------------------- Retrofit
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn retrofit2.**
-dontwarn kotlin.Unit
-dontwarn retrofit2.KotlinExtensions
-dontwarn retrofit2.KotlinExtensions$*

# ---------------------------------------------------------------- OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ---------------------------------------------------------------- Firebase
# Firestore maps documents to fields through annotations and reflection.
-keep class com.google.firebase.firestore.PropertyName { *; }
-keep class com.google.firebase.firestore.DocumentId { *; }
-keep class com.google.firebase.firestore.ServerTimestamp { *; }
-keep class com.google.firebase.firestore.Exclude { *; }
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <fields>;
    @com.google.firebase.firestore.DocumentId <fields>;
    @com.google.firebase.firestore.ServerTimestamp <fields>;
    @com.google.firebase.firestore.Exclude <fields>;
}
-keepnames class com.google.firebase.firestore.** { *; }
-keepnames class com.google.firebase.auth.** { *; }
-dontwarn com.google.firebase.**

# Google sign-in through Credential Manager.
-keep class com.google.android.libraries.identity.googleid.** { *; }

# ---------------------------------------------------------------- Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepnames @androidx.room.Entity class *
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-dontwarn androidx.room.paging.**

# ---------------------------------------------------------------- App
# The application and activity classes are referenced from the manifest.
-keep class com.aistudio.cinemios.fxtyr.MainActivity { *; }
-keep class com.aistudio.cinemios.fxtyr.WatcheraApplication { *; }
