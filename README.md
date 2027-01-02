# 轻响 · 本地音乐播放器

原生 Android 播放器，Kotlin + Jetpack Compose，**零第三方 UI 框架、零 DI 框架、零数据库**。
核心是两件事：**按目录建播放列表** + **同步歌词（全屏 / 换色 / 时间微调）**，
外加收藏、跨目录搜索、可选的「删除本地文件」，以及应用内更新。

---

## 一、功能清单

### 1. 添加目录 → 自动建播放列表

- 通过系统文件选择器（SAF）选择目录，**不需要申请任何存储权限**
- 播放列表名字 = 目录名字；一个目录 = 一个播放列表
- 支持添加多个目录，递归扫描子目录（最深 8 层）
- 递归时在同级目录里自动配对同名 `.lrc`
- 音频格式：mp3 / mp2 / mpa / m4a / m4b / m4p / mp4a / aac / adts / flac / wav / wave / w64 / aif / aifc / aiff / caf / au / ogg / oga / opus / mka / webm / ape / wv / wma / dsf / dff / dts / ac3 / eac3 / mpc / mpp / tak / ofr / shn / tta / amr / 3gp / 3g2 / ra / rm
  - ExoPlayer 原生能解的格式直接播放；APE / WMA / DSD / DTS / AC-3 等原生解码不了的格式，由内置 **FFmpeg（FFmpegKit LGPL）** 转成 FLAC 缓存后播放（首次播放需要几秒转码，之后直接复用缓存）
- 手动「重新扫描」重新遍历目录（不读音频标签，纯列目录，速度取决于文件数）
- **全局搜索**：首页顶栏的放大镜进入，一次搜遍**所有目录**的文件名（忽略大小写）；
  结果按标题排序，并标出每首歌**来自哪个目录**；点歌时队列 = 当前搜索结果
- **不读任何音频标签**：歌曲标题 = 文件名（去扩展名），艺术家/专辑留空，时长由播放器播放时实时提供

### 2. 删除歌曲（文件删不删自己选）

播放列表里每首歌右侧有垃圾桶图标，点开先选**删除方式**：

| 选项 | 结果 |
|---|---|
| **仅移除** | 只从播放列表拿掉，手机里的音频文件**不动**；重新扫描也不会再出现（记在 `removed_songs` 里），误点可在 Snackbar 里「撤销」 |
| **删除文件…** | 连手机里的音频文件一起删。需要再经过**两步确认**：先说明「永久删除、不进回收站、无法恢复」，再点一次「永久删除」才真正执行 |

- 「删除文件」后同步清理：曲库条目、收藏、这首歌的歌词时间微调；
  如果删的正好是**正在播放**的那首，会先暂停并从当前队列里摘掉（否则会播到一个不存在的文件）
- 「仅移除」不影响播放、不清收藏；撤销时直接把歌放回原列表，不需要重新扫描
- 文件在别的 App 里已经删掉的，直接从曲库清掉，不报错
- 删除文件需要目录的**写权限**：新添加的目录默认读写一起授权；
  早期只授权了读的目录，删除时会提示「回首页移除该目录后重新添加」（tree uri 不变，收藏不会丢）

### 3. 收藏

- 播放页顶栏、以及歌曲列表的每一行都有红心，点一下加入 / 移出收藏
- 首页顶部有「收藏」入口（带数量），点进去是收藏列表
- 收藏列表**本身就是一个播放队列**：点任意一首，接着放的就是收藏里的歌
- 收藏只存歌曲 id，所以目录被移除后失效的收藏会**自动从列表里消失**，不会留下死条目
- 排序与目录内一致（按标题）

### 4. 歌词

- 识别同名 `.lrc`（`song.mp3` ↔ `song.lrc`）
- 编码自动识别：UTF-8（含 BOM）/ UTF-16 / **GBK 回退**（中文歌词乱码问题的根因）
- 格式支持：`[mm:ss]` `[mm:ss.x]` `[mm:ss.xx]` `[mm:ss.xxx]` `[mm:ss:xx]`、一行多时间戳、`[ti:] [ar:] [al:] [offset:]`
- **双语歌词合并**：同一时间戳出现两次时，第二行作为翻译显示在原文下方
- 全屏歌词：当前行高亮 + 自动居中滚动，点击任意行跳转播放位置
- 手动拖动时暂停自动滚动 2.5 秒，不跟你抢
- **换颜色**：8 个预设色（墨/黄/粉/青/绿/紫/橙/红），全局生效
- **时间微调**：±0.1 / ±0.5 / ±1.0 秒 + 归零，**按歌曲分别记忆**（不同歌的偏移量不通用）
- 字号可调（14–44sp）
- 歌词是后补的？**进入全屏歌词就会自动重读一次** `.lrc`，不用重扫目录；
  没找到歌词时，页面中间的提示里也有「重新加载歌词」按钮

### 5. 播放

- Media3 ExoPlayer + MediaSessionService：**后台播放 + 系统通知栏控制 + 锁屏控制**（media3 自带，无需手写通知）
  - 注：App 不申请通知权限，Android 13+ 上通知默认不显示，需到系统设置手动打开（见 v1.2 实测）；后台播放本身不受影响
- 播放模式：顺序 / 列表循环 / 单曲循环 / 随机
- **定时退出**：播放页顶栏的计时器图标打开定时面板，预设 15 / 30 / 60 / 90 / 120 分钟，或自定义 1–600 分钟；
  到点默认**停止播放并退出应用**（设置里可改成仅暂停）。启用后顶栏图标变成显示剩余时间的小胶囊，可随时取消
- 上一首：播放超过 3 秒时先回到本曲开头（主流播放器习惯）
- 音频焦点处理、拔耳机自动暂停、本地唤醒锁
- **播放出错自动跳过**：设置 → 播放里的开关（默认开启）。某首歌解码失败 / 文件损坏时，
  会先尝试用 FFmpeg 兜底转码一次；仍失败就自动跳到下一首继续播，并提示跳过了哪首；
  关掉开关则停在当前曲目并显示错误。连续全部曲目都失败时会自动停止，不会无限循环跳过

### 5.5 播放列表加密（密码保护）

