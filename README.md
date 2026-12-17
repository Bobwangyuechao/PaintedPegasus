# 神笔马良 · InkPedia

神笔马良是一款基于 **PICO Spatial SDK** 的空间绘画应用。选择马、猫、狗或龙，在画布上沿轮廓描摹，或抬起手在空中自由作画。召唤后，画中的宠物会在面前显形。你可以带它在房间里走动，也可以从「神笔图鉴」翻出旧作，再次召唤它。

**[下载演示视频 · 40 秒](https://github.com/Bobwangyuechao/PaintedPegasus/releases/download/apk-f4a1e7a/InkPedia-demo.mp4)** · [下载 Android 调试版 APK](https://github.com/Bobwangyuechao/PaintedPegasus/releases/latest/download/InkPedia-1.0-debug.apk) · [查看发布记录](https://github.com/Bobwangyuechao/PaintedPegasus/releases)

![神笔马良 · InkPedia 宣传海报：一笔水墨勾出青色马影，披甲的青霆从线稿中跃向草原](docs/images/inkpedia-poster.jpg)

*宣传海报以项目中的马匹模型为参考，由 AI 合成。下方视频和动图来自 PICO 模拟器录屏。*

## 视频介绍 · 从笔下到掌心

[![神笔马良演示片段，金笔题字、青霆显形、掌心召唤和落地探索](docs/images/inkpedia-preview.gif)](https://github.com/Bobwangyuechao/PaintedPegasus/releases/download/apk-f4a1e7a/InkPedia-demo.mp4)

**[下载完整视频](https://github.com/Bobwangyuechao/PaintedPegasus/releases/download/apk-f4a1e7a/InkPedia-demo.mp4)** · MP4 · 1440 × 960 · 约 3 MB · 中文字幕与后期配乐

| 时间 | 画面 |
| --- | --- |
| 00:00 | 墨滴散开，金笔在长卷上写出「神笔马良」。 |
| 00:05 | 进入工作台，从马背起笔，沿虚线描摹。落笔片段以 8 倍速播放。 |
| 00:12 | 翻开神笔图鉴，从已保存的完整线稿再次召唤青霆。 |
| 00:18 | 墨迹在空中聚拢，青霆转身走近，原画和召唤档案分列两侧。 |
| 00:28 | 点击「模拟摊掌」，迷你马在金色法阵上显形。 |
| 00:32 | 点击「放下宠物」，青霆跳下、长大，开始在演示地面探索。 |

视频使用模拟器按钮演示手势，房间背景和地面均来自模拟环境。真机手掌跟随及地面检测需要设备支持和相应授权。

## 两种画法

| 模式 | 如何落笔 | 如何召唤 |
| --- | --- | --- |
| 画布描摹 | 从轮廓上任意一点起笔，顺时针或逆时针描画。 | 描完一圈后，彩色线稿泛光、淡出，自动进入全息召唤。 |
| 空间绘画 | 选好宠物后点击「空间绘画」。在支持手部追踪的设备上启用手势并授权，右手拇指与食指捏合落笔，松开停笔。 | 自由绘制，无需闭合轮廓。画好后点击底部的召唤按钮，出现的是预先选择的宠物。 |

在 PICO 模拟器上，保持手势关闭，用鼠标在工具栏上方拖动。空间毛笔在透明窗口中落墨，近、中、远三层通过线宽和遮挡顺序表现远近。真机手绘会记录指尖的三维轨迹。

## 第一次体验

1. **展开画卷。** 五秒水墨开场配有拨弦和书写声。点击右上角「跳过」即可直达工作台，同次使用中返回画布不会重播。
2. **选宠物，拿起画笔。** 左侧选择马、狗、猫或龙，右侧调整颜色和笔宽。默认画笔可直接使用。描完一圈后，笔迹按原色泛光，宠物在面前显形。
3. **翻看召唤档案。** 左侧保留线稿，右侧显示宠物的名字、外形和画作配色。点击「观看视频」或「观看介绍」，在独立的侧边窗口循环播放对应短片。
4. **接住迷你宠物。** 在展示页选择「掌心召唤」。真机上让右手掌心朝上，保持片刻，待宠物出现后缓缓降低手掌。模拟器上依次点击「模拟摊掌」和「放下宠物」。也可以选「放到房间里」直接进入房间互动。
5. **引导宠物探索。** 从掌心跳下后，宠物会逐渐长大并自由探索。点击青色范围内的空地即可接管移动，也可在面板暂停探索。点击宠物，听听它如何回应。
6. **重新作画。** 从展示页选择「返回描摹」，本次画布的笔迹、描点和撤销记录会清空。已存入「神笔图鉴」的作品仍可翻看和再次召唤。

| 描摹工作台 | 房间内移动 |
| --- | --- |
| ![中央画布上的马匹轮廓，左右分别为宠物选择和画笔窗口](docs/images/horse-outline-clean.png) | ![比格犬在模拟房间的青色目标圈附近行走](docs/images/beagle-walking.png) |
| 切换宠物后，画布会换成对应的轮廓。 | 青色标记给出落点，便于观察宠物的转向和步态。 |

## 空间交互如何工作

| 能力 | 在应用中的用途 |
| --- | --- |
| 神笔图鉴 | 作品保存在设备本地。打开图鉴翻页查看，选择一幅画即可再次召唤对应的宠物。 |
| 空间多窗口 | 画布、宠物选择和画笔工具分开放置；召唤后可在侧边打开视频，主展示继续保留。 |
| 平面检测 | 在支持环境感知的设备上，筛选朝上的水平地面平面，作为宠物移动的区域。模拟器提供演示地面，可先体验选点与行走。 |
| 手势与眼动 | 在房间控制面板启用「招手呼唤」，通过挥手召唤宠物；启用「眼动回应」后，宠物会回应注视。这两项体验取决于设备支持和对应授权。 |
| 掌心召唤 | 结合右手关节和掌心朝向判断摊掌动作。地面就绪后，降低手掌即可让宠物跳下。自由探索受可用地面范围限制，目前不识别家具障碍物。 |
| 骨骼动画与空间音频 | 狗摇尾、猫动耳、马轻摆头颈。四种宠物各有问候声和互动回应，脚步声跟随宠物位置变化。详见[音效来源与授权](app/src/main/assets/audio/CREDITS.txt)。 |

## 安装与构建

上方链接始终指向最新发布的调试版 APK。[水墨开场与掌心召唤版](https://github.com/Bobwangyuechao/PaintedPegasus/releases/tag/apk-f4a1e7a) 已包含透明空间绘画、模拟器鼠标落点修复和宠物专属声音。启动后可跳过开场，宠物出场后可在展示页选择「掌心召唤」。

体验者可下载上方 APK，安装到支持 PICO Spatial 的设备或模拟器。中文系统中的应用名称为「神笔马良」，英文系统中为「InkPedia」。已配置 Android 平台工具并连接设备时，可执行 `adb install -r InkPedia-1.0-debug.apk`。

项目使用 Kotlin、Android SDK 35 和 PICO Spatial SDK BOM 6.2.8，目标架构为 `arm64-v8a`。在 Windows 配置好 Android SDK 和 Gradle 使用的 JDK 后，从仓库根目录运行：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。开发入口包括[空间绘画](app/src/main/java/com/example/workmate/content/AirDrawing.kt)、[绘画与展示界面](app/src/main/java/com/example/workmate/content/HomePage.kt)、[召唤与到达动画](app/src/main/java/com/example/workmate/content/AssemblyScene.kt)及[房间放置与移动](app/src/main/java/com/example/workmate/content/RoomHorseStage.kt)。
