# 内置效果与空间音频

Modelling 与 Render Core 提供可复用的后处理、水体仿真和空间音频能力。它们通过统一渲染管线接入场景，Java 配置项和生命周期说明见 [Javadoc](https://lib.kycraft.cn/docs/reference/README)。

## 相机自动曝光

在客户端注册渲染管线时，为需要自动曝光的视图添加 `AutoExposurePass`。以下示例中，`owner` 是模组自己的 `ResourceLocation`。保留 `scope`，在渲染线程结束这条管线时调用 `scope.close()`。切换镜头时可调用 `exposure.reset()`，让各视图在下一帧重新测光。

```java
RenderPipelineScope scope = RenderPipelineScope.create(owner);
CameraExposure.Settings response =
        new CameraExposure.Settings(0.18, -6, 3, 0.10, 0.50);
AutoExposurePass exposure = scope.own(new AutoExposurePass(
        scope, owner.withSuffix("/meter"), response, AutoExposurePass.Encoding.SRGB));
scope.postProcess(RenderPipelineDescriptor.builder(
        owner.withSuffix("/exposure"), RenderPhase.POST_PROCESS).build(), exposure);
```

下图使用同一帧 Lattice 云层，初始曝光为 +2 档。从左至右依次是光照变化后的 0、100 和 1,000 毫秒。目标中灰为 0.18，曝光范围为 −6 到 +3 档。变暗时每 0.10 秒、变亮时每 0.50 秒将剩余档差缩小一半。

![同一片云在三个时刻的曝光](../assets/camera-exposure.jpg)

每个视图用两个 1×1 浮点目标交替保存曝光。GPU 从画面均匀采样 16×16 个点，用线性 RGB 的平均亮度测光，保留原始透明度。采样和输出均为手动转换的 sRGB 时选 `SRGB`。浮点 HDR 或硬件自动转换的目标选 `LINEAR`，在色调映射之前运行。

仅处理一个图层时，给它独立的实例，将两个不同的渲染目标传给 `exposure.apply(post, source, output, nowNanos)`。返回 `false` 时继续使用输入。细小光源可能落在采样点之间。已知场景亮度时，可为每台相机创建一个 `new CameraExposure(response)`，每帧将估算的线性亮度和单调纳秒时间传给 `update`，把返回的增益乘到需要调节的线性颜色上。

## 黑洞引力透镜

黑洞效果将场景颜色和深度输入后处理管线，对背景进行引力透镜扭曲，并可叠加吸积盘和光晕。将效果绑定到当前世界或场景后，离开宿主时应释放对应句柄。

## 浅水仿真与水体光学

浅水网格可在 CPU 侧推进表面高度与速度，再将结果交给客户端效果呈现波面和折射。仿真范围、网格精度和更新频率会影响性能；从较小区域和较低更新频率开始调试。

## 场景曲目与空间音频

场景曲目用于同步管理音频片段，空间音频依据场景中的声源位置和听者位置计算播放效果。音频对象应随场景生命周期关闭，避免世界切换后继续持有旧资源。

在客户端线程调用 `SpatialAudio.play(sound, category, position, gain, pitch, loop, airAbsorption)`，用单声道素材和以格为单位的世界坐标创建音源。最后一个参数设置 OpenAL 的空气吸收系数，范围为 0 到 10。取 1 时使用混音器的参考值，距离越远，高频衰减越明显。取 0 或省略该参数可保留原有音色。设备缺少 EFX 时，音源仍按常规空间距离衰减。循环播放时用返回的 `Voice.move` 更新位置，场景结束时调用 `Voice.close`。

连续合成音频可调用 `SpatialAudio.playPcm(sound, category, position, gain, airAbsorption, source)`。每个声部独占一个 `PcmSource`。声音线程按 48 kHz 请求单声道采样，每次最多 1,536 个。将振幅在 −1 到 1 之间的采样写入借用的数组，返回写入数量，返回零结束播放。客户端每刻发布不可变的控制参数，声音线程保留振荡器状态。

## 场景切换

要在换维时保留仪表画面，在源面板仍已注册时从渲染线程调用 `UIBackend.stageSnapshot(panel, fallbackPainter)`。切换后在目标位置注册返回的面板。快照继承原分辨率并可复用像素缓存，缓存失效时调用传入的绘制函数。交互仍由实时面板处理。实时面板接管或切换取消时，调用 `removeRenderable(snapshot)` 释放快照。

大量网格同时退出时，在渲染线程调用 `VertexBufferRetirement.spread(() -> releaseMeshes())`。回调立即执行，关闭的 Minecraft 顶点缓冲立即失效。Lattice 在随后各帧末尾按约 0.75 毫秒的预算释放 GL 对象。用 `pending()` 检查剩余数量。队列最多保留 262,144 个对象名，满时回到同步释放。

已知下一个相机落点时，可在渲染线程调用 `TerrainGridPreparation.begin(renderer, distance, minY, sectionCount, near)`。距离按区块计，`minY` 按方块计，`sectionCount` 是垂直区段数。若返回空值，沿用正常重建流程。每帧调用 `plan.advance(nanos)` 提前创建空区段，预算为软上限，每 32 个区段检查一次。建议每个视图仅保留一份计划。切换时让 `plan.install(rebuild)` 包住一次原版网格重建。计划仅在分发器、尺寸和高度匹配时生效，余下区段当场补齐。取消时可直接丢弃未安装的计划。预建不请求区块，也不搬运方块、实体或编译任务。

预建只支持原版地形网格，视距为 2 到 32 区块，总量上限 101,400 个区段。相机位置是提示，放置位置不符时仍会走原版重排。计划只安装一次。预建不足时，换维帧仍须同步补齐剩余区段。

在 `spread` 中创建的原版区段保留各渲染层的 Java 缓冲，首次绑定时才分配 GL 对象。卸载时只遍历曾经编译、修改或暴露缓冲的区段。关闭后第一次取出的旧缓冲也已失效。正常创建的网格仍按原版方式全量释放。两条路径都会挡住过期编译结果和方块实体列表更新，避免它们写入下一个世界。此机制不会给普通缓冲自动延长绘制寿命。

区段从编译到绘制之间可能跨越多个任务。调度器关闭时会先停止接收上传，再处理队列。已取消的上传会归还网格或索引数据，关联的 future 仍可正常结束。重建期间暂缓透明层重排。如果新几何已覆盖缓冲但尚未发布，只有下一次成功发布对应的透明层后才恢复重排。这可以防止旧索引套在新顶点上。

需要短暂保留旧地形时，先检查 `CameraTerrainSections.lattice$canRetainTerrain()`，再在原场景仍有可见区段时调用 `lattice$retainTerrain(include, limit)`。`include` 接收打包的区段坐标，应排除飞船等即将移动的几何。旧网格仍在使用时，引用的内容可能继续更新。切换后调用 `snapshot.draw(anchor, modelView, projection)`，其中 `anchor` 是源世界中对应局部原点的位置。区段一旦换位，该次引用就会被跳过，即使它后来又回到原坐标。动态方块实体需另外绘制。切换完成、替换引用或取消时在渲染线程调用 `snapshot.close()`。最后一个引用关闭后，已退役的缓冲进入分帧回收队列。可以用 `lattice$hasTerrainMesh(block)` 检查已知非空位置是否有编译结果，实际方块和视锥可见性需由调用方核对。

对于由场景提供几何、无需体素地形的维度，在客户端进入前调用 `VoxyCompat.excludeTerrain(dimensionKey)`。注册持续到客户端退出。在兼容的 Voxy 移植版中，Lattice 仅在 `LevelRenderer` 创建地形渲染器时检查该维度的排除设置。Iris 仍能读取原始 `VoxyConfig.isRenderingEnabled()` 设置，在换维和资源重载后为光影包注册矩阵和视距参数。可用 `VoxyCompat.hasActiveTerrainPass(levelRenderer)` 检查当前视图是否具有活动的地形渲染器。通过兼容的 `VoxelIngestService.tryIngestChunk` 自动采集区块时，也会跳过属于该维度的区块。注册只匹配维度键，其他维度继续使用玩家设置。

启用 Iris 光影包后，如果主视图即将换维，可在渲染线程调用 `IrisCompat.prepareLevelChange()`。取消转移时调用 `IrisCompat.cancelLevelChange()`。无需引入 Iris 类。没有启用光影或当前版本缺少所需接口时，预备调用会直接返回。

在现有主视图的上下文中，每帧末尾至多提交一次着色器编译。候选上限 192 个，单份源码上限 1 MiB，总计最多缓存 16 MiB 源码。30 秒后或源管线失效时释放计划。目标管线只接收阶段、名字、GL 上下文与源码字节都符合的编译结果。程序链接、渲染目标、历史缓冲和视图状态仍由 Iris 重新建立。驱动编译耗时不固定，首帧仍可能停顿。

在片元编译失败时，Lattice 撤回本轮未配对的新顶点着色器。释放时核对程序对象、原生编号与所属上下文，避免影响其他包或视图。插件如果在导入期间切换 GL 上下文，应先回到原上下文完成帧尾清理，再更换 GL capabilities。旧身份丢失后，待回收名称可能保留到原生上下文销毁。启动参数 `-Dlattice.iris.disableStagePreparation=true` 可整体停用这一组预编译和失败回收挂钩。

## 调试与接入

客户端命令 /lattice_effects 可检查已注册效果并打开参数调试入口。自定义效果应使用托管渲染管线，并遵循宿主帧生命周期；着色器资源放在独立资源文件中。

更多接入内容见 [Shader DSL](shader-dsl.md)、[世界空间光源](world-lights.md)和 [离屏输出](offline-rendering.md)。效果类、资源句柄和可调参数以 Javadoc 为准。
