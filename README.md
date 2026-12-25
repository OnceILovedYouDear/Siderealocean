# Siderealocean

> **闭源专有软件（含官方商店原样分发授权） / Proprietary Closed-Source Software**
> 本仓库源码仅作公开阅读与透明度审阅之用，**非开源许可**。未经版权方事先书面授权，禁止第三方自行编译、重签名、修改或二改分发；**已明确授权经版权方提交发布的官方模块商店（含星流官方模块商店、LSPosed 仓库等）原样托管并分发版权方签名的官方 Release APK** 供终端用户个人非商业使用。详情请参阅 [LICENSE](LICENSE) 与 [NOTICE.md](NOTICE.md)。

`Siderealocean`（应用包名 `com.facepayisland`，当前版本 **`v1.1.0`**）是一款基于纯 Java 17 与 libxposed API 102（`exceptionMode=protective`）的 Android / ColorOS 人脸支付动画增强模块。

---

## 核心特性（v1.1.0 全面合规架构）

1. **双引擎合规渲染（零星流内部逆向）**：
   - **引擎 1 · 星河岛官方公开 SDK 0.1.3（默认优先）**：严格通过星河岛开发者网站（<https://astraflow.cc/island/>）发布的官方公开 `astraisland-sdk-0.1.3.aar`（通信版本 7）在应用进程调用 `IslandClient` 投递扫描卡片与原生对勾/叉号 `Outro` 收尾；SystemUI 侧经受 `callingUid` 鉴权（仅放行 `com.android.systemui` 与自身 UID）的 `IslandBridgeProvider` 在独立后台线程异步投送纯状态枚举事件，内置 10 秒失败冷却缓存，绝不阻塞 SystemUI 主线程；
   - **引擎 2 · 纯系统独立自绘 60/120fps Face ID 动效**：严格基于 Android 公开 `WindowMetrics` / `DisplayCutout` 计算挖孔坐标并挂载独立受信任浮层窗口，**不读取任何星流私有配置、不扫描星流 DEX、不反射星流内部/混淆类、不篡改星流或第三方窗口透明度**；
   - 设置页提供三档渲染模式：`官方 SDK 优先（未就绪自动回退独立自绘）` / `仅官方 SDK` / `仅独立自绘`。
2. **仅作用域 SystemUI，彻底零侵入支付应用**：
   - 作用域严格收敛为仅 **`com.android.systemui`**（无任何支付 App 作用域）；
   - **彻底不含任何支付密码读取、加密托管或自动代填功能**；
   - 触发源 A 监听 SystemUI `AuthController` 标准 `BiometricPrompt` 生物识别支付流程；
   - 触发源 B 在 SystemUI 内零侵入监听前置摄像头开关，**仅当白名单刷脸支付应用真正开启前摄时**才按需查询顶层 Activity 并临时挂接 `TaskStackChangeListener`（前摄关闭立即反注册，日常未开前摄时 0 查询、0 IPC）。
3. **稳定性与三重防死锁加固**：
   - `module.prop` 启用 **`exceptionMode=protective`**，全量 Hook 回调与事件路径补齐防御性异常捕获；
   - 高级选项「静默隐藏免确认人脸支付弹窗」**默认关闭**（需用户确认风险后手动开启），开启后严格执行防死锁红线：纯指纹 `[1]`、需点击确认（`requireConfirmation=true`）、允许切换设备凭据（`credentialAllowed=true`）**100% 原样放行绝不隐身**；静默态下任意生物识别错误码与超时均强制退场关窗，并设独立硬看门狗与反射失败显形兜底。
4. **权限最小化与离线同步修复**：
   - **绝不申请 `INTERNET` 权限及任何危险权限**（进程永不联网）；唯一 Manifest 权限为星河岛官方公开 SDK 0.1.3 自动合并的普通权限 `com.astraflow.tool.island.permission.PUBLISH_ACTIVITY`（安装即授予，不弹窗）；
   - 配置同步采用单调版本号与 `local_dirty` 标记，离线修改在 LSPosed 重连后优先回推且不会被远端旧值覆盖；
   - Release 包全量 R8 混淆并置空 `SourceFile`，`android.util.Log` 与 `XposedModule.log` 调用计数均为 **0**；支持一键隐藏桌面图标（仍可从 LSPosed 模块列表点开设置页），设置页默认静态单帧预览（待机 0% GPU）。

---

## 风险披露（使用前必读）

请如实了解本模块的运行边界与潜在风险：