- 先设置列表密码（见 5.6），再从首页目录卡片的「更多」菜单里**加密列表**：目录里的音频文件和同名
  `.lrc` 歌词文件会被加密成隐藏的随机名 `.lenc` 自描述密文，原明文文件删除；
  文件管理器 / 其他播放器里看不到、也播不了这些歌
- 新格式 **QYENC002** 完全自描述：头部携带公开的 KDF 参数（salt / 迭代次数 / 密码包裹的 fileKey），
  后面是用 fileKey 派生密钥加密的元数据（原相对路径、文件名、标题、大小）与分块 AES-256-GCM 音频密文；
  同一目录共用一把 fileKey，逐文件用 HMAC-SHA256 派生文件级子密钥，播放时按 64KB 分块流式解密；
  歌曲清单本身也用 AES-256-GCM 加密后落盘，锁定时应用内看不到任何歌名 / 数量 / 收藏；
  密码经 PBKDF2-HMAC-SHA256 派生 KEK 来包裹随机文件密钥，**密码不保存、无法找回**
- 锁定状态下点击目录卡片会要求输入密码，解锁后才显示列表并允许播放；
  播放加密歌曲时在应用私有缓存里边解密边播，锁定 / 启动时自动清空明文缓存
- 支持随时「锁定列表」、重新「解锁」；「解除加密」会还原音频和歌词文件为明文，但列表仍保持锁定，
  可再通过「清除锁定密码」去掉锁定
- 已加密的列表不允许重新扫描或直接移除，避免密文文件失去密钥；需先解除加密
- 说明：文件是真正加密写回的，请务必记住密码；忘记密码将无法恢复这些音频文件

### 5.6 列表锁定与加密相互独立
- **设置密码即锁定**：在目录卡片「更多」菜单或目录页顶栏锁按钮选「设置密码…」，设置后列表立即锁定：
  歌名与歌曲列表加密（AES-256-GCM）保存并在应用内隐藏，重启或手动「锁定列表」后需输入密码解锁。
  这一步不改动任何音频文件，**文件是否加密与列表是否锁定互不影响**；密码不落盘、无法找回；
- **锁定列表**：已设置密码的列表可随时「锁定列表」，无论其下的文件是否加密、是否只有单曲加密；
- **加密列表**：设好密码后直接加密，不再重复输入密码，用列表锁定密码把目录内所有**尚未加密**的文件加密成隐藏 `.lenc`；
  已经单独加密过的歌会直接跳过，复用同一把密钥；
- **逐首加密**：歌曲列表里每首歌右侧的锁形按钮，直接用所属列表的密钥单独加密这一首
  （音频与同名 `.lrc` 替换为隐藏密文），目录不整体锁定，歌名仍可见；已加密的歌在列表里带「已加密」锁标；
- **只有解密 / 解锁 / 设置和清除密码需要输入密码**：单曲解密、解除列表加密、解锁列表、清除密码都要输入列表密码；
  应用重启后首次加密 / 播放会要求输一次列表密码重新解锁密钥，随后本次会话内无需再输；
- 播放加密单曲时按需弹窗输入列表锁定密码，解锁后本次会话内可连续播放；删除单曲直接删密文，无需解密整目录；
- 列表里还有加密歌曲或处于锁定状态时不允许移除目录，需先解锁并解密；重扫会保留密文条目、不会多出文件。

### 5.7 卸载重装后恢复加密目录
- 每个 QYENC002 密文文件都是自包含的：头部带有 salt / 迭代次数 / 被密码包裹的 `fileKey`，
  以及用密钥加密的原相对路径、文件名、标题与大小，**不含明文歌名，没有密码不可读**，不再需要任何恢复标记文件；
- 卸载应用会清掉应用私有数据，但共享存储里的 `.lenc` 自描述密文还在；
- 重装后重新「添加目录」到同一个文件夹，应用检测到目录中的加密文件会弹窗要求输入**当时的密码**，
  输入正确后逐文件解开元数据、重建歌曲列表（含加密歌词配对），可立即播放或解密还原明文；
- 忘记密码仍无法恢复；密文文件若被手动删除会提示有几首缺失；文件头部损坏或被篡改的条目会被跳过并计入缺失。

### 6. 设置与关于

首页右上角齿轮进入。分六块：

- **播放**：启动时恢复上次播放（**只装载、不自动播放**，避免一开 App 就出声）
- **外观**：跟随系统 / 浅色 / 深色。深色是**另一套拟态配色**（不是反色），
  光晕强度单独调过：暗影压重、高光收弱，否则深底上层次会糊掉
- **定时退出**：到点动作（退出应用 / 仅暂停）
- **数据**：重新扫描全部目录 / 清空收藏 / 重置歌词时间微调
  - 扫描期间按钮禁用并显示**实时进度**（目录名 + 已找到数量），不会重复叠加扫描
  - 操作结果用**页面内 Snackbar + 卡片底部「上次操作」**展示，不依赖系统 Toast
  - 清空收藏有二次确认，并告诉你清掉了多少首
- **更新**：检查 / 下载 / 安装（见下一节）
- **关于**：版本号（读 `BuildConfig.VERSION_NAME`）与一句话说明

> **深色皮肤不是把浅色反色**：拟态靠"元素与背景同色、用一亮一暗两圈光晕分层"，
> 纯黑背景上暗影无处可画、层次会糊。v2.0.0 升级为「暖瓷宣纸 `#F3EFEA`」浅色与「暖曜黑胶 `#1A1816`」深色，
> 搭配陶土琥珀强调色、二次衰减光晕与 1px 受光高光边，见 `LightNeuPalette` / `DarkNeuPalette`。
> 状态栏/导航栏图标颜色会跟着皮肤切（`WindowCompat` 的 `isAppearanceLightStatusBars`）。

### 7. 应用内更新

- 设置 → 更新 →「检查更新」：查 GitHub Releases 的最新版本，显示版本号、体积和更新说明
- 有新版可「下载更新」，带百分比进度；下完直接调系统安装器
- **只在点按钮时联网**：没有后台检查、没有启动自检、不上报任何信息；
  请求只发往 `api.github.com`，User-Agent 里带版本号
- 下载后校验包名（`PackageManager.getPackageArchiveInfo`），不是本应用的 APK 直接丢弃
- Android 8+ 首次安装需要允许「安装未知应用」，没开时会引导到系统设置页
- 包存在 `cache/update/`，只留最新一个，旧的自动清理

