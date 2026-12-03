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

# Started by Shizuku in a process of its own, by class name
-keep class net.typeblog.shelter.services.ShizukuShellService { *; }
-keep class net.typeblog.shelter.services.IShizukuShell { *; }
-keep class net.typeblog.shelter.services.IShizukuShell$* { *; }

# Keep readable stack traces in the debug log
-keepattributes SourceFile,LineNumberTable

# Settings pages are created from the class names in the preference XML
-keep public class * extends androidx.fragment.app.Fragment { public <init>(); }
