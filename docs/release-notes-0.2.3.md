## HyperPortal 0.2.3

本版本修复部分场景（尤其是 1:1 方图、商品图与贴纸/表情包拖拽）触发 SystemUI 重启的稳定性问题。

### 稳定性与 IPC 修复

- 修复拖拽方图或大体积内容时，`com.github.leaf.hyperportal.SHOW` 广播携带未压缩 `360×360` `ARGB_8888` 预览图导致单次异步 Binder `Parcel` 突破 ~508 KB 上限、引发 `TransactionTooLargeException` 并被 `ActivityManager` 以 `Can't deliver broadcast` 强杀 `com.android.systemui` 的问题。
- `Bridge` 改用压缩字节流（`viewBitmapBytes`，JPEG / `WEBP_LOSSY` ≤ `48 KB`）传输预览图，限制 `viewContent` 长度与 `imageUrl` 协议/长度，并在发送前增加 `128 KB` `Parcel` 总大小实测与降级兜底保护。
- SystemUI 侧新增 `BoundedBitmapDecoder.decodeBytes` 与后台线程 `decodePreviewAsync` 异步解码预览图，不阻塞 SystemUI 主线程，同时保持二维码扫描、中转站保存与目标投放兼容。

### 安装包与版本信息

- `HyperPortal.apk`：主应用与 LSPosed 模块（版本 `0.2.3`，versionCode `17`），云端 R8 构建并保留 mapping。
- `AES-patched.apk`：ContentCatcher 的 AES Hook（versionCode `1000000055`），保持未混淆。

更新后请自行让新模块在目标进程生效；更新 AES Hook 后，请手动彻底关闭并重新打开目标应用。

**Full Changelog**: https://github.com/Leaf-lsgtky/HyperPortal/compare/v0.2.2...v0.2.3
