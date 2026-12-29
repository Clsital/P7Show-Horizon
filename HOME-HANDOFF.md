# P7 SHOW · 暮光版（v2.3.1）— 回家续接开发文档

> 仓库地址：`https://github.com/Clsital/P7Show-Horizon.git`（分支：`main`）  
> 最后更新：2026-12-29（已升级为完整 Android Gradle 源码工程，更新 `OFFICIAL_SIGN_SHA256` 消除非官方签名弹窗）

---

## 1. 项目定位与核心目标

基于官方 **P7Show v2.3.1**（`https://github.com/Hades-Heyds/P7Show/releases/tag/v2.3.1`）定制的极简小米风车机 3D 车模界面（**P7 SHOW · 暮光版**），适配 **小鹏 P7（8295P）**，保留 100% 官方原生能力（仪表 SR、融合小地图、胎压、天气、车辆状态、外观/内饰/镀铬条/轮毂自定义、车门车窗控制等），同时适配三种屏幕比例：

- 1/3 分屏：`800 × 990`
- 2/3 分屏：`1440 × 990`
- 全屏：`2400 × 1200`

默认车辆配置：**暗夜黑（`#000000`）车漆 + 丹拿运动红（`red`）内饰 + 原厂 19 寸双五辐轮毂（支持全黑 / 银黑双拼切换）**。

---

## 2. 已完成的核心功能清单

1. **3D 随动天空穹顶 + 透视地面着色器**（`app/src/main/assets/horizon.js`、`horizon.css`）
   - 四个时段：**清晨（`morning`）、正午（`daylight`）、傍晚（`twilight`）、夜晚（`night`）**。
   - 天空与地面随镜头滑动同步旋转，并与 v2.3.1 GPS 航向联动。
   - 时段切换具备 **1.1 秒平滑过渡动画**（双穹顶交叉淡入淡出、地面参数插值、HDR 环境贴图平滑切换、UI 文字色过渡）。
   - 车底使用羽化接触阴影（`addContactShadow`），无硬边方块。
   - 夜晚 HDR 反射为细腻单像素星点；傍晚采用高对比落日地平线反射，车身保持深邃暗夜黑质感。
2. **左上角极简 HUD + 左下角快捷栏**（`index.html`、`horizon.css`）
   - 使用 **MiSans** 字体：半透明 `P R N D` 圆角胶囊（实车 `VCU_CURRENT_GEARLEV` 映射：`1=D, 2=N, 3=R, 4=P`，仅 D 档进入行驶视角，P/N/R 保持驻车视角）+ 电池图标 + 电量百分比 + 剩余续航 km + 绿色电量条 + 大号细体时间 + 中文星期 + `MM/DD` 日期。
   - 原版右上角收起栏（`#quickEntryRow`：收起 / 设置 / 车辆状态 / SR / 地图）已移至**左下角横向排列**。
   - 在 **设置 → 界面元素** 新增「**音乐播放器（含歌词）总开关**」（`#drawerMusicPlayerBtn`，持久化在 `p7showMusicPlayerOn`）。
3. **车门 / 前机盖 / 后备箱环绕动画**（`index.html`）
   - 默认 P 档低趴前 3/4 视角；所有镜头切换采用球面轨道插值，不穿模。
   - 打开前机盖切至前 3/4 俯视视角；打开后备箱切至右偏尾视视角（避开左上角时间）；关闭后平滑回正至默认 P 档视角。
4. **SU7 风格背光充电场景**（`horizon.js`、`horizon.css`、`index.html`）
   - 正侧居中大图构图，锁定镜头拖动，移除原版闪烁绿光。
   - 车后常驻绿色背光 + 每 10 秒从左到右缓慢扫过的绿色光柱 + 1 秒停顿循环；地面保留微弱绿光漫反射与车身投影；车窗自动切换为隐私黑膜透黑效果。
   - 左上角展示续航 km、剩余时间、预计结束时间、电压 / 电流 / 功率（已去掉「累计」项）。
   - 退出充电时平滑过渡回正常 P 档界面。
5. **小型新能源 3D 车牌系统**（`carplate.js`、`fonts/RCG-NEV.otf`、`index.html`、`horizon.js`）
   - 提取自 `P7Show_v2.3.1_evplate.apk`，纯前端 Canvas + Three.js 实现，前后 3D 绿牌自动贴合前后保险杠。
   - 在 **设置 → 外观自定义 → 新能源车牌** 支持实时预览、校验输入、本地持久化保存及一键恢复默认。
   - **亮度随场景自适应**：清晨 / 正午 / 傍晚为 `1.0`，**夜晚自动平滑压暗至 `0.38`**，**充电暗棚模式自动压暗至 `0.18`**。

---

## 3. 关键文件结构

