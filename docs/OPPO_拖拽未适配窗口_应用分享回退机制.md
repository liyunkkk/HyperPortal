# OPPO 内容传送门：拖到“未适配原生拖拽”的窗口时，为什么会打开目标 App 的分享面板

> 分析对象：
> - `oppo/内容传送门_17.4.2.apk`（`com.oplus.contentportal`，versionCode `17004002`）
> - `oppo/oplus-services.jar`（OPPO system_server 扩展）
> - `oppo/services.jar`（AOSP WMS 基线）
> - 对照：`xiaomi/services.jar`（HyperOS 4 / Android 17 的 WMS 实现）
>
> 结论先行：**“拖到未适配窗口 → 打开目标 App 分享面板”的核心逻辑不在内容传送门 APK 里，而在 OPPO system_server 的 `com.android.server.wm.OplusGlobalDragAndDropCallback`。** 内容传送门 APK 负责底部中转站面板和 dock target 的点击跳转；窗口级回退由 WMS 的拖拽回调完成。

---

## 0. 结论摘要

OPPO 的完整判定链是：

```text
目标 App 的 ViewRootImpl 收到 ACTION_DROP
  -> View.dispatchDragEvent(event) 返回 false（没有 OnDragListener / 不消费）
  -> Session.reportDropResult(window, false)
  -> DragDropController.reportDropResult(window, false)
  -> IDragDropCallback.preReportDropResult(window, false)
  -> OplusGlobalDragAndDropCallback.preReportDropResult(...)
       -> createSendIntent(targetWindow, consumed=false)
       -> createSendIntentInner(clipData, targetContext)
       -> sendIntent.setPackage(targetWindow.packageName)
       -> resolveActivity(pm) != null
       -> startChooseActivity(Intent.createChooser(sendIntent, "share"))
  -> 系统 Resolver 只匹配目标包
  -> 进入目标 App 的 ACTION_SEND 入口
  -> QQ 的入口就是“发送给好友 / 发送到电脑 / QQ空间”
```

关键点：

1. **触发条件不是“目标 App 没有注册拖拽监听”这种静态判断，而是运行时结果 `consumed == false`。**
2. **目标包名来自最终上报 drop 的 `WindowState.mAttrs.packageName`，不是来自内容传送门 APK。**
3. **构造的是标准 `ACTION_SEND` / `ACTION_SEND_MULTIPLE`，只 `setPackage(targetPkg)`，不指定 `className`。**
4. **因此最终进入的是目标 App 自己声明的“分享入口 Activity”**；QQ 的分享入口 UI 就是“发送给好友 / 发送到电脑”等选项。
5. **总开关开启时默认对所有 App 生效**：`persist.sys.all_drop_to_share_enable` 默认 `true`，只排除 `com.oplus.padconnect` 和 `com.google.android*`；此外还受 `globalDragShareSwitch` / `mGlobalDragShareDisable` 总开关约束。
6. **同一个窗口不触发**：如果目标窗口就是拖拽起始窗口，直接返回 `null`，避免把内容“分享回自己”。

---

## 1. 两条容易混淆的路径

OPPO 的“拖到 App 上打开分享”有两条完全不同的实现路径：

| 路径 | 触发方式 | 代码位置 | 目标包来源 | 是否指定 Activity |
| :--- | :--- | :--- | :--- | :--- |
| **A. 窗口级回退** | 拖到某个 App 的窗口，目标不消费 `ACTION_DROP` | system_server：`OplusGlobalDragAndDropCallback` | 最终上报 drop 的 `WindowState.mAttrs.packageName` | 否，只有 `setPackage` |
| **B. 中转站 dock target** | 拖到内容传送门底部面板里的 App 图标 | APK：`SettlementView` / `JumpUtils` | 云端/本地 `ServiceInfo.pkgName` | 可选 `ServiceInfo.className` |

用户描述的“拖出去的窗口不允许发送图片或文字（没适配原生拖拽）”，对应的是 **路径 A**。
“QQ 会打开发送给好友、发送到电脑”在两条路径下都可能出现，但原因不同：

- **路径 A**：system_server 不知道 QQ 内部页面，只能发通用 `ACTION_SEND`，QQ 自己弹分享入口。
- **路径 B**：如果云端 `ServiceInfo` 没有配 `className`，也会落到 QQ 的通用分享入口；如果配了 `className`，就可以直接进“发送给好友”页面，不再弹 QQ 分享面板。

本文重点分析路径 A，最后补充路径 B 的 APK 侧实现，方便对照移植。

---

## 2. 路径 A：system_server 的全局拖拽分享回退

### 2.1 调用链

```text
┌─────────────────────────────────────────────────────────────────────┐
│ 目标 App 进程                                                        │
│                                                                     │
│  ViewRootImpl.DragEventReceiver                                     │
│    ACTION_DROP                                                      │
│      -> View.dispatchDragEvent(event)                               │
│         -> 没有 OnDragListener / 返回 false                          │
│      -> mWindowSession.reportDropResult(this, false)                │
└─────────────────────────────────────────────────────────────────────┘
                              │ Binder
                              v
┌─────────────────────────────────────────────────────────────────────┐
│ system_server                                                       │
│                                                                     │
│  DragDropController.reportDropResult(IWindow window, boolean result)│
│    -> IDragDropCallback.preReportDropResult(window, result)         │
│       -> OplusGlobalDragAndDropCallback.preReportDropResult(...)    │
│          -> createSendIntent(targetWindow, result=false)            │
│             -> createTempSendIntent(targetWindow)                   │
│                -> createSendIntentInner(mDragData, context)         │
│             -> sendIntent.setPackage(targetPkg)                     │
│          -> resolveActivity(packageManager)                         │
│          -> startChooseActivity(sendIntent, options)                │
│             -> Intent.createChooser(sendIntent, "share")            │
│             -> ActivityStartController.startActivityInPackage(...)  │
└─────────────────────────────────────────────────────────────────────┘
```

`DragDropController.reportDropResult()` 在 OPPO 和 AOSP 中都是先调用 `preReportDropResult()`，再进入 WMS 锁处理 `DragState.endDragLocked()`。OPPO 把回退逻辑放在 `preReportDropResult()`，因此它发生在 WMS 锁之前，可以安全地启动 Activity。

注册链也印证了这一点：

```text
OplusWindowManagerServiceEx.systemReady()
  -> new OplusGlobalDragAndDropCallback(context, wmServiceEx)
  -> OplusGlobalDragAndDropManagerService.setGlobalDragAndDropCallback(callback)
  -> WindowManagerService 的 IDragDropCallback 指向该 callback
```

### 2.2 `preReportDropResult()`：入口

反编译位置：`oplus-services.jar` → `com.android.server.wm.OplusGlobalDragAndDropCallback`

方法签名：

```java
public void preReportDropResult(IWindow window, boolean consumed)
```

核心步骤（按 smali 还原）：

```java
// 1. 记录埋点结果
mDropResult = consumed ? "success_drop" : "fail_01";

// 2. 总开关
if (!OplusGlobalDragAndDropRUSConfigManager.getInstance().isGlobalDragShareEnable()) {
    Slog.d(TAG, "GlobalDragShare disabled!");
    return;
}

// 3. 必须有拖拽起始窗口
if (mStartDragWindow == null) {
    Slog.d(TAG, "preReportDropResult null start drag window!");
    return;
}

// 4. 把上报 drop 的 IWindow 映射成 WindowState
WindowState target = null;
if (mService != null && window != null) {
    IBinder token = window.asBinder();
    target = mService.mWindowMap.get(token);
    if (target != null) {
        mDropWindow = target;
        mDropWindowMode = target.getWindowingMode();
    }
}

// 5. 构造发送 Intent
Intent sendIntent = createSendIntent(target, consumed);

// 6. 只有目标 App 真的能处理 ACTION_SEND 才启动
if (sendIntent != null
        && sendIntent.resolveActivity(mContext.getPackageManager()) != null) {

    ActivityOptions options = ActivityOptions.makeBasic();
    Task task = (mDropWindow != null) ? mDropWindow.getTask() : null;
    if (task != null) {
        options.setLaunchTaskId(task.mTaskId);
    }

    if (ifNeedDisbaleStrictMode(sendIntent)) {
        safelyStartChooseActivity(sendIntent, options); // file:// 专用
    } else {
        startChooseActivity(sendIntent, options);
    }

    mDropResult = "success_send";
    consumed = true; // 只影响本方法内的局部变量
}

// 7. 记录消费结果，供 OPPO 的 DragDropControllerExt 覆盖最终 drag result
mConsumeResult = consumed;
```

注意最后一行：`mConsumeResult` 会被 OPPO 的 `DragDropController` 扩展读取，用来把本次拖拽标记为“已消费”，从而**跳过 cancel fly-back 动画**。这是 OPPO 的定制点，AOSP/HyperOS 没有这个字段。

### 2.3 `createSendIntent()`：判定“目标窗口是否值得回退”

方法签名：

```java
Intent createSendIntent(WindowState targetWindow, boolean consumed)
```

