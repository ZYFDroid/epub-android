## EPUBium-Android 项目概览

### 分支说明（2026-12）

- 当前维护 **`master`** 分支（对应 `origin/master`）。新功能、UI 重构和数据库变更都在 `master` 上做。
- 当前版本 `versionName = "1.10.0.0"`。截至 2026-12 用户说明**当前版本尚未正式发布**，数据库字段约定还可以调整；但一旦保留已有用户数据，就必须通过数据库版本升级做迁移，不能静默改变旧数据的含义。
- 最近一次大改动：`6f998ba 重构主界面并改用 SAF 虚拟路径`。

### 环境说明

**1. 平台与工程**

- Android 原生 Java 应用，包名 `com.zyfdroid.epub`，入口为 `Program` → `SplashActivity`。
- 用户使用 **Android Studio** 构建和真机运行；agent **不要运行 Gradle / `gradlew` / `gradlew.bat`**。需要构建确认时，让用户在 Android Studio 里操作。
- 构建配置：
  - `compileSdkVersion 37`
  - `targetSdkVersion 35`（**这是有意设定，不要退回旧值**）
  - `minSdkVersion 23`
  - Java 源码/字节码兼容级别 1.8
  - AGP `9.2.1`，Gradle wrapper `9.4.1`
  - debug 包有 `applicationIdSuffix ".debug"`，应用名覆盖为 `EPUBDebug`
- 本机 Android SDK 位于 `Q:\VMs\Android\Sdk`；`local.properties` 是机器相关文件，不提交。
- 项目硬约束：**使用 AndroidX Views + Material 3，不使用 Compose**。
- 书籍存储通过 SAF（Storage Access Framework）选择单个书库根目录；数据库只存虚拟路径，SAF URI 运行时转换，详见下文。
- 仓库目前没有自动化测试源码。验证以静态编译检查 + 用户在 Android Studio/真机上的验证为主。

**2. 参考文档**

- [ideas_and_exps/FUTURE_PLAN.md](ideas_and_exps/FUTURE_PLAN.md)：阅读页重构计划。原生壳的 Material 3 上下栏已完成；正文呈现继续使用 WebView/epub.js，不做 Native 或 Coolreader 移植。
- 关于页文本：`app/src/main/assets/about.html`、`about_zh.html`。
- README 只有一句项目定位，不能当作开发文档使用。

#### 开发与验证命令

用户构建/测试：

```text
Android Studio → Clean Project → Rebuild Project → Run on device
```

资源或 Manifest 改动、删除旧布局或引入了新 ID 时，建议让用户先 Clean → Rebuild，否则旧构建产物中的 R.jar 可能没有新资源。

agent 的静态检查（只做检查，不运行 Gradle）：

- 资源：使用本机 `Q:\VMs\Android\Sdk\build-tools\37.0.0\aapt2.exe` 对 `app\src\main\res` 执行 `compile`。
- Java：使用最新的 `app\build\intermediates\compile_and_runtime_r_class_jar\debug\processDebugResources\R.jar`、Android Studio 的 `app\build\intermediates\javac\debug\compileDebugJavaWithJavac\classes`、`android.jar` 和 `.gradle\caches` 内依赖做 `javac -source 8 -target 8` 检查。
- 如果 `R.jar` 比资源改动旧，检查结果不可信；不要自己运行 Gradle 去刷新，让用户先在 Android Studio 构建。
- 静态检查通过不等于真机通过。若需要用户确认，明确列出要验证的界面和操作。

日志：

```text
adb logcat -s EPUBiumSync          # “同步已读完”的耗时与差异结果
adb logcat -s DBUtils              # 数据库升级/路径迁移结果
```

### 项目内容

EPUBium Android 是一个本地 EPUB 阅读器和局域网阅读服务器，主界面和阅读页都支持普通模式与墨水屏模式。

- **主界面**：`BookshelfActivity` 作为宿主，底部导航四个页面：
  - 首页 `HomeFragment`
  - 书库 `LibraryFragment`
  - 阅读服务器 `ServerFragment`
  - 设置 `SettingsFragment`