---

## 二、工程结构

```
music/
├── settings.gradle.kts / build.gradle.kts / gradle.properties
├── gradle/libs.versions.toml          # 版本集中管理
├── gradlew / gradlew.bat / gradle/wrapper/
├── LICENSE                            # Apache-2.0
├── .github/workflows/build-apk.yml    # 打 tag 自动编译 + 挂 GitHub Release
├── fdroid/com.azhan.music.yml         # F-Droid 上架配方（需提交到 fdroiddata）
├── dist/                              # 手动整理 APK 的目录（已 gitignore，构建不会自动生成）
└── app/src/main/
    ├── AndroidManifest.xml
    ├── res/                            # 主题 + 拟态自适应图标（纯矢量，无二进制图）
    │                                   #   圆盘 + 音符，单一左上光源，全部用渐变塑形
    │                                   #   底材 #EFF2F7→#D2D8E3，音符 #5D68A4→#8D96C7
    └── java/com/azhan/music/
        ├── MusicApp.kt                 # 手写依赖容器（唯一的"注入"处）
        ├── MainActivity.kt
        ├── data/
        │   ├── Models.kt               # Song / Playlist / LyricPrefs / AppPrefs
        │   ├── MusicStore.kt           # DataStore + JSON 持久化（5 个 key 分开存）
        │   ├── MusicScanner.kt         # SAF 递归遍历 + 按文件名配对歌词
        │   ├── LibraryRepository.kt    # 曲库状态机（StateFlow）+ 收藏
        │   └── LyricPrefsState.kt      # 歌词偏好（Compose state，写入去抖）
        ├── lyrics/
        │   ├── LrcParser.kt            # LRC 解析 + 双语合并
        │   ├── TextDecoder.kt          # 编码嗅探（UTF-8 → GBK）
        │   └── LyricsRepository.kt     # 歌词定位 + LruCache
        ├── player/
        │   ├── PlaybackService.kt      # MediaSessionService
        │   └── PlaybackController.kt   # MediaController → Compose state + 定时退出
        ├── update/
        │   └── UpdateManager.kt        # 应用内更新（GitHub Releases → 下载 → 交给系统安装器）
        └── ui/
            ├── AppRoot.kt              # 导航（7 个页面，字符串路由）+ 启动恢复上次播放
            ├── theme/Theme.kt          # 暖瓷浅色 / 黑胶深色双套主题（LocalNeu 提供配色）
            ├── theme/Neumorphism.kt    # 暖瓷拟态设计系统（NeuBox / NeuButton / NeuAccentButton / NeuIconButton / NeuAccentIconButton / NeuChip / NeuSwitch / NeuSegmented / NeuSlider）
            ├── common/                 # 时间格式化、歌词记忆、声学视觉组件 AcousticVisuals、迷你播放条、歌曲行 SongRow、搜索框
            ├── home/HomeScreen.kt      # 目录列表 + 收藏 / 搜索 / 设置入口
            ├── favorites/FavoritesScreen.kt  # 收藏列表
            ├── search/SearchScreen.kt        # 全局搜索（跨所有目录）
            ├── settings/SettingsScreen.kt    # 全局配置 + 关于
            ├── playlist/PlaylistScreen.kt
            ├── player/PlayerScreen.kt  # 播放页：文件名 + 整块歌词 + 定时退出面板（无封面占位）
            └── lyrics/LyricsScreen.kt  # 全屏歌词 + 控制面板
```

---

## 二·五、实测验证记录

> 这里的 v1.x / v2.x 是**文档迭代标签**，当前 APK 为 `2.0.0` / `versionCode 16`。

### v2.0.0 · UI 全面重构（暖瓷声学拟态 · 质感与动效升级）

从冷灰单调拟态升级为「**暖瓷宣纸 × 暖曜黑胶 × 陶土琥珀**」声学器物视觉体系，全 7 个页面与底层组件统一焕新：

| 改动 | 说明 |
|---|---|
| 配色与材质 | 浅色改暖瓷宣纸 `#F3EFEA`、深色改暖曜黑胶 `#1A1816`，陶土琥珀 `#D96B43 / #EE8A5B` 作主视觉焦点、朱砂红作收藏红心；凸起面加微斜面渐变 + 1px 方向性受光高光边，光晕改**二次衰减叠加**消除脏边 |
| 标志性声学视觉 | 新增 `AcousticVisuals`：旋转黑胶微盘 `AcousticDisc`（暂停停留在当前角度不跳回）、律动声波柱 `AudioWaveBars`、克制氛围呼吸暖光 `AmbientBreathGlow`、无损/格式/LRC 微徽章 `MicroBadge` |
| 播放页重构 | 顶栏声波+音频格式胶囊；有歌词时呈现「上一句 / 当前句+译文 / 下一句」滚动过渡舞台，无歌词时居中展示大尺寸旋转声学黑胶盘；主播放钮升级为带暖色弥散投影的 `NeuAccentIconButton`，播放/暂停缩放渐变切换 |
| 迷你播放条 | 左侧旋转迷你黑胶盘、副标题优先实时滚动当前歌词（无歌词显示格式与状态）、底边嵌暖琥珀实时进度丝带 |
| 歌曲行与列表 | 彻底去掉满屏「未知艺术家」，改为音频格式徽章（FLAC/WAV 等无损高亮）+ 子目录名 + `LRC` 徽章；当前播放行左侧琥珀指示条 + 律动声波；播放列表与收藏页顶部新增「播放全部 / 随机聆听」快捷操作条 |
| 首页与设置页 | 首页品牌头「轻响 ·」+ 曲库汇总、朱砂暖光「我的收藏」焦点卡、目录卡片增加配词数统计；设置页分区加图标微徽章、开关与分段器改弹性滑动动画 |
| 动效与转场 | 按钮/卡片弹簧按压缩放、收藏红心弹性心跳、滑杆拖动放大光晕、NavHost 页面滑动淡入与播放页自底升起转场、全屏歌词上下边缘柔和渐隐遮罩 |

> 验证状态：当前环境无 Android SDK，未在本机执行 Gradle 编译与真机验证；推送 tag 后由 GitHub Actions 自动编译发布。

### v1.9.0 · 新图标（柔光拟态 / 触感极简）

