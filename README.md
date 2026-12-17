# 神笔马良 · InkPedia

神笔马良是一款基于 **PICO Spatial SDK** 的空间绘画应用。选择马、猫、狗或龙，在画布上沿轮廓描摹，或抬起手在空中自由作画。召唤后，画中的宠物会在面前显形。你可以带它在房间里走动，也可以从「神笔图鉴」翻出旧作，再次召唤它。

**[下载 Android 调试版 APK](https://github.com/Bobwangyuechao/PaintedPegasus/releases/latest/download/InkPedia-1.0-debug.apk)** · [查看发布记录](https://github.com/Bobwangyuechao/PaintedPegasus/releases)

![神笔马良 · InkPedia 宣传海报：一笔水墨勾出青色马影，披甲的青霆从线稿中跃向草原](docs/images/inkpedia-poster.jpg)

*宣传海报以项目中的马匹模型为参考，由 AI 合成。下方为 PICO 模拟器实拍。*

## 两种画法

| 模式 | 如何落笔 | 如何召唤 |
| --- | --- | --- |
| 画布描摹 | 从轮廓上任意一点起笔，顺时针或逆时针描画。 | 描完一圈后，彩色线稿泛光、淡出，自动进入全息召唤。 |
| 空间绘画 | 选好宠物后点击「空间绘画」。在支持手部追踪的设备上启用手势并授权，右手拇指与食指捏合落笔，松开停笔。 | 自由绘制，无需闭合轮廓。画好后点击底部的召唤按钮，出现的是预先选择的宠物。 |

在 PICO 模拟器上，保持手势关闭，用鼠标在工具栏上方拖动。当前主分支隐藏了画布背景，鼠标墨迹跟随透明窗口，近、中、远三层通过线宽和遮挡顺序表现远近。真机手绘会记录指尖的三维轨迹。

## 第一次体验

1. **选宠物，拿起画笔。** 在左侧窗口选择宠物，在右侧调整颜色和笔宽。也可以直接用默认画笔，从轮廓上任意一点起笔，顺时针或逆时针描完一圈。
2. **画完，等它走近。** 轮廓闭合后，每段笔迹按自己的颜色泛光，随后淡出并自动接入全息召唤。留意宠物停步的那一刻：比格犬摇尾，虎斑猫轻动双耳，马轻摆头颈。
3. **翻看召唤档案。** 在宠物旁查看名字、外形和本次画作的配色。点击「观看视频」或「观看介绍」，即可在独立的侧边窗口循环播放对应宠物的短片。
4. **让宠物在房间里走动。** 进入房间放置后，点击青色范围内的空地指定目的地。建议第一次选马，边看它转身走近，边听随位置变化的马蹄声。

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
| 骨骼动画与空间音频 | 模型从显形过渡到走近、停步和待机。移动音源绑定在宠物身上，马走动时能从它所在的方向听到蹄声。 |

## 安装与构建

上方链接始终指向最新发布的调试版 APK。[水墨开场与掌心召唤版](https://github.com/Bobwangyuechao/PaintedPegasus/releases/tag/apk-f4a1e7a) 已包含透明空间绘画、模拟器鼠标落点修复和宠物专属声音。启动后可跳过开场，宠物出场后可在展示页选择「掌心召唤」。

体验者可下载上方 APK，安装到支持 PICO Spatial 的设备或模拟器。中文系统中的应用名称为「神笔马良」，英文系统中为「InkPedia」。已配置 Android 平台工具并连接设备时，可执行 `adb install -r InkPedia-1.0-debug.apk`。

项目使用 Kotlin、Android SDK 35 和 PICO Spatial SDK BOM 6.2.8，目标架构为 `arm64-v8a`。在 Windows 配置好 Android SDK 和 Gradle 使用的 JDK 后，从仓库根目录运行：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。开发入口包括[空间绘画](app/src/main/java/com/example/workmate/content/AirDrawing.kt)、[绘画与展示界面](app/src/main/java/com/example/workmate/content/HomePage.kt)、[召唤与到达动画](app/src/main/java/com/example/workmate/content/AssemblyScene.kt)及[房间放置与移动](app/src/main/java/com/example/workmate/content/RoomHorseStage.kt)。