核心逻辑：

```java
if (targetWindow == null) {
    return null;
}

String targetPkg = targetWindow.mAttrs.packageName;
if (targetPkg == null) {
    Slog.d(TAG, "createSendIntent targetPkg name is Null!");
    return null;
}

// 目标用户：优先取目标窗口所属 UID 的 userId，否则当前用户
if (targetWindow.mActivityRecord != null) {
    mCurrentUid = UserHandle.getUserId(targetWindow.getOwningUid());
} else {
    mCurrentUid = ActivityManager.getCurrentUser();
}

String targetComponent = (targetWindow.mActivityRecord != null)
        ? targetWindow.mActivityRecord.shortComponentName
        : null;

// 关键条件 1：有拖拽数据
// 关键条件 2：目标没有消费 drop
// 关键条件 3：不是拖回起始窗口
if (mDragData == null || consumed) {
    return null;
}
if (targetWindow.equals(mStartDragWindow)) {
    Slog.d(TAG, "createSendIntent same window!!");
    return null;
}

// 关键条件 4：目标包在允许列表
if (!OplusGlobalDragAndDropRUSConfigManager.getInstance()
        .isInSupportGlobalDropPkgList(targetPkg)) {
    return null;
}

// 关键条件 5：目标组件不在禁止列表
if (OplusGlobalDragAndDropRUSConfigManager.getInstance()
        .isInUnSupportGlobalDropCpnList(targetComponent)) {
    return null;
}

// 构造 ACTION_SEND / SEND_MULTIPLE
Intent sendIntent = createTempSendIntent(targetWindow);
if (sendIntent == null) {
    return null;
}

// 克隆/多用户：告诉目标以哪个 userId 启动
sendIntent.getIntentExt().setGlobalDragTargetUserId(mCurrentUid);
sendIntent.getIntentExt().addOplusFlags(0x2000);
sendIntent.getIntentExt().addOplusFlags(0x800);

// 如果目标在 flexible 全屏 task 中，带上 taskId
Task task = targetWindow.getTask();
if (task != null && FlexibleWindowUtils.isFlexibleTaskAndHasCaption(mStartDragWindow.getTask())
        && task.getWrapper().getExtImpl().isFullScreenTask()) {
    sendIntent.getIntentExt().setGlobalDragTargetTaskId(task.mTaskId);
}

// 最后才限定包名
sendIntent.setPackage(targetPkg);

return sendIntent;
```

这里有一个很重要的设计：

> **system_server 只知道“目标包”，不知道“目标页面”。**
> 所以它只能发通用 `ACTION_SEND`，让目标 App 自己决定进哪个分享入口。
> 这正是 QQ 会弹出“发送给好友 / 发送到电脑”的根本原因。

### 2.4 `createSendIntentInner()`：ClipData → ACTION_SEND

方法签名：

```java
Intent createSendIntentInner(ClipData clipData, Context context)
```

核心逻辑：

```java
Intent intent = new Intent();
intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
intent.setClipData(clipData);

int count = clipData.getItemCount();
if (count == 0) {
    Slog.e(TAG, "createSendIntentInner create intent fail! item is null");
    return null;
}

if (count == 1) {
    intent.setAction(Intent.ACTION_SEND);

    Intent itemIntent = analyzeClipDataItemMimeType(clipData, 0, context);
    if (itemIntent == null) {
        return null;
    }

    intent.setType(itemIntent.getType());

    String text = itemIntent.getStringExtra(Intent.EXTRA_TEXT);
    intent.putExtra(Intent.EXTRA_TEXT, text);

    Parcelable stream = itemIntent.getParcelableExtra(Intent.EXTRA_STREAM);
    if (stream != null) {
        intent.putExtra(Intent.EXTRA_STREAM, (Uri) stream);
    }

    mDragFileType = itemIntent.getType();
} else {
    intent.setAction(Intent.ACTION_SEND_MULTIPLE);

    ArrayList<Uri> uris = new ArrayList<>();
    ArrayList<String> texts = new ArrayList<>();
    String mimeType = null;

    for (int i = 0; i < count; i++) {
        Intent itemIntent = analyzeClipDataItemMimeType(clipData, i, context);
        if (itemIntent == null) {
            continue;
        }

        String itemType = itemIntent.getType();

        // 混合类型直接放弃
        if (mimeType != null && !mimeType.equals(itemType)) {
            Slog.w(TAG, "createSendIntentInner mix File Drag, Abort!");
            mDragFileType = "mix";
            return null;
        }

        // 多个 text/plain 文件被过滤
        if ("text/plain".equals(mimeType)) {
            Slog.d(TAG, "multiple_send txt file, filter it!");
            continue;
        }

        if (mimeType == null) {
            mimeType = itemType;
        }

        Uri uri = itemIntent.getParcelableExtra(Intent.EXTRA_STREAM);
        String text = itemIntent.getStringExtra(Intent.EXTRA_TEXT);

        if (uri != null) {
            uris.add(uri);
        } else if (text != null) {
            texts.add(text);
        }
    }

    intent.setType(mimeType);

    if (!uris.isEmpty()) {
        intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        mDragFileType = mimeType;
    } else if (!texts.isEmpty()) {
        intent.putStringArrayListExtra(Intent.EXTRA_TEXT, texts);
        mDragFileType = "text/plain";
    }
}

// 授予目标读/写 URI 权限
intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

return intent;
```

几个容易忽略的细节：

- `intent.setClipData(clipData)` 必须设置，否则目标 App 可能拿不到 `content://` 的读权限。
- 单项时 `EXTRA_STREAM` 是 `Uri`；多项时是 `ArrayList<Uri>`。
- 多项混合 MIME 直接放弃，不会“猜一个类型”硬发。
- 多项纯文本会被过滤，这是 OPPO 的现有行为，不是 bug。
- `file://` URI 会走 `safelyStartChooseActivity()`，临时关闭 `StrictMode.disableDeathOnFileUriExposure()`，避免 system_server 因 FileUriExposedException 崩溃。

### 2.5 `analyzeClipDataItemMimeType()`：单项解析

方法签名：

```java
Intent analyzeClipDataItemMimeType(ClipData clipData, int index, Context context)
```

逻辑：

```java
Intent intent = new Intent();
ClipData.Item item = clipData.getItemAt(index);

// 1. 纯文本
CharSequence text = item.getText();
if (text != null) {
    intent.putExtra(Intent.EXTRA_TEXT, text.toString());
    intent.setType("text/plain");
}

// 2. HTML 只记录日志，不写入 EXTRA_HTML_TEXT
String html = item.getHtmlText();
if (html != null) {
    // 仅日志
}

// 3. Item 自带的 Intent 只记录日志，不转发
Intent itemIntent = item.getIntent();
if (itemIntent != null) {
    // 仅日志
}

// 4. 从 ClipDescription 取 MIME
ClipDescription desc = clipData.getDescription();
if (desc.getMimeTypeCount() > 0 && index < desc.getMimeTypeCount()) {
    String mime = desc.getMimeType(index);
    if (mime != null) {
        intent.setType(mime);
    }
}

// 5. URI
Uri uri = item.getUri();
if (uri != null) {
    String mime = getMimeType(uri.toString());
    if (mime == null) {
        mime = getTypeByUid(uri, mCurrentUid);
    }

    intent.setType(mime);
    intent.putExtra(Intent.EXTRA_STREAM, uri);

    // text/plain 的 URI 被视为 txt 文件，直接丢弃
    if ("text/plain".equals(mime)) {
        Slog.d(TAG, "analyzeClipDataItemMimetype txt File!");
        mDragFileType = ".txt";
        return null;
    }
} else {
    // 没有 URI，也不是 text/plain，视为无效
    if (!"text/plain".equals(intent.getType())) {
        Slog.d(TAG, "analyzeClipDataItemMimetype drag uri is null! Ivalid it");
        return null;
    }
}

return intent;
```

这意味着：

- 纯文本 → `text/plain` + `EXTRA_TEXT`。
- 图片/文件 → `image/*` / `application/pdf` 等 + `EXTRA_STREAM`。
- 文本文件（`content://...` 且 MIME 为 `text/plain`）→ **不会**作为流发送。
- 带 `Intent` 的 ClipData Item → 不转发。
- HTML 文本 → 只发纯文本，不发 HTML。

### 2.6 `startChooseActivity()`：真正启动

方法签名：

```java
void startChooseActivity(Intent sendIntent, ActivityOptions options)
```

核心逻辑：

