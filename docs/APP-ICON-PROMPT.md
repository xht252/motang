# 墨唐 App 图标 · 设计与生成提示词

> **最终图标（1.0.6 起）**：使用用户提供的 `E:\github\1.png`（1626×1641，暖白底），
> 方形补边后生成 48/72/96/144/192px 的 `mipmap/ic_launcher*.png`，**不重绘**；
> 自适应 XML 与矢量前景已移除。通知小图标仍用单色 `ic_notification.xml`。
>
> 下面保留设计与 AI 出图提示词，仅作为未来备选参考，不再用于当前 APK。

---

## 1. 设计概念：「墨月诗印」

- **一句话**：宣纸底上的一枚墨色圆盘，圆盘里用负空间挖出一弯月，月下三行诗，右下角一方朱印。
- **为什么不是文字**：AI 生成汉字极易乱码；图标也不应在 48px 下依赖字形。
- **为什么是圆盘 + 负空间**：圆盘是「墨」的体量，弯月是「唐」的意境，负空间让图标在
  深色/浅色桌面、圆形/方形遮罩下都保持同一轮廓。
- **风格锚点**：Minimalism / Swiss Style（ui-ux-pro-max）+ 中国印章的「红」作为唯一强调色。
- **禁忌**：渐变、投影、3D、纸张噪点、细线、书法笔触、任何文字、手机样机。

## 2. 视觉规格（1024×1024 画布）

| 元素 | 颜色 | 位置 / 尺寸（归一化） |
|---|---|---|
| 背景 | 宣纸 `#F5F0E6` | 全画布 |
| 墨盘 | 墨 `#1B1B1B` | 圆心 `(0.50, 0.444)`，半径 `0.277`（约 284px） |
| 弯月 | 透明（露出宣纸） | 从墨盘右上挖出：圆心 `(0.574, 0.352)`，半径 `0.167` |
| 诗行 1 | 宣纸 `#F5F0E6` | x `0.278–0.593`，y `0.556–0.593`，厚 4/108 |
| 诗行 2 | 宣纸 `#F5F0E6` | x `0.315–0.556`，y `0.620–0.657` |
| 诗行 3 | 宣纸 `#F5F0E6` | x `0.352–0.519`，y `0.685–0.722` |
| 印章底 | 宣纸 `#F5F0E6` | `(0.593–0.704, 0.611–0.722)`，圆角 2/108 |
| 朱印 | 印章红 `#B23A2B` | `(0.611–0.685, 0.630–0.704)`，圆角 1.5/108 |
| 印内横线 | 宣纸 `#F5F0E6` | `(0.630–0.667, 0.657–0.676)` |

**安全区**：所有主体必须在中心 66% 圆内（半径 0.306）。圆形启动器遮罩不得切到月、诗行或印章。

**对比度**：
- 墨 / 宣纸 ≈ **15.2:1**
- 朱印 / 宣纸 ≈ **5.23:1**（印章必须带纸色描边，不能直接压在墨盘上；朱印/墨仅 2.9:1）

**小尺寸检查**：缩到 48×48 时，墨盘、弯月、三行、朱印仍能分辨；不要加第 4 行或额外装饰。

## 3. 构图文字描述（给设计师/AI）

> 正方形图标。暖白宣纸底。画面中央偏上是一枚巨大的墨色圆盘，占宽约 55%，
> 圆盘右上被挖去一个圆，形成一弯朝右上开口的月牙，挖空处露出宣纸。
> 圆盘下半部有三条宣纸色横线，从上到下依次变短，像三行诗。
> 右下角是一枚小的朱红色方形印章，印章外有一圈宣纸色描边，印内有一条极短的纸色横线。
> 没有任何文字、字母、汉字、书法笔触、渐变或阴影；边缘干净，像矢量图标。

## 4. Midjourney / Flux 提示词（英文）

```text
flat vector app icon, square 1:1, warm rice-paper background #F5F0E6,
one large deep-ink black #1B1B1B circular ink disc centered slightly above center,
a clean circular cutout in the upper-right of the disc forming a crescent moon that reveals the paper,
inside the lower half of the disc three paper-colored horizontal poem lines, long to short,
a small vermilion red #B23A2B square seal at the lower right with a paper-colored outline and one tiny paper dash inside,
minimalist Swiss graphic design, Chinese seal accent, geometric, negative space, high contrast,
perfectly centered, generous margins, all key shapes inside the central safe circle,
crisp edges, flat colors, no gradients, no shadows, no texture, no noise, no 3D, no bevel,
no text, no letters, no Chinese characters, no calligraphy, no brush strokes, no mockup, no phone frame,
readable at 48x48, 1024x1024, vector-like, icon design sheet
--ar 1:1 --style raw --v 6
```

**Flux / SDXL 额外参数建议**：`steps 28–36`、`guidance 3.5–5`、`sampler DPM++ 2M`；
不要使用 `--stylize` 过高，避免添加装饰。

**负面提示词（Negative）**：

```text
text, letters, Chinese characters, calligraphy, brush strokes, watermark, signature,
gradient, glow, drop shadow, 3D render, bevel, emboss, paper texture, noise, grain,
photorealistic, mockup, phone frame, rounded app store badge, clutter, thin lines,
multiple moons, multiple seals, landscape, mountains, birds, extra decoration
```

## 5. DALL·E / ChatGPT 提示词（中文，可直接粘贴）

```text
请设计一个 1024×1024 的方形 App 图标，主题是「唐诗背诵」。
暖白宣纸底色（#F5F0E6）。画面中央偏上是一枚深墨色（#1B1B1B）的大圆盘，
圆盘右上挖出一个圆洞形成弯月，露出宣纸底色；圆盘下半部有三条宣纸色横线，
从上到下逐渐变短，像三行诗；右下角是一枚小的朱红色（#B23A2B）方形印章，
印章外有宣纸色描边，印内有一条极短的纸色横线。
整体是扁平矢量、极简、几何、高对比，主体全部落在中心安全圆内，
缩小到 48×48 仍清晰。不要任何文字、字母、汉字、书法、渐变、阴影、3D、
纸张纹理、噪点、手机样机或多余装饰。输出干净边缘的 PNG。
```

## 6. 当前接入方式（1.0.6）

1. 源图：`E:\github\1.png`（1626×1641，四角 `#FFFBF5` 不透明）。
2. 补成正方形（右上补 `#FFFBF5`），再用高质量双三次缩放到
   `mipmap-mdpi` 48 / `hdpi` 72 / `xhdpi` 96 / `xxhdpi` 144 / `xxxhdpi` 192，
   同时生成 `ic_launcher_round.png`。
3. `AndroidManifest` 的 `android:icon` / `roundIcon` 指向
   `@mipmap/ic_launcher` / `@mipmap/ic_launcher_round`。
4. 已删除 `mipmap-anydpi-v26|v33` 与 `ic_launcher_foreground/monochrome`，
   避免自适应层覆盖用户原图。
5. 通知小图标单独使用 `res/drawable/ic_notification.xml`（单色剪影），
   不直接使用彩色 App 图标。

**如果将来改回自适应图标**：再按“背景 + 透明前景 + monochrome”三层导出，
并确保前景主体在中心 66% 安全区；当前版本不需要。
