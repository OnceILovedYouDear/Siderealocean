# LSPosed / libxposed API 102 入口（最小保留：仅入口类名 + 无参构造器 + 3 个生命周期方法）
-keep class com.facepayisland.xposed.FacePayModule {
    public <init>();
    public void onModuleLoaded(io.github.libxposed.api.XposedModuleInterface$ModuleLoadedParam);
    public void onPackageLoaded(io.github.libxposed.api.XposedModuleInterface$PackageLoadedParam);
    public boolean onHotReloading(io.github.libxposed.api.XposedModuleInterface$HotReloadingParam);
}

# libxposed service 接口（运行时由 LSPosed 通过 XposedProvider 传入 binder，需保留 AIDL Stub/Proxy）
-keep class io.github.libxposed.service.** { *; }
-dontwarn io.github.libxposed.service.**
-dontwarn io.github.libxposed.api.**

# 星河岛官方公开 SDK 0.1.3（保护内部 AIDL / protocol 跨进程通信结构不被 repackageclasses 破坏）
-keep class com.astraisland.protocol.** { *; }
-keep class com.astraisland.sdk.** { *; }
-dontwarn com.astraisland.**

# Android Manifest 组件最小保留（不保留私有 UI 字段与 lambda 名）
-keep class com.facepayisland.app.MainActivity {
    public <init>();
}
-keep class com.facepayisland.app.XposedProvider {
    public <init>();
}
-keep class com.facepayisland.app.IslandBridgeProvider {
    public <init>();
}

# 关键加固：公开 android.jar 隐藏了 CameraManager$AvailabilityCallback 的
# onCameraOpened(String, String) / onCameraClosed(String)，子类不带 @Override，
# 必须显式保留这 4 个虚方法原名（类名本身允许扁平化混淆至 a.*）
-keepclassmembers class * extends android.hardware.camera2.CameraManager$AvailabilityCallback {
    public void onCameraOpened(java.lang.String, java.lang.String);
    public void onCameraClosed(java.lang.String);
    public void onCameraAvailable(java.lang.String);
    public void onCameraUnavailable(java.lang.String);
}

# 保留 TaskStackListener 回调（若未来扩展使用）
-keepclassmembers class * extends android.app.TaskStackListener {
    public void onTaskStackChanged();
    public void onTaskMovedToFront(...);
    public void onTaskRemoved(int);
}
-dontwarn android.app.TaskStackListener

# 精简调试元信息与全量扁平化混淆
-renamesourcefileattribute ""
-allowaccessmodification
-repackageclasses 'a'

# Release 包彻底静默 android.util.Log 输出，避免敏感支付交互日志泄漏
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static int wtf(...);
    public static boolean isLoggable(...);
}