```java
Intent chooser = Intent.createChooser(sendIntent, "share");

// 记录拖拽来源 UID，供目标 App / 系统做权限判断
chooser.putExtra("oplus.intent.extra.GLOBAL_DRAG_CREATOR_UID",
        mStartDragWindow.mOwnerUid);

// 让 ATM 记录 creator token，避免后台启动被拦截
mService.mAtmService.mAmInternal.addCreatorToken(
        chooser, mStartDragWindow.getOwningPackage());

// 用 system_server 身份启动
// 注：下面是可读化伪代码，实际是 19 参数的
// ActivityStartController.startActivityInPackage(...) 重载，参数顺序已简化。
mService.mAtmService.getActivityStartController().startActivityInPackage(
        mStartDragWindow.mOwnerUid,          // uid
        Process.myPid(),                     // pid
        Process.myUid(),                     // caller uid
        mStartDragWindow.getOwningPackage(), // calling package
        null,                                // calling feature
        chooser,                             // intent
        null,                                // resolvedType
        null,                                // resultTo
        null,                                // resultWho
        0,                                   // requestCode
        0,                                   // startFlags
        safeOptions,                         // ActivityOptions
        0,                                   // userId
        null,                                // task
        "Drag2Share",                        // reason
        false,                               // validateIncomingUser
        null,                                // pendingIntent
        false                                // allowBackgroundActivityStarts
);
```

几个关键点：

- **用的是 `Intent.createChooser`**，不是直接 `startActivity(sendIntent)`。
  所以系统 Resolver 会先出现；由于 `sendIntent` 已经 `setPackage(targetPkg)`，Resolver 里通常只有目标 App 一个候选。
- 启动者是 system_server，且通过 `ActivityStartController.startActivityInPackage` 走内部启动路径，不受普通后台启动限制。
- `"Drag2Share"` 是 OPPO 的启动 reason，便于系统/埋点识别。
- `addCreatorToken` 和 `GLOBAL_DRAG_CREATOR_UID` 用于让目标 App 获得正确的 URI 权限来源。
- `ifNeedDisbaleStrictMode()` 只在 `EXTRA_STREAM` 是 `file://` 时返回 true；普通 `content://` 不会关闭 StrictMode。

### 2.7 为什么 QQ 会打开“发送给好友 / 发送到电脑”

QQ 的 manifest 中声明了 `ACTION_SEND` 的分享入口 Activity。OPPO 的 `sendIntent` 只做了：

```java
sendIntent.setAction(Intent.ACTION_SEND);
sendIntent.setType("text/plain"); // 或 image/*
sendIntent.putExtra(Intent.EXTRA_TEXT, text);
sendIntent.setPackage("com.tencent.mobileqq");
```

它没有指定 QQ 的具体 Activity，所以 Android 会解析到 QQ 默认的 `ACTION_SEND` 入口。
QQ 的这个入口本身就是分享面板，包含：

```text
发送给好友
发送到电脑
QQ空间
收藏
...
```

所以用户看到的是 **QQ 自己的分享选项**，不是 OPPO 画的 UI，也不是系统分享面板里的 QQ 图标。

如果 OPPO 在 dock target 的 `ServiceInfo` 里配置了 `className`，`JumpUtils` 就会显式启动 QQ 的某个具体 Activity，从而绕过这个面板；但窗口级回退没有 `ServiceInfo`，只能走通用入口。

### 2.8 允许/禁止名单

`OplusGlobalDragAndDropRUSConfigManager` 控制哪些目标包允许回退。

#### 默认模式：全部允许

```java
static final boolean SUPPORT_ALL_DROP_TO_SHARE =
        SystemProperties.getBoolean("persist.sys.all_drop_to_share_enable", true);
```

默认 `true`。此时 `isInSupportGlobalDropPkgList(pkg)`：

```java
if (SUPPORT_ALL_DROP_TO_SHARE) {
    if (!TextUtils.isEmpty(pkg) && pkg.startsWith("com.google.android")) {
        return false;
    }
    return !mUnSupportDropToShareList.contains(pkg);
}
```

`mUnSupportDropToShareList` 在构造函数里初始化为：

```java
Collections.singletonList("com.oplus.padconnect")
```

所以默认模式下：

- 允许：几乎所有第三方 App（QQ、微信、微博、小红书等）。
- 禁止：`com.google.android*`、`com.oplus.padconnect`。
- 空包名不会在前面 `createSendIntent()` 的 `targetPkg == null` 检查中被拦截，但实际 `WindowState.mAttrs.packageName` 几乎不会为空；移植时应自行补一个 `TextUtils.isEmpty()` 判断。

`isInUnSupportGlobalDropCpnList(component)` 在默认模式下直接返回 `false`，即组件级黑名单不生效。

#### 配置模式：按 XML 白名单/黑名单

当 `persist.sys.all_drop_to_share_enable=false` 时，读取：

```text
/data/oplus/os/config/sys_global_drag_share_config.xml
  （不存在则读 /system_ext/oplus/sys_global_drag_share_config.xml）
```

配置对象：`com.oplus.globaldrag.OplusGlobalDragAndDropRUSConfig`

关键字段：

```text
globalDragShareSwitch     // 总开关
supportDropPkgList        // 允许回退的包（OplusGlobalDragAndDropRUSConfigItem）
unSupportCpnList          // 禁止回退的组件
```

`isGlobalDragShareEnable()` 还会检查 `mGlobalDragShareDisable`（运行时禁用标记）。

> 对移植的启示：不要无脑对所有包回退。至少要有“自身包、桌面、SystemUI、输入法、设置、权限控制器”等 denylist；OPPO 的 `com.google.android*` 排除也是同理。

---

## 3. 路径 B：内容传送门 APK 的 dock target

虽然窗口级回退不在 APK 里，但 APK 的 dock target 也有一条“打开 App 分享面板”的路径，理解它有助于区分两者。

### 3.1 绑定与数据来源

`ContentPortalService.onBind()` 从绑定 Intent 中读取：

```text
clip_data          -> ClipData
drag_pkg_detail    -> 拖拽来源/目标包信息（字符串）
surface_control    -> SurfaceControl（拖拽阴影截图）
```

然后创建 `SettlementView`（混淆名 `d6.x0`），由它展示底部面板和目标列表。

注意：`drag_pkg_detail` 是**拖拽来源 App** 的信息，`d6.x0.A0()` 等 AI 记忆/笔记逻辑用它填 `EXTRA_SOURCE_PACKAGE` / `EXTRA_SOURCE_APP_NAME`，**不是落点窗口的包名**。落点窗口包名只有 system_server 的 `WindowState` 知道，这也是窗口级回退必须在 system_server 做的原因。

`DragInfoModel`（`com.oplus.contentportal.drag.e`）负责缓存：

```text
h: dragPackageInfo
j: ClipData
k: SurfaceControl
```

### 3.2 `JumpUtils.c()`：jumpType

`SettlementView.Q0(position)` 取出 `ServiceInfo`，调用 `JumpUtils.c(serviceInfo)`：

```java
int jumpType(ServiceInfo info) {
    String pkg = safe(info.getPkgName());
    String deepLink = safe(info.getDeepLink());
    String action = safe(info.getAction());

    // 1. 当前文本意图 App
    // 实际代码：pkg.equals(com.oplus.contentportal.aiunit.d.i().getString("appName"))
    // 这里用 OIntentUtils.getCurrentAppName() 代称，便于阅读。
    if (!pkg.isEmpty()
            && pkg.equals(OIntentUtils.getCurrentAppName())) {
        return 1;
    }

    // 2. 有 deeplink
    if (!deepLink.isEmpty()) {
        return 2;
    }

    // 3. 有 action
    if (!action.isEmpty()) {
        return 3;
    }

    return 0;
}
```

`Q0` 根据 jumpType 分发：

```text
1 -> H0(serviceInfo, pkg, flagKey)          // action + 克隆处理
2 -> F0(serviceInfo, deepLink, pkg, flagKey) // deeplink
3 -> E0(serviceInfo, pkg, className, action, textKey, isProcessTextKey, flagKey)
```

### 3.3 `JumpUtils.a()`：构造目标 Intent

`E0` 最终调用 `JumpUtils.a(...)`（混淆名 `v.a`），核心逻辑：

```java
Intent intent = new Intent(action);
intent.addCategory(Intent.CATEGORY_DEFAULT);
intent.setPackage(pkg);

if (className != null && !className.isEmpty()) {
    intent.setComponent(new ComponentName(pkg, className));
}

intent.addFlags(0x10000001); // NEW_TASK | GRANT_READ_URI_PERMISSION

// QQ 额外加 CLEAR_TOP
if ("com.tencent.mobileqq".equals(pkg)) {
    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
}

intent.setType("*/*");

if (clipData.getItemCount() > 1) {
    intent.setAction(Intent.ACTION_SEND_MULTIPLE);
    intent.setType(/* 统一 MIME */);
    intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uriList);
} else {
    ClipData.Item item = clipData.getItemAt(0);
    CharSequence text = item.getText();

    if (text != null) {
        intent.setType("text/*");
        // 优先使用 textKey 指定的 extra key
        intent.putExtra(textKey != null ? textKey : Intent.EXTRA_TEXT, text.toString());

        if (Intent.ACTION_PROCESS_TEXT.equals(action)
                || "1".equals(isProcessTextKey)) {
            intent.putExtra(Intent.EXTRA_PROCESS_TEXT, text.toString());
            intent.setType("text/plain");
        }
    } else {
        Uri uri = item.getUri();
        if (uri != null) {
            intent.setType(/* 从 Uri 解析 MIME */);
            intent.putExtra(Intent.EXTRA_STREAM, uri);
        }
    }
}

// 来源 App ID
intent.putExtra("sourceAppId", extractPackageName(sourceAppId));
```