```text
P7Show-Horizon/
├── P7-Debug.html                    # 电脑实时调试台（模拟档位/电量/充电/时间/三种屏宽）
├── preview-server.cjs               # 本地无缓存调试服务器（http://127.0.0.1:8765/）
├── Start-Preview.cmd                # Windows 一键启动脚本
├── build-apk.ps1                    # Gradle 编译 Release APK 并校验签名脚本
├── build.gradle / settings.gradle   # Android Gradle 工程配置
├── gradlew / gradlew.bat / gradle/  # Gradle Wrapper（8.9）
├── LICENSE                          # 上游开源协议
├── look/check231.cjs                # Chrome 无头自动化回归测试脚本
├── HOME-HANDOFF.md                  # 本文档
└── app/
    ├── build.gradle                 # 模块构建与 Release 签名配置
    └── src/main/
        ├── AndroidManifest.xml      # 清单与服务声明
        ├── java/                    # 原生 Android 源码（含自有签名指纹校验）
        ├── res/                     # 图标、主题与字符串资源
        └── assets/                  # 3D 车模、原生脚本与暮光版前端资源
            ├── index.html           # 主页面（已接入 horizon + carplate）
            ├── horizon.js           # 3D 天空/地面/HDR/充电场景/车牌亮度联动
            ├── horizon.css          # 暮光版布局、HUD、抽屉与响应式样式
            ├── carplate.js          # 新能源 3D 车牌绘制、校验、挂载与亮度接口
            ├── fonts/RCG-NEV.otf    # 新能源车牌专用字体
            ├── MiSans-Light.woff2   # 小米字体（细体）
            └── MiSans-Bold.woff2    # 小米字体（粗体）
```

---

## 4. 在家快速启动步骤

### 4.1 克隆仓库并启动调试台
1. 确保家里电脑安装了 **Node.js 22+** 和 **Git**。
2. 克隆仓库：
   ```powershell
   git clone https://github.com/Clsital/P7Show-Horizon.git
   cd P7Show-Horizon
   ```
3. 双击 `Start-Preview.cmd`（或命令行运行 `node preview-server.cjs`），浏览器访问 `http://127.0.0.1:8765/`。
4. 修改 `app/src/main/assets/` 下的文件后，浏览器直接 **F5 刷新**即可看到实时效果。

### 4.2 在家编译 APK（如需出包）
1. 配置环境变量：`JAVA_HOME`（JDK 17）和 `ANDROID_HOME`（安装 Android SDK Platform 36 与 Build Tools 36+）。
2. 如需直接覆盖车上已安装的暮光版，将签名密钥放到 `signing/horizon.jks`（已被 `.gitignore` 忽略，切勿提交到 Git），或配置 `signing.properties`。
3. 在仓库根目录执行：
   ```powershell
   .\build-apk.ps1
   ```
4. 产物位于 `dist/P7Show-Horizon-2.3.1.apk`。
   > 注意：该包沿用官方 P7Show v2.3.1 包名 `com.xpeng.p7show`，但签名证书已切换为暮光版自有指纹，启动无“非官方签名”弹窗；若车机上装有官方原版，需先卸载官方版再安装。

---

## 5. 给家里 AI 助手的快捷续接提示（可直接复制）

> 我正在开发小鹏 P7 车机 3D 车模应用 **P7 SHOW · 暮光版**（仓库当前目录 `P7Show-Horizon`），请先阅读根目录的 `HOME-HANDOFF.md` 了解现状。  
> 规则：
> 1. 保留官方 P7Show v2.3.1 所有原生功能（SR、融合地图、胎压、天气、车辆控制、自定义设置等），不要删减。
> 2. 所有前端改动都在 `app/src/main/assets/` 下进行（`index.html`、`horizon.js`、`horizon.css`、`carplate.js`）。
> 3. **不要每次修改都重新打包 APK**，先让我通过 `http://127.0.0.1:8765/` 调试台确认效果后再打包。
> 4. 注意本项目使用 **Three.js r148**（无 `THREE.SRGBColorSpace`），且 `p7biglight.glb` 车窗材质使用 `transmission`。

---

## 6. 后续待优化方向（可按需继续）

- [ ] **实车验证（8295P）**：验证真实车机上的流畅度、ADB 档位信号（`P/R/N/D` 高亮）、D 档 SR 联动、充电数据实时刷新、车牌清晰度与夜间亮度观感。
- [ ] **微调夜晚车牌亮度**：当前夜晚系数为 `0.38`（在 `horizon.js` 的 `updateHorizonFrame` 中 `skyPlate` 处可一键调整），实车夜间屏幕亮度下可视需要微调。
- [ ] **音乐播放卡片 / 歌词视觉微调**：按实车观感继续打磨细节。
