# Siderealocean

> **闭源专有软件 / Proprietary Closed-Source Software**
> 本仓库源码仅作公开阅读与透明度审阅之用，**非开源许可**。未经版权方事先书面授权，禁止编译、签名、修改、二改或再分发。仅允许从官方 [Releases](https://github.com/OnceILovedYouDear/Siderealocean/releases) 下载正式签名 APK 安装在本人设备上作个人非商业使用。详情请参阅 [LICENSE](LICENSE)。

`Siderealocean`（应用包名 `com.facepayisland`）是一款基于纯 Java 17 与 libxposed API 102 的 Android / ColorOS 人脸支付灵动岛动画与微信纯面部支付增强模块：在 `com.android.systemui` 同进程直接复用星流（AstraFlow）原生人脸识别大卡片动画，并支持静默隐藏系统底部生物识别弹窗（0 屏下指纹光斑）及微信纯面部支付体验。

## 核心特性

1. **复用星流同一个原生人脸大卡片**：
   - 在 `com.android.systemui` 同进程通过零混淆特征桥接星流原生人脸引擎（支持快速校验通道 + 跨版本单类 DEX 自适应通道），直接共享星流内全部 31 套原生主题；
   - 在主线程唤起星流原生会话的 `<1ms` 内，通过临时 `Proxy` 按次切为 `CARD_ONLY` 并在 `finally` 中严格双还原——即使锁屏配置为胶囊模式（`capsule_only`），支付场景仍稳定展开 **`FACE_CARD` 大卡片**，且不闪锁头胶囊、零配置改动、锁屏态 100% 让路原版锁屏解锁；
   - 当星流未安装、未开启人脸岛或处于游戏模式等场景时，自动无缝降级至内置 60/120fps 硬件加速原生 Canvas 动效层。
2. **双触发源覆盖主流支付场景**：
   - **触发源 A（主链路 · 绝对高优先）**：监听 SystemUI `AuthController` 与 `AuthContainerView$BiometricCallback` 精准回调，完整覆盖标准 `BiometricPrompt` 支付流程（扫描 / Help 轻提示 / 绿色对勾防闪断 / 失败阻尼抖动与重试 / 共存指纹静默收起 / 取消与切凭据即时收起）。
   - **触发源 B（零侵入前摄监听）**：复用 SystemUI 已授相机可用性与任务栈监听权限，动态识别前置摄像头并与支付宝 `FaceXActivity`/`ToygerActivity`/`GarfieldActivity`、微信 `WalletFaceIdAuthUI`/`FaceFlashUI`、云闪付等白名单页做双向交集触发；页面离顶或前摄关闭任一发生即刻优雅收起（绝不注入支付宝进程）。
3. **静默隐藏系统底部原生弹窗 + 0 屏下指纹光斑**：
   - **纯指纹 `[1]` 绝对保护**：`sensorIds` 不含人脸 ID 时 100% 原样放行，绝不隐身、绝不拦截指纹；
   - 保留 `AuthContainerView` 完整生命周期与返回键穿透，在窗口布局层去除背景黑雾并将合成透明度置 `0f`（零首帧闪烁）；
   - 全链路封堵屏下指纹光斑（UDFPS）的 3 处启动入口；扫描软失败（播完失败抖动后）或 6 秒超时自动调用 `AuthController.closeDialog(2, ...)` 干净释放前摄并退回手输密码键盘。
4. **微信纯面部支付（可选）**：
   - 严格进程隔离：`com.tencent.mm` 进程仅分流至轻量 `WeChatFacePayEntry`，未启用或未录入密码时 **0 Hook 退出**，不加载任何 SystemUI/星流/绘制类，不向微信私有目录写入任何文件；
   - 本地设置页掩码录入 6 位支付密码，采用随机 16 字节 Salt + `PBKDF2WithHmacSHA256`（60,000 次）+ 随机 12 字节 IV + `AES-256-GCM/NoPadding` 密文信封存入 LSPosed 隔离 `RemotePreferences`（规避硬件 Keystore 异常），内存中仅操作 `char[]`/`byte[]` 并于使用后立即归零，支持一键清除；
   - 精准校验 `TenpaySecureEditText` 密码态与当前输入长度为 0，排除设置/修改/忘记密码页并做单窗防重入，验证通过后以 `55~110ms` 拟人化随机间隔逐位输入，任何失败或取消立即恢复手输键盘。
5. **最小暴露面与零权限卫生设计**：
   - **0 条 Manifest 权限**（不申请 `INTERNET` 或任何敏感权限，绝不联网）；
   - Release 包全量 R8 扁平化混淆，移除调试源文件名属性，`android.util.Log` 与 `XposedModule.log` 调用计数均为 **0**；
   - `BiometricPrompt` 使用中性文案「面容验证」+ SystemUI 结构化参数匹配，无跨进程特征字符串；
   - 支持在设置页一键**隐藏桌面图标**，隐藏后可随时从 LSPosed 管理器模块列表点击「Siderealocean」打开设置页；设置页默认静态单帧预览，待机 0% GPU 空转。

## 安装与使用

1. 从官方 Releases 页面下载正式版签名 APK：`Siderealocean-v1.0.0-release.apk`，核对发布页公布的 SHA-256 校验值与签名证书指纹。
   - 若此前安装过非正式签名测试版，请先卸载旧版再安装正式签名版。
2. 在 LSPosed 管理器（API 102 / LSPosed 2.x）中启用 **Siderealocean**：
   - **必选作用域**：`系统界面 (com.android.systemui)`
   - **可选作用域**：`微信 (com.tencent.mm)`（如需使用微信纯面部支付；请停用其他同功能微信生物识别支付模块以免冲突，并确保系统侧 2D 人脸放行模块正常工作）
3. 打开 **Siderealocean** 设置页按需配置开关（如需微信纯面部支付可在此录入 6 位密码并随时一键清除），重启一次系统界面与微信后生效。

## 官方签名证书信息

仅由以下证书签名的 APK 为官方正式发布版本：

- **Subject**：`CN=Siderealocean, O=Siderealocean, C=CN`
- **Algorithm**：4096-bit RSA (`SHA384withRSA`)
- **Certificate SHA-256**：`DD:AB:6C:3E:A4:6F:74:A9:D1:18:FB:CE:C0:C4:89:ED:AF:CA:26:51:4A:E9:97:82:49:40:BB:58:90:87:D7:31`

## 第三方组件声明

本仓库 `app/libs/` 下包含以下第三方组件，继续适用其各自上游开源许可（详见 [LICENSE](LICENSE)）：

- `libxposed-api-102.jar`、`libxposed-interface-102.jar` — [io.github.libxposed](https://github.com/libxposed/libxposed)，Apache License 2.0。