关键区别：

| 条件 | 结果 |
| :--- | :--- |
| `className` 非空 | 显式 `ComponentName` 启动，直接进具体页面，不弹 App 分享面板 |
| `className` 为空 | 只 `setPackage`，进入 App 默认 `ACTION_SEND` 入口，QQ 弹“发送给好友/发送到电脑” |
| `action = ACTION_SEND` | 目标 App 的分享入口 |
| `action = ACTION_PROCESS_TEXT` | 目标 App 的文本处理入口 |

所以，路径 B 下“是否弹 QQ 分享面板”取决于云端 `ServiceInfo` 有没有配 `className`。
这也解释了为什么 OPPO 的 dock 里可能同时存在：

```text
QQ-发送给好友   （className 指向具体 Activity）
QQ             （className 为空，走通用分享入口）
```

### 3.4 `JumpUtils.i()`：系统分享面板

当目标包是 `com.android.intentresolver` 时，`E0` 调用 `JumpUtils.i()`：

```java
Intent sendIntent = new Intent(action);
sendIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
sendIntent.setType("*/*");

// 根据 ClipData 填 EXTRA_TEXT / EXTRA_STREAM
...

Intent chooser = Intent.createChooser(sendIntent, null);
chooser.addFlags(0x10008001); // NEW_TASK | CLEAR_TASK | GRANT_READ
context.startActivity(chooser);
```

这是内容传送门 dock 里的“分享”目标，打开的是系统分享面板，不是目标 App 的分享入口。
它和路径 A 的区别：

- 路径 A：`setPackage(targetPkg)`，目标 App 自己的分享入口。
- 路径 B-分享：`com.android.intentresolver`，系统 Resolver 列出所有可分享 App。

---

## 4. 与 HyperOS / ohmyAES 的差异

### 4.1 HyperOS 的 WMS 拖拽实现

`xiaomi/services.jar` 中：

- `com.android.server.wm.DragDropController.reportDropResult(IWindow, boolean)` 同样先调用 `IDragDropCallback.preReportDropResult(window, result)`。
- 但 `IDragDropCallback` 是 AOSP 默认实现，没有 OPPO 的“未消费就发 ACTION_SEND”逻辑。
- `DragState` 有：
  - `mData: ClipData`
  - `mDropWindow: WindowState`
  - `mDragWindow: WindowState`
  - `mDragResult: boolean`
  - `mUnhandledDropEvent: DragEvent`
- `DragDropController` 有：
  - `notifyUnhandledDrop(DragEvent, String): boolean`
  - `onUnhandledDropCallback(boolean)`
  - `mGlobalDragListener`

HyperOS 的 `reportDropResult` 在 `consumed == false` 时会调用 `notifyUnhandledDrop(mUnhandledDropEvent, "window-drop")`，让 `IGlobalDragListener` 有机会处理；如果没有 listener，最终 `endDragLocked(false, ...)`，走 cancel fly-back。

### 4.2 可 hook 点

ohmyAES 已经在 `system_server` 有 LSPosed 模块（`PortalSystemModule`），可以新增：

#### 方案 A（推荐）：hook `DragDropController.reportDropResult`

```java
XposedHelpers.findAndHookMethod(
    "com.android.server.wm.DragDropController",
    classLoader,
    "reportDropResult",
    IWindow.class,
    boolean.class,
    new XC_MethodHook() {
        @Override
        protected void beforeHookedMethod(MethodHookParam param) {
            IWindow window = (IWindow) param.args[0];
            boolean consumed = (boolean) param.args[1];
            if (consumed) return;

            // 1. 取 DragState / ClipData
            Object controller = param.thisObject;
            Object dragState = getField(controller, "mDragState");
            if (dragState == null) return;
            ClipData data = (ClipData) getField(dragState, "mData");
            if (data == null) return;

            // 2. IWindow -> WindowState
            Object service = getField(controller, "mService");
            Map<IBinder, Object> windowMap = (Map) getField(service, "mWindowMap");
            Object target = windowMap.get(window.asBinder());
            if (target == null) return;

            String targetPkg = (String) getField(
                    getField(target, "mAttrs"), "packageName");
            String sourcePkg = (String) getField(
                    getField(getField(dragState, "mDragWindow"), "mAttrs"), "packageName");

            // 3. 过滤
            if (targetPkg == null || targetPkg.equals(sourcePkg)) return;
            if (isDenied(targetPkg)) return;

            // 4. 构造并启动
            Intent send = buildSendIntent(data, targetPkg);
            if (send == null) return;
            if (send.resolveActivity(context.getPackageManager()) == null) return;

            Intent chooser = Intent.createChooser(send, "分享");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivityAsUser(chooser, UserHandle.of(userId));

            // 5. 标记已消费，跳过 fly-back
            param.args[1] = true;
        }
    });
```

注意：

- `beforeHookedMethod` 里 `param.args[1] = true` 会让 `reportDropResult` 走“已消费”分支，跳过 `notifyUnhandledDrop` 和 cancel 动画。
- 如果不想改 `param.args[1]`，可以只启动分享，让阴影飞回；但体验不如 OPPO。
- `context` 可以用 `ActivityThread.currentActivityThread().getSystemContext()`，或 `WindowManagerService.mContext`。
- `userId` 从 `target.getOwningUid()` 取 `UserHandle.getUserId()`，支持分身/多用户。

#### 方案 B：hook `DragState.endDragLocked(boolean, boolean)`

```java
XposedHelpers.findAndHookMethod(
    "com.android.server.wm.DragState",
    classLoader,
    "endDragLocked",
    boolean.class, boolean.class,
    new XC_MethodHook() {
        @Override
        protected void beforeHookedMethod(MethodHookParam param) {
            boolean result = (boolean) param.args[0];
            if (result) return;

            DragState state = (DragState) param.thisObject;
            WindowState target = state.mDropWindow;
            WindowState source = state.mDragWindow;
            if (target == null || target == source) return;
            if (state.mData == null) return;

            // 只在“真的 drop 了”时触发，避免 cancel 也触发
            if (state.mUnhandledDropEvent == null) return;

            // 启动分享
            ...
            // 标记成功，跳过 cancel 动画
            param.args[0] = true;
        }
    });
```

`endDragLocked` 同时用于 drop 和 cancel，必须用 `mUnhandledDropEvent != null` 或 `reportDropResult` 调用栈来区分，否则会在用户取消拖拽时误弹分享面板。**不推荐作为首选。**

#### 方案 C：hook `notifyUnhandledDrop`

```java
XposedHelpers.findAndHookMethod(
    "com.android.server.wm.DragDropController",
    classLoader,
    "notifyUnhandledDrop",
    DragEvent.class, String.class,
    new XC_MethodHook() { ... });
```

`notifyUnhandledDrop` 的 `DragEvent` 带 x/y，可以用 `getTouchableWinAtPointLocked` 找窗口；但它只在 `mGlobalDragListener != null` 且 flags 允许时才会被调用，覆盖不全，不如方案 A 稳定。

### 4.3 最小实现清单

1. 在 `PortalSystemModule.installHooks()` 中注册 `DragDropController.reportDropResult` hook。
2. 只在 `consumed == false` 时处理；`consumed == true` 直接返回。
3. 取 `DragState.mData`；为空则返回。
4. 取目标 `WindowState`；为空则返回。
5. 取 `targetPkg`；为空、等于来源包、命中 denylist 则返回。
6. 构造 `ACTION_SEND` / `ACTION_SEND_MULTIPLE`：
   - `setClipData(data)`
   - `addFlags(NEW_TASK | GRANT_READ_URI_PERMISSION)`
   - 单项：`EXTRA_TEXT` 或 `EXTRA_STREAM`
   - 多项：`EXTRA_STREAM` ArrayList；混合类型放弃
7. `resolveActivity` 为空则返回。
8. `Intent.createChooser(send, "分享")`，`startActivityAsUser` 到目标 userId。
9. `param.args[1] = true`，跳过 fly-back。
10. 加日志：`HyperPortal/DragShareFallback`，记录 `sourcePkg -> targetPkg`、MIME、itemCount、结果。

### 4.4 关键坑

#### 坑 1：`consumed` 必须改，否则阴影飞回

OPPO 通过 `mConsumeResult` + `DragDropControllerExt.getConsumedResult()` 把结果改成 true。
HyperOS 没有这个扩展，最直接的是在 hook 里把 `param.args[1]` 改成 `true`。
如果不改，分享面板会打开，但拖拽阴影会飞回来源位置，观感割裂。

#### 坑 2：URI 权限

`content://` 图片必须：

```java
sendIntent.setClipData(data);
sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
```

仅 `putExtra(EXTRA_STREAM, uri)` 不够。
如果目标仍报 `SecurityException`，需要：