- **SystemUI 内部类反射 Hook 风险**：本模块在 `com.android.systemui` 进程内通过反射 Hook `AuthController`、`AuthContainerView`、`AuthContainerView$BiometricCallback` 与 `IBiometricSysuiReceiver$Stub$Proxy`，并在受监控应用打开前置摄像头期间按需反射调用 `ActivityTaskManager` / `TaskStackChangeListeners` 核对顶层刷脸页面。尽管已启用 `exceptionMode=protective` 并补全全部异常捕获，但跨大版本 Android、ColorOS 或其他第三方定制 ROM 的系统更新仍可能导致动画失效或兼容性异常。
- **高级弹窗静默隐身选项风险（默认关闭）**：若你主动开启「静默隐藏免确认人脸支付弹窗」或「纯人脸弹窗隐藏系统原生图标」，模块会反射修改 `AuthContainerView` 的 `WindowManager.LayoutParams` 透明度/触摸标记、隐藏 `biometric_icon` 或拦截 `onDialogAnimatedIn` / `onStartDelayedFingerprintSensor` / `onStartFingerprintNow`。尽管已禁止对需确认/设备凭据/纯指纹弹窗生效并内置全错误码退回与硬超时显形兜底，定制系统仍可能出现弹窗显示异常。
- **应急恢复方式**：如遇任何系统界面或生物识别弹窗异常，请立即在 LSPosed 管理器中禁用 **Siderealocean**（或关闭上述高级选项）并重启系统界面（SystemUI）。
- **无资金操作与零联网承诺**：本模块不注入微信/支付宝/银行等任何支付 App，不保存、不读取、不代填任何支付密码或验证凭据，不申请网络权限，不会收集或上传任何设备及交易数据。

---

## 商店分发授权声明

版权方 **Siderealocean** 明确授权经版权方提交发布的官方模块商店及模块仓库平台（包括但不限于星流 / 星河岛官方模块商店、LSPosed 模块仓库等）**原样托管、展示并分发由版权方签名发布的官方 Release APK** 供用户个人非商业使用，不得修改、二次打包或重签名（完整授权条款见 [LICENSE](LICENSE)「AUTHORIZED STORE DISTRIBUTION」节）。

---

## 安装与使用

1. 从官方 Releases 页面或已获授权的官方模块商店下载正式签名 APK：`Siderealocean-v1.1.0-release.apk`，核对 SHA-256 校验值与签名证书指纹。
2. 在 LSPosed 管理器（API 102 / LSPosed 2.x）中启用 **Siderealocean**，仅勾选 **`系统界面 (com.android.systemui)`** 作用域（无需勾选任何支付 App）。
3. 如使用星河岛官方 SDK 投岛模式，请在星流「外部应用」页允许 **Siderealocean**；若未安装星流或未开启外部应用，默认模式会自动无缝回退纯系统独立自绘 60/120fps 动效。
4. 打开 **Siderealocean** 设置页按需调整渲染引擎或触发范围，重启一次系统界面后生效。

---

## 官方签名证书信息

仅由以下证书签名的 APK 为官方正式发布版本：

- **Subject**：`CN=Siderealocean, O=Siderealocean, C=CN`
- **Algorithm**：4096-bit RSA (`SHA384withRSA`)
- **Certificate SHA-256**：`DD:AB:6C:3E:A4:6F:74:A9:D1:18:FB:CE:C0:C4:89:ED:AF:CA:26:51:4A:E9:97:82:49:40:BB:58:90:87:D7:31`

---

## 第三方组件声明

详见 [NOTICE.md](NOTICE.md) 与 [LICENSE](LICENSE)：

- `astraisland-sdk-0.1.3.aar` — Required Notice: Copyright 2026 MuYuanXing / AstraIsland，PolyForm Noncommercial License 1.0.0（仅限非商业用途）。
- `libxposed-api-102.jar`、`libxposed-interface-102.jar` — [io.github.libxposed](https://github.com/libxposed/libxposed)，Apache License 2.0。
- `org.jetbrains.kotlin:kotlin-stdlib` — Apache License 2.0。

---

## 商店提交页可直接使用的中文简介（含风险披露与分发授权）

> **Siderealocean（v1.1.0）** 是一款运行于 `com.android.systemui` 的人脸支付动画增强模块，不注入任何支付 App、不保存或代填任何支付密码、不申请联网权限（零网络访问）。
>
> **主要功能**：
> - 支持通过星河岛官方公开 SDK 0.1.3（<https://astraflow.cc/island/>）推送人脸验证卡片与对勾/叉号收尾，并提供纯系统 `DisplayCutout` 独立自绘 60/120fps Face ID 动效双引擎（零星流内部逆向、不读取星流私有配置、不修改星流窗口透明度）；
> - 覆盖标准 `BiometricPrompt` 支付验证与支付宝/微信/云闪付原生刷脸前摄场景（仅在白名单应用开启前摄时按需核对顶层页，平时零查询）；
> - 提供默认关闭的高级选项，可按需在免确认、非设备凭据人脸支付场景下隐身系统底部弹窗并抑制屏下指纹光斑（内置纯指纹/需确认/凭据放行红线、全错误码自动退回与硬超时显形防死锁保护）。
>
> **风险披露**：本模块仅作用域 `com.android.systemui`，通过 LSPosed（`exceptionMode=protective`）反射 Hook `AuthController`、`AuthContainerView`、`IBiometricSysuiReceiver` 并仅在前摄打开时按需调用 `ActivityTaskManager` 查询顶层页；仅含星河岛官方 SDK 普通权限 `com.astraflow.tool.island.permission.PUBLISH_ACTIVITY`（无危险权限与联网权限）。跨大版本系统或定制 ROM 更新可能存在界面适配差异或弹窗显示异常，开启高级静默弹窗选项前请知悉该风险；如遇异常请在 LSPosed 禁用本模块并重启 SystemUI。
>
> **分发授权**：本软件为闭源专有软件，版权方已于仓库 `LICENSE` 明确授权官方模块商店/仓库原样托管并分发版权方签名的官方 Release APK 供个人非商业使用，禁止第三方修改、二改或重签名。
