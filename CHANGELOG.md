# Changelog

本仓库所有值得记录的变更均收录于此，格式遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，
版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

## [Unreleased]

## [1.0.27] - 2026-12-27

### Changed

- **全新 Material 3 界面**：页面改为渐变背景并适配 edge-to-edge 系统栏（状态栏/导航栏透明、内容自动避让）；
  - 头部 Hero 卡片重做：玫瑰→品红→紫渐变、装饰圆环与胶囊徽标；
  - 运行状态卡随判定结果着色（底色/描边/光环），状态胶囊与功能标签改为色调样式，刷新按钮带图标；
  - 翻译统计合并为单张卡片：双列大数字 + 圆角进度条 + 语言胶囊；
  - 四个功能卡片改为独立强调色图标底板 + Material 3 开关，支持整卡点击切换并显示「已开启 / 已关闭」；
  - 操作按钮改为 Material 3 填充 / 色调 / 描边样式并配图标；更新提示放入圆角信息条；
  - 模块设置对话框改用 Material 3 弹窗，拆分为带说明的开关列表；默认调试版本号对齐 v1.0.26。

## [1.0.26] - 2026-12-21

### Fixed

- 用 Gradle 8.13 重新生成 `gradlew` / `gradlew.bat` / `gradle-wrapper.jar`，JAR 的 SHA-256 与官方校验值一致，
  修复 CI 开启 `validate-wrappers` 后的 Wrapper JAR 校验失败。
- 修正 CHANGELOG 中 v1.0.24 的失效 Release 链接（改为对应提交链接）。

## [1.0.25] - 2026-12-21

### Changed

- 仓库整理：修正 README / CONTRIBUTING / CHANGELOG 过期信息（补充框架要求、免责声明与构建/测试说明）；
  `module.prop` 的 `minApiVersion` 与 `xposedminversion` 统一为 102；移除作用域中的模块自身包名；
  关闭 `allowBackup`；移除未使用的 viewBinding 与 jitpack/xposed 仓库；升级 AGP 8.13.2 与 Gradle 8.13 并补全 wrapper 校验和；
  Lint 恢复 `abortOnError=true`；CI 最小权限化（顶层 `contents: read`，仅发布 job 可写）、保留最近 3 个 Release 并清理旧 tag。

## [1.0.24] - 2026-12-19

> 说明：v1.0.4–v1.0.23（2026-10-09 至 2026-12-16）由 CI 自动发布，其说明见 GitHub Releases；
> 以下条目为自 v1.0.3 以来累计的变更，随 v1.0.24 发布。

### Added

- 适配 niconico 9.14.0 混淆类名漂移：广告工厂 `sl.i` → `bm.i`、广告控制器 `tf.l` → `xf.l`、
  Compose 广告 Banner `hk.c` → `qk.c`、设置会员状态 `ep.y1` → `pp.z1`、资源持有类 `mf.l0` → `of.l0`。
- Compose 设置项改为 DexKit 指纹定位（`hp.e0` 在 9.14.0 已无 `設定` 字面量），定位失败时优雅降级到
  Fragment 设置入口；`Function0`/`Unit` 解析优先使用稳定的库名，避免短名漂移后被错误代理。
- 补充 30 条未翻译的日文整句（退出登录限制、媒体分享、邮箱注册状态等）。

### Changed

- **应用包名改为 `io.github.kotobawakusei.nicoenhance`**：满足 LSPosed 模块仓库
  `io.github.<用户名>.<应用>` 的归属校验（原 `io.github.nicoenhance` 被判定为无效包名）。
  Java namespace 保持 `io.github.nicoenhance` 不变；已安装旧包名的用户需卸载后重装。
- **翻译改为整句匹配**：移除短语/词语替换引擎（`phrases.properties` 及前缀树），
  不再把任意日文文本里的词（`設定`/`動画`/`検索`…）逐个替换——那会把用户评论、视频标题、
  简介等拼成中日混杂的垃圾。现在只翻译与词典**整串相等**（含空白归一化）的文本，
  没有整句译文的原文保持原样。

### Performance

