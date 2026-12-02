# AeMusic (吟光音乐)

<p align="center">
  <strong>一款基于 Jetpack Compose、Material 3、Media3 与自定义 Liquid Glass 视效构建的 Android 音乐播放器。</strong>
</p>

<p align="center">
  <a href="README.md">English</a> · 简体中文 · <a href="CHANGELOG.md">更新日志</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-v0.3.3-blue.svg" alt="Android Version" />
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-green.svg" alt="Platform" />
  <img src="https://img.shields.io/badge/Language-Kotlin%202.x-purple.svg" alt="Languages" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-blue.svg" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Core-Media3%20ExoPlayer-orange.svg" alt="Media3" />
  <img src="https://img.shields.io/badge/Security-Android%20Keystore%20AES--GCM-red.svg" alt="Security" />
  <img src="https://img.shields.io/badge/License-Apache%202.0-lightgrey.svg" alt="License" />
</p>

---

> [!IMPORTANT]
> **当前版本说明**
>
> AeMusic `v0.3.3`为公开预览阶段版本，适用于架构验证与社区交流。不同 Android 系统版本、设备与定制 ROM 上可能存在差异，实验性第三方平台兼容性接口亦可能随上游调整而变化。

## 🌟 核心特性

### 🎨 Material 3、Liquid Glass 与细腻动效
- **Material 3 原生设计**：基于 Jetpack Compose 构建，支持浅色、深色、OLED 纯黑模式与随专辑封面动态生成的全局配色。
- **实验性 Liquid Glass 玻璃质感**：支持切换高光边缘、模糊折射与柔和阴影效果。
- **全链路圆形旋转 CD 模式**：基于纯 2D Skia 圆心绘图的旋转 CD，在播放器封面、底部 Dock 与预测性返回共享转场间保持一致正圆，兼容老旧机型与低版本系统。
- **防误触与封面工具**：返回转场收尾防穿透点击保护；取消红心收藏二次确认；支持开启长按封面全屏预览并保存原图至相册（`Pictures/AeMusic`），以及在线多源封面替换。

### 🎵 本地曲库与实验性多源聚合
- **本地音乐与私有云**：支持系统媒体库扫描、**WebDAV** 个人存储与 **Navidrome / Subsonic** 自建服务。
- **实验性第三方音源**：
  - **网易云音乐**：支持账号凭据登录、歌单与每日推荐及可用音频流解析。
  - **哔哩哔哩 (Bilibili)**：支持音乐区探索、分 P（`#p=`）独立缓存标识、`qn=127`/`64` 音质档位、真实 `deadline=` 有效期识别及 CDN 节点优选。
  - **QQ 音乐与咪咕音乐**：支持跨源聚合搜歌、多源歌词匹配及可用音频流解析。
- **极速并发换源与疑似非原版提示**：
  - 按候选解析完成顺序实时上报，优先选用干净原版音轨，不被慢请求拖累。
  - 自动识别疑似 **翻唱 (Cover) / 现场 (Live) / Remix / 伴奏 / 变速 / 歌手或时长不匹配** 候选并标出原因，手动切换时需二次确认以防误选。

> [!CAUTION]
> 第三方 Provider 属于兼容性与技术研究功能，并非对应平台的官方客户端或官方 SDK。请在使用时遵守所在地法律法规与对应平台的服务条款、版权规范及账号规则。

### 🔊 音质保护、离线缓存与响度均衡
- **完整缓存优先起播**：私有 Media3 缓存（64 MiB – 16 GiB 可调）在完整缓存后断网秒开播放；切高音质或换源时自动固定保护旧缓存，失败时安全回退；分 P 与私有云账号作用域缓存严格隔离。
- **真 ReplayGain / R128 + PCM16 动态响度均衡**：优先读取 ID3 `TXXX`、FLAC/Vorbis、Opus `R128_*` 与 M4A 响度标签，无标签流自动回退立体声对称 PCM16 软限幅均衡，可在播放页「更多 / 夜间」查看当前模式与实时切换。
- **夜间低音量与睡眠定时**：支持 −80 到 0 dB 以 0.1 dB 微调衰减，以及到时暂停、播完本曲或退出服务的睡眠定时器。