- 用 `context.grantUriPermission(targetPkg, uri, FLAG_GRANT_READ_URI_PERMISSION)` 显式授权；
- 或走 `ActivityTaskManagerService` 的内部启动路径，让 ATM 处理 grant；
- 或先把 URI 复制到 HyperPortal 自己的 `FileProvider`（不推荐，增加一次拷贝）。

#### 坑 3：不要分享回自己

必须同时判断：

```java
targetWindow == sourceWindow
targetPkg.equals(sourcePkg)
```

OPPO 只判断了 `targetWindow.equals(mStartDragWindow)`，没有判断同包不同窗口。
在分屏/小窗场景下，同包不同窗口也可能误触发；建议加上包名判断。

#### 坑 4：不要对系统窗口回退

至少排除：

```text
com.android.systemui
com.miui.home
com.android.launcher
com.android.settings
com.android.permissioncontroller
com.github.leaf.hyperportal
com.dragshare.portal
```

否则在桌面、通知栏、设置页松手时可能弹出莫名其妙的分享面板。

#### 坑 5：分身/多用户

目标窗口的 `getOwningUid()` 可能属于分身用户。
启动时要：

```java
int userId = UserHandle.getUserId(target.getOwningUid());
context.startActivityAsUser(chooser, UserHandle.of(userId));
```

不要固定 `UserHandle.CURRENT`。

#### 坑 6：内容传送门面板自己

如果拖拽落点在内容传送门面板上，`mDropWindow` 可能是 `com.oplus.contentportal` 的窗口，而不是底层 App。
移植后要排除自己的包名，避免“把内容分享给内容传送门自己”。

#### 坑 7：混合 MIME / 多图

OPPO 对多项混合 MIME 直接放弃。
如果 ohmyAES 想更宽松，可以按第一项类型发送，但目标 App 可能只识别部分文件；建议先保持 OPPO 行为，后续再优化。

#### 坑 8：`file://` URI

Android 17 对 `file://` 暴露限制更严。
OPPO 用 `StrictMode.disableDeathOnFileUriExposure()` 临时绕过，但这只是避免 system_server 崩溃，不代表目标 App 能读。
建议直接跳过 `file://`，或转换为 `content://`。

#### 坑 9：`WMS.windowForClient(Session, IWindow)` 不能传 `null` Session

想从 `performDrag(IWindow window, …)` 拿到拖拽源窗口时，最直觉的写法是：

```java
wms.windowForClient(null, window)   // ✗ 恒返回 null
```

`WindowManagerService.windowForClient` 的实现是
`win = mWindowMap.get(client.asBinder()); return win != null && win.mSession == session ? win : null;`，
`mSession == null` 永远不成立，所以**永远拿不到窗口**。

正确做法是像 WMS 自己那样按 client binder 查：

```java
mWindowMap.get(((IInterface) window).asBinder())   // ✓
```

如果担心 `Binder` / `BinderProxy` 的 `equals` 不对称，再补一遍
`mWindowMap.values()` 线性扫描、比对每个 `WindowState.mClient` 的 binder。

**踩坑后果**：拿不到源窗口 → 源包名恒为 `null` → 所有"按来源区分"的判断
（例如"overlay 拖拽源不要做 3D 倾斜"）静默失效，并且 `resolveTargetTask` 会一路回退到
"最上层全屏 Task"，把**背景里那个 App** 当成拖拽源去变换。

---

## 5. 验证方法

### 5.1 OPPO 真机日志

```bash
adb logcat -s OplusGlobalDragAndDropCallback OplusGlobalDragAndDropRUSConfigManager
```

关注：

```text
createSendIntent targetpkg In list!
preReprotDropResult normalStart
preReprotDropResult  safelyStart
createSendIntent same window!!
createSendIntent targetPkg name is Null!
create intent is null!
GlobalDragShare disabled!
```

如果看到 `createSendIntent targetpkg In list!` 且随后 `preReprotDropResult normalStart`，说明回退被触发。

### 5.2 配置检查

```bash
adb shell getprop persist.sys.all_drop_to_share_enable
adb shell ls -l /data/oplus/os/config/sys_global_drag_share_config.xml
adb shell ls -l /system_ext/oplus/sys_global_drag_share_config.xml
```

### 5.3 测试矩阵

| 场景 | 预期 |
| :--- | :--- |
| 文本拖到 QQ 聊天窗口 | 打开 QQ 分享面板（发送给好友/发送到电脑） |
| 图片拖到 QQ 聊天窗口 | 打开 QQ 分享面板，图片作为 `EXTRA_STREAM` |
| 文本拖到微信聊天窗口 | 打开微信分享入口 |
| 图片拖到微信聊天窗口 | 打开微信分享入口 |
| 文本拖到桌面 | 不触发（denylist） |
| 图片拖到系统设置 | 不触发（denylist） |
| 在 QQ 内拖到 QQ 自己的输入框 | 不触发（同窗口/同包） |
| 拖到没有 ACTION_SEND 的 App | 不触发（resolveActivity null） |
| 多张图片拖到 QQ | `ACTION_SEND_MULTIPLE` + `EXTRA_STREAM` 列表 |
| 混合图片+文本拖到 QQ | 不触发（OPPO 放弃混合类型） |
| 拖到内容传送门面板空白处 | 不触发（排除自身包） |

### 5.4 移植后的日志建议

```text
HyperPortal/DragShareFallback: source=com.tencent.mm target=com.tencent.mobileqq
HyperPortal/DragShareFallback: mime=image/* count=1 action=SEND
HyperPortal/DragShareFallback: start chooser user=0
HyperPortal/DragShareFallback: skip same package
HyperPortal/DragShareFallback: skip denied target=com.android.systemui
HyperPortal/DragShareFallback: no ACTION_SEND activity
```

---

## 6. 对 ohmyAES 的建议

### 6.1 优先级

| 优先级 | 内容 | 理由 |
| :--- | :--- | :--- |
| P1 | 在 `PortalSystemModule` 实现 `reportDropResult` 回退 | 与 OPPO 行为最接近，能拿到窗口包名和 ClipData |
| P1 | denylist + 同包/同窗口过滤 | 避免桌面、SystemUI、自身面板误触发 |
| P2 | URI 权限与分身用户支持 | 图片分享到 QQ/微信的实际可用性 |
| P2 | 设置项“拖到未适配应用时打开其分享面板” | 给用户关闭入口 |
| P3 | 对 `ACTION_SEND_MULTIPLE` 的多图优化 | OPPO 现有行为较保守 |

### 6.2 不建议的方案

- **不要用 AccessibilityService 监听拖拽结束再找窗口。**
  Accessibility 拿不到 system_server 的 `DragState`，也无法可靠拿到最终 drop 的 `WindowState`；时延和误判都高。
- **不要在 HyperPortal App 里用 `UsageStatsManager` 猜前台包。**
  拖拽过程中前台包可能还是来源 App，不是落点 App。
- **不要改内容传送门面板的 `ACTION_DROP` 返回值来“顺便”触发分享。**
  面板只能知道自己是否被 drop，不知道底层窗口包名；而且会破坏现有的 fly-back 逻辑。

### 6.3 推荐架构

```text
system_server (PortalSystemModule)
  └─ hook DragDropController.reportDropResult(window, consumed)
       ├─ consumed == true  -> 什么都不做
       └─ consumed == false
            ├─ target = windowMap[window.asBinder()]
            ├─ data   = dragState.mData
            ├─ targetPkg = target.mAttrs.packageName
            ├─ filter: same window / same pkg / denylist / no ACTION_SEND
            ├─ build ACTION_SEND or ACTION_SEND_MULTIPLE
            ├─ start chooser as target user
            └─ param.args[1] = true  // skip fly-back
```

这样既保留了现有中转站面板的交互，又补上了 OPPO 的“窗口级分享回退”。

### 6.4 实现状态（已落地）

本项目已按方案 A 在 `bridge/src/main/java/com/github/leaf/hyperportal/system/PortalSystemModule.java`
实现，hook id `ddc-reportDropResult`：

- 只在 `consumed == false` 时处理；目标窗口经 `windowForClient(null, window)` 解析
  （回退 `mWindowMap.get(asBinder())`），要求 `mActivityRecord != null`，
  服务/悬浮窗类面板（中转站、SystemUI dock）因此天然被排除。
- 过滤：目标窗口 == 起始窗口、目标包 == 来源包、`DROP_SHARE_DENY_PACKAGES`
  （`android` / SystemUI / Settings / `com.miui.home` / 安全中心 / 权限中心 /
  `com.github.leaf.hyperportal` / `com.dragshare.portal`）、
  `resolveActivity == null` 均不触发，保持原生 fly-back。
