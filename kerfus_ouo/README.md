# Kerfuś OuO — 逆向分析与跨端实现（Web + Android APK）

基于对原版 `0u0.ver.1.611.build.35.apk` 的**仅逻辑分析（净室重实现，未复用任何原版代码或美术资源）**，使用 `vector_pack` 自绘/重建的原生 `1920×1080` Kerfuś / BellaBot 矢量表情构建的互动桌面宠物应用（网页版 + 原生签名 Android APK）。

## 目录结构

```text
kerfus_ouo/
├── KerfusOuO-1.0.0.apk   # 已编译并签名好的 Android APK（Android 5.0+ / API 21–36）
├── web/                  # 离线零依赖网页版（双击 index.html 即可直接运行）
│   ├── index.html
│   ├── kerfus-data.js
│   └── app.js
├── android/              # 零第三方依赖原生 Android 工程
│   ├── AndroidManifest.xml
│   ├── build_apk.ps1     # 使用 aapt2 + javac + d8 + zipalign + apksigner 一键构建
│   ├── assets/kerfus_poses.json
│   ├── res/              # 矢量图标、字符串、全屏主题、长按快捷方式 shortcuts.xml
│   └── src/com/zgqinc/kerfusouo/
│       ├── MainActivity.java
│       ├── KerfusFaceView.java
│       └── SettingsDialog.java
└── README.md
```

## 原版 0u0 v1.611（build 35）逆向分析摘要

- **引擎与打包**：Clickteam Fusion 2.5 Unicode（`PAMU` / `build 296`），`1280×720` 横屏、`60 fps`，核心数据位于未压缩的 `res/MJ.ccn`（`507 KB`），对象句柄 `oiHandle` 按 `^ 28`（`0x1C`）异或混淆。
- **使用扩展**：`Accelerometer`（加速度计）、`MultipleTouch`（多点触控与 `$P` 轨迹识别）、`Android`（常亮、返回键、菜单、外链）、`kcini`（本地 INI 持久化）。
- **3 个场景**：
  - `Main`（168 条事件组）：核心交互循环、眼皮/眨眼/倾斜/摇晃/嘴部拉伸/捏脸/挂机睡眠。
  - `Config`（41 条事件组）：`lock_emotions`、`static_mood`、`disable_mouth_stretching`、`disable_tilt_winking`、`do_sleep`、心情滑条（`0..20`）与隐藏角标 `disable_menu_button`。
  - `Customization`（9 条事件组）：颜色系数预览。
- **关键状态与阈值（折算至物理单位）**：
  - **心情值 `mood`（`0..20`）**：值越小越开心（`≤1` 脸红开心，`≤4` 容易触发开心眯眼，`>10` 变烦躁，`>13` 休息嘴型转为撇嘴，`>20` 触发委屈）。
  - **摇晃眩晕**：`Δ = |Δax|+|Δay|+|Δaz|`（单位 `g`），`Δ > 0.12g` 唤醒并重置空闲计时；`Δ > 1.50g` 摇晃能量 `+2`；`0 < Δ ≤ 0.70g` 衰减 `-1`；能量 `> 15` 触发 `@u@` 眩晕。
  - **倾斜眨眼**：`|ax| ≥ 0.40g` 时闭上对应一侧眼睛。
  - **摸头**：在顶部区域（原版 `x∈(440,840), y<300`）拖拽揉搓，眼皮半垂、每 `250ms` 改善心情，快速抚摸触发开心脸红。
  - **嘴部拉伸与捏脸**：拖拽嘴部弹性缩放，拖拽脸颊左右牵引并触发害羞脸红。
  - **桌面快捷方式（`0x224b`）**：支持 `config`、`do_:D`、`do_grump`、`do_*A*`、`do_blink`、`do_sad`、`do_:(`, `do_:<`、`do_blink2`、`do_cheekysquint`、`do_frown` 与 `disable_menu_button`。

## Kerfuś 版映射与功能

- **实时参数化待机（`idle`）**：基于 `01_idle` 圆角矩形环几何，实时眼神跟随、随机眨眼+弹性回弹、摸头半垂眼+心情提升、戳眼逐级生气（`angry_1` → `angry_2` 脉冲 💢）、点鼻随机开心、嘴部弹性拉伸、脸颊拖拽+腮红、倾斜眨眼、空闲漂移与自动睡觉。
- **精确矢量关键帧（`happy_1` / `happy_2` / `happy_3` / `angry_1` / `angry_2` / `sleep`）**：直接从 `vector_pack/svg/` 提取的亚像素 C1 三次贝塞尔动作段（`kerfus_poses.json` / `kerfus-data.js`，双端共用）。
- **实时眩晕（`dizzy`）**：纯参数化阿基米德螺旋逆时针旋转（相位差 `180°`）+ `1 Hz` 外传正弦波胡须，响应摇晃传感器、`S` 键或桌面快速左右拖拽。
- **Android 特性**：`sensorLandscape` 沉浸式全屏、`FLAG_KEEP_SCREEN_ON`（由“允许挂机睡觉”控制）、震动反馈、`SharedPreferences` 持久化、6 套配色主题、长按桌面图标快捷直达表情（`shortcuts.xml`）；所有表情切换均启用 `0.22s` 双缓冲 `smoothstep` 无闪烁淡入淡出过渡，并新增默认关闭的 **Toast 操作提示开关**。
- **Web 快捷键**：`1`–`8` 切换表情、`Space` 暂停/继续、`H` 显隐表情栏、`M` 打开设置、`S` 触发摇晃眩晕、`F` 全屏。

## 重新构建 Android APK

```powershell
powershell -ExecutionPolicy Bypass -File .\android\build_apk.ps1
```

## 署名与许可

- 仓库：https://github.com/ZGQ-inc/kerfus-pet
- 代码许可（`web/*.html`、`web/app.js`、`android/src/**`、`build_apk.ps1`）：[MIT License](../LICENSE)
- 画面资产许可（`kerfus-data.js`、`kerfus_poses.json`、`ic_launcher.xml` 及 `vector_pack/`）：[CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/)
