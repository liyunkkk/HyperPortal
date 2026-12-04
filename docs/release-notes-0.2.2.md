## HyperPortal 0.2.2

本版本聚焦**侧边栏中转站形变动效**、**图片预览与全屏查看**及**屏幕倾斜物理圆角适配**，补齐侧边栏交互连贯性并提升不同显示设备的视觉一致性。

### 侧边栏中转站动画

- 新增侧边栏容器同步形变（Container Transform）展开与收起动画：点击或左滑边缘竖条（及点击 `+1` 胶囊）时，从源位置与圆角连贯膨胀展开至完整中转站面板；关闭时若仍有条目则对称收缩交接回边缘竖条，内容区域保持固定布局零重排。
- 参考小米安全服务（`SidebarAnimUtils`）对齐 Folme 物理弹簧与分通道曲线：展开外框采用 `damping = 0.91 / response = 0.445s` 柔顺停稳、内容缩放采用临界阻尼 `1.0 / 0.424s`（无生硬回弹）、底色/毛玻璃与内容透明度独立平滑过渡，收起约 `360ms` 干脆收敛。

### 中转站图片预览与放大查看

- 点击中转站图片条目弹出的操作面板顶部不再显示文件名与日期，改为展示自适应比例（`130dp..230dp`）的圆角图片预览卡片。
- 点击预览卡片可打开相册式全屏大图查看器，支持双指捏合缩放（`1x..5x`）、拖拽平移、双击切换放大与单击/返回键先退出预览。
- 新增 `BoundedBitmapDecoder.decodeFile`（API 28+ 优先通过 `ImageDecoder` 解码），自动应用 EXIF 旋转并限制最大采样像素，避免大图内存溢出。

### 屏幕倾斜动态圆角

- `PortalSystemModule` 不再硬编码 `190px` 倾斜圆角，改为通过 `Display.getRoundedCorner()`（按四角读取并回退系统框架 `rounded_corner_radius*` dimen）动态解析当前显示器的物理屏幕圆角，并按显示 ID 与宽高缓存，兼容不同机型、横竖屏切换与折叠屏内外屏。

### 安装包与版本信息

- `HyperPortal.apk`：主应用与 LSPosed 模块（版本 `0.2.2`，versionCode `16`），云端 R8 构建并保留 mapping。
- `AES-patched.apk`：ContentCatcher 的 AES Hook（versionCode `1000000054`），保持未混淆。

更新后请自行让新模块在目标进程生效（涉及 `system_server` 倾斜圆角改动需重启或软重启生效）；更新 AES Hook 后，请手动彻底关闭并重新打开目标应用。

**Full Changelog**: https://github.com/Leaf-lsgtky/HyperPortal/compare/v0.2.1...v0.2.2