- 配置读取节流：`ModuleConfig.refreshThrottled` 让广告 hook 热路径不再每次全量读 SharedPreferences。
- 视图树翻译去重：`translatedSubtrees` 记录已处理的 View，父/子 `onAttachedToWindow` 不再重复遍历同一子树。
- `TranslationRepository.findExactText` 对非日文文本负缓存，避免对同一 UI 文本重复做码点扫描。
- `StringTranslations` 用不可变 `HashMap` 快照替换同步的 `Properties` 查找，Compose 热路径的字典查询不再抢 `Hashtable` 监视器锁。
- `TranslationRepository.translateText` 复用 `findExactText` 的有界缓存；超过 256 字符的大文本（WebView HTML）只翻译不缓存，避免挤爆缓存。
- 多行字符串的空白归一化匹配：资源里 aapt 存的是 `…。\n時間…`，而词典按源码缩进记为 `…。\n      時間…`，
  精确匹配一直落空；`getNormalized` 折叠空白后匹配，实测可多命中约 94 条翻译。
- `MainActivity.isSelfHooked` 改为逐行读取、命中即返回，不再每次 `onResume` 全量载入 `/proc/self/maps`。
- `MainActivity` 翻译统计解析（~4k 行 properties）移出主线程，`onCreate` 不再被 I/O 阻塞。
- `TranslationRepository.findExactText`：缓存前置并同时缓存译文命中；`StringTranslations.collapseWhitespace`
  增加零分配快路径（20 万次归一化查询基准 42.5 ms → 13.1 ms）；超出最长词条长度的超长文本（WebView HTML）
  在进入词典哈希/折叠前快速拒绝。
- `AdRemovalHooks`：Compose 广告 Banner 的 `getAdEntryView` / `stopAdEntry` / 播放器广告 skip 反射查找按类缓存；
  Activity 级 `startActivity` 拦截先判断目标再节流读取配置。
- `CommonHooks`：视图翻译统一门控，翻译关闭时不再逐字段做词典查询；`onResume` 跳过整棵视图树遍历。
- `ModuleConfig.refresh` 仅在兼容迁移或远端不可用时才读取 SharedPreferences；`ClassNameProvider` 失败缓存改用 `Set`。
- `ConfigProvider.call` 每次调用只向 PackageManagerService 查询一次调用方包名（原 `isAllowedCaller` + `isTargetCaller` 各查一次）。
- 数组翻译按资源 id 缓存 `"array.<name>."` 前缀，`findArrayItem` 逐项翻译时不再重复查询资源包名/类型/条目名。
- `WebViewHooks.loadTranslatedLocalAsset` 先判 URL 再读配置：任何 `WebView.loadUrl` 不再触发 ContentResolver 往返；版权页 HTML 改为常量，赞助者渲染器翻译结果懒加载缓存一次。
- `HookContext` 数组翻译统一门控一次并改为懒拷贝，无译文时直接返回原数组。
- Compose 广告 Banner Hook 先检查广告移除开关，关闭时不再每次重组做反射 `getAdEntryView`。
- `SettingsEntryHooks` 的 `Fragment.onResume` 回调把 `getView` 方法查找提到 Hook 安装期，并去掉每次 resume 的 INFO 日志。
- `MainActivity` 能力 Chip 行在能力位与判定未变化时跳过重建；`reportTargetInjection` 探测失败警告只记一次。

### Fixed

- 应用 hook 安装改用 libxposed API 102 的 `PackageLoadedParam.getDefaultClassLoader()`：此前对
  `getClassLoader` 的反射调用在该接口上不存在，导致应用 hook 总是拖到首次 `Activity.onResume`
  才重试安装（DexKit 扫描落在启动 UI 线程上）。
- 修复 `AdRemovalHooks.installAdActivityBlockHook()` 已实现但从未被 `hookAdRemoval()` 调用的问题，广告 SDK 落地页拦截现真正生效。
- `TranslationRepository.findExactText` 对 `exact.properties` 同样解析 `@string/` 间接引用；数组翻译增加空值保护。
- `TextView.setText(CharSequence)` 命中翻译后保留原 `Spannable` 样式/超链接，不再被替换成纯 `String`。
- hook 安装逐项隔离：单个 hook 抛异常不再导致同批其余 hook 全部被跳过，失败的 hook 会在下次调用时重试。
- 清理未使用参数（`getAdEntryView` 的 `chain`、广告移除链路的 `classLoader` 等）。
- 移除 9.14.0 已失效的广告控制器视图隐藏逻辑：控制器 `xf.l` 已变为 NativeAd loader，
  `xf.h` 不再提供取视图方法，旧的 `getMethod("f")` 反射必然失败。
- 修复 9.14.0 设置入口：设置页已是纯 Compose（`SettingFragment.onCreateView` 返回
  `ComposeView`），原有的标题栏/"关于本应用"行 View 查找完全失效；现改为在 Activity 内容区
  叠加一个 `NicoEnhance` 悬浮按钮（视图 detach 时移除），非 Compose 版本仍走原标题栏注入。
