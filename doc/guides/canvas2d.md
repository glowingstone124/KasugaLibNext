# 用 Canvas2D 绘制文字和图形

一个 240 × 64 的面板采用 4 倍像素密度时，纹理分辨率为 960 × 256。布局、字号、线宽和指针坐标都使用逻辑像素。下面的面板左上角位于世界坐标 (10, 65, 20)，宽 2.4 格、高 0.64 格。X 轴向右，Y 轴用负缩放将向下的绘制方向映射到世界空间。

```java
import cn.kycraft.lattice.rendering.canvas.Canvas2D;
import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.CanvasPanel;
import org.joml.Matrix4f;

import java.awt.Font;
import java.util.function.Consumer;

// 在客户端初始化方法中
Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 18);
Consumer<Canvas2D> paint = canvas -> {
    canvas.fillRoundRect(0, 0, 240, 64, 8, 0xF0132334);
    canvas.strokeCircle(32, 32, 18, 1.5f, 0xFF56ECC0);
    canvas.strokeArc(32, 32, 13, 0, Math.PI * 1.5, 2, 0xFFFFFFFF);
    String label = "Platform 2";
    double x = 148 - canvas.measureText(label, font) / 2;
    canvas.text(label, x, 38, font, 0xFFFFFFFF);
};
CanvasPanel panel = new CanvasPanel(240, 64, 4, paint);
Matrix4f placement = new Matrix4f().translation(10, 65, 20).scale(0.01f, -0.01f, 1);
Constants.UI_BACKEND.addRenderable(panel, placement);
```

在客户端渲染线程操作面板，保留 `panel` 引用。绘制回调读取的数据发生变化时，调用 `panel.invalidate()`。多次更新会合并到各自缓存的下一次绘制。移动面板用 `Constants.UI_BACKEND.setTransform(panel, placement)`。结束展示时调用 `Constants.UI_BACKEND.removeRenderable(panel)` 释放世界面板纹理。

在普通 Minecraft `Screen` 的 `init()` 中，用 `panel.setX(12)` 和 `panel.setY(20)` 定位。只需显示时，调用 `addRenderableOnly(panel)`。在 `removed()` 中调用 `panel.close()` 释放界面缓存。界面和世界各自维护一份缓存。

需要交互时，让 `CanvasPanel` 子类实现 `GuiEventListener`，处理 `isMouseOver`、焦点和所需的输入事件。世界面板由 `UIBackend.addRenderable` 自动注册监听器。普通 `Screen` 中让子类同时实现 `NarratableEntry`，用 `addRenderableWidget(panel)` 注册绘制和输入，也可以由 `Screen` 显式转发事件。用事件坐标减去 `getX()` 和 `getY()` 得到面板内坐标。

## 绘制与字体

每次重绘从透明背景开始。画布仅在同步绘制回调期间有效。颜色使用未预乘的 `0xAARRGGBB`。文字的纵坐标是基线，`measureText` 返回单行排版宽度。角度按顺时针弧度计算。用 `save()` 和 `restore()` 限定变换、裁剪与透明度的作用范围。贝塞尔曲线可以用 `Path2D` 构造后交给 `stroke` 或 `fill`，填充也支持渐变色。

为保证各平台的中文字形一致，可将覆盖所需字符的字体放到 `assets/example/font/station.ttf`。每次资源重载时通过 Minecraft 的 `ResourceManager resources` 加载一次，处理 `IOException` 和 `FontFormatException`。更新回调使用的字体后，调用相关面板的 `invalidate()`。

```java
Font stationFont;
try (java.io.InputStream input = resources.open(
        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("example", "font/station.ttf"))) {
    stationFont = Font.createFont(Font.TRUETYPE_FONT, input).deriveFont(18f);
}
```

## 分辨率与复用

`render-core` 中的 `Canvas2D.render(240, 64, 4, paint)` 使用 Java2D，返回由调用方持有的预乘 ARGB 图像。调用 `Canvas2D.paint(image, 240, 64, paint)` 可复用图像。直接使用 OpenGL 时，`render-opengl` 的 `CanvasTexture` 管理带 mipmap 的纹理，顶行对应 V=0。调用 `textureId(revision, paint)` 时传入内容版本，并在所属 GL 上下文中关闭纹理。

按最近观看距离下预计占用的屏幕像素选择倍率。4× 重绘时，CPU 光栅化和纹理上传的像素数是 1× 的 16 倍。以 240 × 64 的 4× 面板为例，每份缓存的 CPU 像素数据约为 0.94 MiB，GPU 纹理含 mipmap 约为 1.25 MiB。每次重绘都会上传整张纹理并重新生成 mipmap。静态面板会复用已上传的纹理，远处通过 mipmap 平滑缩小。放大超过纹理分辨率时，细节会逐渐变软。

在 macOS 上启动独立 GLFW 应用时，传入 `-Djava.awt.headless=true`，让 GLFW 管理 AppKit 事件循环。Lattice 的独立渲染测试已配置此参数。
