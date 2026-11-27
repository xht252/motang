# 墨唐 App 图标生成提示词

当前仓库已内置一版**矢量自适应图标**（`res/drawable/ic_launcher_foreground.xml` +
`res/mipmap-anydpi-v26/ic_launcher.xml`），可直接安装使用。
如果要用 AI 生成更精致的位图图标，用下面的提示词，生成后替换
`ic_launcher_foreground` 或按 Android 自适应图标规范导出前景/背景两层。

## 设计目标

- 关键词：唐诗、水墨、宣纸、月亮、印章、极简、安静、阅读
- 配色：墨黑 `#1B1B1B`、宣纸 `#F5F0E6`、印章红 `#B23A2B`
- 构图：**不要文字**（AI 生成汉字极易乱码）；用「弯月 + 三行诗 + 小印章」表达
- 形态：圆角方形 / 自适应图标，主体落在中心 66% 安全区
- 风格：扁平矢量、干净边缘、无渐变噪点、无 3D、无阴影堆叠

## Midjourney / SDXL 提示词（英文）

```text
minimal app icon for a Chinese Tang poetry reading app, dark ink black background,
a soft paper-white crescent moon in the upper area, three short horizontal paper-colored
brush strokes like lines of a poem, one small vermilion red seal square in the lower right,
flat vector style, geometric, high contrast, generous safe margins, centered composition,
no text, no letters, no Chinese characters, no gradients, no 3D, no shadows, no mockup,
clean silhouette readable at 48x48, square 1024x1024, vector-like, crisp edges
--ar 1:1 --style raw --v 6
```

负面提示词：

```text
text, letters, Chinese characters, calligraphy glyphs, watermark, mockup, phone frame,
gradient, 3D render, photorealistic, clutter, detailed illustration, thin lines, noise
```

## DALL·E / ChatGPT 图像提示词（中文）

```text
请设计一个方形 App 图标，主题是「唐诗背诵」。
深墨色背景（#1B1B1B），上方是一轮米白色（#F5F0E6）的弯月，
中部是三行由粗到短的米白色横线，像三行诗句；
右下角是一枚朱红色（#B23A2B）的小方印章。
整体是扁平矢量风格，极简、安静、高对比，主体集中在中心安全区，
不要任何文字、字母或汉字，不要渐变、阴影、3D 或手机样机。
图标缩小到 48×48 仍能辨认，输出 1024×1024 PNG。
```

## 生成后如何接入

1. 导出 1024×1024 PNG（背景与前景可分开导出更好）。
2. 若只做一张整图：放到 `app/src/main/res/mipmap-xxxhdpi/ic_launcher.png`
   并在 `mipmap-anydpi-v26` 之外提供 PNG 回退（当前 minSdk 26，可只保留自适应）。
3. 若做自适应图标：
   - 前景图放到 `res/drawable-nodpi/ic_launcher_foreground.png`（108dp，中心 66% 安全区）
   - 背景色仍用 `@color/ic_launcher_background`
   - `res/mipmap-anydpi-v26/ic_launcher.xml` 已引用 `@drawable/ic_launcher_foreground`
4. 通知小图标必须单独做单色剪影（当前 `res/drawable/ic_notification.xml`），
   不要直接用彩色 App 图标，否则通知栏会显示成白块。
