# 构建

完整打包需要 JDK 17、Python 3、Android SDK Platform 37.0 / Build Tools 36.0.0 和本机 Android debug keystore。配置 JAVA_HOME 和 ANDROID_HOME（或在 local.properties 中设置 sdk.dir），运行 `./build.ps1`。脚本重建附属模块、嵌入 APK，并校验成品中的 ZIP 与独立 ZIP 逐字节一致。可用 `-Python` 指定解释器。

主 APK 和附属模块共用 version.properties。APK 仅构建 arm64-v8a，Release 启用 R8 与资源压缩。单独构建附属模块可配置 JAVA_HOME 和 ANDROID_HOME 后运行 `python -B companion/build_combined.py`，输出位于 `build/Coogle-Companion-<版本号>.zip`。

正式版主 APK 构建前请将 COOGLE_SIGNING_PROPERTIES 指向仓库外的签名配置，提供 signing.storeFile、signing.storePassword、signing.keyAlias 和 signing.keyPassword。build.ps1 会核对正式版证书。调试密钥仅用于本地调试和静态资源覆盖包。
