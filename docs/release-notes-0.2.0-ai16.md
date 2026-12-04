# HyperPortal v0.2.0-ai16

## 合并上游 0.2.0 → 0.2.4（26 个提交）

基线 `d858731`（上游 0.1.7 + PR CI），本次合入上游 26 个提交，跨 5 个发布版本。

### 上游带来的新功能

- **原生超级岛中转站**（0.2.0，PR #13）：中转站新增超级岛模式，复用系统原生摘要岛、
  展开面板与过渡动画，支持保存内容与长按拖出；清空按钮改用 Miuix 删除图标，
  图片预览圆角化并在拖拽时保留显示；恢复展开态上滑收起、拖拽光效总开关。
- **顶部超级岛应用条**（0.2.0）：触发位置新增「顶部（超级岛）」，拖拽起手显示提示岛，
  悬停后调用系统原生展开入口，在岛内显示应用条；新增 100–2000ms 悬停时长设置
  （默认 500ms，步进 50ms）；支持岛内左右边缘持续滚动。
- **识屏时机防误识别**（0.2.1）：Stage-1 前置轻量锚点捕获 + Stage-2 突变检测与局部坐标
  重定向，覆盖窗口切换、命中 View 被浮层遮挡/替换、列表自动上推、原地内容改变四种情况；
  WebView 预取拆分为纯 JS 探测与按需下载。
- **全链路性能优化**（0.2.1）：异步 Staging（`sStagingExecutor` 后台写入 `.hp_part`
  临时文件 + `__commit__` 原子提交，`PendingStagingRegistry` 协调乱序写入），
  热路径裁剪与类级缓存，`Interceptor.l` 收敛为 `Bridge.handleAesLongPress` 单次接管。
- **新增手势开关**（0.2.1）：长按直接出阴影、长按识别振动反馈（默认均关闭）。
- **侧边栏容器形变动效**（0.2.2）：中转站面板从边缘竖条/`+1` 胶囊连贯膨胀展开、
  关闭时对称收缩回去；Folme 物理弹簧（展开外框 `damping 0.91 / response 0.445s`，
  内容缩放临界阻尼 `1.0 / 0.424s`，收起约 360ms）。
- **图片预览与全屏查看**（0.2.2）：条目操作面板顶部改为 130–230dp 自适应圆角预览卡，
  点击进入相册式全屏查看器（1x–5x 捏合缩放、拖拽平移、双击放大）。
- **动态物理圆角**（0.2.2）：`PortalSystemModule` 通过 `Display.getRoundedCorner()`
  按四角读取真实屏幕圆角并缓存，替代硬编码 190px。
- **稳定性修复**（0.2.3）：`ACTION_SHOW` 预览图改压缩字节流（JPEG/WEBP ≤48KB）+
  128KB Parcel 兜底，修大图/方图拖拽触发 `TransactionTooLargeException` 导致
  SystemUI 被 `ActivityManager` 强杀。
- **图片魔数修复**（0.2.4）：补全 JPEG/PNG/GIF/WebP/BMP/HEIC/HEIF/AVIF 纯字节头嗅探，
  修无扩展名缓存图片被识别成 `.bin`。

### 本 fork 的保留与适配

冲突 5 个文件、21 处，全部按「保留本地液态玻璃 + 接收上游形变」的原则解决：

- **`TransferDockPanel.java`**
  - 保留：液态玻璃渐变表面（`panelTintTop/Mid/Bottom`）、`LiquidGlassRimDrawable` 白色
    折射描边、`GlassDividerDrawable` 两端淡出分割线、`BLUR_RADIUS_DP=44`、
    `setPanelGeometry(width,height,radius,alignRight)` 动态几何与左右锚点。
  - 接收：`MorphEndpoint` + `showWithMorph()` 形变状态机、`mContentRoot` 内容零重排容器、
    `mPanelTintDrawable` 形变期染色与圆角、`applyMorphFrame`、Folme 弹簧常量、
    `setRestBounds` / `snapDrawerToRest` / `requestDismiss`。
  - 融合：`ensureTintDrawable()` 在静止态用我们的三段渐变、形变期用单色；
    `buildPanelBackground()` / `buildLocalBlurBackground()` 都在染色层之上叠我们的描边层；
    `snapDrawerToRest()` 改用 `mPanelRadiusPx` / `BLUR_RADIUS_DP` 而非上游固定值；
    `setPanelGeometry()` 同步 `mContentRoot` 尺寸与 rest 边界，避免动态尺寸被裁切；
    表头分割线改挂到 `mContentRoot`（`mDrawerLayout` 现在是形变用的 `FrameLayout`）。
- **`TransferDockController.java`**
  - 保留：`openDrawer(Rect anchorBounds, int cornerRadiusPx)` 重载、`mLastDockBounds` 缓存、
    按锚点计算面板宽高/顶部/左右对齐。
  - 接收：`mPanelEnvTop/Width/Height` 形变信封、`dispose()`、`showFloatBarImmediate()`、
    `setSidebarEnabled()`、`buildFloatBarEndpoint()` / `buildCapsuleEndpoint()`。
  - 融合：**HyperDock 的 Dock 矩形直接作为 `MorphEndpoint` 起点**——把屏幕坐标换算到
    信封窗口局部坐标后传给 `showWithMorph()`，面板从 Dock 图标原地长出；
    `mPanelRestX=0` + `mPanelDragOutX = dp(36) - mPanelEnvWidth` 让信封整体滑出锚定边；
    `mSidebarEnabled` 只拦边缘竖条，不再拦截带锚点的 HyperDock 打开；
    新增 `mAnchorDriven`：一旦由 HyperDock 带锚点打开，边缘竖条永久保持隐藏，
    后续配置广播也无法把它叫回来（保持 ai14「不要贴边黑条」的行为）。
- **`PortalSystemUiModule.java`**
  - 保留：`OPEN_TRANSFER_DOCK` 的 5 个锚点 extra（已挪回正确的 `OPEN_TRANSFER_DOCK`
    分支——自动合并曾把它误插进 `SCREEN_OFF` 分支）、`ACTION_TEARDOWN_OVERLAY`、
    `sBgExecutor` 异步驱逐广播、`mOwnPortalDrag` 门控。
  - 接收：island 相关分支与 `transferDockIsland()` / `transferDockSidebar()`、
    `applyTransferDockMode()`、`PendingStagingRegistry` 暂存、`decodePreviewAsync`、
    `sniffIncomingMime` 魔数表、`mReceiver` 统一命名。
- **`HyperPortalEntry.java`**：同时保留 `mProcessName` 与 `mSystemUiProcess`；
  热重载仍走 `teardownForHotReload()`（上游的 `dispose()` 会 `shutdownNow()` 掉
  `sBgExecutor` 且 `sDisposed` 置真，是终止性清理，不能用于可重载路径），
  并在 `teardownForHotReload()` 里补上 `TransferDockNativeIsland.dispose()`。
- **`bridge/build.gradle.kts`**：保留本 fork 版本线，升到 `27 / 0.2.0-ai16`。
