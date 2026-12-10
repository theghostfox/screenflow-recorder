# ScreenFlow Recorder ProGuard / R8 Rules
-keep class com.screenflow.recorder.data.model.** { *; }
-keepclassmembers class * extends android.app.Service {
    public *;
}
