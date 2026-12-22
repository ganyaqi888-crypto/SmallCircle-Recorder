# 小圆录屏 · SmallCircle Recorder

**一边录手机屏幕，一边用前置摄像头出镜。** 教别人使用 App、演示产品，或者给家人讲解手机设置时，观众既能看清每一步操作，也能看到你的表情。小圆窗挡住了按钮，用手指拖开就好。

[**下载 Android 安装包 · v0.2.0**](https://github.com/ganyaqi888-crypto/SmallCircle-Recorder/releases/download/v0.2.0/SmallCircle-v0.2.0.apk)　·　[版本说明与校验值](https://github.com/ganyaqi888-crypto/SmallCircle-Recorder/releases/tag/v0.2.0)　·　[8 秒效果演示](docs/demo.mp4)

Android 10 及以上 · 本地 MP4 · 无需注册 · 无联网权限 · MIT 开源

![小圆录屏的设置面板与可拖动圆形前置摄像头](docs/preview.png)

上图和短片是交互示意，采用虚构的 AI 示例人像。虚线只用于说明拖动方向。实际录制时，画面来自你的手机和已授权的前置摄像头。

## 选你想录的内容

| 要做什么 | 前置摄像头 | 麦克风 |
| --- | --- | --- |
| 边演示边出镜讲解 | 开 | 开 |
| 只配旁白 | 关 | 开 |
| 屏幕加人像，后期配音 | 开 | 关 |
| 只保存手机操作 | 关 | 关 |

录制结束后，手机画面、圆窗和选用的麦克风音轨会保存在同一个 MP4 文件里。录制中可在通知栏暂停、继续或停止。暂停时计时也会停下。

## 第一次试录

1. 先打开要演示的应用，再打开小圆录屏。首次使用时，前置摄像头和麦克风都关闭，按需要分别打开。
2. 开启摄像头并授权后，先看预览。可选小、中、大三档，对应屏幕短边的 22%、28%、34%。按住圆窗拖到想放的位置，开始录屏后还可以继续移动。
3. 点击「开始录屏」。露脸时请按系统提示允许小圆录屏显示在其他应用上方。部分手机会先显示应用列表，请找到「小圆录屏」。允许通知后，可以从通知栏暂停、继续和停止。若未允许通知，请回到应用操作。
4. 在录屏授权页选择「整个屏幕」。先录约 10 秒，一边说话一边把圆窗从右上拖到左下，然后停止并保存。
5. 点击「查看录像」，或打开相册里的「小圆录屏」。看一遍录像，确认圆形人像跟随拖动，声音清晰。若只有屏幕，检查是否选择了单个应用，或当前页面是否禁止显示悬浮窗。建议先在手机桌面试录对照。

## 使用范围

- 视频保存在手机的 `Movies/小圆录屏` 目录，格式为 MP4。应用没有联网权限，也没有上传功能。设备自身的相册同步设置仍然适用。
- 开启麦克风录入现场声音，不直接采集其他应用的内部音频。暂停录制时仍会保留人像预览。录制过程中锁屏会触发停止。
- 录制整个屏幕时，屏幕上的消息和操作也可能被录入。请避开私密内容。系统保护的页面可能显示为黑屏，也可能临时隐藏小窗。
- 建议录制过程中保持手机方向不变。视频尺寸在开始时确定，旋转后可能产生留黑。实际画质和悬浮窗入镜情况需要在目标手机上回放确认。

## 稳定性与兼容性

当前为公开试用版。已在一加 12 上验证短片录制和移动圆窗入画，并单独测试了编码器反复启动、保存及读回。不同系统对悬浮窗的处理可能不同，建议重要演示前先试录。[查看测试方法、已知限制和待验证项目](docs/TESTING.md)

## 编译

项目使用 Java 17 语言级别、Android SDK 36、AGP 9.1.0 和 Gradle 9.5.0。可用 Android Studio 打开包含 settings.gradle 的目录。命令行构建时请设置 ANDROID_HOME，构建环境使用 JDK 21。

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\tests\run.ps1
```

构建输出位于 `app/build/outputs/apk/debug/app-debug.apk`。试用包采用本地 Android 调试签名且关闭调试标志。源码不含签名密钥，自行构建的版本如果使用不同签名，将无法直接覆盖安装。

## 代码与验证

- MainActivity 管理权限、预览、设置与录制控制。每次开始都要通过系统录屏授权。
- FaceBubble 使用 Camera2 和 TextureView 生成圆形预览。录制时使用系统悬浮窗，预览与全屏之间按可移动区域的比例传递坐标。
- CaptureService 使用 MediaProjection 与 MediaRecorder 生成 H.264 视频，按选择添加 AAC 麦克风音轨。停止后检查视频采样，再通过 MediaStore 发布到相册。
- 欢迎通过 [Issues](https://github.com/ganyaqi888-crypto/SmallCircle-Recorder/issues) 反馈手机型号、系统版本、录制模式和复现步骤。请先移除截图里的通知、账号、面部等隐私信息。

## English

SmallCircle is a native Android screen recorder for tutorials and product walkthroughs. Drag the circular front camera preview away from the controls you want to show. Enable the microphone independently and save everything to one local MP4. Android 10 or later is required. Choose full-screen sharing for the camera overlay. The app has no Internet permission.

## License

原创代码使用 [MIT 许可证](LICENSE)。构建工具 Gradle Wrapper 沿用 [Apache License 2.0](gradle/GRADLE-LICENSE.txt)。
