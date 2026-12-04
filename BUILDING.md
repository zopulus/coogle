# 构建

完整打包需要 JDK 17、Python 3、Android SDK Platform 37.0 / Build Tools 36.0.0 和本机 Android debug keystore。配置 JAVA_HOME 和 ANDROID_HOME（或在 local.properties 中设置 sdk.dir），运行 `./build.ps1`。脚本重建附属模块、嵌入 APK，并校验成品中的 ZIP 与独立 ZIP 逐字节一致。可用 `-Python` 指定解释器。

主 APK 和附属模块共用 version.properties。APK 仅构建 arm64-v8a，Release 启用 R8 与资源压缩。单独构建附属模块可配置 JAVA_HOME 和 ANDROID_HOME 后运行 `python -B companion/build_combined.py`，输出位于 `build/Coogle-Companion-<版本号>.zip`。

APK 当前使用本机 Android debug keystore 签名，不同计算机的默认签名不相同。
