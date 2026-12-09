# 开屏动效与视觉管线实现文档

本文记录开屏（intro）动效的两种效果——**运动模糊（随机单残影）**与 **zoom 遮罩的 GL 透镜揭示**——以及壁纸底部压暗渐变的实现方式、参数与调优位置。对应代码集中在：

| 模块 | 文件 |
| --- | --- |
| 帧请求 / 模糊数学 | `app/src/main/java/com/stevenarai/launcher/ui/intro/IntroRevealController.kt` |
| 开屏叠加层 | `app/src/main/java/com/stevenarai/launcher/ui/intro/StartupIntroOverlay.kt` |
| GL 合成渲染 | `app/src/main/java/com/stevenarai/launcher/ui/glass/LiquidGlassRenderer.kt` |
| 着色器 | `app/src/main/java/com/stevenarai/launcher/ui/glass/LiquidGlassShaders.kt` |
| 设置链路 | `LauncherSettings` / `LauncherPreferencesRepository` / `LauncherViewModel` / `SettingsOverlay` |

---

## 1. 架构约束

- 桌面由 GL（`LiquidGlassRenderer`）绘制，开屏是 Compose 全屏叠加层，位于 GL `TextureView` 之上。
- Compose **无法采样下层 TextureView**，因此任何「桌面透视 / 折射」只能在 GL 内完成。
- Lottie 由 `LottieDrawable` 手工逐帧绘制，进度锁在音频播放头上（`IntroAudioSyncPlayer` 硬件时钟），因此动画与音效严格同步。
- 交接协议：Compose → GL 通过 `IntroRevealController` 传递帧请求；GL 完成后置 `veilRendered = true`，Compose 在此之前始终保留纯黑底，避免露底闪烁。

## 2. 运动模糊：随机单残影（不做多重累积）

### 做法

每帧最多 **2 次** Lottie 绘制：

1. **当前帧**（不透明，`progress` 为音频时钟进度，zoom 阶段固定 1.0）；
2. **一张残影**（先画，位于当前帧下方），位置在快门区间内**随机取值**：
   - 播放阶段：`ghostProgress = progress − progressPerSec × exposure × fraction`，Lottie 在关键帧间插值，因此每个运动图形会沿**自己的运动轨迹**被随机拉出一份；
   - zoom 阶段（进度锁定）：`ghostScale = scale / zoomStep^fraction`，沿径向拉出；
   - `fraction ∈ [0.3, 1.0]` 每帧重新随机（`Random.nextFloat()`），帧间随机值变化让残影自然打散，眼睛积分成方向性拖影。
3. 快门区间 `exposureSec = frameDt × 1.25`，上限 50ms（慢帧时自动覆盖更长间隔）。

### 为什么效果偏弱（重要）

Lottie 动画本身是 60fps，相邻帧的位移本来就很小；回退 1 帧左右的残影在 60fps 显示下只有 1 帧的位移差，加上残影透明度（0.45），观感非常克制。这是该方案的物理上限：**不做多重累积就没有更长的拖尾**。

若需要更明显的拖影，只能：

- 拉长 `SHUTTER_FRAMES`（当前 1.25 → 如 3~6，会开始看到残影分层）；
- 或提高 `PLAYBACK_AMOUNT`（当前 0.45）；
- 或回到多重采样（已评估后放弃，性能不划算）。

### 降级

- 连续两帧帧耗时 > 20ms：直接省掉残影，只剩 1 次绘制；
- 帧耗时计算 clamp 在 1–50ms，避免卡顿帧产生巨大回退。

## 3. Zoom 遮罩揭示：GL 透镜合成

进入 zoom 时 Compose 以 1280×720 栅格化 Lottie 终帧得到 **静态剪影蒙版**，通过 `IntroRevealController.pendingMask` 交给 GL：