按「一块被用久的器物」重做 launcher icon，替换掉原来的 Material 硬边字形。

| 改动 | 说明 |
|---|---|
| 形体 | 一块微微隆起的圆盘 + 一枚压入的八分音符；全圆角，没有描边和分割线 |
| 光 | **只有一个左上光源**：左上柔光、右下投影 + 边缘内阴影，全部用渐变画，不加第二处光 |
| 材质 | 哑光冷灰底材，高光峰值只到 0.48 alpha —— 不镜面、不发光、不透明 |
| 色彩 | 近单色冷灰（`#EFF2F7 → #D2D8E3`）+ 低饱和靛蓝音符（`#5D68A4 → #8D96C7`），只作点缀 |
| 音符 | 用**填充形状**而不是描边（描边画旗子会读成逗号），旗尾做锥形收圆，48dp 下仍是完整轮廓 |
| 主题图标 | 新增 `ic_launcher_monochrome`，Android 13+ 主题图标只保留音符轮廓，由系统着色 |

> 验证状态：**仅编译验证**；预览图用同一套坐标的 SVG 在 48 / 72 / 192 和圆形遮罩下比对过，未真机看桌面效果。

### v1.8.1 · 下载进度条的总量未知兜底

- 服务器没给 `Content-Length`、API 也没给 `size` 时，原来会一直显示 `0%` + 「未知大小」
- 现在按 `total > 0` 分两种渲染：已知走确定态进度条，未知走**不确定态**（来回滑动）+ 只报已下载体积
- 只改设置页的渲染分支，下载逻辑未动

> 验证状态：**仅编译验证**。

### v1.8.0 · 应用内更新

设置 → 更新：查 GitHub Releases → 下载 → 交给系统安装器。

| 改动 | 说明 |
|---|---|
| 检查更新 | `UpdateManager` 请求 `api.github.com/repos/xushujin/music/releases/latest`，解析 `tag_name` / `assets`；语义化版本比较，只认主次修订号 |
| 下载 | `HttpURLConnection` 流式写入 `cache/update/`，64 KB 缓冲，进度回调到 `StateFlow`；不引入 OkHttp/Retrofit |
| 安全兜底 | 下载完用 `PackageManager.getPackageArchiveInfo` 校验包名，不是本应用的 APK 直接删掉 |
| 安装 | `FileProvider` 暴露 `cache/update/`，`ACTION_VIEW` + `application/vnd.android.package-archive` 交给系统安装器；没开「安装未知应用」时引导到系统设置 |
| 联网策略 | **只在用户点按钮时请求一次**，没有后台检查、启动自检、埋点；`INTERNET` 权限只为这一个请求而存在 |
| 权限 | 新增 `INTERNET`、`REQUEST_INSTALL_PACKAGES` |
| 文案 | 「关于」里原来的「不联网」改成「音频不上传」，避免和更新功能自相矛盾 |

> 验证状态：**仅编译验证**，未真机走通「下载 → 安装」全流程。

### v1.7.0 · 深色皮肤

设置 → 外观：**跟随系统 / 浅色 / 深色**，点了立即生效并落盘，不用重启。

| 改动 | 说明 |
|---|---|
| 配色系统 | `object Neu` 从写死颜色改成 `@Composable getter` 读 `LocalNeu`；`MusicTheme` 用 `CompositionLocalProvider` 下发。各页面照旧写 `Neu.Background`，**一行 UI 代码没改** |
| 两套调色板 | `LightNeuPalette` / `DarkNeuPalette`。深色底 `#23262D`、暗影接近黑、高光只留一点 |
| 光晕强度 | 深浅各一组 alpha。`drawHalo` 是 **10 层叠加**，深色不能照搬浅色的 0.05（会糊成实心块），最终取 0.08 / 0.05 |
| 主题切换 | `AppPrefs.themeMode`（SYSTEM / LIGHT / DARK），DataStore 持久化，`MainActivity` 实时算 `darkTheme` |
| 系统栏 | `WindowCompat.isAppearanceLightStatusBars / NavigationBars` 跟着皮肤切，否则深色下白底白字 |
| 歌词配色 | `readableColor()` 加 dark 分支：浅色压暗、深色提亮，否则原来的淡色歌词在深底上看不见 |
| Snackbar | 新增 `Neu.SnackbarBackground / Content`，两套皮肤都保持深底浅字 |
| 启动闪屏 | `values-night` 的 `windowBackground` 改深色。注意：**强制深色 + 系统浅色**时仍会闪一帧浅色，窗口背景在 Activity 创建前就定了，读不到偏好 |

> 验证状态：**仅编译验证**，未真机复核配色观感。

### v1.6.0 · 「删不删文件」改成每次删除时自己选

v1.5.1 做成了全局开关（关掉后整列删除入口消失），理解偏了 —— 真正的需求是
**删除时选择要不要连本地文件一起删**。这一版把全局开关撤掉，改成按次选择：

| 改动 | 说明 |
|---|---|
| 删除入口 | 播放列表每行的垃圾桶不再直接弹「永久删除」，先弹**方式选择** |
| 仅移除 | 只从列表拿掉，文件保留；记入 `removed_songs`，重新扫描不会复活；Snackbar 提供「撤销」 |
| 删除文件 | 保留原来的**两步确认**（说明后果 → 再次确认），才真正 `delete()` |
| 撤销 | `restoreSong()` 用内存里的 Song 直接放回原列表，不触发重新扫描 |
| 撤掉全局开关 | 删除 `AppPrefs.allowFileDelete` 与设置页开关（v1.5.1 的做法） |

> 验证状态：**仅编译验证**（`assembleRelease` 通过），未真机复核。

### v1.5.1 · 删除文件做成可选（**已被 v1.6.0 取代**）

删除是破坏性操作，不同人接受度不一样，所以给了个总开关：

| 改动 | 说明 |
|---|---|
| 新增偏好 | `AppPrefs.allowFileDelete`，默认 `true` —— 升级上来行为和 1.5.0 一致，不会突然少个按钮 |
| 设置入口 | 设置 → 数据 顶部新增「允许删除本地文件」开关，切换后有 Snackbar 反馈 |
| 列表联动 | 关掉后播放列表每行的垃圾桶图标整体不渲染，只剩收藏红心 |
| 数据层兜底 | `LibraryRepository.deleteSong()` 开头再查一次这个开关，即使 UI 有漏网入口也不会真删 |

