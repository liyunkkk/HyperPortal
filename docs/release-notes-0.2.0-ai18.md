# HyperPortal v0.2.0-ai18

## 修复：HyperDock 侧边栏中转站按钮失效 & 对齐细节

### 1. 中转站按钮不再被超级岛模式截流
- `PortalSystemUiModule` 收到 `OPEN_TRANSFER_DOCK` 时，凡携带 HyperDock 侧边栏锚点（`dock_left/top/width/height`）的点击一律直接原地拉起侧边栏中转站抽屉，不再因开启超级岛中转站而被拦截；
- 无锚点且处于超级岛模式时，改为由 `TransferDockIslandController.openPanel()` 返回是否真正打开；中转站为空或超级岛胶囊未挂起时自动回落到侧边栏抽屉，杜绝点下去毫无反应；
- `TransferDockController.openDrawer()` 显式打开请求不再被 `mSidebarEnabled == false` 拦死（仅在 `mDisposed` 时忽略）。

### 2. 合并残留对齐与热重载修复
- `TransferDockController` 恢复使用计算好的 `panelRestX` 作为贴边留白，左右两侧 HyperDock 都能精准原地对齐，且边缘拉手关闭时收起抽屉不再飞向隐藏拉手位置；
- `TransferDockPanel` 变形动画终点圆角改用动态 `mPanelRadiusPx`、模糊半径统一使用 `44dp`（`BLUR_RADIUS_DP`），结束态不再跳变；
- `TransferDockNativeIsland.install()` 入口复位 `retiring = false`，避免热重载后挂钩被锁死。