- Intent 构造对齐 `createSendIntentInner`（`buildDropShareIntent`）：
  - 单项 text → `ACTION_SEND text/plain + EXTRA_TEXT`；
  - 单项 URI → `ACTION_SEND + EXTRA_STREAM`，MIME 取 ClipDescription 或
    `ContentResolver.getType`，自动跳过 `application/x-dragshare`、`text/uri-list`、`*/*`；
  - 多 URI → `ACTION_SEND_MULTIPLE`；混合 MIME 或 text+uri 混合放弃（同 OPPO）；
  - 多 text 只带第一条（同 OPPO）；
  - 始终 `setClipData(clip)` + `setPackage(targetPkg)` +
    `NEW_TASK | GRANT_READ | GRANT_WRITE`；
  - `file://` 一律跳过（Android 17 FileUriExposure 会杀死调用方，
    不学 OPPO 用 `disableDeathOnFileUriExposure` 绕过）。
- 与 OPPO 的差异：**不套 `createChooser`**，直接隐式启动已 `setPackage` 的
  send intent——唯一命中直接进目标 App 分享入口，多命中系统自动出小选单。
- **必须 `setLaunchTaskId(目标 task)`（第一版踩坑，已修）**：隐式 SEND 命中目标 App
  多个分享入口时，系统会路由到 `com.android.intentresolver/.ResolverActivity`。
  若不给 launchTaskId，resolver 会进自己的新 task；拖拽收尾逻辑紧接着把**目标 App
  自己的 task** 移到最前（`wm_task_to_front`），resolver 立刻失焦，ChooserActivity
  检测到非前台就自杀（`wm_finish_activity … app-request`），表现为“分享菜单闪一下就关”。
  OPPO 在 `preReportDropResult` 里 `options.setLaunchTaskId(task.mTaskId)` 正是为了
  把面板放进目标 task 顶部，任何后续抬 task 的动作受益的都是面板本身。
  本项目现在同样传 launchTaskId（`ActivityOptions.setLaunchTaskId` 反射），并把启动
  延迟 250ms 排在 `endDragLocked` 与 dock 收尾之后，双保险。
- 分身/多用户：反射 `getOwningUid()`（回退字段 `mOwnerUid`）→
  `UserHandle.getUserHandleForUid(uid)` → 反射 `Context.startActivityAsUser`
  （该方法在 SDK 37 桩中为 @hide，system_server 内无隐藏 API 限制）。
- 成功启动后 `chain.proceed(args[1] = true)`，等价 OPPO 的
  `mConsumeResult → getConsumedResult()`，阴影不飞回；失败则原样 proceed。
- 开关：`adb shell setprop persist.sys.hyperportal.drop_to_share_enable false`
  可整体关闭（默认开）。
- 日志（tag `DragShareSystem`）：
  - `dropToShare: <srcPkg> -> <dstPkg> action=... type=... items=... ownerUid=...`
  - `dropToShare skip: no ACTION_SEND entry in <pkg> type=...`
  - `dropToShare skip: mixed mime ...`

> ⚠️ 该 hook 在 `system_server`，安装后需**冷重启一次**才生效（规则 7：不自动重启）。

---

### 6.5 兼容性修复：微博「发送给好友」

**现象 A**：同一张 `image/png`，拖到 QQ 好友正常，选微博「发送给好友」弹
`抱歉，暂不支持该格式分享到微博`（`string/sharefail_not_support` / `0x7f131d3f`）。
发微博（`ComposerDispatchActivity`）不受影响。

**现象 B**：把 `_data` 补成真实路径后，能进到发送流程，但提示「发送失败，请重试」，
收件方只看到一张空图。

**定位**（`com.sina.weibo` base.apk 反编译）：

1. `SEND image/png` 有两个入口：`composerinde.ComposerDispatchActivity`（发微博）、
   `weiyou.share.WeiyouShareDispatcher`（发给好友）。
2. `WeiyouShareDispatcher.onCreate()` 先调 `weiyou.utils.ah.a(context, uri)` 把
   `EXTRA_STREAM` 解析成**本地文件路径**；结果为空即 toast `sharefail_not_support` + `finish()`。
3. `weiyou.utils.ah.a(Context, Uri)` 的分支是整个问题的核心：

   ```java
   if ("content".equals(uri.getScheme())) {
       Cursor c = resolver.query(uri, new String[]{"_data"}, null, null, null);
       if (c != null) {
           for (String col : c.getColumnNames())
               if ("_data".equals(col)) { c.moveToFirst(); return c.getString(idx); } // 直接用，不拷贝
           return ah.a(context, c, uri);   // 没有 _data 列 → openFileDescriptor 拷贝到自己的缓存
       }
   } else if ("file".equals(uri.getScheme())) {
       return uri.getPath();
   }
   return null;
   ```

4. `ah.a(Context, Cursor, Uri)`（拷贝兜底）：query `_display_name` → 目标文件名 =
   `System.currentTimeMillis() + name` → 目标目录 `weiyou_chat` → `openFileDescriptor(uri,"r")`
   逐块复制 → 返回该路径。缓存根实测为
   `/sdcard/Android/data/com.sina.weibo/files/sina/weibo/storage/weiyou_chat/`。
5. `WeiyouShareComposerActivity$a.doInBackground()` 对每个附件再调一次 `ah.a` 拿 path，
   然后 `a(path, uri, true, "localfile")`。
6. `WeiyouShareComposerActivity$a.a(String path, Uri uri, boolean, String)`：
   `new File(path).exists() && isFile()` 不成立就**静默 return**（无 toast）；
   图片分支 `SendImageJob.sendImageMsg(ctx, mode, sessionId, isGroup, path, false, isStranger, sendFrom, "outfile")`
   —— **第 5 个参数是 path，Uri 根本没传**。只有「文件」分支 `SendCommFileJob.sendFileMsg(...)`
   才把 Uri 一起传下去。
7. `SendImageJob.onRun()` → `new fileupload.i(filePath, user, uuid)` 上传，`i.i()` 取 fid；
   fid 为空 → `imageLog.k("upload dm_pic get fid null")` → 消息置失败 → 「发送失败，请重试」。

> **结论：微博发图片是 100% 走本地文件路径，`content://` 的 Uri 只在发「文件」时才用。**

**第一次修复（错误，已回滚）**：给 `query()` 补 `_data` = 暂存文件的 `getAbsolutePath()`。
微博确实拿到了路径并通过了 `dj.k(path)` 的 ≤10MB 检查，但仍然发不出去：

- 暂存文件在 app 私有 `cacheDir`，微博 uid 打不开；
- 改成镜像到 `Download/.hyperportal` 依然失败——微博只有 `READ_MEDIA_IMAGES`
  （`MANAGE_EXTERNAL_STORAGE` 为 `default`），而该文件被登记在 `MediaStore.Downloads`
  （`media_type=0`），不在 `images` 集合里，`READ_MEDIA_IMAGES` 覆盖不到；
- 实测 `su 10376 sh -c "ls/dd <mirror>"` → `Permission denied`（uid 2000 可读）；
- 上传读到 0 字节 → 拿不到 fid → 发送失败。

**最终修复**：`PortalFileProvider.query()` **永不返回 `_data` 列**（即使调用方显式投影 `_data`），
并且始终返回 `_display_name`。微博随即走进它自己的拷贝兜底，通过 `openFileDescriptor`
把内容复制进 `weiyou_chat` 后从那里上传。

> 旧代码 `projection != null ? projection : 默认列` 在微博投影 `["_data"]` 时会构造出一列
> 值为 `null` 的 `_data`；微博的 `if ("_data".equals(col)) return getString(idx)` 命中并返回
> `null`。**这才是最初「暂不支持」的真正原因——不是缺列，而是有列但值为空。**

**验证**：`content query --projection _data` 只返回 `_display_name`；发送成功后
`weiyou_chat/` 下出现 `<millis><原名>.png`（实测 934,311 字节）。

**关于 URI 授权**：`system_server` 用 `startActivity` 携带第三方 provider 的 Uri 时，
`UriGrantsManagerService` 会拒绝代授权：

```text
For security reasons, the system cannot issue a Uri permission grant to
content://com.github.leaf.hyperportal.files/incoming/xxx; use startActivityAsCaller() instead
```

`PortalSystemModule.grantShareUris()` 跑在 system_server 里，因此无效。但本 provider 声明为
`exported="true"` 且没有 `readPermission`，目标 App 可以直接 `openFileDescriptor`，
所以这条路径**不依赖**该授权。

### 6.5.1 附带结论：MediaStore 隐藏目录（实测）

| 路径 | MediaStore 归类 | 相册可见 | 可用性 |
| :--- | :--- | :--- | :--- |
| `Download/.hyperportal` | `downloads`，`media_type=0` | 否 | 可插入，但目标 App 读不到 |
| `Pictures/.hyperportal` | — | — | 插入被静默拒绝 |
| `DCIM/.hyperportal` | — | — | 插入被静默拒绝 |
| `/sdcard/Android/media/<pkg>/` | `images` | **是** | 违反"不进相册"约束，不可用 |

即使执行 `content call --uri content://media --method scan_volume --arg external_primary`
之后，`Download/.hyperportal` 仍然不会出现在 `images` 集合中。

### 6.5.2 对照：ColorOS 中转站是怎么把文件交给目标 App 的