> 验证状态：**仅编译验证**（`assembleRelease` 通过），未真机复核。

### v1.5.0 · 播放列表支持删除本地文件

**新增**：播放列表每行右侧垃圾桶 → **两步确认** → 删除真实的音频文件，并同步清理曲库、收藏、歌词微调。

| 改动 | 说明 |
|---|---|
| 目录授权改为读写 | `HomeScreen` 的 `takePersistableUriPermission` 由「只读」改为「读写」；provider 不给写时退回只读，不影响播放 |
| 删除实现 | `LibraryRepository.deleteSong()`：`DocumentFile.fromSingleUri().delete()`，成功后从播放列表和收藏里摘掉 |
| 权限失败提示 | 早期只授权了读的目录会返回「没有删除权限，请移除目录后重新添加」，而不是静默失败 |
| 文件已不存在 | 不报错，直接清掉曲库里的死条目 |
| 播放中删除 | `PlaybackController.forgetSong()`：先暂停，再从当前队列 `removeMediaItem`，避免播到已删文件 |
| 二次确认 | 第一屏说明后果（永久删除 / 不进回收站），第二屏才给「永久删除」按钮 |
| 反馈 | 结果走页面内 Snackbar（拟态配色），不用 Toast |

> 验证状态：**仅编译验证**（`assembleRelease` 通过），未真机复核删除流程。

### v1.4.1 · 设置页「数据」区按钮没反馈（已修）

**现象**：设置 → 数据里的「重新扫描全部目录 / 清空收藏 / 重置歌词时间微调」点下去毫无反应。

**根因**（两条叠加，都不是"没绑点击事件"）：

1. 反馈全靠 `Toast`。本 App 刻意不申请 `POST_NOTIFICATIONS`（见 v1.2），
   而国内 ROM（MIUI / HyperOS / ColorOS 等）常把 Toast 与通知开关绑定 ——
   通知被关掉时 `Toast.show()` 直接被系统丢弃，于是"点了等于没点"。
2. `rescanAll()` 是**逐个目录顺序扫描**，几千首要几十秒。这段时间界面完全静默，
   按钮既没有禁用也没有进度，用户既看不到反馈、还能反复点击叠加多次扫描。

**修法**：

| 改动 | 说明 |
|---|---|
| 反馈改到页面内 | `Scaffold` 挂 `SnackbarHost`（拟态配色），另在卡片底部保留一行「上次操作：…」，Snackbar 消失后仍能看到结果 |
| 扫描进度 | `MusicScanner.scan` 的回调改为 `(目录, 已找到数)`，设置页实时显示「正在扫描「Music」· 专辑/xxx · 已找到 128 首」 |
| 防重复触发 | 扫描期间按钮 `enabled = false`，文案变「正在扫描…」 |
| 结果更具体 | `rescanAll()` 返回 `RescanSummary(目录数, 歌曲数, 失败目录数)`，失败会单独提示 |
| 破坏性操作加确认 | 「清空收藏」先弹确认框，完成后提示清掉了几首；无收藏时按钮置灰 |
| 空态置灰 | 没有目录 / 没有收藏 / 没有微调时，对应按钮不可点，不再出现"点了没动静" |
| 顺带修 | `addDirectory` / `rescan` 不再把 `CancellationException` 当扫描失败吞掉（离开页面中断扫描时能正常退出） |

> 验证状态：**仅编译验证**（`assembleRelease` 通过），未真机复核。

### v1.3～v1.6 · 历史改动（**仅编译验证，未做真机/模拟器复核**）

以下改动均通过 `./gradlew :app:assembleRelease`（BUILD SUCCESSFUL）+ `apksigner` 签名校验，
但**没有在模拟器上做过视觉复核**，请以实际装机效果为准。

| 变更 | 说明 |
|---|---|
| 歌词/歌曲匹配改为纯文件名 | 标题 = 文件名去扩展名，不再读音频标签；删除 `MetadataReader` 与 `meta_cache` |
| 播放页去掉中间封面方块 | 文件名置顶 + 歌词区 `weight(1f)` 占满中间；点歌词区进全屏 |
| 播放页移除「全屏歌词」按钮 | 歌词区本身可点，按钮是重复入口 |
| 全屏歌词避开顶部按钮栏 | 歌词视口顶部预留 72dp，滚动时不再与返回键/标题重叠 |
| 移除顶栏「刷新」按钮 | 改为进入全屏时强制重读 `.lrc`，改完歌词重新进来即可看到 |
| 移除颜色滑条 | 只保留 8 个预设色块（原滑条在白色预设下位置与实际颜色不符） |
| GitHub Actions 自动编译 | **打 tag 才触发** `assembleRelease`；产物挂到 GitHub Release + 上传为 Artifact |
| 新增定时退出 | 顶栏入口；预设 15/30/60/90/120 分钟 + 自定义；到点停止播放并退出 App |
| 新增收藏列表 | 播放页/歌曲行红心；首页收藏入口；收藏列表可作播放队列；失效收藏自动隐藏 |
| 新增设置页 | 全局配置（恢复上次播放 / 定时退出到点动作 / 数据清理）+ 关于；顶栏齿轮进入 |
| 新增全局搜索 | 首页放大镜进入，跨所有目录按文件名搜索；结果标注来源目录；队列 = 搜索结果 |

> 另：不读音频标签后，**列表页在歌曲播放前不显示时长**（时长由播放器播放时实时提供）。

### v1.2 · 去掉通知权限申请

启动时不再弹 `POST_NOTIFICATIONS` 权限框。Android 13+ 上默认不显示播放通知，
但**后台播放照常工作**（没有该权限时 `startForeground()` 仍会成功，只是通知被系统丢掉，不会崩溃）。

在模拟器上撤销权限（`pm revoke`）后冷启动实测：无对话框，`state=PLAYING`，
position 2792ms → 5802ms 正常推进，FATAL 计数 0。

AndroidManifest 里**保留**了权限声明：想要通知栏播放控制的用户可以在
「系统设置 → 通知 → 轻响」手动打开，通知会立刻恢复。

### v1.1 · 拟态（Neumorphism）风格 + 全屏歌词面板默认收起

