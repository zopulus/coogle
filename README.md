# Coogle

让国行版ColorOS更加Google，适配ColorOS16与ColorOS17。

## 功能

- **Hey Google**：补全国行系统的 Google 语音唤醒支持。
- **Google 智能镜头**：补全「说话」与「创建」、快捷键智能镜头及相机相册智能镜头入口。
- **系统导航方式**：补全设置中的导航选项，支持圈定即搜（含实时翻译）和左/右下角向内滑动呼出数字助理。
- **Google 搜索框**：启用桌面底部 Google 搜索框。
- **Google 钱包**：支持双击电源键呼出 Google 钱包卡片，需将 Google 钱包设置为默认付款应用。
- **Android Auto**：通过附属模块按需将完整版 Android Auto 固化为特权系统应用，并补全车载投屏权限配置与「连接与共享」原生入口。
- **实时字幕**：通过附属模块按需将用户安装的 Android System Intelligence 与 Private Compute Services 固化为特权系统应用，补全系统角色授权、音量条下方开关及控制中心磁贴。
- **锁屏快捷入口**：补全 Google 数字助理（支持原生 Gemini 图标）、电子钱包、扫描二维码和家居控制。
- **控制中心**：补全原生钱包、二维码扫描入口。
- **移除 GMS 对国行的使用限制**：移除国行 GMS 限制标记。
- **设置底部显示 Google 服务**：补全系统设置底部及顶层 Google 服务入口。
- **Google 隐私保护**（测试功能）可分别限制 Google 相关应用读取真实定位、网络环境和手机号码。三项默认关闭，可在「设置 → 其他设置」中按需开启。
- **作用域自检**：自动检测已启用功能的 LSPosed 缺失作用域并支持一键补全。

## Coogle 附属模块

整合 Google 系统应用固化、Android Auto 与实时字幕组件按需特权固化、Hotword 注册组件和 DSP 唤醒支持（兼容 KernelSU 常规挂载、Hybrid Mount、NoMount 与 `late-load` 模式）。

可在应用主页或设置页独立管理附属模块安装与更新，开启 Hey Google、Android Auto 或实时字幕时自动同步附属模块组件配置。

Google 固化默认开启，语音组件、Android Auto 与实时字幕固化由应用内对应开关同步控制；关闭开关后，重启即停止挂载对应可选组件。首次安装时可选组件默认关闭，避免未与开关同步就执行挂载。

## 致谢

部分代码参考 [ONextBox](https://github.com/MiToverG422/ONextBox) 和 [LuckyTool](https://github.com/luckyzyx/LuckyTool)。

UI 设计参考 [KernelSU](https://github.com/tiann/KernelSU) 和 [LSPosed](https://github.com/LSPosed/LSPosed)，COUI 风格界面使用 [COUI](https://github.com/suqi8/coui) 组件库。

感谢以上项目的开发者与贡献者。

作者：**zopulus**\
开源协议：**GPL-3.0**
