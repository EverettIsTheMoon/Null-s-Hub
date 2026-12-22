# NewPipeExtractor runs YouTube's player script through Rhino, which uses reflection.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-keep class org.schabi.newpipe.extractor.services.youtube.protos.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn com.google.re2j.**
-dontwarn org.jspecify.**

# Rhino's bytecode linker is desktop-only; on Android its interpreter runs instead.
-dontwarn jdk.dynalink.**
