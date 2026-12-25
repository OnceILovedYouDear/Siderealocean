# Siderealocean

[![License](https://img.shields.io/badge/License-Apache_2.0-0284C7.svg)](LICENSE)
[![Release](https://img.shields.io/badge/Release-v1.4.0-6366F1.svg)](https://github.com/OnceILovedYouDear/Siderealocean/releases)
[![API](https://img.shields.io/badge/libxposed-API_102-10B981.svg)](https://github.com/libxposed/libxposed)
[![Android](https://img.shields.io/badge/Android-10%2B-334155.svg)](#环境要求与从源码构建)

**Siderealocean**（包名 `com.facepayisland`，当前版本 **`v1.4.0`**）是一款开源的 Android / ColorOS 人脸支付动画增强 LSPosed 模块，基于纯 Java 17 与 `libxposed API 102`（`exceptionMode=protective`）构建。

> **开源许可说明**：本项目的原创源码采用 **[Apache License 2.0](LICENSE)** 开源，欢迎阅读、构建、修改与贡献 PR；仓库内附带的第三方预编译组件 `app/libs/astraisland-sdk-0.1.3.aar` 继续适用其上游 **PolyForm Noncommercial License 1.0.0**（仅限非商业用途），详见 [NOTICE.md](NOTICE.md)。

---

## 核心特性（v1.4.0）

### 1. 20 套原创 60/120fps 独立自绘动效版式（零 `onDraw` 内存分配）

基于 Android 公开 `WindowMetrics` / `DisplayCutout` 计算挖孔坐标并挂载独立受信任浮层窗口，**不读取任何第三方私有配置、不扫描第三方 DEX、不篡改外部窗口透明度**，采用欠阻尼物理弹簧展开曲线与 180ms 状态过渡：

#### 经典方卡系列（11 套 · 统一基准 `120×96dp` / 默认圆角 `26dp`）

| 版式 | 视觉意象与专属动效 |
| --- | --- |
| **星海棱镜**（默认） | 双层反向旋转流光弧 + 8 颗双轨呼吸星尘 + 圆润取景框与涟漪对勾 |
| **虹膜光圈** | 6 片机械快门叶片呼吸开合 + 18 道放射虹膜纹 + 聚光高光瞳孔 |
| **日珥日冕** | 黑曜日食内核 + 16 道双频跃动火焰尖芒 + 逆向暖金辉环与星火 |
| **量子晶格** | 真 3D 透视旋转双层嵌套立方体（按深度调线宽与透明度）+ 8 顶点脉冲 |
| **双螺旋链** | 3D 立体基因双螺旋横贯 + 7 对碱基连接桥深度翻转 |
| **流体液滴** | 4 颗有机熔球带液态胶连桥公转聚合，成功融合为饱满翠绿圆珠与纯白对勾 |
| **折纸风车** | 6 片半透明几何菱形花瓣万花筒旋转绽放 + 折痕脊线 + 四芒星钻芯 |
| **脉冲心电** | 微格生物示波底纹 + 实时推进 P-QRS-T 活体波形折线 + 前沿荧光光点 |
| **星门隧道** | 5 层嵌套圆角矩形星门二次透视跃迁 + 交替错角 + 中心星核脉冲 |
| **赛博取景** | 动态合焦 L 形尖角视场 + 旋转 6 段虚线测距环 + 四向微标尺与追踪准星 |
| **引力星系** | ±28° 双倾角立体扁椭圆星轨 + 3 颗飞驰行星与渐隐星尘尾迹 |

#### 多元异形系列（9 套 · 独立外轮廓与比例）

`灵动胶囊 (196×46)` · `生物横幅 (224×62)` · `极光圆章 (78×78)` · `拓扑网格 (168×86)` · `瑞士极简 (92×114)` · `声波脉动 (168×40)` · `星轨雷达 (98×98)` · `液态星云 (152×84)` · `机甲切角 (178×66)`

- **外观精细定制**：6 档强调色系（跟随主题 / 星海青 / 翡翠绿 / 琥珀金 / 樱霞粉 / 纯粹白）、3 档尺寸（精致 `0.88×` / 标准 `1.0×` / 舒展 `1.16×`）、圆角半径自定义（`16–36dp` 或自动）、竖屏纵向位置微调（`-12dp ~ +36dp`）及微粒光晕 / 失败阻尼抖动开关。

### 2. 双引擎合规渲染（星河岛官方公开 SDK 0.1.3 + 独立自绘）

- **引擎 1 · 星河岛官方公开 SDK 0.1.3（默认优先）**：通过官方公开 `astraisland-sdk-0.1.3.aar`（<https://astraflow.cc/island/>，通信版本 7）在应用进程投递扫描卡片与原生对勾/叉号 `Outro` 收尾；SystemUI 侧经 `callingUid` 严格鉴权的 `IslandBridgeProvider` 异步投送状态枚举，内置 10 秒失败冷却缓存；设置页内置 6 秒官方推岛实测与实时结果回显；
- **引擎 2 · 纯系统独立自绘**：三档可切（`官方 SDK 优先（未就绪自动回退自绘）` / `仅官方 SDK` / `仅独立自绘`）。

### 3. 高活力原生工作台（零第三方 UI 依赖 · 静置 0% GPU 空转）

- **星海联动动态舞台**：背景极光氛围光随当前版式与色系实时变色，切换触发 360ms 一次性扩散光波涟漪；轻触卡片即可试播，内置「灵感随缘换款」探索按钮；
- **20 套纯矢量微缩缩略图网格**：支持 `经典方卡 (11)` / `多元异形 (9)` / `全部 (20)` 分类切换、双色渐变宝石色珠调色盘与全按钮弹簧触压微交互，静置待机严格 **0 帧渲染空转**。

### 4. 仅作用域 SystemUI · 权限最小化 · 三重防死锁

- **仅作用域 `com.android.systemui`**，不注入任何支付 App，不读取、不保存、不代填任何支付密码；
- **零 `INTERNET` 权限及任何危险权限**（唯一 Manifest 权限为官方 SDK 合并的普通权限 `com.astraflow.tool.island.permission.PUBLISH_ACTIVITY`）；
- `module.prop` 启用 `exceptionMode=protective`；高级「静默隐藏免确认人脸支付弹窗」默认关闭，内置纯指纹 / 需确认 / 设备凭据 100% 放行红线、全错误码退回与硬超时防死锁兜底；
- 配置采用单调 `configVersion` + `local_dirty` 冲突仲裁，离线修改重连后优先回推不被覆盖。

---

## 目录结构

```text
app/src/main/java/com/facepayisland/
├── core/    # 纯 Java 状态机、20 套版式与几何算法、安全策略过滤（零 Android 依赖，全量 JUnit 覆盖）
├── ui/      # 60/120fps 零分配 Canvas 动效引擎、SystemUI 浮层控制器、双引擎复合调度器
├── xposed/  # libxposed API 102 Hook 入口（AuthController / AuthContainerView / 前摄按需监听）
└── app/     # 原生高活力设置工作台、矢量组件、RemotePreferences 配置同步、官方 SDK 桥接
```

---

## 安装与使用

1. 从 [GitHub Releases](https://github.com/OnceILovedYouDear/Siderealocean/releases) 下载正式签名 APK（如 `Siderealocean-v1.4.0-release.apk`），可按下方证书指纹校验完整性。
2. 在 LSPosed 管理器（API 102 / LSPosed 2.x）中启用 **Siderealocean**，**仅勾选 `系统界面 (com.android.systemui)`** 作用域（无需勾选任何支付 App）。
3. 如使用星河岛官方 SDK 模式，请在星流「外部应用」页允许 **Siderealocean**；若希望每次刷脸都展示 20 套原创动效，在设置页切换渲染引擎为 **「仅独立自绘」**。
4. 重启一次系统界面（SystemUI）即可生效。

---

## 环境要求与从源码构建

- **环境要求**：JDK 17+、Android SDK（`compileSdk 35`）、Gradle 8.11+（项目内含 Gradle Wrapper）

### 构建调试包与运行全量单元测试（免签名密钥）

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

### 构建 Release 签名包

`assembleRelease` 要求提供你自己的发布签名密钥（绝不静默回退 debug 签名）。可通过环境变量或本地 `.keystore/keystore.properties`（已被 `.gitignore` 忽略，**严禁提交密钥至 Git**）配置：

```properties
# .keystore/keystore.properties（示例，勿提交）
storeFile=.keystore/your-release.p12
storePassword=YOUR_STORE_PASSWORD
keyAlias=your_alias
keyPassword=YOUR_KEY_PASSWORD
```

或通过环境变量 `SIDEREALOCEAN_STORE_FILE`、`SIDEREALOCEAN_STORE_PASSWORD`、`SIDEREALOCEAN_KEY_ALIAS`、`SIDEREALOCEAN_KEY_PASSWORD` 传入后执行：

```bash
./gradlew :app:assembleRelease
```

---

## 官方 Release 签名证书指纹

由本仓库 Releases 发布的官方预编译 APK 均使用以下证书签名（4096-bit RSA / APK Signature Scheme v3）：

- **Subject**：`CN=Siderealocean, O=Siderealocean, C=CN`
- **Certificate SHA-256**：`DD:AB:6C:3E:A4:6F:74:A9:D1:18:FB:CE:C0:C4:89:ED:AF:CA:26:51:4A:E9:97:82:49:40:BB:58:90:87:D7:31`

---

## 风险披露

- **SystemUI 反射 Hook 风险**：本模块在 `com.android.systemui` 内反射 Hook `AuthController`、`AuthContainerView`、`IBiometricSysuiReceiver`，并在白名单刷脸支付应用开启前摄期间按需核对顶层页。跨大版本 Android / 定制 ROM 更新可能存在适配差异。
- **高级静默隐身选项（默认关闭）**：开启后会在免确认、非设备凭据的人脸支付场景下隐身系统底部弹窗并抑制屏下指纹光斑；内置纯指纹/需确认/凭据放行红线、全错误码自动退回与硬超时防死锁保护。
- **应急恢复**：如遇系统界面或生物识别弹窗异常，请在 LSPosed 禁用 **Siderealocean** 并重启系统界面。

---

## 开源许可与第三方组件

- **Siderealocean 源码**：[Apache License, Version 2.0](LICENSE)
- **第三方组件**（详见 [NOTICE.md](NOTICE.md)）：
  - `astraisland-sdk-0.1.3.aar` — Copyright 2026 MuYuanXing / AstraIsland，**PolyForm Noncommercial License 1.0.0**（仅限非商业用途）
  - `libxposed-api-102.jar` / `libxposed-interface-102.jar` — [io.github.libxposed](https://github.com/libxposed/libxposed)，**Apache License 2.0**
  - `org.jetbrains.kotlin:kotlin-stdlib` — **Apache License 2.0**

欢迎通过 [Issues](https://github.com/OnceILovedYouDear/Siderealocean/issues) 反馈适配问题或提交 Pull Request 共同完善更多原创动效版式！
