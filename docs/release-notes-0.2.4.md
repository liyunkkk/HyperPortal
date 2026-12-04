## HyperPortal 0.2.4

本版本修复异步暂存（Async Staging）中无扩展名缓存图片被识别为 `.bin`（`application/octet-stream`）的回归问题，补全多格式图片魔数识别并同步文件名与相册保存后缀。

### 图片格式识别与暂存修复

- **纯字节头全格式魔数嗅探**：在 `CaptureTiming.detectImageMimeFromMagic` 与 `PendingStagingRegistry.detectImageMimeFromHeader` 中新增 JPEG、PNG、GIF87a/89a、QQ 魔改 GIF、WebP、BMP 及 ISO BMFF `ftyp`（HEIC / HEIF / AVIF 及 `mif1` 兼容 brand）魔数识别，同时严格排除 `mp4`/`isom` 等非图片容器。
- **修复微博等无扩展名缓存图片变 `.bin`**：`Bridge.scheduleAsyncStaging`、`detectImageMimeFromHead`、`detectImageMime` 及 SystemUI 侧 `sniffIncomingMime` 均已接入完整魔数识别；移除仅对无点号文件名嗅探的限制，确保无扩展名或 `.0`/`.tmp` 缓存文件均能还原真实图片扩展名与 MIME。
- **下游文件名与相册后缀同步**：`Bridge.forwardToPortal` 在暂存文件名补全后缀后同步更新 `imageFileName`，`PortalSystemUiModule.saveImageToGallery` 补充 `heic`/`heif`/`avif`/`webp` 扩展名映射兜底。

### 安装包与版本信息

- `HyperPortal.apk`：主应用与 LSPosed 模块（版本 `0.2.4`，versionCode `18`），云端 R8 构建并保留 mapping。
- `AES-patched.apk`：ContentCatcher 的 AES Hook（versionCode `1000000056`），保持未混淆。

更新后请自行让新模块在目标进程生效；更新 AES Hook 后，请手动彻底关闭并重新打开目标应用。

**Full Changelog**: https://github.com/Leaf-lsgtky/HyperPortal/compare/v0.2.3...v0.2.4
