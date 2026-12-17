# 超级TV（zhiboApk）

面向创维电视（酷开系统，Android 6.0 / API 23）的电视直播 APK，支持央视、卫视、地方台直播与遥控器换台。

- 安装包：[zhiboApk.apk](zhiboApk.apk)
- 已验证源列表：[confirmed-sources.m3u](confirmed-sources.m3u)
- 应用显示名称：`超级TV`
- 应用包名：`com.zhiboapk.tv`
- 版本：`1.9`
- 最低系统：Android 6.0（API 23）
- 技术栈：Java + AndroidX + Media3 / ExoPlayer 1.4.1

## 功能

- 内置 350 个频道、584 条播放线路，按央视、卫视、教育、央视付费和各省市分类
- 首次进入频道时并行探测全部候选线路：实测 HLS 首个媒体分片的下载速度和起播耗时，按结果重新排序，优先播放本机当前网络下的最佳线路
- 正常播放成功后记住该频道的优选线路；下次切换回该频道时直接优先加载上次的优选线路，跳过测速
- 探测失败或实际播放失败的线路冷却 5 分钟，后续重新选线时优先避开；播放成功后解除冷却
- 频道自动线路容错：起播 15 秒超时、播放报错、无视频画面时按实测排序自动切换下一条线路
- 播放中连续缓冲超过 10 秒，先重试当前线路；仍无法恢复时自动切换下一条线路
- 同一线路临时失败时先重试一次
- 纯音频线路自动跳过，避免黑屏
- 遥控器上下键换台、左右键切换当前频道线路
- 频道列表左侧固定分类栏，上下列表即时筛选，当前分类和播放频道高亮
- 分类栏与频道列表左右切换，无需进入弹窗即可快速更换大类
- 记住上次观看的频道和分类
- 全屏播放、保持屏幕常亮
- 顶部频道信息和底部操作提示在 10 秒无操作后自动隐藏；换台、切换线路或按菜单键时重新显示
- 内置诊断面板，可查看编码、分辨率、缓冲次数、丢帧、估计带宽和最近异常

## 遥控器操作

| 按键 | 列表关闭时 | 列表打开时 |
|---|---|---|
| 上 / 下 | 切换频道 | 在分类栏或频道列表中上下选择 |
| 左 / 右 | 切换当前频道的线路 | 在分类栏与频道列表之间切换 |
| 确定 / 回车 | 打开频道列表 | 分类栏：进入频道列表；频道列表：播放选中频道 |
| 菜单 | 显示频道列表 | 隐藏频道列表 |
| 信息 / 数字 0 | 显示或隐藏诊断信息 | 显示或隐藏诊断信息 |
| 返回 | 连按两次退出 | 关闭频道列表 |

按菜单键打开频道列表后，左侧常驻分类栏。按左键进入分类栏，上下键移动时频道列表会立即按该分类刷新；按右键或确定回到频道列表，上下选择频道后按确定播放。分类包括：全部、央视、卫视、教育、央视付费、天津、河北、山西、内蒙古、辽宁、吉林、黑龙江、江苏、浙江、安徽、福建、山东、河南、湖北、湖南、广东、广西、重庆、四川、贵州、云南、甘肃、新疆、其他。

## 智能选线

首次进入某频道，或者上次的优选线路已不可用时，App 会在本机当前网络下做一次快速实测：

- 对所有候选线路并行探测：读取 HLS 主清单、子清单，并下载首个媒体分片的前 128KB 作为测速样本
- 记录每条线路的起播耗时和样本下载速度，优先选择视频线路、速度更高且起播更快的线路
- 按实测结果重新排列该频道的线路顺序：线路 `1` 即本次最佳线路，后续自动换线也按这个顺序回退
- 单项探测最多等待 4 秒；如果全部探测失败或超时，则回退到原线路并沿用原来的超时重试逻辑
- 实际播放中发生起播超时、播放错误、缓冲重试失败或纯音频线路时，该线路冷却 5 分钟，后续重新选线时降低优先级；冷却记录会保存，重启应用后仍生效；一旦正常出画面则解除冷却
- 线路正常出画面后写入本机记忆。下次切换到该频道（包括重启应用后）会直接优先加载上次的优选线路，跳过探测等待；如果记忆线路之后进入冷却或已不在列表中，会自动回到实测选线流程

![正在优选线路](docs/screenshots/selecting.png)

“最佳”是当前时刻、当前电视网络下的实测结果。直播源会波动，所以选出最佳线路后仍保留播放中的重试、换线和诊断机制。

## 诊断信息

播放时按遥控器“信息”键或数字键 `0`，右上角会显示/隐藏诊断面板，包含：

- 当前频道、线路序号和源主机
- 本次选线摘要：探测几条、成功几条、是否已按实测速度排序
- 视频编码（H.264/H.265 等）、分辨率、码率
- 本频道累计缓冲次数、播放中缓冲次数、最长/当前缓冲时间
- 丢帧数量、ExoPlayer 估计带宽
- 最近异常原因：起播超时、播放缓冲超时、播放器错误代码等

缓冲、卡顿和自动重试事件也会写入 `files/zhibo.log`（`bufferStart`、`bufferEnd`、`stall timeout` 等），方便进一步区分源/网络问题和解码问题。

