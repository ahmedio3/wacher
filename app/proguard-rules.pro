# R8 rules for the release build.
#
# The release APK is shrunk and optimised, so every class that is reached
# through reflection (Moshi generated adapters, Retrofit interfaces, Firestore
# documents, Room) has to be named here explicitly.

# Readable stack traces from crash reports.
#
# SourceFile and LineNumberTable keep the file name and line of every frame, which
# is what lets a stack be read (and retraced against the mapping file). The source
# file name is deliberately NOT renamed to "SourceFile": the app posts its own crash
# reports, and a frame that reads "HomeScreen.kt:244" identifies the screen on the
# spot, while every frame reading "SourceFile:1" identifies nothing.
-keepattributes SourceFile,LineNumberTable
-keepattributes SourceFile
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
-keep class com.aria.stream.data.remote.** { *; }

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
# The app's own class and method names are kept. R8 still removes code nothing
# reaches and still shrinks resources, but a stack that arrives at the app's own
# crash endpoint names the screen and the composable instead of `pl3.o`, and
# Crashlytics retrace keeps working because the mapping records the same names.
-keepnames class com.aria.stream.** { *; }

# The application and activity classes are referenced from the manifest.
-keep class com.aria.stream.MainActivity { *; }
-keep class com.aria.stream.AriaApplication { *; }

# ------------------------------------------------ CloudStream extension host
# Downloaded .cs3 extensions link against these host classes by exact name
# and signature at runtime, so R8 must keep every one of them untouched.
-keep class com.lagradost.** { *; }
-keep interface com.lagradost.** { *; }
-keep class com.aria.stream.extensions.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn kotlinx.serialization.**
-dontwarn org.jsoup.**
