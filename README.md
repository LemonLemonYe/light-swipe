# 轻滑助手

在 Android 手机上看短剧时，轻滑助手可以识别广告的上滑提示，等待倒计时结束，再向上滑一次。支持竖屏和横屏，适用于 Android 11 及以上的 ARM64 手机。

**[下载 1.6.6 APK 与校验文件](https://github.com/LemonLemonYe/light-swipe/releases/tag/v1.6.6)** · [iQOO 安装与后台设置](docs/installation.md) · [更新记录](CHANGELOG.md)

## 开始使用

1. 安装 APK。已安装旧版的用户可直接覆盖升级。
2. 在首页选择看剧应用。红果、抖音有固定入口，其他已安装应用可以加星标，加入常用列表。
3. 点「开启上滑辅助」，在系统设置中授权后回首页点「开始辅助」。打开目标应用，保持亮屏并全屏播放。
4. 看剧时点悬浮框可暂停或继续。回助手首页点球心「停止辅助」。在「设置 → 悬浮外观」可调整尺寸、颜色和透明度。
5. 在「规则 → 倒计时识别范围」选择「智能区域」或「原有识别范围」。新安装默认智能区域，已有设置的用户覆盖升级后保留原有范围。

屏幕文字识别在本机完成。反馈由用户主动发送，使用统计开关在「设置 → 更多」。每个应用独立保存广告规则。

## 实际界面

| 竖屏首页 | 切换应用与管理常用 |
| --- | --- |
| <img src="docs/screenshots/首页竖屏.png" width="225" alt="竖屏首页"> | <img src="docs/screenshots/常用应用与已安装应用实图.png" width="500" alt="选择应用和加星标"> |

![横屏首页](docs/screenshots/首页横屏.png)

[全部内页截图](docs/screenshots/内页运行实图总览.png) · [首页设计稿](docs/design/首页-B版.png) · [内页设计稿](docs/design/内页-B版.png)

## 开发与验收

[构建和测试](docs/development.md) · [识别、恢复与升级验收记录](docs/testing/故障恢复.md) · [维护约定](AGENTS.md)

designed by 抖音 一只小柠檬吖