判断建议：

- 缓冲次数多、估计带宽长期低于视频码率，且没有播放错误 → 优先判断为源或网络问题。
- 出现 `ERROR_CODE_DECODER_*`、`ERROR_CODE_DECODING_*` 等错误 → 优先判断为编码/解码兼容问题。
- 丢帧数持续增长但带宽充足 → 检查解码性能或 4K/高码率播放能力。

![诊断信息](docs/screenshots/diagnostics.png)

## 应用图标

![超级TV 应用图标](docs/screenshots/app-icon.png)

图标为原创设计，参考了奇异果TV的清新绿紫配色、白色电视轮廓和叶片元素，但重新绘制，不使用其原始素材或商标。图标采用简洁的扁平色块，去掉细碎纹理和软阴影；各密度图标按 128dp 高分辨率生成，本机 240dpi 的 hdpi 图标为 192px，避免电视桌面放大后发虚。

![Android TV 横幅](docs/screenshots/tv-banner.png)

电视安装后的名称和图标（重启电视刷新启动器缓存后）：

![电视应用列表](docs/screenshots/tv-app-list.png)

## 截图

操作后顶部频道信息与底部提示显示，10 秒无操作自动隐藏：

![提示显示](docs/screenshots/overlay-shown.png)

![10 秒无操作后自动隐藏](docs/screenshots/overlay-hidden.png)

![CCTV-1 播放](docs/screenshots/play-cctv1.png)

分类栏获得焦点，上下移动即时切换分类：

![分类栏筛选](docs/screenshots/category-list.png)

![频道列表与左侧分类栏](docs/screenshots/channel-list.png)

## 安装

电视已开启 ADB，电脑与电视在同一局域网时：

```bash
adb connect 192.168.31.49:5555
adb install -r zhiboApk.apk
```

也可以把 `zhiboApk.apk` 拷贝到 U 盘，在电视上通过文件管理器安装。

## 直播源说明

本项目没有使用 topy.tv 的接口。当前 `channels.m3u` 由公开的 GitHub IPTV 项目整理而来：

- [CCSH/IPTV](https://github.com/CCSH/IPTV)
- [Guovin/iptv-api](https://github.com/Guovin/iptv-api)
- [imDazui/Tvlist-awesome-m3u-m3u8](https://github.com/imDazui/Tvlist-awesome-m3u-m3u8)
- [BigBigGrandG/IPTV-URL](https://github.com/BigBigGrandG/IPTV-URL)
- [iptv-org/iptv](https://github.com/iptv-org/iptv)

已做过的验证：

1. 从候选列表抽取 1358 条地址，663 条返回了有效 HLS 清单。
2. 在电视端对 355 个频道、727 条候选线路做“主清单 → 子清单 → 媒体分片”深度扫描：628 条通过。
3. 最终每个频道最多保留 4 条电视端验证通过的线路，共 350 个频道、584 条线路。

公开免费源可能随时失效或变更。App 内置了选台实测优选线路、按实测排序回退、多线路自动切换、同线路重试、15 秒起播超时、播放中缓冲 10 秒自动重试/换线和纯音频线路跳过；如果某频道仍然看不了，可按左右键手动换线，或稍后重新生成播放列表。

## 项目结构

```text
zhiboApk/
├─ app/
│  ├─ src/main/assets/channels.m3u          # 内置直播列表
│  ├─ src/main/java/com/zhiboapk/tv/
│  │  ├─ MainActivity.java                  # 播放器、频道列表、遥控器交互
│  │  ├─ M3uParser.java                     # M3U 解析与多线路合并
│  │  ├─ SourceProbe.java                   # 选台时的线路测速与排序
│  │  ├─ SourceScanner.java                 # 隐藏的电视端源扫描诊断
│  │  ├─ Channel.java / StreamSource.java   # 数据模型
│  │  ├─ CategoryAdapter.java               # 左侧分类栏适配器
│  │  └─ ChannelAdapter.java                # 频道列表适配器
│  └─ src/main/res/                         # TV UI 资源
├─ tools/                                   # 源抓取验证脚本、扫描结果、图标生成脚本
├─ confirmed-sources.m3u                    # 电视端验证通过的源列表
└─ zhiboApk.apk                             # 最终安装包
```

## 构建

环境：JDK 17、Android SDK Platform 34、Build-Tools 34.0.0、Gradle 8.7。

```bash
gradle assembleRelease
```

正式版使用本地调试签名，方便电视侧载安装。

## 诊断模式（开发者）

App 内置隐藏的源扫描模式，可在电视上重新验证 `assets/channels.m3u` 的每条线路：

```bash
adb shell am start -n com.zhiboapk.tv/.MainActivity --ez scan_sources true
```

扫描结果写入应用内部文件 `files/scan.log`。Debug 版本可通过下面命令取出：

```bash
adb shell run-as com.zhiboapk.tv cat files/scan.log
```

播放诊断日志写入 `files/zhibo.log`，包含每次起播、切源、超时、错误及视频分辨率信息。

## 免责声明

本项目仅用于个人学习和技术测试，不提供、不存储任何直播流内容。所有直播流均来自互联网公开资源，版权归原广播机构或权利人所有。请遵守当地法律法规，不要用于商业用途。