- 修复 `@string/xxx` 字面量泄漏：`strings.properties` 中 123 条值为 `@string/...` 的翻译条目
  会被原样渲染到界面，现按引用递归解析为实际译文。
- 补齐 12 条悬空 `@string/` 引用的目标键（`common_premium_terms`、`common_autoplay`、
  `notification_setting` 等），并移除 exact 中的空值/错译条目（`を=`、`です=`、`して=设置`）。
- 复数/数组文本翻译兜底：`plurals.`/`array.` 字典段为空时，按整句匹配回退，匹配不到则保持原文。
- 广告视图钩子：`getMethod()` 只返回 public 方法，混淆后的 `start`/`a` 方法会静默失效；
  改为遍历 declared 方法（含非 public）。
- 会员解锁：DexKit 全量扫描不再强制所有 boolean getter 为 true（避免误伤 `isEnabled` 等），
  仅对名称含 `premium` 的方法生效；定向 UI 状态类保持原有行为。
- 版本检查：支持无 `v` 前缀的 tag 与语义化比较（`1.10` > `1.9`）。
- 缓存上限：`exactCache` 增加 2048 条上限，长会话不再无界增长。
- 日志噪音：移除逐条 `MISS` WARN 日志；Settings 哨兵写入失败仅告警一次。
- **应用 hook 重试缺口**：`installAppHooks` 只在 `onPackageLoaded` 跑一次，该类加载阶段目标 classpath
  可能尚不可见，`Class.forName` 失败后虽有「retryable」标记却**没有任何后续重试**（日志里的
  `onPackageReady` 重试其实并不存在）。现于首个 `Activity.onResume`（进程已完全启动）做一次
  one-shot 重试，稳定类名 hook 若因时序失败即可自愈；已装快的 hook 因集合幂等不会重复执行。

### Tests

- 新增 JVM 单元测试（`app/src/test/java/io/github/nicoenhance/`）：`StringTranslationsTest`（引用解析、空白归一化、格式化回退、最长键长）、
  `TranslationAssetsTest`（词典可加载、译文不含假名、`@string/` 引用无悬空/自引用）、`ModuleStateTest`（心跳新鲜度与能力位判定）。

### Known issues

- **niconico 9.20.0（2026-11）待重新锚定**：反编译 9.20.0 base.apk 确认 4 个 DexKit 字符串指纹已彻底消失
  （`oxInAppAd`、`baseFrameSizeDp`、`AdBannerContainer`、`premiumExpirationDateText` 在 dex 中 0 命中），
  对应 4 个混淆子 hook（广告工厂 `bm.i` / Compose Banner `qk.c` / 设置会员状态 `pp.z1` 等）会退化为
  「DexKit 找不到 → 盲信已漂移的 fallback 短名」，可能静默 hook 到无关类。存活指纹仅
  `adUnitId`（`zu1`）、`nativeAd`（多为第三方 SDK 噪声）、`isPremium`（12 个类，含稳定
  `NicoSession`）。5 个稳定类名（`SettingFragment`/`InAppAdMobView`/`InAppAdGenerationView`/
  `PlayerVideoAdvertisementView`/`NicoSession`）9.20 仍全部存在，故设置入口、广告 View 隐藏、
  会员解锁（NicoSession 路径）仍应可用。**重新锚定需真机验证，当前未做。**

## [1.0.3] - 2026-10-09

### Changed

- 适配 niconico 9.9.0 混淆类名漂移，重构 `ClassNameProvider` 解析策略。
- 更新翻译资源（2267+ 字符串 / 1566+ 精确文本 / 219+ 短语）。

[Unreleased]: https://github.com/KotobaWakusei/NicoEnhance/compare/v1.0.27...HEAD
[1.0.27]: https://github.com/KotobaWakusei/NicoEnhance/releases/tag/v1.0.27
[1.0.26]: https://github.com/KotobaWakusei/NicoEnhance/releases/tag/v1.0.26
[1.0.25]: https://github.com/KotobaWakusei/NicoEnhance/releases/tag/v1.0.25
[1.0.24]: https://github.com/KotobaWakusei/NicoEnhance/commit/f032801c6db8e54a652aca1b5793a63e2e470732
[1.0.3]: https://github.com/KotobaWakusei/NicoEnhance/commit/278d8396e4760fc2cddeffc8d7d3e079d4a1e397