**在 Android 17 模拟器上重装验证通过。**（装机包路径与体积见下方「三、构建」，此处不再重复。）

| 变更 | 验证 |
|---|---|
| 全部页面换为拟态风格（凸起卡 + 凹陷槽） | 卡片有清晰外光晕、圆形按钮能看出凸起/凹陷、配色与背景同色系 |
| 凹槽 + 凸起滑块的自制滑杆 | 拖动 / 点击跳转都正常 |
| 全屏歌词进入时**不自动弹出**调整窗 | n5 截图：只有顶栏和歌词；n6 截图：点右上「调整」后才展开 |
| 调整窗唤起后仍可在任何空白处点一下收起 | 由现有的「点空白处切换」行为覆盖 |

**实现要点**（踩过坑的细节）：
- Android 硬件加速画布**不支持** `setShadowLayer` / `BlurMaskFilter`（只对文字生效），
  所以拟态阴影是**多层半透明圆角矩形叠加**出来的（10 层递进，浅色每层 alpha 0.05）。
  这是 GPU 安全的；深色的 alpha 另有一套，见 v1.7.0 的说明。
- 自带 Material 的 Slider 在拟态界面里很违和，所以**自己写了一个 NeuSlider**：凹陷轨道 +
  渐变进度 + 凸起圆形滑块，`detectTapGestures` + `detectHorizontalDragGestures` 双重手势。
- 拟态天然依赖"元素与背景同色、靠阴影分层"，深色背景上阴影容易糊成一片，所以
  **不跟随系统深色模式**，固定浅色。（v1.7.0 起提供独立的深色皮肤，见上）
- 全屏歌词页**也用同一套浅色拟态**（早期版本单独用深色配色，因与播放页观感不一致已改回浅色）。
  歌词文字颜色经 `readableColor()` 保留色相但压暗提饱和，保证在浅底上有足够对比度。

### v1.0 · 完整流程实测

| 验证项 | 结果 |
|---|---|
| 安装 + 启动 | ✅ 无 FATAL，进程存活 |
| 后台播放服务 | ✅ 日志出现 `Background started FGS ... MediaSessionService cmp=com.azhan.music/.player.PlaybackService` |
| 添加目录（SAF） | ✅ 选 `/sdcard/Music` 授权后，自动生成名为 `Music` 的播放列表 |
| 目录扫描 | ✅ 扫到 2 个音频文件（**v1.0 时期会读标签显示时长 00:20；现版本不读标签，列表不再显示时长**） |
| `.lrc` 配对 | ✅ 两首歌列表里都显示「歌词」标记 |
| 播放 | ✅ `playbackState=PLAYING`，position 从 2788ms 正常推进到 5804ms |
| 自动切下一首 | ✅ 第一首播完自动切到第二首 |
| 歌词同步 | ✅ 7 秒时高亮「满天都是小星星」(4.5s)、预告「挂在天上放光明」(8.0s) |
| **GBK 歌词解码** | ✅ GBK 编码的 `.lrc` 正确显示「一群嗜血的蚂蚁」，无乱码 |
| 全屏歌词 | ✅ 沉浸模式生效（系统提示 "Viewing full screen"），当前行高亮居中 |
| 换颜色 | ✅ 点色块后当前行立即变绿，选中态有白边 |
| 时间微调 | ✅ 连点两次 +0.5 → 显示 `+1.0s` |
| 字号调节 | ✅ A+ 后从 22 变 24 |
| **持久化** | ✅ 强杀进程重启后，播放列表与歌词设置都还在（验证 R8 没破坏 kotlinx.serialization） |

---

## 三、构建

### 环境要求

| 项 | 要求 |
|---|---|
| JDK | 17+（CI 用 21；JDK 25 也实测能编译） |
| Android SDK | `platforms;android-37.0`、`build-tools;36.0.0`、`platform-tools` |
| Gradle | 不用单独装，wrapper 自带 9.8.1 |

SDK 路径二选一：环境变量 `ANDROID_HOME`，或项目根 `local.properties` 里的 `sdk.dir`
（`local.properties` 已 gitignore，不会入库）。

### 命令行构建

```bash
export JAVA_HOME=/path/to/jdk            # 改成你的 JDK 目录
export ANDROID_HOME=/path/to/android-sdk

# 体积小、运行快的正式包（推荐装机用）
./gradlew :app:assembleRelease

# 或调试包（含完整符号、体积大，便于看崩溃堆栈）
./gradlew :app:assembleDebug
```

产物（`dist/` **不在构建流程里**，需要的话自己把 APK 拷过去改名）：

| 包 | 路径 | 体积 | dex |
|---|---|---|---|
| release（仓库内有 keystore 时已签名） | `app/build/outputs/apk/release/app-release.apk` | **2.43 MB** | 1 |
| release（没有 keystore 时，**不能直接装**） | `app/build/outputs/apk/release/app-release-unsigned.apk` | 2.43 MB | 1 |
| debug（便于看崩溃堆栈） | `app/build/outputs/apk/debug/app-debug.apk` | 22.7 MB | 16 |

装到手机：CI 产出的签名包最省事（见 GitHub Releases），下载后

```bash
adb install -r LightMusic-v2.0.0.apk
```

也可以直接把 APK 传到手机上点击安装（需要允许"安装未知来源应用"）。

### 签名

本地构建时，如果仓库根放了 `keystore/lightmusic-release.jks`，release 包就用它签名
（**该文件不入库**，需要自己放；没有就产出未签名包，见下面「签名来源分三档」）：

- alias：`lightmusic`
- store / key 密码：`lightmusic`

**个人自用够用；要上架应用商店请换成你自己的 keystore 并妥善保管**（丢了就没法覆盖升级）。

> 密钥**不入库**：`.gitignore` 已忽略 `keystore/`、`*.jks`、`local.properties`、
> `build/`、`app/build/`、`dist/`、`.workbuddy-ai/`、`*.apk`。

### GitHub Actions 自动编译

仓库自带 `.github/workflows/build-apk.yml`：**打 tag 才触发**（也可在 Actions 页手动触发）。
触发后在 `ubuntu-latest` 上装 JDK 21 + Android SDK（`platforms;android-37.0` / `build-tools;36.0.0`），
执行 `./gradlew assembleRelease`。产物有两个去处：

