# 音源规则更新与音质调研

vc19 实施进度：已接入有限 HTTP/JSON 自定义来源、手工配置与自建订阅清单，搜索/播放解析/歌词可按独立能力配置，提供规则校验、应用与回退，以及 APK 下载和系统安装。操作与可运行示例见 `SELF-HOSTED-SOURCES.md`。下文保留 vc18 调研与架构依据；任意脚本、Dex 扩展及内置平台协议的远程替换不在 v1 范围。

调研日期为 2026-11-20，代码基线为 AeMusic vc17。目标是让用户通过手填、订阅或自己的服务修复易变的搜索、歌词和播放解析，同时能看清当前真正播放的音质。vc18 实施范围为横滑边界和已确认的解析、音质缓存问题，更新服务器及规则订阅属于本稿的后续方案。

## 当前问题与本轮修复

- 切换音质已经调用重新解析。旧实现默认优先使用任意完整缓存，选择高音质后重播可能仍用旧缓存，在线失败回缓存时也缺少原因说明。本轮让显式 High/Lossless 优先在线请求，失败后使用完整缓存并给出失败类型。Auto/Standard 沿用缓存优先。手动重复点击同档可以重新请求。
- 账号变化曾只清换源搜索缓存，已解析播放地址继续可复用。本轮将账号变化接到播放解析失效，同步清除旧替换源身份。
- 自动换源曾固定用 High，候选缓存也没有音质维度。本轮把当前偏好传入自动与手动换源，候选缓存按音质隔离。
- B 站原实现已经读取普通、Dolby 与 FLAC 三种响应，但将 Dolby 也标为无损，普通音轨统一显示 DASH。本轮区分音轨类型，保留 ID、实际 bandwidth、codec，显式 High 优先高码率 AAC，Lossless 优先真正 FLAC，缺失或探测失败时显示回落信息。
- 播放请求采用本机 WBI 签名、缓存导航口令、签名失效时刷新一次。无法获取口令或 WBI 响应不可用时保留旧请求路径，并记录兼容回退。会员 Cookie 仍由本机原生账号模块提供。
- 横向子区块的剩余位移和惯性由各自边界消费，纵向余量继续传递。应用到 21 处 horizontalScroll 和 4 处 LazyRow，根页面的独立切页手势继续可用。

公开匿名样例 BV17x411w7KC 在当前电脑的 view 请求返回 HTTP 412。本轮没有读取私人 Cookie，也没有验证该账号的会员可用音轨。确定性验证使用本机签名向量、三类音轨响应夹具、缓存回退和滚动余量测试。真机拖动、实际解码及会员曲目需装机确认。

## GitHub 当前可参考的实现

| 项目 | 维护证据 | 与本需求相关的实现 |
| --- | --- | --- |
| PiliPlus | 默认分支提交 217fb54f，2026-11-14 | 播放请求用 WBI，模型汇集 AAC、Dolby 和 FLAC 音轨，以明确等级选择。30255/30250 为 Dolby，30251 为 Hi-Res，按实际 bandwidth 显示码率 |
| bilimiao2 | 默认分支提交 9941433f，2026-11-19 | 播放先尝试 App gRPC，再走 Web，解析流程与账号、请求协议相互配合 |
| MusicFree | 默认分支提交 d118b18，2026-06-20 | JS 插件实现 search、getMediaSource、getLyric，userVariables 支持用户参数，srcUrl 和订阅支持独立更新 |
| LX Music | 默认分支提交 323e4ba，2026-11-07 | 自定义源声明支持的音质和 musicUrl 动作，宿主传入目标音质后取得 URL。其自定义源没有把所有搜索功能一并插件化 |
| Any Listen | dev 提交 b14acd8，2026-11-19 | 扩展 manifest、能力授权、在线 JSON 目录，Web 服务可自托管 |
| Echo | compose 分支提交 2c5bb4d，2026-10-30 UTC | 既有 Android 主线用 APK/Dex 扩展，区分音乐与歌词能力，主线更新器依赖 GitHub Releases，Compose 分支正在重做 |

