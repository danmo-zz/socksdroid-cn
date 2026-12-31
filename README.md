# SocksDroid CN

SocksDroid CN 是一个面向 Android 5.0 及以上系统的 SOCKS5 代理客户端，基于 Android `VpnService` 工作。它可以把指定应用的网络流量转发到用户自行配置的 SOCKS5 服务器，同时让其他应用继续使用原有网络。

> **二改说明**：本仓库是基于上游 SocksDroid 的非官方修改版，并非原作者发布的官方版本。
>
> - 原项目作者：[PeterCxy](https://github.com/PeterCxy)，原仓库：[PeterCxy/SocksDroid](https://github.com/PeterCxy/SocksDroid)
> - 本仓库 Fork 自维护版：[bndeff/socksdroid](https://github.com/bndeff/socksdroid)，该维护版在原项目基础上适配了较新的 Android 设备
> - 本仓库维护者：[danmo-zz](https://github.com/danmo-zz)

## 主要功能

- 连接用户自行配置的 SOCKS5 服务器
- 支持服务器地址、端口及用户名/密码认证
- 支持多配置文件，可保存不同的代理设置
- 支持分应用代理，只让指定应用走代理
- 支持绕过模式，让指定应用不走代理、其余应用走代理
- 基于 Android `VpnService`，无需 Root

## 本修改版的改动

相较于上游维护版，本仓库主要增加了以下内容：

- 简体中文界面汉化
- Android 快捷设置磁贴，可在 vivo 等设备的控制中心添加 SocksDroid 开关
- 磁贴可直接开启或关闭默认配置文件的代理，并显示当前状态
- 使用固定签名构建 APK，后续版本可覆盖安装并保留应用配置
- 升级 Gradle 版本，以兼容 JDK 17 和 GitHub Actions 构建环境

## 使用方法

1. 安装 APK 后打开 SocksDroid。
2. 填写 SOCKS5 服务器地址、端口，以及服务器要求的用户名和密码。
3. 如需只代理部分应用，在高级设置中开启“分应用代理”，并添加目标应用的包名。
4. 返回主界面开启代理，首次使用时按系统提示授予 VPN 权限。
5. 如需控制中心开关，在系统控制中心的编辑界面添加 SocksDroid 磁贴。

本项目只提供 SOCKS5 客户端，不提供代理服务器、节点或账号。如需海外静态住宅 IP，可以去 [PepeIP](https://app.pepeip.com/login?ref=CS5E) 看看（推广链接）。

## 构建

仓库包含 GitHub Actions 工作流，可在 `dev` 或 `master` 分支推送后自动构建 APK，并将构建产物上传为 Actions Artifact。

本地构建需要 JDK 17 和 Android SDK 31：

```bash
chmod +x gradlew
./gradlew assembleDebug
```

## 许可证与致谢

本项目遵循 [GNU General Public License v3.0](LICENSE)。修改和再发布时请保留原作者署名、许可证文本，并明确标注修改内容。

感谢 PeterCxy 创建 SocksDroid，也感谢 bndeff 对现代 Android 设备的维护适配。

本软件按原样提供，不附带任何担保。使用代理服务时，请遵守所在地区法律法规及目标服务的条款。
