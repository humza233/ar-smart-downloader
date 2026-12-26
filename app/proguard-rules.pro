-keep class com.ar.smartdownloader.** { *; }
-keepclassmembers class com.ar.smartdownloader.** { *; }

-keep class com.yausername.** { *; }
-keepclassmembers class com.yausername.** { *; }

-keep class io.github.junkfood02.** { *; }
-keepclassmembers class io.github.junkfood02.** { *; }

-keepattributes Signature,InnerClasses,EnclosingMethod,AnnotationDefault
-dontwarn com.yausername.**
-dontwarn io.github.junkfood02.**