拆 `内容传送门_17.4.2.apk`（`com.oplus.contentportal`，targetSdk 37）得到：

- **它没有 FileProvider**（3 个 provider：2× Epona、1× androidx.startup），
  即中转站不对外发布自己的 `content://`。
- 声明了 `MANAGE_EXTERNAL_STORAGE` / `READ_EXTERNAL_STORAGE` / `READ_MEDIA_IMAGES`。
- `com.oplus.contentportal.notice.FileAccessPermissionNotice`：弹窗标题「开启"所有文件访问"权限」，
  正文「"内容传送门"需要使用所有文件访问权限以使用、存储和访问所有文件」，按钮直接跳
  `android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`。
- `com.oplus.contentportal.utils.o0`（`UriPermissionUtils`）的 `grantUriPermissionForUser(pkg, uri, userId)`：
  先 `removeUserInfoFromUri("content://<userId>@…")`，再 `addUserInfo(currentUser)`；
  跨用户时依次尝试 `IActivityManager.grantUriPermissionFromOwner`（反射）→ `ActivityManager` 路径 →
  `grantUriPermissionFromOwner`，最后兜底 `context.grantUriPermission(pkg, uri, FLAG_GRANT_READ_URI_PERMISSION)`。
- OPPO system_server 的回退对 `file://` 有专门处理（`ifNeedDisbaleStrictMode` +
  `safelyStartChooseActivity` + `StrictMode.disableDeathOnFileUriExposure`），
  说明其拖拽数据里允许出现 `file://`。

三方对照：

| 维度 | ColorOS | 我们（修复前） | 我们（修复后） |
| :--- | :--- | :--- | :--- |
| URI 持有方 | 中转站 app 自己 | HyperPortal（provider） | HyperPortal（provider） |
| 拖拽源 uid | 中转站 app（同一个） | `com.android.systemui` | `com.android.systemui` |
| 授权者 | 中转站进程内 `grantUriPermission` | system_server（被系统拒绝） | 不需要（provider 已 exported） |
| 目标取内容方式 | 真实路径 / `file://` + 自身存储权限 | 读 `_data`（失败） | `openFileDescriptor` 拷贝到自身缓存 |

**根因归纳**：ColorOS 的"URI 持有方 = 拖拽源 = 授权者"是同一个 uid，所以它的
`grantUriPermission` 天然合法；我们把面板放进 SystemUI、provider 留在 HyperPortal，
形成"拖拽源 / provider / 启动者"三个 uid，system_server 无权代授，这才是一路踩坑的源头。

### 6.6 微信聊天页：`_data` 的第二个、方向相反的需求

现象：图片拖到微信聊天页发不出去（弹「发送失败」），文字拖进去正常；
而「复制图片 → 微信输入框粘贴」能发。

#### 6.6.1 先回答：ColorOS 没有「复制粘贴兜底」

对 `com.oplus.contentportal`（17.4.2）与 `oplus-framework.jar` 做全量检索：

| 产物 | 引用 `android.content.ClipboardManager` 的方法 | `setPrimaryClip` / `getPrimaryClip` 调用点 |
| :--- | :--- | :--- |
| `内容传送门_17.4.2.apk` | 2 个：`com.oplus.contentportal.aiunit.d.k`（AI 识别结果的复制）、`androidx.preference.Preference$f.onMenuItemClick`（系统库，复制偏好项文字） | 均不在拖拽路径上 |
| `oplus-framework.jar`（含整套 `android.view.viewdrag.*`） | 0 | **0** |

也就是说，ColorOS 的拖拽框架从头到尾**不碰剪贴板**。它把文件交给目标 App 的方式是：

```
IExSystemServiceFileUriHandler.getDragUriFromFile(ParcelFileDescriptor, String, String) → Uri
```

即由中转站服务进程把一个**真实可读的文件**包成拖拽 URI。目标 App 拿到后按普通
MediaStore URI 处理即可，因为那条 URI 的 `_data` 本来就指向真实路径。

**结论：没有「拖不动就自动转成复制、让用户去粘贴」这种机制**——系统也无法替别的
App 触发粘贴。微信能粘不能拖，是微信自己两条链路实现不同，不是 ROM 兜底。

#### 6.6.2 微信聊天页拖拽的真实链路

入口在 `com.tencent.mm.ui.chatting.component.eb.run()`，它给三个 View 装上同一个
`OnDragListener`（`com.tencent.mm.ui.chatting.component.db`）：

```
ListView.getParent()  /  ChatFooter  /  ChatFooter 的 EditText
```

`db.onDrag(View, DragEvent)` 的关键分支：

| 阶段 | 行为 |
| :--- | :--- |
| `ACTION_DRAG_STARTED` | **无条件 `return true`**（所以不是 MIME 被拒） |
| `ACTION_DROP` | 先 `DragAndDropPermissions.requestDragAndDropPermissions()`；`itemCount > 9` → `SelectNoSupportUI` |
| 逐项 | `item.getUri() != null` → 构造 `com.tencent.mm.pluginsdk.ui.tools.m7`（`MicroMsg.UriFileHelper`） |
| 解析失败 | `m7.b == 0` → `Log.e("…DragDropComponent", "get file path failed")`，**什么都不发** |
| `item.getUri() == null` | 走 `getText()` 分支，把文字插进输入框 —— 这就是「文字能拖」 |

`m7.<init>(Context, Uri)` 的判定（反编译原文逻辑）：

```java
type = resolver.getType(uri);                    // 非空才走 content:// 分支
cursor = resolver.query(uri, null, null, null, null);   // ← 注意：projection 为 null
idx = cursor.getColumnIndex("_data");
if (idx == -1) { Log.e("getFilePath : columnIdx is -1, column with columnName = _data does not exist"); }
else           { this.a = cursor.getString(idx); }      // a == VFS 源串（路径或 content://）
if (type != null && this.a != null) { if (type.contains("image")) this.b = 3; }
```

**`_data` 列不存在 → `m7.a == null` → `m7.b == 0` → 丢弃。**

#### 6.6.3 关键发现：`_data` 里必须放 **URI 本身**，不是路径

第一版把 `_data` 填成私有缓存绝对路径（`/data/user/0/…/cache/incoming/x.png`），
结果：**微信查到了，但一个字节都没读**。

```
12:24:48.338 I/PortalFileProvider: query caller=com.tencent.mm(10346) projection=null
                                  served=[_data, _display_name, _size] size=142023
（此后 14 次拖拽，全程没有任何 openFile caller=com.tencent.mm）
```

也就是说 `fb.y0()` 那段"路径失败就用 URI 重试"的兜底**根本没有被执行**。
`db.onDrag` 里真正走的是另一条分支：

```
label_032f → b == 3 → hm.v0(flag, 0, 0, "", m7.a)   // 直接按 m7.a 发送
```

它把 `m7.a` 当成 VFS 源串交给发送任务，没有二次兜底。

但微信的 VFS 是**统一抽象**的：`com.tencent.mm.vfs.c8.a(String)` 会解析
`scheme://authority/path`——

```
"content://com.github.leaf.hyperportal.files/incoming/x.png"
  → scheme="content", authority="com.github.leaf.hyperportal.files", path="/incoming/x.png"
```

然后 `f3` 按 scheme 找后端，`content` 走 `ContentResolver`。`fb.y0` 自己用
`m7.c.toString()` 重试，也正说明 VFS 吃 `content://` 字符串。

**所以 `_data` 应该填 URI 字符串**：`z6.k()` 能拿到真实大小、`z6.q()/z6.n()` 能拿到
文件名和扩展名、发送时 `c8.a()` 解析成 content 后端走 `ContentResolver` —— 整条
"按路径"链路在没有任何全局可读文件的情况下就能跑通。

改完后同一操作的日志：

```
12:31:58.099 I/PortalFileProvider: openFile caller=com.tencent.mm(10346) mode=r isFile=true
12:31:58.115 I/PortalFileProvider: openFile caller=com.tencent.mm(10346) mode=r isFile=true
```

微信开始真正读流，图片正常发出。

#### 6.6.4 修复规则：按 projection 区分两个反向需求

维护说明（2026-12-06）：文件迁移到 SystemUI provider 后，这套规则由
`PortalFileMetadata.forQuery()` 统一实现，临时 `hyperportal_incoming` 和持久化
`hyperportal_transfer_dock` 两个命名空间都必须调用。迁移时漏掉本规则会导致
微信报告 drop 成功却不发送图片，或微博把 SystemUI 私有路径当作上传源。
`PortalFileMetadataTest` 覆盖两套 URI、空 projection 与显式 `_data` 查询。

原生中转站拖出还需要在 `DragState.reportDropWindowLock()` 投递 `ACTION_DROP` 前，
只向实际落点活动窗口授权本次文件 URI 的读取权限。部分接收方在 drop 返回后才异步读取，
不能依赖其正确持有临时拖放授权；只有旧分享回退曾给某张图单独授权时，才会偶然可用。
授权限于 SystemUI 发起、带中转站标记和读取标志的拖放，以及本模块两个文件命名空间；
不在开始拖动或悬停时向所有分享应用预授权。`PortalDropGrantPolicyTest` 覆盖此边界。

