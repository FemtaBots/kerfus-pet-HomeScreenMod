# Kerfuś / BellaBot Telegram 动态矢量贴纸包（`.tgs` Lottie）

全部 8 个文件均为纯矢量 Lottie Gzip（`.tgs`），符合 Telegram Animated Stickers / Animated Emoji 官方规范（`rlottie` 兼容），原生透明背景，可直接上传至 `@Stickers`：
- **标记 / 版本**：`tgs: 1`，Lottie `5.5.2`，`ddd: 0`（无 3D / 无位图 / 无表达式 / 无文字 / 无 `merge paths`）
- **画布 / 帧率**：`512×512`，`60 fps`
- **时长**：`2.167s～2.950s`（全部 `≤ 3.0s`）
- **体积**：全部 `< 64 KB`（gzip 9 级压缩）
- **透明实现**：无底色矩形；`01_idle` 眼孔采用 even-odd（`r: 2`）双形状镂空；`08_dizzy` 螺旋采用 `rlottie` 支持的 `tt: 2`（Alpha Inverted Matte）镂空；`07_sleep` 蓝泡保留 `#417fac` `49%` 透明度。

| 文件 | 帧数 / 时长 (@60fps) | 图层数 | `.tgs` 体积 | 说明 |
|---|---|---|---|---|
| `01_idle.tgs` | 177f / 2.950s | 47 | 2.8 KB | 纯参数化静态图层+透明度切换（zero morph，兼容 even-odd/nonzero） |
| `02_happy_1.tgs` | 177f / 2.950s | 315 | 30.5 KB | 完整 > < 眯眼 + 吐舌头 + 弹跳 |
| `03_happy_2.tgs` | 177f / 2.950s | 568 | 59.9 KB | 完整 -6.55° 歪头 wink + 四角星闪光 |
| `04_happy_3.tgs` | 177f / 2.950s | 368 | 30.9 KB | 完整薄边大眼高光 + 吐舌头 |
| `05_angry_1.tgs` | 177f / 2.950s | 114 | 11.9 KB | 斜眉撇嘴怒视 + 快速双眨眼 |
| `06_angry_2.tgs` | 175f / 2.917s | 238 | 22.3 KB | 斜切怒眼 + 两轮 💢 青筋脉冲 |
| `07_sleep.tgs` | 130f / 2.167s | 250 | 25.7 KB | 2 个完整呼吸周期 + 半透明蓝泡 + Z |
| `08_dizzy.tgs` | 175f / 2.917s | 8 | 4.4 KB | 纯参数化：2 整圈 Alpha Inverted Matte 螺旋 + 3 周期行波胡须 |