- **首页**：搜索框及搜索结果、已置顶横向分页（每页 3 本、圆点指示器）、最近阅读和最近读完各 3 本（标题右侧有“更多”跳转到书库对应筛选）、继续阅读 FAB。首页工具栏标题显示应用名 `app_name`，不是“首页”。
- **书库**：从左侧抽屉切换全部/已置顶/已读完/文件夹筛选；顶部有重新扫描；墨水屏模式按视口刚好显示三行。列表在后台线程加载，进入时显示进度圈，滚动到底时按页加载（每页 30 本），不要改回在主线程一次查询全部书籍。
- **书库抽屉**：主界面不再用 `DrawerLayout`，而是 `SwipeGestureFrameLayout` 控制 `drawerRoot` 平移；左向右滑打开，右向左滑收回，普通模式跟手，墨水屏模式拖动期间不重绘抽屉，松手后直接切换状态，且右侧有一条 1dp 黑边。布局中只保留一个抽屉头，不要重新引入第二个 `VIEW_HEADER`。
- **阅读页**：原生壳 + WebView + 内置 epub.js；正文呈现固定为 WebView，不做 Native/Coolreader 移植，APP 与局域网阅读服务器共用同一套 epub.js 交互。原生壳使用 Material 3：上滑（`SwipeGestureFrameLayout` 竖向模式）拉出顶部信息栏（返回、书名、章节/页码、临时书签）和底部 tab 栏（章节、存档、排版设置、更多选项），点击 tab 在其上方展开面板；只有章节和存档面板撑满约屏幕高度 66%（受顶部栏与 tab 栏之间可用空间限制），排版设置和更多选项按内容高度展开，最高不超过同一可用空间；存档面板为两列紧凑卡片（左右外边距 16dp、列间距 16dp），面板顶部为圆角并留出顶部内边距。上下栏覆盖在正文上，不改变 WebView 尺寸；遮罩保持透明，仅用于拦截触摸和点击关闭。排版设置 tab 包含字号与顶边距、底边距、左右边距三个步进器：范围 0–64dp、1dp 步进，默认 9/28/0dp（顶边距未设置时沿用旧行为：普通阅读 9dp，全屏/墨水屏 0dp）；底边距表示距屏幕底部的最小距离，系统导航栏已经超过该距离时不再额外加内边距。普通模式跟手，墨水屏松手后直接切换、无动画；墨水屏下顶栏底部、底栏顶部与展开面板带 1dp 内侧黑边，底栏的 TabLayout 背景保持透明，避免盖住底栏顶部描边。保留 3×3 点击区、左右滑动、音量键/手柄翻页、双击正文中央切换菜单、自动存档和快速存档。详细拆分计划见 `FUTURE_PLAN.md`。
- **阅读服务器**：内置 NanoHTTPD 网页书架/阅读接口、mDNS 广播和前台服务 `ServerService`。
- **设置**：应用主题（跟随系统/浅色/深色）、字体、全屏、状态栏、外部阅读器、清缓存、同步已读完、关于等。同步已读完只比较数据库和 `已读完的书.txt`，不逐本访问书籍文件。
- **关于页**：原生 Material 3 页面；开源许可仍通过 WebView 加载 `about.html`/`about_zh.html`。
- **旧入口兼容**：`SettingActivity`、`ServerActivity` 保留为跳转到主界面对应 tab 的轻量入口，真正页面已改为主界面的 Fragment。
- **墨水屏**：`Theme.EPUBium.Eink` 纯黑白主题，关闭动态色、阴影、水波纹、列表动画和窗口动画；切换开关通过 `recreateKeepingTab()` 保持当前 tab。
- **Android 15 边界**：当前采用 `windowOptOutEdgeToEdgeEnforcement` + 根布局 `fitsSystemWindows`，不是全量 insets 重构。目标仍是 targetSdk 35；未来升级到 targetSdk 36 前必须重新评估这套策略。

### 代码结构

