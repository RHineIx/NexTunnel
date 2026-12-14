# NexTunnel ProGuard rules.
# JNI bridges: native code looks these up by exact name.
-keep class hev.htproxy.TProxyService { *; }
-keep class app.nextunnel.engine.NexFile { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
