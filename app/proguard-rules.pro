# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile
# --- Stopify release shrinking ---
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
# WebView JS bridges (token / login) are called by name from JavaScript
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
# MediaSessionService is bound by name from the manifest
-keep class com.shashwat.stopify.player.PlaybackService { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**

# Nama kelas tidak diacak: hanya kode tak terpakai yang dibuang, log error tetap terbaca.
-dontobfuscate
# NewPipeExtractor dan mesin JavaScript-nya (Rhino) memakai refleksi.
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn javax.annotation.**
-dontwarn com.google.re2j.**

# Engine BloodyTube: nama dipakai jembatan JNI
-keep class app.bloodytube.engine.Native { *; }
