# P7Show Horizon 暮光版

基于 [P7Show 2.3.1](https://github.com/Hades-Heyds/P7Show/releases/tag/v2.3.1) 的车机 UI 定制。保留官方 APK 中的原生部分，仓库包含修改的前端、电脑调试台和重新打包脚本。

## 在家继续开发

Windows 安装 Node.js 22 或更高版本，克隆本仓库后双击 Start-Preview.cmd。首次运行会下载并校验官方 APK，解压缺少的车模资源。若浏览器打开太早，请刷新 http://127.0.0.1:8765/ 。

修改 P7Show-v231/assets 下的 index.html、horizon.css、horizon.js 后刷新预览。模拟数据在 P7-Debug.html。安装 Chrome 后可在仓库根目录执行 node look/check231.cjs。

## 打包

Windows 配置 JDK 17 的 JAVA_HOME 和 Android SDK 的 ANDROID_HOME，安装 SDK Build Tools 36。用 PowerShell 7 在根目录执行 ./setup.ps1 和 ./P7Show-v231/build-local.ps1，产物在 P7Show-v231/dist。

首次构建自动生成本机调试签名。若需覆盖办公室版本，请提前通过安全渠道将原 P7Show-HEAD/build/debug.jks 复制到 P7Show-v231/build/debug.jks。不要提交密钥。不同签名无法直接覆盖安装，卸载会清除应用数据。