以上维护日期是所查分支的提交时间。SocialSisterYi 原 API-collect 与 BBDown 原仓库已归档，使用它们的历史信息时需核对后续维护者及实际客户端。

B 站 qn 是视频清晰度参数，音频应从返回的音轨中选择。会员身份、该稿件提供的音轨、有效会话、请求解析、设备解码共同决定实际结果。会员账号播放只有 AAC 音轨的稿件，依然会得到 AAC。容器 audio/mp4 同时可能装 AAC、FLAC 或 Dolby，不能仅凭容器判断编码。当前“无损”偏好应表达请求优先级，界面同时呈现最终音轨及回落原因。

## 三种可行路线

| 路线 | 能独立修什么 | 维护代价 |
| --- | --- | --- |
| 手填接口地址 | 域名迁移、固定接口路径、可选参数 | 最容易起步，响应结构或签名变化仍需实现支持 |
| 数据规则加 HTTP 适配服务（推荐） | URL、方法、参数、字段映射和音质声明通过规则更新，复杂签名或多步骤请求由自建服务承担 | 复用 Kotlin Provider，客户端只需有限规则解释和稳定服务协议。普通规则订阅只需要静态文件托管 |
| JS / Dex 可执行插件 | 可更换复杂解析代码，能力接近 MusicFree 或 Echo | 需要执行环境、宿主接口兼容和扩展权限管理，开发及更新兼容成本更高 |

推荐第二条。简单接口使用数据规则，复杂适配交给选用的服务。无自建服务的用户继续走内置 Provider 或维护者发布的规则。维护者可用静态 HTTPS 文件提供消息、APK 元数据和规则列表，局域网用户可托管相同文件。只有需要服务端解析的源才启动对应服务。

## 推荐的数据流

1. 用户选择“内置源、手工配置、订阅规则、自建适配器”之一，配置项在同一个来源管理页查看。搜索、歌词、播放各有独立能力开关、地址、测试和优先级。
2. App 向用户选择的更新入口获取清单。清单只描述消息、APK 版本和规则版本，普通检查无需上传歌曲、搜索词或平台 Cookie。
3. 规则描述请求模板、参数、响应字段映射、支持音质、超时、原始站点与鉴权范围。规则无法表达的过程由 HTTP 适配器提供统一 search、resolve、lyrics 契约。
4. 平台账号默认由原生模块保管。静态更新入口不接收平台 Cookie，配置源也不会自动继承所有平台凭据。需要账号的自建适配器使用单独的服务账号配置，并在界面显示请求会送往哪个地址。
5. 音频默认从源站 CDN 拉取，适配器返回 URL、必要请求头、过期时间和实际音质。若用户选择媒体中转，界面明确显示实际中转地址。来源身份采用稳定 namespace 和 track ID，接口地址变化不重建收藏与歌单。
6. 手工覆盖值优先于订阅值。订阅更新保留本地覆盖，用户可以单独恢复某一项的订阅默认值。

本机服务器指运行在当前手机的服务时可用 loopback，运行在电脑的服务器使用手机可达的局域网地址。云服务器与局域网服务器使用相同协议。更新清单与解析服务可共享一个域名，也可分别配置。

## 更新入口和清单

设置页建议新增“更新与来源”。第一屏提供“检查更新”“更新音源规则”“来源管理”，并显示实际服务器、上次检查、当前 APK/规则版本和可恢复版本。无可用服务器时沿用已安装规则，失败不能使现有播放失效。

清单建议有 schemaVersion、channel、generatedAt、消息列表、apk、ruleBundles。APK 子项含 versionCode、versionName、包名、下载 URL、SHA256、签名证书标识、最低系统及更新说明。规则子项含稳定 ID、revision、最低 App 版本、能力列表、内容地址和摘要。App、规则、服务协议分别版本化。

公网发布时对规则与清单采用可验证的发布身份，例如固定公钥签名。SHA256 校验内容完整性，发布身份需要独立的可信来源。用户自建地址由用户配置为信任入口。下载 APK 后仍由系统完成安装确认及应用签名检查，更新器检查包名和版本，给出可安装状态。