- **GitHub Release**（仅 tag 构建）：自动创建/更新对应 tag 的 Release，
  并把 APK 作为附件挂上去，文件名形如 `LightMusic-v2.0.0.apk`
  （**附件名必须纯 ASCII**：GitHub 会删掉 Release 资源名里的非 ASCII 字符，
  用中文名会被削成 `-LightMusic-v2.0.0.apk` 这种带前导横线的怪名字）。
  已存在同名 Release 时会**覆盖**附件（`gh release upload --clobber`），可安全重跑。
- **Artifact**（tag 与手动触发都有）：名为 `lightmusic-release-apk`，保留 90 天。

```bash
git tag v2.0.0          # 需以 v 开头，如 v1.9.0 / v2.0.0
git push origin v2.0.0  # 推上去即触发编译
```

> 普通 `git push` 到 `main` **不会**触发编译（避免每次提交都跑一次构建）。
> 另注：GitHub 的 `if:` 表达式里不能用 `secrets` 上下文，所以密钥放在 **job 级 `env`**，
> `if` 里判断 `env.KEYSTORE_BASE64`。

**签名密钥是必需的**：CI 与本地必须用**同一把钥匙**，否则产出的 APK 无法覆盖安装
（不同签名的 APK 不能互相覆盖，会报 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`）。

在仓库 `Settings → Secrets and variables → Actions` 添加 `KEYSTORE_BASE64`：

```bash
base64 -i keystore/lightmusic-release.jks | pbcopy   # 直接进剪贴板，粘到 Secret 里
```

别名与密码**不用配**（工作流默认用 `lightmusic`，与本地一致）；想显式配可再加
`KEY_ALIAS` / `KEYSTORE_PASSWORD` / `KEY_PASSWORD`。

**没配 `KEYSTORE_BASE64` 时工作流会直接失败**——不再用临时密钥签一个装不上去的包。
构建日志里会打印产物的签名指纹（`Show APK signer`），遇到签名冲突对比指纹即可定位。

`app/build.gradle.kts` 的签名来源分三档：

1. 环境变量 `KEYSTORE_PATH` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`（CI 注入）
2. 仓库内 `keystore/lightmusic-release.jks`（本地构建走这条）
3. **两者都没有时（如 F-Droid 从干净检出构建）→ 不签名**，产出未签名的 release 包，
   而不是让构建失败（F-Droid 会用它自己的密钥重新签名）

### Android Studio

`File → Open` 选这个目录即可。首次打开时 AS 会自动生成 `local.properties` 指向你的 SDK；
命令行构建则用 `ANDROID_HOME`，或在 `local.properties` 里手写 `sdk.dir`。

### 首次构建耗时

首次约 3–8 分钟（下载依赖），之后增量构建 5–60 秒。

---

## 四、版本矩阵（均为当前稳定版）

| 组件 | 版本 | 说明 |
|---|---|---|
| AGP | 9.4.1 | 需 Gradle ≥ 9.6 |
| Gradle | 9.8.1 | wrapper 已内置 |
| Kotlin | 2.4.21 | **AGP 9 起 Kotlin 支持内建，不再应用 `org.jetbrains.kotlin.android`** |
| Compose BOM | 2026.09.00 | material3 + 图标库 |
| Media3 | 1.11.1 | exoplayer + session |
| DataStore | 1.2.1 | Preferences |
| compileSdk / targetSdk | 37 | 依赖链强制要求（navigation 2.10 / compose 1.12 等 16 个库要求 ≥ 37） |
| minSdk | 26 | Android 8.0+，为了自适应图标与通知渠道 |
| JDK | 21 | AGP 9 最低 17；CI 固定 21，JDK 25 也实测可编译 |

> 注：API 37 平台包在 SDK 里的路径是 `platforms;android-37.0`（新版改用主次版本号命名）。

---

## 五、设计取舍（为什么这么写）

**用 SAF 而不是 MediaStore。** MediaStore 是"全机扫描"模型，没法表达"我只要这几个目录"，而且要 `READ_MEDIA_AUDIO` 权限。SAF 拿到的是持久化**读写**权限（播放只要读，删除文件要写），目录边界清晰，还能在 Android 14+ 的部分存储限制下正常工作。

**冷启动不扫描。** 扫描结果落盘，启动时只读 JSON。3000 首的曲库启动耗时基本等于读一个几百 KB 的文件。代价是曲库不会自动跟随文件系统变化 —— 所以留了「重新扫描」按钮。

**完全不读音频标签。** 早期版本会用 `MediaMetadataRetriever` 读标题/艺术家/专辑/时长，并做 `uri|size|modified` 缓存；现已全部删除（`MetadataReader` 已移除）。原因：① 逐个开 `MediaMetadataRetriever` 是扫描慢的主要来源；② 歌曲信息与文件名不一致时，歌词配对会产生"看着有歌词却配不上"的困惑。现在的规则非常简单：**一切都以文件名和文件夹名为准** —— 标题 = 文件名去扩展名，`.lrc` 与音频文件同名即配对，播放列表名 = 目录名。代价是列表页在播放前看不到时长（时长改由播放器实时提供）。

**位置刷新用 `derivedStateOf` 收口。** 播放位置 80ms 更新一次，如果直接读会让整个界面每秒重组 12 次。这里把"当前歌词行号"包成 derivedState，只有**行号变化**时才触发重组，行内动画用 `animateFloatAsState` 平滑。

**没有 ViewModel。** 曲库是 App 级单例，状态在 `StateFlow` 里；歌词偏好和播放状态是 Compose state。UI 直接读，少一层转发。

**更新是手动的，没有后台检查。** 一旦做自动检查，App 就从「完全不联网」变成「每次启动都发请求」，和其余部分的取舍不一致。现在只有用户点「检查更新」才会请求一次 `api.github.com`，代价是得自己想起来点；换来的是 `INTERNET` 权限只服务于这一个动作。

**没有 Room。** 曲库是"整体读、整体写、量级几千条"的场景，DataStore + JSON 足够，省掉 KSP 编译开销和一套 schema 迁移。

**歌词定位不用整树扫描。** 扫描时把配对好的 `lrcUri` 直接存下来；用户后补歌词时，顺着 `relPath` 逐级 `findFile` 只查一层目录，不重扫整棵树。