| 调用方 | 查询方式 | 需要 | 我们的应答 |
| :--- | :--- | :--- | :--- |
| 微博「发送给好友」 | `query(uri, {"_data"}, …)` | **不能**有 `_data`（有就把 null 当路径） | 显式请求 `_data` → 不返回该列，只给 `_display_name` |
| 微信聊天页 | `query(uri, null, …)` | **必须**有非空 `_data`，且值要能被 VFS 解析 | `projection == null` → 返回 `_data` = **`uri.toString()`** + `_display_name` + `_size` |

`PortalFileProvider.query()` 因此变成：

```java
if (projection == null || projection.length == 0) {
    cols = new String[]{DATA_COLUMN, OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
} else {
    // 过滤掉显式请求的 _data，保留其它列并补 _display_name
}
// 行数据：_data → uri.toString()
```

> 顺带排除的两条错误思路：
> - `/sdcard/Android/media/<pkg>/.nomedia/` 放文件 —— 加了 `.nomedia` 就不进
>   MediaStore，目标 App 反而读不到；不加就进相册。两头堵死。
> - 用 `su <uid>` 去探测"某 App 能不能读某路径" —— **不可靠**。实测连微信读自己的
>   `/sdcard/Android/data/com.tencent.mm` 都报 Permission denied，因为 SELinux 上下文
>   仍是 `u:r:ksu:s0` 而不是 `untrusted_app`。判断可读性只能看目标 App 的真实行为日志。

实测（`adb shell content query`）：

```
# 无 projection
Row: 0 _data=content://com.github.leaf.hyperportal.files/incoming/transfer_….png,
       _display_name=transfer_….png, _size=142023
# --projection _data
Row: 0 _display_name=transfer_….png
```

这条规则同时适用于 QQ、钉钉等共用腾讯 `UriFileHelper` 系解析器的目标。

### 6.7 拖拽「取消」的语义：ColorOS 没有额外手势

结论：**ColorOS 内容传送门不存在「拖出来不动就取消」或「拖回起点取消」的逻辑。**
取消只有一条路径，就是 AOSP 原生的「投不中 → 阴影飞回」。

证据（`内容传送门_17.4.2.apk`）：

`com.oplus.contentportal.drag.DragEventReceiver` 是传送门唯一的拖拽状态机，
`DragEventReceiver$DragState` 枚举只有 6 个值：

```
IDLE / START / ENTER / EXIT / DROP / END      // 没有 CANCEL
```

`DragEventReceiver.g(View, DragEvent)` 的事件映射：

| DragEvent action | 行为 |
| :--- | :--- |
| `ACTION_DRAG_STARTED` (1) | → `START`；若落点已在面板范围内，额外补发一个 `ENTER` |
| `ACTION_DRAG_LOCATION` (2) | → `ENTER` |
| `ACTION_DROP` (3) | → `DROP` |
| `ACTION_DRAG_ENDED` (4) | → `END` |
| `ACTION_DRAG_ENTERED` (5) | `return true`，无动作 |
| `ACTION_DRAG_EXITED` (6) | `return true`，**无动作** |

`DragEventReceiver.l(DragState, float x, float y, callback)` 只做「状态变了 → 显示/隐藏面板」，
没有任何位移距离判定，也不记录起点坐标，因此不可能实现「拖回起点」这类手势。

两个容易误判的线索：

- **`ACTION_DRAG_CANCEL`** 只是 `l0/d.g(int)` 里给 `AccessibilityNodeInfo.AccessibilityAction`
  起名字的查表项（与 `ACTION_DRAG_START` / `ACTION_DRAG_DROP` 并列），不是真实的拖拽事件。
- **`cancelDragAndDrop()`** 全 APK 只有一处调用，位于 `k0/a0$o` —— 一个 ViewCompat 风格的
  反射兼容壳（`a`=cancelDragAndDrop、`d`=setPointerIcon、`e`=startDragAndDrop、
  `f`=updateDragShadow），与传送门流程无关。

所以「取消 = 没投中」：

```
目标窗口不消费 ACTION_DROP
  → DragDropController.reportDropResult(consumed=false)
  → WMS DragState.createCancelAnimationLocked
  → 阴影飞回起点
```

本项目已按此实现（`Bridge` 与 `PortalService` 的 `ACTION_DROP` 命中不到目标时一律 `return false`）。
**若要「拖回原点取消」需要自行新增，属于超出 ColorOS 行为的功能，不是对齐项。**

## 7. 一句话总结

OPPO 并不是“检测到 App 没适配拖拽”后去查一个适配表，而是：

> **目标窗口没有消费 `ACTION_DROP` → system_server 拿到该窗口的包名 → 构造通用 `ACTION_SEND` 并 `setPackage` 给这个包 → 交给目标 App 自己的分享入口。**

QQ 的“发送给好友 / 发送到电脑”不是 OPPO 写的，而是 QQ 的 `ACTION_SEND` 入口本来就长这样。

---

## 附录：关键类 / 方法 / 字符串索引

### OPPO system_server（`oplus-services.jar`）

| 名称 | 作用 |
| :--- | :--- |
| `com.android.server.wm.OplusGlobalDragAndDropCallback` | 全局拖拽分享回调 |
| `preReportDropResult(IWindow, boolean)` | 回退入口；在 WMS 锁之前 |
| `createSendIntent(WindowState, boolean)` | 判断目标窗口是否允许回退 |
| `createTempSendIntent(WindowState)` | 调用 `createSendIntentInner` |
| `createSendIntentInner(ClipData, Context)` | ClipData → ACTION_SEND |
| `analyzeClipDataItemMimeType(ClipData, int, Context)` | 单项 MIME/Extra 解析 |
| `startChooseActivity(Intent, ActivityOptions)` | `createChooser` + ATM 内部启动 |
| `ifNeedDisbaleStrictMode(Intent)` | `file://` 时临时关闭 StrictMode |
| `com.android.server.wm.OplusGlobalDragAndDropRUSConfigManager` | 总开关 / 白名单 / 黑名单 |
| `SUPPORT_ALL_DROP_TO_SHARE` | 默认全量回退开关 |
| `mUnSupportDropToShareList` | 默认只含 `com.oplus.padconnect` |
| `persist.sys.all_drop_to_share_enable` | 控制 `SUPPORT_ALL_DROP_TO_SHARE` 的系统属性 |
| `com.android.server.wm.OplusWindowManagerServiceEx.systemReady` | 构造并注册 callback |

### 内容传送门 APK（`com.oplus.contentportal`）

| 名称 | 作用 |
| :--- | :--- |
| `ContentPortalService.onBind` | 接收 `clip_data` / `drag_pkg_detail` / `surface_control` |
| `com.oplus.contentportal.drag.e`（`DragInfoModel`） | 缓存拖拽数据 |
| `d6.x0`（`SettlementView`） | 底部面板 / 目标列表 / 点击分发 |
| `d6.x0.Q0(int)` | 按 `jumpType` 分发目标点击 |
| `com.oplus.contentportal.utils.v`（`JumpUtils`） | `c()` 判类型，`a()` 构造 Intent，`i()` 系统分享 |
| `com.oplus.contentportal.utils.b0`（`ShareUtils`） | `shareToTransferDock`，存入侧边栏中转站 |
| `com.oplus.contentportal.data.ServiceInfo` | `pkgName` / `className` / `deepLink` / `action` / `extraMap` |
| `drag_pkg_detail` | 来源 App 信息，不是落点窗口包名 |

### 对照（HyperOS）

| 名称 | 作用 |
| :--- | :--- |
| `com.android.server.wm.DragDropController.reportDropResult` | 目标上报 drop 结果 |
| `com.android.server.wm.DragState.mData` | 当前拖拽 ClipData |
| `com.android.server.wm.DragState.mDropWindow` | 落点 WindowState |
| `com.android.server.wm.DragState.mDragWindow` | 起始 WindowState |
| `com.android.server.wm.DragState.mDragResult` | 拖拽结果 |
| `com.android.server.wm.DragDropController.notifyUnhandledDrop` | AOSP 未处理 drop 回调 |

### 本项目实现（ohmyAES）

| 名称 | 作用 |
| :--- | :--- |
| `PortalSystemModule.onReportDropResult` | hook `ddc-reportDropResult`，入口 |
| `PortalSystemModule.tryDropToShareFallback` | 判定并触发回退 |
| `PortalSystemModule.buildDropShareIntent` | ClipData → ACTION_SEND（对应 OPPO `createSendIntentInner`） |
| `PortalSystemModule.pickDropShareMime` | 单项 MIME 解析（跳过自定义 MIME） |
| `PortalSystemModule.findWindow` | IWindow → WindowState |
| `DROP_SHARE_DENY_PACKAGES` | 目标包黑名单 |
| `DROP_SHARE_PROP` | `persist.sys.hyperportal.drop_to_share_enable` 开关 |
