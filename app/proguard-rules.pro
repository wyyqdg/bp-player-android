# libplayer.so resolves JNI entry points by Java_is_xyz_mpv_MPVLib_* names and calls
# static callbacks directly; preserve the class, members, package and signatures.
-keep class is.xyz.mpv.MPVLib { *; }

# Media3 DefaultRenderersFactory reflectively probes this exact extension class/constructor
# in the KeepAlive background path. ExoBackend also inserts one instance directly.
-keepnames class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
-keepclassmembers class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer {
    public <init>(android.os.Handler, androidx.media3.exoplayer.audio.AudioRendererEventListener, androidx.media3.exoplayer.audio.AudioSink);
}

# libffmpegJNI binds the decoder/library native methods by package, class and method names.
-keepclasseswithmembernames,includedescriptorclasses class androidx.media3.decoder.ffmpeg.** {
    native <methods>;
}

# Flat-file jars omit these optional annotations / desktop helpers; Android paths do not use them.
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.annotation.**
-dontwarn com.google.re2j.**
-dontwarn java.beans.**
-dontwarn javax.lang.model.SourceVersion