```text
app/src/main/AndroidManifest.xml
app/src/main/java/com/zyfdroid/epub/
  Program.java                 # Application：DBUtils.init、EPUB 缓存/目录初始化
  SplashActivity.java          # 首次选择书库、权限、隐私提示；launcher
  BookshelfActivity.java       # 四 tab 主界面宿主、工具栏、抽屉、通知权限
  HomeFragment.java            # 首页
  LibraryFragment.java         # 书库网格/筛选/墨水屏三行
  SettingsFragment.java        # 设置、同步已读完、耗时日志
  AboutActivity.java           # 关于页和许可对话框
  ReadingActivity.java         # 阅读器原生壳 + WebView
  SettingActivity.java         # 旧入口跳转壳
  server/
    ServerFragment.java        # 服务器 tab
    ServerActivity.java        # 旧入口跳转壳
    ServerService.java         # 前台服务（connectedDevice）
    EPUBiumServer.java         # NanoHTTPD + 网页 API
    MdnsAdvertiser.java / WebAuth.java / ServerPrefs.java / NotificationUtils.java
  adapters/
    BookGridAdapter.java
    BookListAdapter.java
    PinnedPagerAdapter.java
  utils/
    BookStorage.java           # SAF 访问与虚拟路径 ↔ document URI 映射
    BookScanner.java           # 目录遍历、书籍入库、清理
    DBUtils.java               # SQLite 库（当前 SQL_VERSION = 2）
    EpubUtils.java             # EPUB 解包/缓存、书籍打开入口
    BookTempFile.java          # SAF → 私有临时文件
    BookCover.java / BookCoverLoader.java
    SpUtils.java / TextUtils.java / AppUtils.java ...
  views/
    EinkRecyclerView.java      # 墨水屏整页翻页/列表模式
    SwipeGestureFrameLayout.java
    DotIndicatorView.java
  com/zy/myapplication/epub/   # 早期 EPUB 头部/metadata 解析代码
app/src/main/assets/
  epubjs/                      # 阅读器 WebView 资源
  web/                         # 局域网网页书架
  about.html / about_zh.html
app/src/main/res/
  layout/                      # activity_bookshelf / fragment_* / item_* 等
  values/values-zh/strings.xml # 两份字符串必须同步
  values/styles.xml            # Theme.EPUBium / Theme.EPUBium.Eink 等
ideas_and_exps/FUTURE_PLAN.md  # 阅读页重构计划（原生壳已重构）
```

### SAF 路径与数据库（重要）

当前约定已经明确为“**数据库只存映射后的虚拟路径；SAF document URI 只在运行时生成**”。

- 虚拟根：`/mnt/books`
  - 根目录数据库行：`uuid = "0"`，`path = "/mnt/books"`
  - 文件夹：`/mnt/books/作者`
  - 书籍：`/mnt/books/作者/书名.epub`
- 真正的 SAF tree URI 保存在 `SpUtils.getLibraryTreeUri()`，不进入 `library.path`。
- `library` 表字段：`id, uuid, type, parent_uuid, display_name, path, lastopen`
  - `type = 0` 未读完，`1` 文件夹，`2` 已读完
  - `display_name` 是书籍元数据标题，**不是文件名**
  - 文件比较/“已读完的书.txt”匹配使用的是 `BookStorage.virtualFileName(path)`
- 关键映射都集中在 [BookStorage.java](app/src/main/java/com/zyfdroid/epub/utils/BookStorage.java)：
  - `toDocumentUri(ctx, "/mnt/books/...")`：根 document URI + `%2F` + `Uri.encode(relativePath)`
  - `toVirtualPath(ctx, documentUri)`：反向转换，供迁移/扫描等使用
  - `joinVirtualPath(parent, child)`、`virtualFileName(virtualPath)`
- **不要把 `content://` URI 再写回 `library.path`**，也不要把根目录的 tree URI 直接传给 `DocumentsContract.getDocumentId()`；根目录必须先用 `BookStorage.getRootDocumentUri()` 得到 document URI。
- 该映射与 `backup-ftp-server` 的 `mnt2saf` 以及 NightPlayer 的 `/mnt` 路径方案一致。它依赖当前 external-storage provider 的 document id 包含相对路径；如果未来要支持 document id 不透明的 provider，先设计兼容映射，不要把 SAF URI 当作临时兜底写回数据库。
- `BookStorage.listChildrenOrNull()` 每个目录一次批量查询，扫描/遍历不要改回“逐本 DocumentFile/逐本 ContentResolver 查询”。这也是之前“同步已读完”1500 本书耗时 9 秒的根因之一。
- 数据库版本当前为 **2**：升级时 `DBUtils.migrateLibraryPaths()` 会把旧 `content://` 路径转换成 `/mnt/books` 虚拟路径，并保留原 UUID（避免书签、封面缓存、置顶关系丢失）。下次再改 `path` 约定必须继续 bump 版本并迁移。
- 书籍打开/分享/外部阅读器/服务器提取统一通过 `BookStorage.toDocumentUri()` 转换；扫描、设置、同步等业务逻辑只使用虚拟路径。

### 使用技术（架构总览）

- **初始化**：`Program.onCreate()` 初始化 `DBUtils`（`bookdata0`）、EPUB 解析缓存和封面/解包目录；`SplashActivity` 负责选书库和持久化 SAF 权限。
- **主界面**：`BookshelfActivity` 用 `Fragment` 的 hide/show 保留四个 tab 实例；`currentFragment`、`selectedTab`、`suppressBottomNavSelection` 共同维护状态。`selectTab()` 会刷新目标 Fragment，并更新工具栏/抽屉状态。
- **工具栏**：`MaterialToolbar` 作为 ActionBar；`updateToolbarForTab()` 统一设置标题：
  - 首页：`app_name`
  - 书库：`nav_library` + 当前筛选作为副标题
  - 服务器/设置：对应页面标题
