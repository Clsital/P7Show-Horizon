# P7 SHOW · 暮光版（P7Show-Horizon）全量改动文档

> 本文档完整记录 `P7Show-Horizon` 自项目初始化（`3af66aa`）以来，基于上游开源项目 [**Hades-Heyds/P7Show v2.3.1**](https://github.com/Hades-Heyds/P7Show/releases/tag/v2.3.1)（`bc72f0f`）进行的全部定制、修复、重构与工程化升级内容。

---

## 1. 项目概览与版本基线

| 项目 | 说明 |
| :--- | :--- |
| **上游基线** | `Hades-Heyds/P7Show` `v2.3.1`（`bc72f0f`），并跟进 `v2.4.0` 事件触发架构；100% 保留原生 SR、融合小地图、胎压、天气、车辆状态、车门/车窗控制与外观定制能力 |
| **主仓库** | `https://github.com/Clsital/P7Show-Horizon.git`（`main` 分支） |
| **包名与版本** | 包名沿用 `com.xpeng.p7show`，桌面名称 `P7 SHOW`，`versionName "2.4.2"`，`versionCode 462` |
| **最新已发布 APK** | `v2.4.2`（`P7Show-Horizon-2.4.2.apk`，`82,053,823` 字节） |
| **v2.4.2 APK SHA-256** | `599473FB8CB0A22E9C48F7E65CA1BA87ABD031E335150883E74D8C68B03B59D5` |
| **签名证书 SHA-256** | `7cbf9164ee3b8c6325d189a319e822a9ab81de3a61fb9501af9e26ed73b0f55a`（v2/v3 签名，与 `MainActivity.java` 内 `OFFICIAL_SIGN_SHA256` 完全一致） |
| **适配屏幕比例** | 1/3 分屏（`800 × 990`）、2/3 分屏（`1440 × 990`）、全屏（`2400 × 1200`） |
| **兼容性红线** | 车机老版本 WebView（Chromium ~83–98）：`index.html` 保持 **ES5** 语法、避免 CSS `inset` 简写、避免未判空的 `roundRect` / `ctx.filter`；Three.js `r148`（`THREE.sRGBEncoding`） |

---

## 2. 按功能模块全量改动清单

### A. 3D 天空、天气、环境反射、阴影、车漆/轮毂/内饰

1. **四时段随动天空穹顶与透视地面**（`horizon.js`）
   - 内置清晨（`morning`）、正午（`daylight`）、傍晚（`twilight`）、夜晚（`night`）四套天空穹顶与透视地面着色器，随镜头拖拽与 GPS 航向同步旋转。
2. **阴雨 / 降雪专属氛围与 3D 细白点落雪**（`horizon.js`、`index.html`）
   - 雨天与雪天统一切换为阴天天空球，实时生成适配阴雨雪的 `PMREM` 柔光环境反射贴图。
   - 四个时段同步调节明暗与漆面氛围；雪天在车身、前后挡风玻璃与天幕加入基于局部坐标的 3D 细白点落雪质感（不污染侧窗）。
3. **D 档玻璃质感地板与随车速同步点状反射/车轮转动**（`horizon.js`、`index.html`）
   - D 档行驶状态切入半透明玻璃质感地面并保留全景天空穹顶，提升 SR 空间层次感。
   - 新增随车速同步快慢的车身点状反射光影（覆盖四时段，停车静止、切时段不闪烁）。
   - 车轮转动动画（`syncWheelSpin()`）统一绑定真实车速与前进/倒档方向，真实 R 档限制上限 `15 km/h`（防止倒车视觉过快）。
4. **1.1 秒全场景无缝过渡**（`horizon.js`）
   - 时段与晴/雨/雪切换时，天空、地面、UI 色调、实时 GPU 环境反射贴图、车漆质感及轮毂亮度均以 **1.1 秒平滑插值过渡**，消除跳变与闪烁。
5. **多车漆、外后视镜与轮毂精调**（`horizon.js`、`index.html`）
   - 逐项精调暗夜黑、月光银、星云白在清晨/正午/傍晚/夜晚、阴雨/雪天、充电场景下的金属度、粗糙度、清漆强度与曝光参数。
   - 外后视镜改为与车身同色同漆面材质。
   - 适当提亮夜间银黑双拼轮毂，并消除时段切换时的轮毂闪烁。
6. **纯像素级 SDF 柔和接触阴影**（`horizon.js`）
   - 重写车底阴影为纯像素 SDF 柔和接触阴影，不依赖 `ctx.roundRect` / `ctx.filter`，完全兼容旧版车机 WebView；移除原版生硬的地面镜面反射。
7. **丹拿红内饰门板修色**（`index.html`）
   - 按顶点索引连通分量拆分四门（`door_dside_f` / `door_pside_f` / `door_dside_r` / `door_pside_r`，排除 `glowocc`）的 `P7 | t_cabin_d.001` 网格。
   - 仅在丹拿红（`red`）下：前门上方饰板/高音区（`__doorUpper`）修正为**银色金属**（`RGB(0.62, 0.63, 0.65)`、`metalness: 0.50`、`roughness: 0.26`）；四门下方音响罩（`__doorLower`）修正为**哑光黑色**（`RGB(0.028, 0.029, 0.031)`、`metalness: 0.06`、`roughness: 0.52`）；门扶手红缝线与座椅完整保留；切换其他内饰时自动恢复原始 PBR 并跟随色号。

---

### B. 三屏视角体系与场景过渡

1. **P 档三屏低趴前 3/4 默认视角**（`index.html`）
   - `P13`：`yaw 42.0° / pitch 5.0° / width 0.94 / offX -0.075 / offY -0.065`
   - `P7`：`yaw 37.0° / pitch 5.8° / width 0.675 / offX -0.130 / offY 0.025`
   - `PFull`：`yaw 42.0° / pitch 5.0° / width 0.58 / offX -0.080 / offY 0.085`
2. **设置抽屉三屏专属联动视角**（`DRAWER_CAM_PRESETS`）
   - `P7`：`yaw 42.0° / pitch 5.0° / width 0.66 / offX -0.225 / offY 0.000`
   - `PFull`：`yaw 42.0° / pitch 5.0° / width 0.48 / offX -0.185 / offY 0.020`
   - `P13`：`yaw 42.0° / pitch 5.0° / width 0.72 / offX -0.210 / offY -0.020`
3. **后备箱打开三屏专属视角**（`TRUNK_CAM_PRESETS`）
   - `P7`：`yaw -149.1° / pitch 3.9° / width 0.675 / offX -0.130 / offY 0.025`
   - `P13`：`yaw -150.6° / pitch 3.9° / width 0.854 / offX -0.075 / offY -0.065`
   - `PFull`：`yaw -150.6° / pitch 3.9° / width 0.496 / offX -0.080 / offY 0.085`
4. **R 档倒车专属视角**（`REVERSE_CAM_PRESETS`）
   - `P7`：`yaw 147.1° / pitch 4.5° / width 0.685 / offX 0.065 / offY 0.025`（实测 `dist 4.801`）
   - `P13`：`yaw 147.1° / pitch 4.5° / width 0.900 / offX 0.040 / offY -0.065`
   - `PFull`：`yaw 147.1° / pitch 4.5° / width 0.540 / offX 0.045 / offY 0.085`
5. **全屏 D 档镜头拉远对齐 `2/3 屏`**（`DRIVE_CAM_PRESETS`）
   - 将 `DRIVE_CAM_PRESETS.NFull` 由 `{ width: 0.450, offX: -0.080, offY: 0.085 }` 调整为 `{ yaw: 155.7, pitch: 12.3, width: 0.235, offX: -0.030, offY: 0.000 }`，拉远至与 `2/3 屏` `N7` 相近的行驶距离，解决全屏 D 档车身占屏过大的问题。
6. **`P ↔ R ↔ D` 平滑过渡与 360 环视返回补播**（`index.html`）
   - `tickVehicleFast()` / `onGearChanged(p, camState)` 区分 `P` / `R` / `D` 三态，切换走球面轨道缓动 + 起步柔缓（`ease-in-out`）；`P ↔ R` 不再误触发 D 档地图逻辑。
   - `document.hidden`（360 环视/后台遮挡）期间冻结画面与缓动计时，恢复前台（`visibilitychange` 或 `_rawDelta > 1800ms`）时从上一可见帧补播平滑过渡动画至当前档位，钳制 `_animDelta` / `_hDt` 至 `50ms`，同步柔和退场 `offX`/`offY` 与 D 档玻璃地板。
7. **自动回正与冷启动自愈**（`index.html`）
   - P 档 5 秒无操作自动平滑回正（R 档回到 R 档专属视角；排除开门/前盖/后备箱/充电/设置/胎压/车内视角及正在拖动）。
   - 修复实车冷启动偶发镜头卡在车底、无法拖动的问题；轻点设置/车辆状态面板外空白区自动关闭面板。

---

### C. 极简 HUD 排版与三屏防遮挡

1. **MiSans 极简左上角 HUD**（`horizon.css`、`index.html`）
   - 半透明 `P R N D` 圆角档位胶囊、电池图标、电量百分比与绿色电量条、剩余续航、大号细体时钟与中文星期/日期，左缘与车机左上系统头像精准对齐。
2. **LCC/ACC/NGP 辅助驾驶徽标移位与等高放大**（`horizon.css`、`index.html`）
   - 将 `#adasBadge` 从 `#gearSpeedRow` 内/头像右侧移至 `#rangeModule` 内电池/续航右侧，直接跟随 `#rangeModule` 排版。
   - 添加 `font-size: inherit !important;` 覆盖 `index.html` 内联 `fontSize`（原被压小至 `~29.7px`），`width/height: 1.85em` 实测在 `1/3` / `2/3 屏` 为 `47.61×47.61px`、`全屏` 为 `57.72×57.72px`，与电量区域等高、显隐不触发时钟/导航卡跳动。
3. **音乐播放器三屏统一左置，避让原车高层 UI**（`horizon.css`、`index.html`）
   - 针对小鹏车机左右分屏可切换、右侧原车高层 UI（状态栏与底部小 P 机器人）易遮挡问题，将 `#songMeta` 在 `1/3 屏`、`2/3 屏`、`全屏` 下统一固定在**左侧**（地图区域与左下角快捷按钮栏之间），宽度对齐展开后的快捷栏，隐藏地图时位置保持不变。
   - `__MINIMAP_VIEW` 的 `measure()` 与 `targetWidth()` 将 `#songMeta` 顶边纳入下边界约束，确保地图永不与播放器重叠；开关音乐播放器时同步重算地图与导航卡布局。
4. **左下角横向快捷栏**（`horizon.css`、`index.html`）
   - 原右上角竖排快捷入口移至左下角横向排列（收起 / 设置 / 车辆状态 / SR / 地图）。
5. **导航卡片圆角磨砂重绘与三屏宽度/字号精调**（`horizon.css`、`index.html`）
   - 改为昼夜自适应圆角磨砂玻璃卡片，消除开关地图时的闪烁/抽搐与地图 + 设置面板同开的双重右移。
   - 统一三屏宽度比例：
     - **`1/3 屏`**：导航卡与地图像素级等宽（`276px`），在 `@media(max-aspect-ratio:11/10)` 中按比例缩小图标（`0.42em`）、距离（`0.275` / `0.145`）、路名（`0.142`）与底栏信息字号（`0.122`）。
     - **`2/3 屏`**：关地图 `360px`（收窄自 `471px`），开地图与 `#mmStage` 齐平（`~296px`）。
     - **`全屏`**：关地图 `432px`（收窄自 `672px`），开地图与 `#mmStage` 齐平（`~369px`）。
   - 修复 `body #navCard.metaCompact` 内边距被 `!important` 覆盖的问题；`fitNavMeta(targetCardW, nh)` 改用目标卡宽计算可用空间并支持双遍自适应缩放，且在卡片宽度收缩/展开过渡结束（`0.42s`）后重新触发拟合，彻底解决 `全屏 + 地图开` 下右侧 `到达 XX公里` 被截边的问题。
   - 统一所有屏幕下 `#mmCard` 顶部间距（动态 `mmGapY`，与头像到档位间距一致），并在导航卡 `layout()` 中增加地图底边 encroaching 检测。
6. **独立开关与本地持久化**（`index.html`、`horizon.css`）
   - **歌词显示开关**（`#drawerLyricShowBtn`，`p7showLyricShowOn`）：与「音乐播放器」总开关（`#drawerMusicPlayerBtn`，`p7showMusicPlayerOn`）解耦，歌词回归右上角锚点并适配跟随/锁定镜头。
   - **底部频谱开关**（`#drawerSpectrumBtn`，`p7showSpectrumOn`）：首次启动默认关闭（`频谱：关`），切换状态写入 `localStorage` 持久化记忆。

---

### D. 车辆状态、12V 小电瓶、大灯与音乐链路加固

1. **车辆状态页与 12V 小电瓶直读**（`index.html`、`CarBridge.java` 等）
   - 点击「车辆状态」平滑运镜并淡入贴合四轮真实轮心的胎压胶囊。
   - 小电瓶卡片优先直读原生 `CarBridge` 12V 电压/电流（`v12` / `i12`），参数表新增 `PROP_12V_VOLT` / `PROP_12V_CURRENT` / `CAR_BRIDGE_ERR` 诊断项。
2. **行驶中重开应用大灯记忆与探测**（`index.html`）
   - 记忆最近 15 分钟大灯状态（`p7showLastAutoLamp`）并调用 `probeCarLampsOnce()` 主动探测，避免车灯已开却显示关闭。
3. **重启 App 后音乐播放器状态防卡死 / 防误判未播放**（`MediaSessionLyric.java`、`MainActivity.java`、`index.html`）
   - `MediaSessionLyric.pickSession()` 优化会话挑选优先级：位置推进中的播放态 > 有歌名的播放态 > 首个播放态 > 有歌名的暂停态 > 首个有状态会话，防止空会话或已停止会话遮蔽真实播放器。
   - `MainActivity.java`：
     - 将 `LYRIC_HEARTBEAT_MS` 从 `15000L` 缩至 `5000L`，`pollXuiAndPush()` 在暂停或 `pos < 0` 时同样按心跳周期刷新。
     - 新增 `resetLyricDedup()` 与 `lastLyricJson` / `lastLyricJs` 缓存，在 `startLyricPolling()`、`onPageFinished()` 以及各媒体控制接口（`mediaControl` / `mediaControlEx` / `mediaKey` / `mediaDispatchKey` / `mediaAvrcp`）执行后立即重置去重并回放缓存。
     - `AndroidMediaBridge` 新增 `getLatestMediaJson()` 供前端启动主动拉取兜底。
     - `pollMediaSessionAndPush()` 中当 `MediaSession` 报非播放态时主动探测小鹏原生 `IMediaCenter` 状态，若原生正在播放（`status == 0`）则回落 `XuiService` 通道，避免被陈旧暂停会话遮蔽。
   - `index.html`：新增 `hydrateMediaFromNative()`；在 `pollLyricData()` 中将**歌曲卡片（歌名/歌手/封面/播放图标/进度条）与歌词 `fresh` 有效期解耦**，无歌词曲目或 `fresh === false` 时歌曲卡片照常更新，仅歌词层按 15 秒过期清空。

---

### E. SU7 风格暗棚充电场景

1. **视觉与镜头重构**（`horizon.js`、`horizon.css`、`index.html`）
   - 正侧居中暗棚构图并锁定镜头，移除闪烁绿光与车门动画响应（不响应开门模型与视角劫持）。
   - 车后常驻绿色背光与 10 秒周期慢扫光柱，车窗自动切换隐私黑膜，车漆与曝光使用独立暗棚参数。
   - 雨雪天气进入充电场景时自动隐藏雨雪粒子与天气角标；左上角精简显示续航、剩余时间、预计结束时间及电压 / 电流 / 功率。
2. **解锁拉门防抖与 STR 唤醒保护**（`index.html`）
   - 增加连续刷新且持续 `>= 1.8s` 的充电状态确认防抖与 STR 唤醒保护，避免拉门瞬间误弹充电页。
3. **充电期间自动挂起并恢复 SR 与地图**（`index.html`、`horizon.css`）
   - 新增 `__p7ChargeSuspendLinks()` / `__p7ChargeRestoreLinks()`，记录进入充电前的 SR、mock SR 及地图开关状态。
   - `enterChargeScene()` 时自动关闭并挂起 SR 与地图（同时 `horizon.css` 对 `body.charge-scene #mmStage` 兜底隐藏），彻底消除充电动画下地图叠在 UI 上的问题。
   - `leaveChargeScene()` / `exitChargeMode()` 时精确按进入前状态恢复。

---

### F. 3D 新能源绿牌系统

- 新增 `app/src/main/assets/carplate.js` 与 `fonts/RCG-NEV.otf`（默认 `浙AA88888`），前后 3D 绿牌自动贴合保险杠。
- **设置 → 外观自定义 → 新能源车牌** 支持实时编辑、校验、本地保存及一键恢复默认。
- 随场景自动压暗亮度（白天 `1.0`、夜晚 `0.38`、充电暗棚 `0.18`）。

---

### G. 工程化升级、签名体系与桌面调试台

1. **完整 Android Gradle 源码工程**
   - 迁入上游 `v2.3.1` 的 `app/src/main/java/`、`res/`、`AndroidManifest.xml`、`gradle/`、`gradlew`、`gradlew.bat`、`build.gradle`、`settings.gradle`、`LICENSE`。
   - 原资源迁至 `app/src/main/assets/`，删除旧 `P7Show-v231/` 与 `setup.ps1`。
   - 纯英文工程路径，移除 `gradle.properties` 中的 `android.overridePathCheck=true`，`settings.gradle` 中 `rootProject.name = "P7Show-Horizon"`。
2. **自有签名防倒卖校验**（`MainActivity.java`、`app/build.gradle`、`build-apk.ps1`）
   - 使用本地 `signing/horizon.jks`（`.gitignore` 忽略）进行 v2/v3 签名，`OFFICIAL_SIGN_SHA256` 更新为暮光版证书指纹，启动无“非官方签名版本”弹窗。
   - `build-apk.ps1` 自动化执行 Gradle Release 编译、`apksigner` 验签及 SHA-256 输出。
3. **电脑实时调试台**（`P7-Debug.html`、`preview-server.cjs`、`Start-Preview.cmd`）
   - 支持三屏切换、左上头像参考圈、四时段/天气/充电、档位（含 D/R 独立记忆车速）/电量、六门独立与全开全关、**SR / 地图 / 导航实时模拟**、音乐播放器开关、车身颜色/轮毂、实时默认视角微调与漆面曝光参数导出。
4. **回归测试脚本**（`look/check231.cjs`）
   - 保留 Chrome 无头自动化回归脚本。

---

## 3. 完整提交时间线

| 提交 | 日期 | 内容摘要 |
| :--- | :--- | :--- |
| `3af66aa` | 2026-12-26 | 保存 P7Show 2.3.1 暮光版初始版本、调试台与本地构建脚本 |
| `46eef96` | 2026-12-26 | 新增 3D 新能源车牌系统、夜间/充电压暗联动与交接文档 |
| `57874a7` | 2026-12-27 | 优化三屏视角预设、阴雨反射、纯像素 SDF 阴影、导航卡与冷启动稳定性 |
| `a3c5d51` | 2026-12-27 | 更新 `README.md`（更新日志、上游致谢与开源声明） |
| `57685fd` | 2026-12-27 | 新增车辆状态/胎压打磨、12V 小电瓶直读、D 档玻璃地板、雪天细白点与调试台控件 |
| `3c057b0` | 2026-12-28 | 打磨 LCC 徽标、导航/地图圆角对齐、唤醒充电防抖、随车速点状反射与车轮转动 |
| `b23401b` | 2026-12-28 | 修复 5 项实车测试问题并更新三屏后备箱打开专属视角 |
| `4230515` | 2026-12-28 | 更新 `README.md` 记录最新功能与实车修复 |
| `8f920d4` | 2026-12-29 | 升级为完整 Android Gradle 源码工程并启用自有签名指纹校验 |
| `7c37bdf` | 2026-12-29 | 丹拿红内饰门板修色、R 档视角与 `P↔R↔D` / 360 环视返回补播过渡、频谱开关记忆 |
| `927b6e7` | 2026-12-29 | 将 Gradle 根工程重命名为 `P7Show-Horizon` 并移除中文路径覆盖配置 |
| `fe9f72d` | 2026-12-30 | 修复重启音乐状态卡住、播放器左置避让原车 UI、LCC 徽标放大对齐电量区、充电自动挂起并恢复 SR/地图、三屏导航卡宽与 `1/3 屏` 字号精调及全屏截边修复、全屏 D 档镜头拉远对齐 `2/3 屏`、`P7-Debug.html` 导航模拟、更新 `README.md` 并新增本文档 |
| `531a343` | 2026-12-30 | 代码全面审查 10 项修复（JSON 回放、歌词/卡片解耦、充电隐藏 `#navCard`、Manifest `<queries>`、MediaSession 回落、大灯异步探测、多材质安全写回、资源回收、`inset` 兼容替换等） |
| `c46cb9b` | 2026-12-30 | **正式版 `v2.4.0`**：新增开源 Shell 端事件触发代理（`caragent/`）、行车车门兜底、SR/地图开关持久化与重启恢复、场景随车机日夜/漆面金属度粗糙度拉条/车牌多色与手动亮度、E 版 NGP 判定与事件通道诊断、前/后光剑切分及前灯组 `0/1/2/3` 精确规则（含前杠近光灯组归位）、转向灯 `520ms` 均匀节奏、充电三态与充电完成汇总（拔枪退出）、全屏默认视角与 `fov 28°`、调试台新增 FOV/灯组/充电模拟 |
| `9f625c0` | 2026-12-30 | 新增 `README.md` 8 张 2/3 分屏月光银展示截图与 `AGPLv3` 防二道贩子声明（`LICENSE-HORIZON-AGPLv3.txt`） |
| `e9c5e94` | 2026-12-31 | `v2.4.1` 实车审查 8 项修复（脉冲转向灯前光剑防抖保持、`bodyshell_mesh` 残余灯带/Bloom 静默、旧版 `p7car.sh` 与事件代理竞态消除、代理版本精确校验、`caragent` 并发/时间戳/事件合并加固、`bridgeAge` 修复、多材质数组写回、死代码清理与充电预览文案） |
| `8765826` | 2026-12-31 | **正式发行版 `v2.4.1`（`versionCode 460`）**：新增适配 CarPlay 的 `90px` 沉浸式状态栏独立遮罩（黑白平滑渐变、不压扁画面、全屏强制沉浸）、转向灯前/后视镜/尾灯统一纯正黄色、快捷按钮「左下角 / 右上角」双布局切换、左上角信息下移留白，以及本地 `apk-out.local` 自定义输出目录支持 |
| *本轮提交* | 2027-01-02 | **正式发行版 `v2.4.2`（`versionCode 462`）**：重做 P7 斜侧 3/4 极简纯白线条应用图标（黑底白线，去车窗与轮毂内圈，融入车机 Dock 栏）、精调 `1/3` 分屏 D 档行驶视角 `N13`、适配设置抽屉 `#drawer` 避让 `90px` 状态栏与左上角系统头像 |

---

## 4. `v2.4.0` 更新明细（2026-12-30）

1. **Shell 端事件触发车辆数据代理（对齐上游 `v2.4.0`）**
   - 新增开源目录 `caragent/`（`Json.java`、`PropSpec.java`、`AndroidCarClient.java`、`Probe.java`、`build-dex.ps1`），编译产出 `app/src/main/assets/carprobe/carprobe.jar`（`22,917` 字节，版本 `2.4.0-horizon`）。
   - 以 `shell` UID 连接 `car_service` → `ICarProperty` 注册原生 `ICarPropertyEventListener`，彻底解决 App UID 被 `CarPermissionManager` 拦截（`PERMISSION_DENIED_APPID_NULL`）的问题。
   - **双引擎 + 周期校验**：原生事件立即推帧（`trigger=event`）+ `120ms` 快速变化检测（`trigger=diff`）+ `2000ms` 全量校验心跳（`trigger=verify`）；`AdbClient` 代理在线时降为 `15s` 对账、断流 `1s` 内自动恢复轮询。
   - `p7carprobe.sh`（纯 LF）与 `CarProbeDeployer.java` 增加 `# VER=` 版本校验、jar 字节大小比对与启动前旧/冲突代理进程清理；实车验证订阅 `61` 项、动态发现 `29` 项。
   - `LccSource.java` 与 `scanDumpPropertyIds()` 补 `sh -c` 包裹，兼容不解析管道/引号的车机 `adbd`；新增 E 版 NGP 多属性识别与 15s 新鲜度/D 档门控；停用启动期 App 端 `CarEventBridge.start()` 消除权限报错刷屏。
   - 参数页「取数通道」「智驾状态（LCC / ACC / NGP）」「灯光状态 → 事件通道」完整展示运行模式、版本、订阅数、事件数、回调数、发现项数与错误信息。
2. **行车安全、持久化与个性化扩展**
   - **行车车门兜底**：D 档车速 `> 10 km/h` 自动闭合四门并拦截开门（不影响前盖与后备箱）。
   - **SR / 地图开关持久化与重启恢复**：记忆用户意图并在重启后按 `4200ms` 错峰自动拉起（防 30510 撞车），充电挂起/恢复与用户意图隔离，新增地图卡顿自愈。
   - **前端个性化**：新增「场景随车机」日夜模式开关（与随时间同步互斥）、车身漆面金属度/粗糙度实时滑条、新能源车牌 6 色预设/自定义颜色与手动亮度调节（`carplate.js`、`horizon.js`、`index.html`）。
3. **小鹏 P7 实车灯组精确控制与转向灯节奏**
   - 运行时通过 `splitFrontBodySaberMesh()` 按 `|x| = 0.453` 将 `LGT_FRONT_STRIP__tlightd_bodyshell` 切分为 `frontLeft` / `frontCenter` / `frontRight`，独立拆出 `rearStrip` 与 `reverse`（仅倒车亮）。
   - 将前杠两侧灯组（`LGT_FRONT_STRIP__tlightd_bumper_f` 与 `bumper_f_mesh` 内的 `P7 | t_light_d`）并入近光灯控制（`low` / `lowPodMisc`）；关闭前光剑/近光时压暗漫反射至 `0x161a20` 并归零自发光，消除常亮残光。
   - 前灯组逻辑：`0`（及默认未知态）关闭所有灯含前后光剑、`1` 仅前/后光剑、`2` 前/后光剑+近光、`3` 自动大灯（近光关仅光剑，近光开光剑+近光）；打转向灯/双闪时熄灭对应侧前光剑并隐藏 `indicator_lf/_rf` 覆层让位给琥珀灯，中间光剑保持亮着。
   - **转向灯节奏修复**：`TURN_BLINK_MS` 从 `420ms` 调慢至 `520ms`；修复 `turnPulseTracker` 单次边沿或左右切换误进 `directMode` 导致首拍黄灯过长的问题，每次新激活或换侧均重置定时器相位，保证首拍与后续闪烁时长完全一致。
4. **充电场景三态与充电完成汇总**
   - **触发**：`chargeGun !== 0` 且（`chargeStatus !== 0` 或有电流/功率）即可触发充电场景，暂无电流/功率时显示「已连接充电枪 / 等待充电供电」。
   - **充电完成**：有过电流/功率后归零且仍插枪时保持充电画面，左上角显示「**充电完成**」+ 当前续航 + **本次补充（km）** + **充入电量（kWh）** + **耗时** + **拔枪后退出**。
   - **退出**：直到充电枪未连接（`chargeGun === 0`）或切出 P 档时才退出充电场景。
5. **全屏默认视角与广角优化 + 调试台增强**
   - 新增分屏独立 FOV 控制（`SCREEN_FOV = { '13': 50, '7': 50, 'full': 28 }`），并将全屏默认视角精调为 `yaw 42.0° / pitch 5.0° / width 0.695 / offX -0.080 / offY 0.005 / fov 28°`，消除广角畸变冲脸感。
   - `P7-Debug.html` 新增 `镜头广角 fov`、`前灯组 0/1/2/3`、`近光信号`、`拔枪/插枪无功率/充电中/充电完成`、`车机白天/黑夜`、`转向/双闪` 与 `智驾模式` 模拟控制。

---

## 5. `v2.4.1` 实车审查修复明细（2026-12-31）

1. **脉冲转向信号前光剑保持熄灭（P0，`index.html`）**：新增 `TURN_SABER_HOLD_MS = 1150`、`lastActiveLAt` / `lastActiveRAt`、`saberHoldTimer` 与 `clearTurnSaberHold()`。在实车 `1→0→1→0` 脉冲闪烁间隙保持转向侧前光剑持续熄灭，末次脉冲结束后 `1.15s` 自动恢复，左右切换时立即切侧。
2. **消除 `bodyshell_mesh` 残余白光与 Bloom 泄露（P0，`index.html`）**：在 `collectLampMats()` 中将 `bodyshell_mesh` 内的重复 `P7 | t_light_d` 材质克隆并置 `emissiveIntensity = 0`，排除出 `misc` 与 Bloom（`lampEmitMeshes`），避免打转向灯时白光底层泄露。
3. **消除 `p7car.sh`（17668）与 Shell 事件代理（17666）竞态覆盖（P0，`AdbClient.java`）**：新增 `isEventAgentActive()`，事件代理在线时跳过陈旧的 `p7car.sh` dumpsys 帧；新增 `parseAndPush(text, backfillOnly)`，使 `15s` 对账仅补齐缺失字段（`putIfAbsent`）而不覆盖实时事件。
4. **代理版本校验收紧为整行精确匹配（P1，`CarProbeDeployer.java`）**：`isVersionUpToDate()` 解析 JSON `output` 并按行 `.trim().equals(VER_TAG + AGENT_VER)` 精确匹配，杜绝子串误判（如 `2.4.0-horizon-alpha1` 误命中 `2.4.0-horizon`）。
5. **`caragent` 并发安全、时间戳防回退与推流节流（P1，`AndroidCarClient.java`、`Probe.java`）**：`AndroidCarClient.read()` 增加 `connLock` 与局部句柄快照防并发 `NPE`；`Probe` 增加 `stateLock` 与 `r.timestamp < st.ts` 防回退；新增 `isUrgentKey()`，转向/双闪/车门/档位/灯光/刹车/充电/BSD/ADAS 走 `0ms` 立即推流，车速 `50ms`、连续传感器 `250ms` 合并推流，防止 UI 线程 `evaluateJavascript` 洪泛。
6. **修复 `bridgeAge` 与 `bridgeErr` 状态显示（P2，`AdbClient.java`）**：新增 `cBridgeAgentAt`，使 Shell 代理上报新鲜 12V / BSD 读数时正确反映数据年龄而非 `-1`。
7. **修复多材质数组写回（P2，`index.html`）**：统一使用 `if (Array.isArray(o.material)) o.material[i] = rec.mat; else o.material = rec.mat;`。
8. **死代码清理与手动充电预览文案修正（P2，`CarProbeClient.java`、`index.html`）**：移除 `CarProbeClient` 中约 118 行不可达死代码（`pushSnapshot`、`countNonNull`、`fillMissing`、`isBlank`、`DUMP_FRESH_MS`）；未插枪手动充电预览显示「充电预览 / 模拟充电场景 / 充电预览模式」，不再误报「已连接充电枪」。
9. **CarPlay 适配「沉浸式状态栏」`90px` 独立遮罩（`activity_main.xml`、`MainActivity.java`、`index.html`、`horizon.css`、`P7-Debug.html`）**：保持 `WebView` 100% 全高不被压扁，在 `1/3` 与 `2/3` 分屏关闭沉浸式时由上层独立 `status_bar_mask` 覆盖精确 `90px`（按 `1200` 屏高等比缩放）状态栏遮罩（车机黑夜 `#000000` / 白天 `#FFFFFF`），带 `260ms` 滑入 / `220ms` 上滑淡出与 `280ms` 黑白渐变动画；切入全屏始终强制沉浸并自动隐藏该开关；状态持久化到 `SharedPreferences` 与 `localStorage`。
10. **前光剑 / 后视镜 / 尾灯转向灯统一纯正黄色（`index.html`）**：在 `collectLampMats()` 中补偿前灯面积与 Bloom 过曝（`LGT_TURN_FRONT_AMBER_ON` `base = 8.5`、`emissive = (1.0, 0.48, 0.008)`）、后视镜 40% 熏黑玻璃罩压暗（`LGT_TURN_MIRROR_AMBER_ON` `base = 12.0`、`emissive = (1.0, 0.58, 0.008)`）及尾灯（`LGT_TURN_REAR_AMBER_ON` `base = 9.0`、`emissive = (1.0, 0.50, 0.008)`），消除实车前光剑与后视镜色差。
11. **快捷按钮「左下角 / 右上角」双布局可选（`index.html`、`horizon.css`、`P7-Debug.html`）**：在 **设置 → 界面元素 → 快捷按钮位置** 增加左下横排 / 右上竖排切换（持久化）；右上竖排模式下音乐播放器自动贴近左下角为小地图腾出空间，歌词右界自动避让按钮列。
12. **左上角信息留白优化与构建体验（`horizon.css`、`build-apk.ps1`、`.gitignore`）**：`--top` 由 `+ 1.4vh` 下移至 **`+ 2.8vh`**、`#chargeInfoModule` 调至 **`+ 3.2vh`**；`build-apk.ps1` 支持 gitignored `apk-out.local` 自定义输出目录及 `-OutDir` 参数。

---

## 6. `v2.4.2` 更新明细（2027-01-02）

1. **全新 P7 斜侧 3/4 极简纯白线条应用图标**（`mipmap-*/ic_launcher.png`、`mipmap-*/ic_launcher_fg_p7.png`）：
   - 按小鹏车机左侧 Dock 栏原生图标视觉体系重做：纯黑 `#000000` 背景 + 纯白 `#FFFFFF` 单色线条，采用前左斜侧 3/4 视角展现 P7 溜背轮廓、单条贯穿式光剑、极简前杠灯线与单环空心车轮；去掉车窗、后视镜与轮毂内圈，小尺寸下清晰锐利，移除旧版「P7」文字与水印。
   - 导出全 5 档自适应前景透明 PNG（`108–432px`，`fill=0.64` 收在安全区内）与 5 档传统黑底 PNG（`48–192px`，`fill=0.88`）。
2. **`1/3` 分屏 D 档行驶视角精调（`N13`）**（`app/src/main/assets/index.html`）：
   - 将 `CASE_VIEW_ANGLE.N13` 与 `DRIVE_CAM_PRESETS.N13` 调整为 `yaw 180.0° / pitch 20.0° / offY -0.125`，车身适度下移避让顶部状态栏与时钟，完整展现地平线与天空层次。
3. **设置抽屉顶部安全区适配（避让状态栏与系统头像）**（`app/src/main/assets/index.html`）：
   - 在 `applyStatusBarSafeArea()` 中引入 `90px` 安全下限（原生取 `getNonImmersiveBarHeightPx() / dpr`，预览取 `90px`），统一设置 `#drawer` `paddingTop = Math.round(drawerSafeTop + Math.max(14, ih * 0.016))` 并将 `#drawerCloseBtn` 垂直对齐 `#drawerTitle`；在 `1/3`、`2/3`、`全屏` 及沉浸式开关切换下均无遮挡、零跳变，全部设置子页自动继承。

---

## 7. 核心改动文件清单

| 文件路径 | 主要职责 |
| :--- | :--- |
| `app/src/main/assets/index.html` | 主页面：三屏视角与缓动过渡、丹拿红门板拆分、导航卡/地图/播放器布局联动、充电挂起/恢复 SR 与地图、无歌词卡片刷新解耦、频谱/歌词开关记忆、车轮转速与大灯记忆探测 |
| `app/src/main/assets/horizon.js` | 四时段随动天空穹顶、阴雨雪 `PMREM` 反射、雪天 3D 细白点、D 档玻璃地板与点状反射、SDF 柔和接触阴影、1.1s 平滑过渡、SU7 暗棚充电背光 |
| `app/src/main/assets/horizon.css` | 暮光版极简 HUD、LCC 徽标电池右侧等高排版、音乐播放器三屏左置、导航卡昼夜毛玻璃与 `1/3 屏` 紧凑排版、充电场景兜底隐藏规则 |
| `app/src/main/assets/carplate.js` | 前后 3D 新能源绿牌渲染、校验与亮度联动 |
| `app/src/main/java/com/show/p7/MainActivity.java` | 自有签名指纹校验、5s 媒体心跳、去重重置与页面重载回放、`getLatestMediaJson()`、陈旧暂停 MediaSession 探测回落 `XuiService` |
| `app/src/main/java/com/show/p7/MediaSessionLyric.java` | 优化活跃媒体会话挑选优先级，防止重启后空会话或停止会话遮蔽真实播放器 |
| `P7-Debug.html` | 电脑实时调试台（新增导航模拟开关，支持 SR/地图/导航同开联调） |
| `build-apk.ps1` / `app/build.gradle` / `settings.gradle` | Gradle 源码构建、v2/v3 签名与 `apksigner` / SHA-256 校验 |
| `README.md` / `CHANGELOG.md` | 项目说明、更新摘要与从头至尾全量改动记录 |