### ✂️ 歌单扩展、离线合辑、实时队列与无感备份
- **本地与已缓存合并歌单 & 曲库实时队列**：新增「本地与已缓存」系统合辑，统一整合本地音频与已完整缓存的在线歌曲（支持筛选与歌单内排序）；曲库页下方实时同步「当前播放队列」，支持左右滑移出（带 5 秒撤销）与按住右侧手柄拖动排序；歌单页支持展开 9 格视图与高频访问靠前。
- **队列分页**：曲库和播放器队列支持每页 25、50（默认）、100 首或全部显示，可向前后加载并定位当前曲目。
- **发现广场与歌单快捷管理**：发现页排行榜与歌单广场支持常逛靠前排序、页内三列展开、长按卡片与详情右上角管理按钮（改名、选用第一首封面、加入曲库或复制到本地可编辑歌单）；首页快捷歌单扩容至 9 个，收藏/本地预览精简至 5 首并直跳对应歌单。
- **单曲跳过片头片尾**：在不改动主播放界面的前提下，通过长按歌曲菜单或播放页「更多 → 跳过片头片尾」自定义起止裁剪点（最小有效区间 3 秒，支持“设为当前时间”与试听，并兼容单曲循环及“设置 → 歌曲合并与自定义名称”总览管理）。
- **零凭据完整设备迁移备份**：SAF 本地 `.json` 导入导出与 WebDAV 全量同步支持歌单、自定义歌名与封面、跳过片头片尾、播放次数统计、听歌/响度/睡眠定时偏好、歌词偏移、搜歌偏好、歌单排序/访问习惯与 `PortableTrackId`（所有密码与 Cookie 仍仅由 Keystore 本地加密保管）。

### 🔐 隐私与安全
- **Android Keystore 加密存储**：已保存的平台 Cookie、Token 与云端密码在设备本地采用 AES-GCM（Keystore 不可导出密钥）加密。
- **无维护者中转服务器**：项目不运营任何媒体中转或凭据收集服务器，所有请求均由用户设备直接发往目标平台或个人配置的服务器。

---

## 🏗️ 工程架构

```text
app/src/main/java/com/aemusic/
├── app/                   # Application 与全局依赖装配
├── core/
│   ├── backup/            # JSON 备份导出、导入预览与恢复
│   ├── cloud/             # WebDAV / Navidrome 云端访问
│   ├── data/              # 曲库合并、PortableTrackIdentity 与智能去重
│   ├── database/          # Room 数据库、DAO 与迁移
│   ├── diagnostics/       # 运行时诊断日志
│   ├── model/             # 领域模型
│   └── network/           # OkHttp 网络与音频标签 / ReplayGain 解析
├── design/                # Compose UI、Liquid Glass、图标与主题
├── feature/               # 首页 / 曲库 / 播放器 / 歌单 / 搜索 / 设置 / 外壳路由
├── playback/              # Media3 服务、PlaybackConnection、响度均衡与缓存控制
└── provider/              # 多源契约、网易云 / B 站 / QQ / 咪咕 / 酷我与多源歌词
```

---

## 🚀 构建与测试

### 环境要求
- **JDK**：17 或更高版本
- **Android SDK**：`compileSdk` / `targetSdk` 37，`minSdk` 26

### 常用命令

```bash
git clone https://github.com/w0nderful666/AeMusic.git
cd AeMusic

# Android 单元测试与严格 Lint 检查（警告视为错误）
./gradlew testDebugUnitTest lintDebug

# 构建 Android APK
./gradlew assembleDebug
./gradlew assembleInternal
```

常见构建产物路径：
- Debug 包：`app/build/outputs/apk/debug/AeMusic-v0.3.3-debug.apk`
- R8 Internal 包：`app/build/outputs/apk/internal/AeMusic-v0.3.3-internal.apk`

### GitHub Actions 自动化验证
每次推送至 `main`、发起针对 `main` 的 Pull Request 或手动触发时，CI 将依次执行：
- **`verify`**：运行 Android `testDebugUnitTest` 与 `lintDebug`
- **`build`**：生成 `Debug` 与启用 R8 / 资源裁剪的 `Internal` 安装包

> [!NOTE]
> 公开仓库不包含任何正式生产签名密钥。如需发布正式版本，请自行生成并妥善保管 Release Keystore，切勿提交至仓库。

---

## 🤝 贡献与安全说明

欢迎提交 Issue 与 Pull Request。修改或新增第三方 Provider、调整版本号前，请先阅读 [CONTRIBUTING.md](CONTRIBUTING.md)；如报告涉及账号凭据或网络加载的安全隐患，请遵循 [SECURITY.md](SECURITY.md)，切勿在公开页面贴出真实 Cookie、密码或敏感 Token。

---

## ⚠️ 免责声明

在编译、使用、修改或分发本项目前，请先完整阅读 [DISCLAIMER.md](DISCLAIMER.md)：
1. AeMusic 为独立开源项目，与网易云音乐、哔哩哔哩、QQ 音乐、咪咕音乐、酷我音乐等任何第三方平台无隶属或背书关系。
2. 所有音频、视频、歌词、封面、商标及账号权益均归原权利人及对应平台所有。
3. 项目维护者不运营任何媒体代理、中转或账号凭据收集服务器。
4. 兼容性音源依赖第三方公开/客户端接口，可能随时变更或失效。
5. 权利人或平台方如认为相关代码或文档存在疑问，可通过仓库公开渠道联系核验处理。

---

## 📄 开源许可证

AeMusic 自有源代码基于 [Apache License 2.0](LICENSE) 开源；该许可证不代表对第三方媒体内容、API、商标或商业服务的任何授权。