---

## 六、已知限制

- 曲库不监听文件系统变化：在 App 外新增/删除文件后需要手动「重新扫描」；
  在 App 内删除文件会立刻从列表消失
- 不支持内嵌歌词（仅 `.lrc` 外挂文件）、不支持逐字歌词（`.krc` / `.qrc`）
- **不读任何音频标签**：没有专辑封面、艺术家、专辑、时长（列表里播放前不显示时长）；
  早期版本读标签会明显拖慢扫描，且标签与文件名不一致时歌词配对容易困惑，故有意省掉
- 没有排序方式切换；搜索只按**文件名**匹配，不搜歌词内容
- 歌词偏移按文件 uri 记忆，歌曲文件被移动/改名后会丢失
- 颜色只有 8 个预设，不能自定义任意色相（原色相滑条因定位不准已移除）
- 通知栏控制在 Android 13+ 默认不可用（不申请通知权限，需到系统设置手动打开，见 v1.2）
- **强制深色 + 系统浅色**时，冷启动会闪一帧浅色背景：`windowBackground` 在 Activity 创建前就定了，
  读不到 DataStore 里的偏好；跟随系统则不会闪
- **删除文件需要目录写权限**：1.4.1 及更早版本添加的目录只有读授权，
  点删除会提示「移除目录后重新添加」。重新添加同一个目录 tree uri 不变，收藏与歌词微调都还在
- 删除是**物理删除**，不走系统回收站；误删无法在 App 内恢复
- 「仅移除」只有 Snackbar 上的**撤销**入口，错过就没有别的恢复方式了
  （记录在 `removed_songs` 里，清应用数据会一起清掉）
- 应用内更新走 GitHub API：`api.github.com` 在部分网络环境下不可达，会提示「连不上 GitHub」，
  这时可以手动到 Releases 页下载
- **APE / WMA / DSD 等格式需要 FFmpeg 转码**：内置 `ffmpeg-kit-min` 只保留 **`arm64-v8a`**
  原生库并压缩打包以控制安装包体积（x86_64 模拟器 / 32 位设备无法安装）；首次播放这类格式需要等待转码，
  转码缓存位于应用私有缓存目录
- **加密列表不支持重新扫描 / 移除**：需先「解除加密」；加密文件是真实替换原文件，
  **忘记密码无法找回**（应用不保存密码，也没有后门）
- FFmpegKit 以 LGPL-3.0 许可引入，与项目自身的 Apache-2.0 许可不同，分发 APK 时请留意 LGPL 合规要求
- **自更新与 F-Droid 政策冲突**：F-Droid 不接受会自行安装更新的应用（绕过它的签名与审核）。
  若要上架 F-Droid，需要在该构建里去掉更新入口——目前没有做渠道区分

## 七、后续可扩展方向

按改动成本从低到高：

1. 搜索结果按目录分组 / 支持只搜某个目录（现在是一把搜全部，只按文件名匹配）
2. 播放队列界面（`controller.getMediaItemAt(i)` 直接可用）
3. 倍速播放（ExoPlayer 原生支持 `setPlaybackSpeed`）
4. 歌词字体/行距自定义、歌词竖排等纯 UI 增强（不涉及读标签，与现有取舍不冲突）

> 以下两项早期曾列入计划，但**与现在「不读音频标签、只认文件名和文件夹名」的取舍相悖**，
> 要做就得重新引入 `MediaMetadataRetriever` 并接受扫描变慢，当前**不建议**：
> - 播放页加专辑封面（`embeddedPicture`，只给当前曲目加载）
> - 内嵌歌词支持（读 `METADATA_KEY_LYRICS` 或解析 ID3 USLT 帧）

---

## 八、关于图标库的说明

`material-icons-extended` 已被 androidx 冻结在 1.7.8（模块已从主干移除，但 Compose BOM 仍 pin 住这个版本，可正常解析）。

它体积很大（3700+ 个图标），但 **release 构建里 R8 会把没用到的全部裁掉**：实测 debug 包 22.7 MB / 16 个 dex，release 包 **2.43 MB / 1 个 dex**。
所以除非你在意 debug 构建速度，否则不必替换它。真想去掉的话，把用到的十几个图标换成自建 `ImageVector` 即可。

---

## 九、许可证

本项目基于 **Apache License 2.0** 发布，全文见仓库根目录 [`LICENSE`](LICENSE)。

这意味着你可以自由使用、修改、分发（包括商用），只需保留版权与许可声明。选择 Apache-2.0
而不是 GPL 系，是因为它与本项目依赖（AndroidX / Media3 / kotlinx.serialization 等）的
许可一致，且不要求衍生作品开源。

### 关于 F-Droid

如果要上架 F-Droid，除了本许可证外还需要满足：

1. **构建在无签名密钥时也能通过**：已处理。`app/build.gradle.kts` 在既没有
   `KEYSTORE_PATH` 环境变量、也没有仓库内 `keystore/lightmusic-release.jks` 时，
   会**产出未签名**的 release 包（而不是构建失败），F-Droid 用它自己的密钥重新签名。
2. **提交构建配方**：配方已写好，见 [`fdroid/com.azhan.music.yml`](fdroid/com.azhan.music.yml)。
   把它复制到 `gitlab.com/fdroid/fdroiddata` 的 `metadata/` 目录（文件名必须是
   `com.azhan.music.yml`），然后提 MR。
3. **每次发版必须递增 `versionCode`**：F-Droid 靠 `versionCode` 判断新旧，重复的版本号不会被识别
   （当前是 `16`）。配方里配了 `UpdateCheckData`，
   会自动从 `app/build.gradle.kts` 读取 `versionCode` / `versionName`。
4. **自更新与 F-Droid 规则冲突**：F-Droid 只允许由它分发更新，自带更新器的应用会被拒。
   真要上架，需要给 F-Droid 构建关掉「更新」入口（目前没有做渠道区分，见「已知限制」）。

注意：F-Droid 版与本地/CI 版**签名不同**，用户切换时需要先卸载旧版。
另外 compileSdk 37 较新，F-Droid 构建服务器能否装到对应 SDK 需要实际验证——
这一条我无法在本地确认，若构建服务器不支持，需在 MR 评审时与 F-Droid 维护者沟通。
