# 开发与测试

客户端位于 `app/`，独立的模拟广告应用位于 `qa/`。构建使用 JDK 17、Gradle Wrapper 8.11.1、Android SDK Platform 35 和 Build Tools 35.0.0。设置 `ANDROID_HOME` 或者在本机 `local.properties` 中指定 `sdk.dir`。

## 首次运行

```sh
./gradlew :app:assembleDebug :qa:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

调试包使用 Android 调试签名。建议装到独立的 ARM64 模拟器，正式手机的覆盖升级使用 Release 附件。调试版反馈与活跃统计指向设备本地 18139 端口。没有启动测试后端时，反馈保留为草稿。正式服务与管理后台单独维护。

## OCR 与手势

连接独立的 ARM64 安卓模拟器后，可运行 `./gradlew :app:connectedDebugAndroidTest`。仓库提供五张合成测试画面，覆盖倒计时、可滑提示、无广告及竖屏提示不完整的情况。原始视频帧留在维护者本机；有授权样本时可放在 `app/src/androidTest/assets/` 根目录并传入 `-PlightswipePrivateOcrFrames` 复验。

`qa/` 可接收真实的模拟手势。`tools/` 中的 Python 现场检查脚本各自注明前置状态，涉及图像比较的脚本使用 Pillow。通过 `ANDROID_SERIAL` 指定专用模拟器，ADB 从 Android SDK 或 PATH 查找。运行界面与手势测试时，请检查脚本适用的界面版本。

故障注入、恢复与手动取消的模拟器测试见[开发版故障恢复验证](testing/故障恢复.md)。

## 正式包

维护者在本机配置 `.signing/keystore.properties`，提供 `storeFile`、`storePassword`、`keyAlias`、`keyPassword` 并使用既有签名。随后运行 `bash tools/build.sh`，脚本会执行单元测试、Release Lint、构建和签名校验。本机交付目录是 `deliverables/`。

发布新版前先确定源码提交及标签，从该提交构建，将 APK 与 SHA-256 文件上传到对应的 GitHub Release。首次入库的 1.6.3 属于本地历史构建，见[验收记录](testing/1.6.3.md)。

## 设计维护

`docs/design/` 保存 B 版首页、内页配色的 HTML 源稿及 PNG 预览。首页引用同目录下 `assets/` 的四张底图。`docs/screenshots/` 保存实际运行截图，其中横屏布局和自选常用以实图为准。