- **主题**：设置页的“主题”现在是整个应用的主题（跟随系统/浅色/深色），由 `SpUtils.applyAppTheme()` 通过 `AppCompatDelegate.setDefaultNightMode()` 在 `Program.onCreate()` 和设置变更时统一应用；普通模式 `Theme.EPUBium`（Material 3 DayNight，支持 Android 12+ 动态色），e-ink 模式 `Theme.EPUBium.Eink`（Light，纯黑白，关闭 elevation/ripple/动画）会忽略已保存的深色设置并始终使用亮色。这两个主题都在 `styles.xml` 里。
- **阅读内容主题**：阅读 WebView 不使用 WebView 的算法深色化（显式关闭），而是由 `SpUtils.isDarkTheme()` 判断当前有效主题后作为参数传给 epub.js 的 `loadBookAtUrl(..., dark)`，在 iframe 内容里注入深色文字与透明背景；WebView 自身保持透明，透出根布局的主题 surface 颜色。e-ink 模式下 `isDarkTheme()` 恒为 false。
- **墨水屏判定**：`SpUtils.getEinkMode()` 在 `BookshelfActivity.onCreate()` 设主题；新增会 recreate 的设置项必须使用 `recreateKeepingTab()`，避免掉回首页。切换 e-ink 时若解析后的明暗状态没变，AppCompat 不会自动重建，设置页需要手动 `recreateKeepingTab()`。
- **书库抽屉**：`SwipeGestureFrameLayout` 负责手势和遮罩，`drawerRoot` 和遮罩都在它内部（`drawerRoot` 是最后一个子 View，保证它在遮罩之上），靠 translationX 滑入；这样在抽屉列表上的横向滑动也能被手势层拦截。普通模式和 e-ink 模式的跟手逻辑由 `setDragFollowsFinger()` 分开。
- **阅读页上下栏**：`SwipeGestureFrameLayout` 的竖向模式用 `attachVerticalBars()` 同时平移顶部信息栏和底部 tab 栏，遮罩在它们下方；面板、列表和排版设置的滚动区域通过 `setNoInterceptView()` 避免下拉关闭菜单抢占滚动，滚动区域已在顶部时下拉仍会关闭菜单。关闭菜单后重建 `TabLayout` 的四个 tab，清空上次选中态。上下栏只覆盖在 WebView 上，不改变 WebView 尺寸。
- **阅读**：`ReadingActivity` 通过 `EpubUtils.extractBookSync()` 将 EPUB 解包到私有缓存，再用 WebView 加载 `assets/epubjs`；原生和 JS 通过 `reportmode.js` 注入的 console 桥接通信。不要在没有计划的情况下重写 WebView 内容层。
- **服务器**：`ServerService` 以前台服务运行 NanoHTTPD；前台类型为 `connectedDevice`（不是有 6 小时限制的 `dataSync`）。`POST_NOTIFICATIONS` 权限在进入服务器 tab 时请求；`connectedDevice` 的前置权限由已有的 `CHANGE_WIFI_MULTICAST_STATE` 满足。
- **Android 15**：已给相关主题加 `android:windowOptOutEdgeToEdgeEnforcement`，主界面/阅读页等根布局使用 `fitsSystemWindows`。这不是完整 inset 适配，后续要单独处理。

### 关键技术要点与踩坑（务必遵守）