1. 桌面场景先渲染到离屏 `introSceneFbo`（与屏幕同尺寸，首次 reveal 时懒分配，结束即删）；
2. 全屏合成 `INTRO_MASK_COMPOSITE_FRAG`：
   - 蒙版 UV = `comp 中心 + (屏幕像素 − 屏幕中心) / (compScale × zoomStep 历史系数)`；
   - `cover = h0×0.55 + h1×0.29 + h2×0.16`（历史蒙版按缩放回退，形成边缘外扩拖影），`cover < 0.004` 输出纯黑；
   - 剪影 alpha 梯度做宽步长伪法线（`max(6 texel, ~14 屏幕 px)` 中心差分），沿法线做透镜偏移 + RGB 色散；
   - 沿 `vTexCoord − 0.5` 方向做径向缩放模糊扇（`uZoomBlurPx` 来自 `zoomStep`），4K（宽 > 2560）时 quality=0 去掉色散与扇。
3. 参数复用 `GlassRenderParams`：`uIorDelta = refractiveIndex − 1`、`uDispersion`、`uSpherical`，不新增设置项。
4. 交接防露底：合成完成后 `veilAckPending = true`，下一 GL 帧开头才置 `veilRendered = true`（延迟一帧确认）。
5. 失败的降级链：着色器编译失败 / 蒙版上传失败 → `veilRendered = true`，Compose 直接撤黑幕显示桌面，不会永久黑屏。

### 坐标系易错点

- 蒙版 bitmap 经 `GLUtils.texImage2D` 上传，行 0 → t=0；`compPos` 由 top-down 像素换算，**不做 y 翻转**。
- `uViewCenterTop` 是**屏幕空间**中心，comp 空间中心是 `uCompSize × 0.5`，两者不能混用（曾导致蒙版整体偏移约 1/4 屏）。

## 4. 壁纸底部压暗渐变

- 位置：壁纸 blit 之后、所有桌面 UI（玻璃透镜、图标、dock）之前绘制，因此只压暗壁纸，不影响前景元素。
- 着色器 `WALLPAPER_BOTTOM_SCRIM_FRAG`：`alpha = uAlpha × (1 − y / 0.25)`，即底部 1/4 内自底向上（GL 坐标 y=0 为底）由 `uAlpha` 线性淡出到 0；混合模式 `SRC_ALPHA / ONE_MINUS_SRC_ALPHA`。
- 默认透明度 **25%**；设置项 `wallpaperBottomScrimAlpha`（0..1）。
- 调参入口：「液态玻璃 Shader」页 →「壁纸底部压暗渐变 (下 1/4)」滑杆，步进 5%。
- 持久化：DataStore key `wallpaper_bottom_scrim_alpha`（不参与玻璃参数版本迁移，独立默认 0.25）。

## 5. 调参速查

| 效果 | 常量 / 设置 | 位置 | 当前值 |
| --- | --- | --- | --- |
| 残影强度（播放） | `PLAYBACK_AMOUNT` | `IntroRevealController.kt` | 0.45 |
| 残影强度上限（zoom） | `MAX_AMOUNT` | 同上 | 0.85 |
| 快门倍数 | `SHUTTER_FRAMES` | 同上 | 1.25 |
| 快门上限 | `MAX_EXPOSURE_SEC` | 同上 | 0.05s |
| 残影最小回退 | `MIN_GHOST_FRACTION` | 同上 | 0.3 |
| zoom 径向拖影 | `zoomBlurPx()` 系数 | 同上 | 0.22 × min(w,h) |
| 透镜折射强度 | `glassRefractiveIndex` | 设置「折射率」 | 2.00 |
| 色散强度 | `glassDispersionIntensity` | 设置「RGB 色散」 | 0.50 |
| 底部渐变透明度 | `wallpaperBottomScrimAlpha` | 设置滑杆 | 0.25 |

## 6. 验证

- 单测：`IntroMotionBlur` 纯函数（随机边界、缩放/进度回退、曝光钳制）、默认参数一致性（`ExampleRobolectricTest`）。
- 构建：`./gradlew :app:assembleRelease`（签名参数见 `docs/release-signing.md`）。
- 设备目视（用户完成）：开屏播放段快速运动应有淡拖影；zoom 段剪影边缘径向拖影、剪影内透镜放大与色散；交接无黑屏；桌面底部 1/4 有向上的黑色渐变。
- 排障：`adb logcat | grep -iE "LiquidGlass|GL_|shader"`。
