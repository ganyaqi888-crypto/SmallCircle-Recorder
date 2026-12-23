# 小圆录屏 · SmallCircle Recorder

录一段手机教程，让观众同时看到屏幕操作、你的表情和桌上的实物。选择前后双摄后，自拍和后置画面各占一个小圆窗。哪个挡住了操作，就把它拖到别处。

[**下载 Android 试用版 v0.5.1**](https://github.com/ganyaqi888-crypto/SmallCircle-Recorder/releases/download/v0.5.1/SmallCircle-v0.5.1.apk)　·　[更新说明](https://github.com/ganyaqi888-crypto/SmallCircle-Recorder/releases/tag/v0.5.1)　·　[校验值](https://github.com/ganyaqi888-crypto/SmallCircle-Recorder/releases/download/v0.5.1/SHA256SUMS.txt)　·　[测试记录](docs/TESTING.md)

**仅限非商业使用 · Non-commercial use only**

Android 10 及以上 · 本地 MP4 · 无联网权限 · 双摄需 Android 11 及以上和设备支持

## 录屏前先看隐私提示

从 v0.5.1 起，点「录屏画质」下方的「录屏隐私保护」可查看说明。录屏确认框也会提示风险，无需多点一次。建议先用没有私人信息的画面试录 5 秒，再打开本地原视频检查。

- **防护已开启**　微信等敏感应用可能在成片中被模糊。调高分辨率无法恢复已被遮挡的内容。
- **防护已关闭**　聊天内容和通知可能出现在视频中。避开私人信息，演示结束后建议恢复防护。部分应用仍可能单独限制录制。
- **状态未知**　系统没有提供可读的开关值。请在手机上检查设置，或试录回看。

小米、Redmi 和 POCO 机型会尝试在本机只读查询屏幕共享防护开关。点「打开隐私设置」后，在支持的系统上选择「安全 → 电诈防护 → 屏幕共享防护」。入口因版本而异，也可在系统设置中搜索。返回面板会刷新状态。其他品牌显示通用提示。应用不会修改系统开关，也不会识别你正在使用的应用或分析聊天内容来判断是否模糊。

![前置美颜四项独立调节和前后双摄录制示意](docs/preview.png)

上图为界面示意，使用虚构的 AI 示例人像和绘制的咖啡杯。实际取景来自你授权的摄像头。

## 四项美颜独立调节

选「前置」或「前后双摄」，打开「前置美颜」。拖动滑杆会实时更新自拍圆窗，每项可从 0% 调到 100%。调到 0% 可单独停用，关掉总开关可对比原画。这个百分比表示滤镜强度，并非五官的尺寸变化比例。

| 选项 | 「恢复自然」预设 | 调整范围 |
| --- | ---: | --- |
| 磨皮 | 38% | 柔化接近肤色的细小纹理，尽量保留高对比度边缘 |
| 美白 | 24% | 柔和提亮肤色，控制高光 |
| 瘦脸 | 18% | 在双眼和嘴角确定的位置轻收两颊 |
| 大眼 | 14% | 围绕左右眼分别局部放大，减小对鼻梁和眉毛的影响 |

- 升级前保存过旧版美颜强度时，保留原来的开关，沿用适度磨皮和美白，瘦脸与大眼从零开始。点「恢复自然」一次套用表中的四项数值。设置会保存在本机。
- 完整的四项调节需要支持相应图形效果的 Android 13 及以上设备。安卓 10 至 12 仅支持美白提亮。双摄时只处理自拍圆窗。录制中可以回到主面板调整，想避开设置画面可先暂停。
- 开启瘦脸或大眼后，请正对镜头。预览显示「已定位人脸」时五官调节生效。转头过多、关键点被遮挡、检测到多张脸或定位超时，都会恢复原轮廓。快速移动时可能有短暂延迟。磨皮和美白根据颜色处理，前置画面中相似颜色的背景也可能受到影响。
- 使用随安装包提供的 [ML Kit 人脸检测模型](https://developers.google.com/ml-kit/vision/face-detection/android)。仅调磨皮和美白时无需人脸定位。应用没有联网权限，检测使用内存中的前置预览采样，不单独保存检测图或人脸位置。

## 录屏画质与小字清晰度

默认「高清」的短边上限为 1080 像素。录制聊天或文档等细小文字时，可选「原画优先」，按当前屏幕尺寸和硬件编码能力尽量保留原分辨率，短边最高 1440 像素，目标码率最高 26 Mbps。文件会更大，持续录制也可能增加耗电和发热。若编码器拒绝设置，应用会逐步降低码率或分辨率。录制时主面板会显示编码尺寸。

小圆录屏没有针对微信或其他应用的打码功能。可以在同一次录制中，用没有隐私内容的系统设置页和聊天应用设置页做对照，分别停留几秒再滑动。请先在本地相册播放原始 MP4。若只有特定内容被遮挡，请留意[系统的屏幕共享保护](https://developer.android.com/about/versions/15/behavior-changes-all#screenshare-protection)和目标应用的限制。提高画质无法还原受保护的画面。

## 先试录一段

1. 打开「小圆录屏」。在「摄像头」选仅屏幕、前置、后置或前后双摄。用预览摆好圆窗，滑杆可分别放大两路画面。
2. 在「声音来源」选一种模式。想同时录下手机播放声和自己的解说，选「双声源」，建议戴耳机，避免扬声器的声音再次进入麦克风。
3. 点「开始录屏」。使用摄像头时请允许显示悬浮窗。系统询问录制范围时，选择**整个屏幕**，这样切换应用后圆窗也能入镜。留意通知和私人信息。
4. 切换到要演示的内容，试录 10 至 20 秒。拖动圆窗，讲几句话，同时播放一段允许内录的声音。
5. 长按任一圆窗 3 秒或点「停止并保存」。等保存完成后点「查看录像」，也可在相册或 `Movies/小圆录屏` 找到 MP4。正式录制前，先回放确认两路画面和声音。

## 怎样控制

| 想做什么 | 操作 |
| --- | --- |
| 移开圆窗 | 单指拖动。双摄时两个圆窗各自移动 |
| 调大或调小圆窗 | 在对应圆窗上双指捏合或张开，也可以选小、中、大预设 |
| 放大镜头里的细节 | 在主面板分别调整前置和后置的 1× 至 3× 数字变焦。录制中可返回主面板调整，该操作也可能入镜 |
| 暂停 | 在录制中的任一圆窗上按住不动，满 2 秒暂停，边框变为琥珀色后松手 |
| 继续 | 暂停时重新按满 2 秒，在 3 秒前松手 |
| 停止并保存 | 从按下起连续按满 3 秒。录制中会先在第 2 秒暂停，继续按住即可结束 |
| 没有圆窗时操作 | 在录制通知或应用主面板暂停、继续、停止。通知被关闭时请返回应用 |

拖动超出触摸容差或加入第二根手指会取消本次长按。暂停时保留相机预览，计时停止。锁屏会触发停止。

## 声音选项

| 模式 | 写入 MP4 的声音 |
| --- | --- |
| 静音 | 无音轨 |
| 麦克风 | 只收现场声音，包括讲解或外放声 |
| 手机内录 | 只采集允许录制的应用播放声，不读取麦克风。Android 仍会要求授予录音权限 |
| 双声源 | 把可采集的手机声音与麦克风混成一条单声道 AAC 音轨，导出后无法分开调节 |

## 兼容性与隐私

- 双摄由 [Android Camera2 并发组合](https://developer.android.com/reference/android/hardware/camera2/CameraManager#getConcurrentCameraIds()) 决定。应用会检查前后镜头组合并等待两路首帧。若启动失败，请先关闭占用镜头的应用或改用单摄。
- [Android 播放音频采集规则](https://developer.android.com/media/platform/av-capture) 限制了可录的应用和声音类型。部分内容会静音，受保护的页面可能黑屏或隐藏悬浮窗。建议保持录制方向不变，旋转后可能有黑边。
- 画面与圆窗一起保存在同一个视频里。内录或双声源需要额外临时空间，请为录制和导出留足空间。导出失败时，应用会尽量将视频原片保存在应用专属目录「待恢复录屏」。卸载可能清除这些临时文件。
- 每次录屏都需要系统授权。应用不申请联网权限、不上传录像，手机相册自身的云同步设置仍然适用。请尊重他人隐私和内容使用权。

## 开发与验证

使用 Java 17 语言级别、JDK 21 和 Android SDK 36。设置 `ANDROID_HOME` 后可用 Android Studio 打开本项目，或在 Windows 上运行以下命令。音频测试还需要 Node.js。

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\tests\run.ps1 -Seed 734562019 -Cases 100000 -Steps 250
node tests/audio/run.cjs
node tests/tracker.cjs
```

安装包生成至 `app/build/outputs/apk/debug/app-debug.apk`。公开试用包采用本地 Android 测试签名，关闭了应用调试标志。项目不包含签名密钥，自行构建时不同签名的 APK 无法直接覆盖已安装版本。

[测试记录](docs/TESTING.md) 区分了本地自动化测试、设备能力查询和真机录制。欢迎在 [Issues](https://github.com/ganyaqi888-crypto/SmallCircle-Recorder/issues) 提供机型、Android 版本、所选模式和复现步骤，请移除私人信息。

## English

**SmallCircle Recorder** records your Android screen with optional front, rear or simultaneous front and rear camera bubbles. Drag each bubble to move it, pinch to resize it and adjust digital zoom independently. Choose silence, microphone, supported app playback or a mix of both. Choose **Entire screen** when prompted. Hold a bubble for two seconds to pause. To resume, hold again for two seconds and release before three. Hold for three seconds to finish and save a local MP4.

Android 10 or newer is required. Dual camera requires Android 11 or newer and a supported concurrent camera pair. Audio capture depends on the source app. Enable **前置美颜** with the front or dual camera selected. On supported Android 13+ devices, the selfie bubble offers separate smoothing, brightening, cheek slimming and eye enlargement controls. Select **恢复自然** to try a subtle preset. Shape adjustments use the bundled on-device detector for a single visible face. Older devices use a gentle brightness adjustment. The interface is mainly in Chinese. [Download the trial APK](https://github.com/ganyaqi888-crypto/SmallCircle-Recorder/releases/download/v0.5.1/SmallCircle-v0.5.1.apk).

The recording confirmation includes a privacy reminder. On supported Xiaomi, Redmi and POCO devices, the app displays the screen sharing protection setting when readable. It never changes the setting. Check a short test clip before recording a full tutorial.

## 许可 · License

**自 v0.3.0 起，本版源码公开，仅限非商业使用。未经另行书面授权，禁止商用。** 可以在遵守[许可全文](LICENSE)的前提下进行个人学习、非商业修改和免费分享。商业推广、付费服务、商业捆绑等用途须先取得书面授权。

Source available for non-commercial use only. Commercial use requires separate written permission. See [LICENSE](LICENSE). [v0.2.0 的 MIT 授权](https://github.com/ganyaqi888-crypto/SmallCircle-Recorder/blob/v0.2.0/LICENSE) 保持有效。第三方组件按各自条款使用，包括 [Google ML Kit](https://developers.google.com/ml-kit/terms)。Gradle Wrapper 仍遵循 [Apache License 2.0](gradle/GRADLE-LICENSE.txt)。