- **不要用 Compose**。新 UI 只用 AndroidX Views、Material 3、RecyclerView、Fragment 等现有技术栈。
- **不要运行 Gradle**。用户固定使用 Android Studio 构建；需要刷新 R.jar 时先让用户构建，再做 `javac` 检查。
- **数据库只存 `/mnt/books` 虚拟路径**。路径转换只做在 `BookStorage`，不要在 Activity/Fragment 里自己拼 `content://...document/...`。
- **根 tree URI 不能直接 `getDocumentId()`**。根目录和子项分别使用 document URI；`BookStorage.getRootDocumentUri()` 是唯一入口。
- **UUID 尽量保持稳定**。迁移路径时不要重算 UUID；新扫描书籍的 UUID 仍由 SAF URI 生成（`BookEntry.createBook(..., uuidSource)`），这样全量重扫不会丢书签/封面关系。
- **ZIP 条目路径**：Android 14+ 的平台校验会拒绝所有含 `..` 的 zip 条目，即使它解析后仍在压缩包根目录内（例如部分 EPUB 的 `OEBPS/../`、`OEBPS/../image.png`）。`Program.onCreate` 通过 `ZipPathGuard` 安装自己的校验，允许解析后不越界的相对路径、拒绝绝对路径和越界路径；解压/读取 EPUB 时目标路径必须用 `ZipPathGuard.normalizeEntryName()` 规范化，不能直接拼接 `entry.getName()`。`EXTRACT_CACHE_VERSION` 已因此升到 3。
- **e-ink 交互**：无淡入淡出、无阴影、无水波纹、无列表动画；书库侧滑抽屉松手后直接弹出、右侧 1dp 黑边；书库每屏正好三行；翻页方向是上/左滑下一页、下/右滑上一页。
- **首页置顶卡片**：封面 150dp + `centerCrop`，标题区 48dp，卡片四周留 6dp；每页 3 本。改布局前先确认这些尺寸，否则会出现卡片高度不一致或贴边。
- **字符串资源双语**：任何新增/修改字符串都要同时更新 `values/strings.xml` 和 `values-zh/strings.xml`。不要在代码里硬编码用户可见文案。
- **不要删除/回收用户改动**：`app/build.gradle` 的 `targetSdkVersion 35` 和 `.idea/assetWizardSettings.xml` 等是用户有意保留或生成的配置；没有明确理由不要回退。
- **不要批量翻译/格式化已有代码**。无关重构、换行重排会淹没真实 diff，也容易触发资源/注释问题。
- **编辑源码用文件编辑工具**，不要用 PowerShell `Get-Content | -replace | Set-Content` 之类的文本往返；包含中文的文件存在编码被破坏的风险。
- **阅读页呈现固定为 WebView**。`FUTURE_PLAN.md` 已明确不做 Native/Coolreader 移植；不要重写 WebView/epub.js 内容层，原生壳菜单改动前先读当前实现。
- **服务日志/耗时**：同步已读完的耗时日志 tag 是 `EPUBiumSync`；迁移日志 tag 是 `DBUtils`。如果用户反馈性能问题，给用户精确的 logcat 过滤方式，并让用户收集 `scan:` 和 `apply:` 行。
- **“已完成”的验证边界**：静态编译、aapt2、XML 解析通过只代表未发现静态错误，不代表真机行为；在真机确认前不要写“已验证”。

## 用户背景介绍

### 用户背景

- 用户有多年 Java/C# 等高级语言经验，擅长设计美观易用的界面，也会自己修改代码；本项目主要与 AI 协作实现，用户负责需求、审阅、真机验证和 logcat 反馈。
- 用户使用 Android Studio 构建，不希望 agent 自行运行 Gradle；会让 agent 添加日志、收集 logcat，再根据日志继续定位问题。
- 用户明确选择 **AndroidX Views + Material 3**，不接受改用 Compose。
- 用户同时维护普通模式和墨水屏模式；界面要在两种模式下都能用、可读，墨水屏模式尤其在意翻页方向、三行布局、无动画和无阴影。
- 项目是个人开源项目，当前版本尚未发布，愿意为了正确性调整数据库约定，但要求对已有数据负责。

### 用户对代码的要求

- 遵循现有结构：主界面用 Fragment 四 tab、页面切换走 `BookshelfActivity`、统一工具栏状态；不要重新引入旧布局或重复页面。
- 数据库路径必须使用 `/mnt/books` 虚拟路径，SAF 只在运行时转换；改数据库约定必须升版本并迁移。
- 扫描/SAF 访问要批量查询，避免逐本 ContentResolver；性能问题先看日志定位。
- 重要交互（e-ink、抽屉、置顶卡片、阅读页）按现有约定改，不要顺手改变用户已经确认的行为。
- 交互文案和回复使用中文；提交信息使用中文；代码注释尽量简洁，关键常量/魔法数字要解释。
- 一次需求内的改动尽量合并为一个清晰的提交；**只有用户明确要求提交时才提交**，提交时把当前批次变更合并成一个提交。
- 过程设计、重构计划放 `ideas_and_exps/`；大型变更同步更新相关文档。

### 回复/行动说明

- 推理和最终回复使用中文。
- 动手前先读相关文件，不要凭记忆修改；改动后优先做能做的静态检查，并明确说明“未运行 Gradle/未真机验证”的部分。
- 需要真机验证时，说明用户要执行什么、重点看什么、需要什么 logcat；不要把用户当成只能跑命令的执行者，要给出可核对的预期结果。
- 不要自动提交、不要自动回退用户的 `app/build.gradle`、`.idea/` 或其他未要求修改的配置。
- 如果发现现有路径/数据库约定被破坏，优先修复迁移或转换层，不要在业务代码里到处塞 `content://` 兜底。
