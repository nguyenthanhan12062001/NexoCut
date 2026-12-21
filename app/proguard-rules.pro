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

# Preserve line numbers for readable release crash stack traces while hiding original filenames.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve JNI bridge class and native method names for libnexotool_engine.so
-keepclasseswithmembernames,includedescriptorclasses class com.nexo.tool.core.nativeengine.JniNativeBridge {
    native <methods>;
}
