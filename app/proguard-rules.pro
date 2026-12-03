# Surubim Fire TV — Regras R8 / ProGuard (ofuscacao segura)
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Preserva Application, Activities, Services e Views customizadas
-keep public class app.surubim.tv.SurubimTvApp { *; }
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Application
-keep public class * extends android.app.Service
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Preserva Media3 / ExoPlayer e HLS
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Evita warnings de libs opcionais
-dontwarn org.checkerframework.**
-dontwarn com.google.errorprone.**
-dontwarn kotlin.**
