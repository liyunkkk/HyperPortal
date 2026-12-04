## HyperPortal 0.2.1

本版本聚焦**识屏时机防误识别**、**全链路性能优化**与**长按手势可选项扩展**，重点解决长按弹出菜单、列表让位、网页自动选词导致的抓取偏差，并将耗时 I/O 移至后台异步执行。

### 识屏时机与防误识别

- 新增 Stage-1 前置轻量锚点捕获：在长按识别成立前（默认 `260ms` 左右）利用 `mFirstTouchTarget` 链及局部下钻记录主 View、局部坐标与轻量指纹；保留多图网格（如微博 `FeedBlogItemMixView`）局部坐标定位。
- 新增 Stage-2 突变检测与局部坐标重定向：针对窗口切换、命中 View 被浮层遮挡/替换、列表自动上推漂移、原地内容改变四种情况，自动切换至原锚点当前坐标提取或 Stage-1 快照回退，避免抓到应用长按菜单按钮或错误文本。
- 拆分 WebView 预取为 Stage-1 纯 JS 探测与 Stage-2 按需下载，消除慢起步滑动时的多余图片下载并规避浏览器 400ms 自动选词覆盖原文。

### 性能与响应优化

- **异步 Staging**：起手拖拽时通过后台线程池 `sStagingExecutor` 异步写入 SystemUI `FileProvider` `.hp_part` 临时文件并在流关闭后通过 `__commit__` 原子提交；SystemUI 侧通过 `PendingStagingRegistry` 协调乱序写入、非主线程等待及失败/超时回退 `Bitmap`，彻底移除起手拖拽主线程编码、流复制与睡眠阻塞。
- **热路径裁剪与缓存**：收紧动图探测门控（排除文本与非图容器）并将磁盘寻源与 QQ 贴纸头部修复移至后台；`DragRules` 改为按当前进程单包无正则懒加载；补齐 Compose 语义反射、自定义控件/文件查找及 `WindowManagerGlobal` 类级缓存；收敛 `Interceptor.l` 为 `Bridge.handleAesLongPress` 单次接管；在无效触摸/已滑动阶段跳过宿主 `MotionEvent.obtain`；收敛长按文本选区清理范围与定时节流。

### 新增手势开关

- 「设置 → 手势参数」新增 **长按直接出阴影** 开关（默认关闭）：开启后长按识别成立即可立即显示拖拽阴影，无需先移出拖拽半径；「拖拽半径」说明文案随之动态适配，拖出后移回圈内松手仍触发取消回弹。
- 「设置 → 手势参数」新增 **长按识别振动反馈** 开关（默认关闭）：开启后长按识别内容成功时触发一次轻微短促的触觉刻度提示。

### 安装包与版本信息

- `HyperPortal.apk`：主应用与 LSPosed 模块（版本 `0.2.1`，versionCode `15`），云端 R8 构建并保留 mapping。
- `AES-patched.apk`：ContentCatcher 的 AES Hook（versionCode `1000000053`），保持未混淆。

更新后请自行让新模块在目标进程生效；更新 AES Hook 后，请手动彻底关闭并重新打开目标应用。

**Full Changelog**: https://github.com/Leaf-lsgtky/HyperPortal/compare/v0.2.0...v0.2.1