规则更新分下载、校验、试运行和应用。保存最近一次已验证版本，以单次持久化切换激活版本，失败时能恢复。试运行只验证结构和已授权的样例请求，避免自动批量搜索。新增未知 schema 或签名算法时显示需要的 App 版本，继续使用可用版本。

## 服务端最小协议

| 能力 | 输入 | 输出 |
| --- | --- | --- |
| search | source、query、page、pageSize | 稳定曲目 ID、标题/艺人/专辑/时长/封面、hasMore、部分失败状态 |
| resolve | source、trackId、partId、requestedQuality | URL、备用地址、必要请求头、expiresAt、audioId、codec、bitrate、实际档位、回落原因 |
| lyrics | source、trackId、可选匹配信息 | 定时/纯文本歌词、来源、匹配状态、可选偏移 |
| capabilities | 服务协议版本 | 支持的能力、可请求音质和鉴权方式 |
| health | 轻量检查 | 版本和可用性，实际歌曲能否解析仍由 resolve 判断 |

受限映射规则仅使用明确的 JSON 字段路径、常量和模板变量。签名辅助采用有版本的原生能力名。首次实现可覆盖一类通用 JSON HTTP 服务，接口地址、字段映射和能力均可手填或订阅，随后逐源扩展。请求时保留超时、取消、响应上限和错误范围，远端规则更新不能改写已保存的平台账号或本地文件。

## 建议实施次序

先交付 vc18 的边界手势和音质修复，利用目标档位、最终音轨、实际来源及完整缓存回落提示定位问题。接着实现“更新与来源”的本地配置与统一 HTTP Provider，用户手填接口即可使用。随后增加静态清单订阅、规则比较、试运行及回退，再让同一入口展示 APK 和消息更新。服务模板与客户端协议同步版本化，以真实兼容需求决定是否引入可执行插件。

## 原始来源

- [AeMusic 上游当前提交](https://github.com/w0nderful666/AeMusic/commit/760a5482a6c3cfde8aeda44457e6b00266a84242)
- [PiliPlus 请求实现](https://github.com/bggRGjQaUbCoE/PiliPlus/blob/217fb54f51f6764176319bbdedab2a7522d75401/lib/http/video.dart)，[音质定义](https://github.com/bggRGjQaUbCoE/PiliPlus/blob/217fb54f51f6764176319bbdedab2a7522d75401/lib/models/common/video/audio_quality.dart)
- [bilimiao2 播放实现](https://github.com/10miaomiao/bilimiao2/blob/9941433f0c9549cf2116464a74c7d227a8303f03/bilimiao-comm/src/commonMain/kotlin/com/a10miaomiao/bilimiao/comm/apis/PlayerAPI.kt)
- [yt-dlp B 站解析](https://github.com/yt-dlp/yt-dlp/blob/master/yt_dlp/extractor/bilibili.py)
- [MusicFree 插件契约](https://github.com/maotoumao/MusicFree/blob/master/src/types/plugin.d.ts)，[插件管理](https://github.com/maotoumao/MusicFree/blob/master/src/core/pluginManager/index.ts)
- [LX 自定义源](https://lxmusic.toside.cn/desktop/custom-source)，[类型契约](https://github.com/lyswhut/lx-music-desktop/blob/master/src/common/types/user_api.d.ts)
- [Any Listen 自托管与扩展](https://github.com/any-listen/any-listen#web-version)
- [Echo 开发分支](https://github.com/brahmkshatriya/echo/tree/compose)，[主线动态加载](https://github.com/brahmkshatriya/echo/blob/main/app/src/main/java/dev/brahmkshatriya/echo/extensions/repo/DexLoader.kt)
- [WBI 协议与测试向量](https://github.com/bilibili-plugins/bilibili-api-collect/blob/master/docs/misc/sign/wbi.md)
- [Android 嵌套滚动](https://developer.android.com/develop/ui/compose/touch-input/scroll/scroll-modifiers)，[嵌套滚动节点源码](https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/input/nestedscroll/NestedScrollNode.kt)
