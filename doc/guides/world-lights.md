# 世界空间光源

`WorldLights` 提供客户端动态点光源、矩形面光源、聚光灯和可塑形的体积光。光源属于指定的
`ClientLevel`，使用已有的 `EffectRenderPipeline` 完成可见性筛选、tick、移除和切换世界清理。
默认不创建光源；没有可见光源时不会复制场景或执行光照 shader。

```java
EffectHandle<WorldLight> lamp = WorldLights.spawn(level,
        LightSource.point(10, 65, 10).temperature(2700).intensity(30).range(14).build());
EffectHandle<WorldLight> panel = WorldLights.spawn(level,
        LightSource.area(10, 69, 10, 4, 2).rotation(0, 90)
                .temperature(4500).intensity(8).range(16).build());
EffectHandle<WorldLight> mist = WorldLights.spawn(level,
        LightSource.volumetric(13, 65, 10).temperature(9000).intensity(120)
                .range(4).medium(0.12f, 0.2f).build());
```

导入 `cn.kycraft.lattice.rendering.lighting.LightSource`、`cn.kycraft.lattice.rendering.effect.EffectHandle`，
以及 `cn.kycraft.lattice.rendering.effect.builtin.light` 中的 `WorldLights` 和 `WorldLight`。
在客户端注册完成后创建光源；`WorldLights.ready()` 表示资源 shader 已可用。
渲染和更新属于客户端，服务器不加载这些类。

## 聚光灯与自定义形状

```java
EffectHandle<WorldLight> spot = WorldLights.spawn(level,
        LightSource.spot(10, 74, 10).rotation(0, 90).cone(10, 18)
                .temperature(3200).intensity(750).range(20).medium(.05f, .1f).build());
```

`rotation(0, 0)` 朝局部 +Z，正 yaw 转向 +X，pitch 为 90° 时向下。`cone(inner, outer)`
使用从中心轴量起的半角，默认 15° 和 25°。内圈全亮，过渡区平滑衰减，外圈以外不产生照明或消光。
角度满足 `0 ≤ inner ≤ outer < 90` 且 `outer > 0`，内外角相等为硬边。`medium(0, 0)` 只留下表面光斑。
`baseRadius(radius)` 把锥体起点从锥点偏移成灯口处的圆孔，得到与灯罩匹配的截头锥体，消除发射端的针尖伪影；它是纯 ALU 计算并保留锥体裁剪，可与投影遮罩和阴影叠加。挂在模型或 scene 上时，灯口半径与作用范围一样按包围球比例缩放（非均匀缩放取同侧的保守比例）。带灯口的聚光灯把阴影相机移到虚拟锥点，加宽光束边缘的遮挡物仍会进入阴影图。

车头主灯建议保持 `surfaceLighting(true)`：光束必须照亮轨道和道砟，而不只是空气中的光柱。给 `range` 留出超过照射距离的余量可避免远端衰减过快；散射强度用 `density` 单独调低，表面亮度用 `intensity` 提升，两者互不牵连。`surfaceLighting(false)` 只用于纯效果光或标志灯。

用 `cn.kycraft.lattice.rendering.lighting.LightMask` 定义截面或三维密度。下例将聚光灯的投影改成十字，并另建一盏圆环形体积光。

```java
LightMask cross = LightMask.projected(128, (u, v) -> Math.min(Math.abs(u), Math.abs(v)) < .15 ? 1 : 0);
WorldLight beam = spot.effect();
beam.source(beam.source().toBuilder().mask(cross).build());

LightMask ring = LightMask.volume(40, (x, y, z) ->
        Math.max(0, 1 - Math.hypot(Math.hypot(x, y) - .55, z) / .12));
EffectHandle<WorldLight> halo = WorldLights.spawn(level,
        LightSource.volumetric(4, 68, 12).mask(ring).range(5).intensity(600).medium(.2f, 0).build());
```

- `projected` 仅用于聚光灯。外锥截面映射到单位圆盘，正方形网格每边 2–256 个采样点，使用双线性插值。
- `volume` 仅用于 `volumetric`。局部坐标除以 `range` 后在单位球内采样，每轴 2–64 个点，使用三线性插值。
- 函数在创建遮罩时对整个 `[-1, 1]` 方形或立方体采样，返回值须在 `[0, 1]` 内。遮罩同时作用于直接照明、散射和消光。复用同一实例可让多盏灯共享一次上传。每个遮罩占两个纹素头部（类型和紧致包围盒），随后每四个采样点一个 RGBA32F 纹素。体积遮罩会自动计算非零体素的紧致包围盒，着色器据此裁剪积分光线。
- scene 与骨骼会带动灯轴和图案旋转。非均匀缩放或剪切时保留变换后的朝向、镜像和原始锥角，范围按包围球缩放。

脚本场景使用 `type: "spot"`、`innerAngle` 和 `outerAngle`。Blockbench 的 `lattice.lights` 使用 `type: "spot"`、`inner_angle` 和 `outer_angle`，朝向由 Locator 和骨骼提供。函数遮罩通过 Java API 设置。

用 `the optional film workflow in [Lattice-Demos](https://github.com/KasugaLibGroup/Lattice-Demos)` 录制[演示影片](film-capture.md)。

![两盏追光灯、花形投影和环形体积光](images/world-lights/aperture.jpg)

### 遮罩超出容量时

渲染器先按收集顺序为每盏可见灯预留 6 个纹素，再按同样的顺序写入能完整装下的遮罩。放不下的遮罩只在当前视图中跳过，灯的强度、方向、锥角和散射参数仍然有效。后面的小遮罩仍可利用剩余空间。若连灯记录都放不下，则只保留前面能写完整的记录。

例如，64³ 体积遮罩连同头部占 65,538 个纹素。只有一盏灯时，容量为 65,536 的设备显示原始球形体积光，容量达到 65,544 时可完整显示遮罩。聚光灯丢失遮罩时恢复原始光锥。多辆车可以复用同一个 `LightMask` 实例来共享存储。

### 地形、模型和车窗投影

聚光灯默认开启阴影，矩形面光源可用 `.shadows(true)` 开启。Java 使用 `.shadows(false)` 关闭，脚本和模型 JSON 使用 `"shadows": false`。

客户端配置 `world_lights.shadow_map_budget` 默认每个视图请求 64 张阴影图，`shadow_resolution` 默认每张 512×512 像素。`shadow_memory_budget_mib` 默认将每个视图的图集预估占用限制在 256 MiB。预算按矩形图集的全部槽位计算，包括行尾空位。每个像素按三层计算，每层含 8 字节 RGBA16F 颜色和按 4 字节估算的深度。普通聚光灯、要求阴影的聚光灯和面光源采样依次使用槽位，数量还受 GPU 最大纹理尺寸限制。

默认设置最多容纳 25 张图。填满时单层约 75 MiB，启用两层半透明剥离时共约 225 MiB。要在同一分辨率下使用 64 张图，可将内存预算提高到 576 MiB。降低图数、分辨率或内存预算可以减少开销。将图数或内存预算设为 0 可关闭阴影图分配。

`area_samples_per_block` 默认沿面光源的两条边分别按每格 2 个目标采样划分网格，单面需求量为两轴分段数的乘积，短边至少保留一段。`area_filter_samples` 默认每个阴影采样使用 12 个柔化滤波点。分配时先按距离为每个发光面提供一个采样，再逐步细化。双面光源的两面独立分配。可见灯面通过 `.emission(3)` 设置线性亮度，受场景深度遮挡，每盏灯只写入一次。

预算耗尽或阴影资源尚未就绪时，普通聚光灯和缺少采样的面会提供无阴影照明。需要保持遮挡时，在 `WorldLight` 上调用 `setShadowMapRequired(true)`。此时当前视图会跳过缺少阴影图的整盏聚光灯，矩形面光源则只跳过缺少采样那一面的直射光。灯面仍然可见，灯光句柄保持有效。

模型从两侧投影，零厚度的单面也能挡光。每个采样点使用贴图和顶点的 alpha。透明区域透光，不透明区域遮光，半透明区域按 `1 − alpha` 透光。裁剪材质使用自己的 alpha 阈值。同一条光路最多计算最近两层半透明表面的透射率乘积，另存最近的不透明表面，所以玻璃后面的实墙仍能挡光。阴影同时作用于表面直射光、光束的散射和消光。

地形遮挡使用客户端已加载区块中可遮挡方块的遮挡形状。整块石头挡住整束光，台阶会按实际形状遮光，普通玻璃与草丛透光。阴影相机跟随灯口，镜头外的墙仍能挡光。启用 Iris 光影包时，模型和地形继续使用同一套聚光灯深度图。

对于不参与原版面剔除（`canOcclude() == false`）的不透明薄板，可将方块加入 `lattice:world_light_occluders` 方块标签。对于已标记的 `RenderShape.MODEL` 方块，地形阴影优先使用显式绑定的 `occlusion` 形状，否则使用 `getOcclusionShape`。这样可以单独指定遮光范围，保留原版面剔除和碰撞行为。遮光盒向宿主方块外延伸的距离应控制在 1/4 格以内，以便视锥剔除时正确保留。只标记需要遮光的方块，保留玻璃等透光材质的默认行为。

如果用两盏聚光灯分别表示落在表面的光斑和空气中的光束，请为两者都启用阴影。下面的雨夜实测仅切换两束近光的体积光阴影。上方的远光从矮墙上方通过。

| 近光光束关闭阴影 | 近光光束开启阴影 |
| --- | --- |
| ![近光穿过矮墙](images/world-lights/shaft-off.jpg) | ![近光停在墙前，远光越过墙顶](images/world-lights/shaft-on.jpg) |

聚光灯按场景原色提升暗部，压缩高亮度入射光，再按剩余亮度空间叠加。同一束强光下仍可分辨泥土和草的纹理。下图对比同一机位的旧版与当前渲染。

| 场景 | 旧版 | 当前 |
| --- | --- | --- |
| 泥土，开启光影 | ![泥土上的高光泛白](images/world-lights/soil-before.jpg) | ![光斑内可见泥土纹理](images/world-lights/soil-after.jpg) |
| 石墙，关闭光影 | ![光线穿墙照亮草地](images/world-lights/wall-before.jpg) | ![石墙挡住车灯](images/world-lights/wall-after.jpg) |

以上车灯实测使用 [跨越](https://github.com/KuaYueTeam/KuaYue) DFH2（[资源许可](https://github.com/KuaYueTeam/KuaYue/blob/main/LICENSE-RESOURCES)）。开启光影的画面使用 Complementary Unbound r5.9.3。

下图的聚光灯没有设置遮罩。图案来自一张旋转的 `.bbmodel` 单面，灯从背面照射。用 `the optional film workflow in [Lattice-Demos](https://github.com/KasugaLibGroup/Lattice-Demos)` 录制。

![玫瑰窗的实心边框和两种透光率的花瓣](images/world-lights/rose.jpg)

Create 适配器使用装配结构的插值姿态和缓存方块网格。车窗按方块贴图透光，与挡雨设置无关。下图对比了同一车厢、相同机位和灯光下的侧窗投影。

| 开启阴影 | 关闭阴影 |
| --- | --- |
| ![侧窗投影](images/world-lights/train-on.jpg) | ![同机位关闭阴影](images/world-lights/train-off.jpg) |

![天窗玻璃及横梁在过道上的投影](images/world-lights/train-sky.jpg)

## 参数和更新

### 放进 scene 并移动

`WorldLightTarget` 是 `WorldDisplayTarget`，可以和模型、UI 一起加入嵌套的 `WorldDisplayScene`。
使用已有 `SceneModels` 挂载到世界；节点的位置、矩形方向和尺寸都会继承 scene 与挂载点的变换。

```java
WorldDisplayScene scene = new WorldDisplayScene();
WorldLightTarget light = scene.add(new WorldLightTarget(
        LightSource.point(0, 3, 0).temperature(2700).intensity(30).build()));

SceneModels models = SceneModels.open(level);
SceneModels.Entry mount = models.add(scene, new Vec3(10, 64, 10));

light.moveBy(2, 0, 0);                      // 在光源节点的局部坐标中移动单灯
light.position(new Vec3(0, 4, 0));          // 设置单灯局部位置
scene.transform(new Matrix4f().translation(3, 0, 0).rotateY(0.5f));
mount.position(new Vec3(20, 64, 10));        // 移动整个世界挂载点
scene.visible(false);                      // 隐藏整个子树的光源
scene.visible(true);
scene.remove(light);                       // 关闭该节点，移除对应光源
models.close();                           // 关闭挂载、scene 和全部子灯
```

这些 API 均在客户端渲染线程调用。`WorldDisplayScene` 和 `WorldLightTarget` 位于
`cn.kycraft.lattice.rendering.models.mc.scene.display`；`SceneModels` 位于 `cn.kycraft.lattice.scene`。
`light.position(...)` 和 `light.moveBy(...)` 编辑应用节点自身变换前的光源位置。节点使用默认的单位变换时，这些坐标轴与父 scene 的坐标轴一致。
`mount.follow(host)` 可复用 `SceneHost` 跟随移动物体，每个相机只采样当前 pose，不推进场景时间。
场景关闭、节点移除或宿主消失时，由挂载的生命周期清理光源。隐藏会移除渲染实例，再次显示时重新挂载。

面光源保留完整旋转（包括 roll）和面板尺寸缩放。非均匀缩放或剪切下，作用范围和球形介质使用包围球近似，
而矩形发光面仍采用完整仿射变换。通过 `WorldLights.spawn` 创建的独立光源也在 `WorldLight`（由 `EffectHandle<WorldLight>.effect()` 获取）上提供 `moveTo(x, y, z)` / `moveBy(x, y, z)`。

| 参数 | 语义 |
| --- | --- |
| 世界坐标 | 双精度方块坐标。GPU 上传前先减去当前相机坐标，保留远处世界的局部精度 |
| `temperature(kelvin)` | 可选的 1000–40000 K 近似色温；不设置时为白色 |
| `color(new LightColor(r, g, b))` | 直接设置线性 RGB；与 `temperature` 互相替换，以最后设置为准 |
| `intensity(value)` | 非负相对强度，0 关闭发光；并非校准的流明或坎德拉 |
| `range(blocks)` | 正数，有限作用范围；边界平滑衰减到 0。体积光同时以此作为介质半径 |
| 面光源尺寸 | 矩形宽、高，单位方块；强度代表单位面积辐射亮度，因此扩大面板会增加总能量 |
| `rotation(yaw, pitch)` | 度数，零角度面朝 +Z，pitch +90 向下；矩形宽度轴随 yaw 旋转 |
| `twoSided(true)` | 矩形两面发光，默认单面；不创建可见的灯具模型 |
| `medium(density, anisotropy)` | 聚光灯和体积光的非负散射/消光系数。各向异性范围 -0.9–0.9 |
| `rainDensity(value)` | 世界降雨强度达到 1 时的介质密度，默认与 `medium` 设置的密度相同。降雨强度只影响空气散射和消光 |
| `gaussianBeam(true)` | 聚光灯光斑和光柱从轴线向外按高斯曲线衰减，灯口附近的散射使用 5 方块的平滑半径 |
| `baseRadius(radius)` | 聚光灯灯口半径（方块），默认 0（锥点）。设为灯罩半径把光锥变成截头锥体，纯 ALU 计算，无 3D 遮罩开销与体素欠采样 |
| `surfaceLighting(bool)` | 是否照亮表面，默认 true。设为 false 只保留体积散射，避免 HDR 显示器上光柱过曝周围表面 |

`LightSource` 为不可变值，更新时整体替换，避免 tick 和渲染读到一半修改的数据：

```java
LightSource current = lamp.effect().source();
lamp.effect().source(current.toBuilder().position(12, 65, 10).intensity(40).build());
lamp.remove(); // 或 lamp.effect().close()
panel.remove();
mist.remove();
```

色温使用 [Tanner Helland 的近似拟合](https://tannerhelland.com/2012/09/18/convert-temperature-rgb-algorithm-code.html)，
并将结果转换为线性 RGB；它是美术用色调，不是光谱模拟。

## 渲染路径与边界

复用现有 shader 注册、后处理图、场景颜色/深度复制、fullscreen draw 和 `TBOBuffer`。
收集与处理运行在 `POST_PROCESS` 的 priority 700/701，位于内置水面处理之前。
默认将所有光源合并为一次全屏处理，按可见数量上传光源。
相机各自使用其矩阵、世界、位置和输出尺寸；绘制不会推进光源时间。

shader 文件位于 `assets/lattice/shaders/core/lighting/world_lights.{json,vsh,fsh}`，
通过 resources 加载，支持现有资源重载流程。程序中没有内嵌新增 GLSL。

这是基于场景深度的动态光照：能影响写入该深度的原版方块和 Lattice 模型，并从相邻深度重建法线。
表面颜色近似材质反照率，没有独立 PBR 材质通道或间接反弹。缺少独立深度和法线的透明表面不能单独受光。
每盏投影灯从灯口附近向外搜索地形，只访问已加载区块。搜索范围按区段对齐，最大边长 1,024 格。每帧每盏灯最多检查 65,536 个方块、提交 8,192 个遮挡盒。超出预算时，近处的遮挡物优先。
这些光源不修改原版方块光照值，不影响刷怪或游戏逻辑。开启 shader pack 时，其深度及色彩约定需要单独验证。

体积光默认以 24 步、半分辨率在球形介质内积分，包含平滑密度、消光和 Henyey–Greenstein 相函数；
积分范围由当前视线的场景深度截断，支持相机位于介质内部。它不是 billboard。
步进样本按像素用交错梯度噪声做分层抖动，样本始终落在裁剪区间内，较少的步数也能保持平滑。带 3D 遮罩的体积光先把视线裁剪到非零体素的紧致包围盒，稀疏遮罩可跳过绝大部分空步。
多个体积的散射近似相加、光学厚度相加，没有完整求解重叠介质之间的多次散射。
面光源的阴影采样数由共享的 `world_lights.shadow_map_budget` 和 `area_samples_per_block` 配置共同决定。可见光源达到 8 盏或存在密度大于零的体积光时，渲染器尝试按 64×64 像素分块，保留每块内的光源顺序。
点光源、聚光灯和体积光按球体的投影轮廓计算分块范围。聚光灯在积分前还会把视线裁到外锥的包围棱锥。面光源分别投影变换后的两条半轴，再沿各裁剪坐标轴计入作用距离。
跨越相机平面的光源覆盖全部分块。覆盖过密或索引超出纹理缓冲区容量时，渲染器直接遍历可见光源。

### 调整体积光质量

```java
WorldLights.setVolumeQuality(new WorldLights.VolumeQuality(24, true));
```

该设置影响所有视图。第一个参数为每条光线的积分步数（1 到 128），第二个参数开启半宽、半高的散射缓冲区。
合成时根据深度过滤相邻样本，边缘没有可用样本时重新积分。表面照明始终保持全分辨率。
较少步数和半分辨率可能使细节变软。默认值即 `new WorldLights.VolumeQuality(24, true)`；需要完整质量时传入 `new WorldLights.VolumeQuality(48, false)`。
验证时可在下面的客户端命令中加 `-PlatticeTestHalfVolume=true` 启用示例配置。

## Demo 和验证

```sh
./gradlew :modules:modelling:modelUnitTest :modules:modelling:renderGlTest --offline
./gradlew :modules:modelling:runClientHeadless \
  -PlatticeTestWorldLights=true \
  -PlatticeClientDirectory=run/world-lights-demo --offline
```

客户端每次会自动创建独立的 `world-light-demo-<时间戳>` 世界，在玩家出生点附近搭建测试房间，
以 960×600 和 480×300 两个机位输出基线、暖/冷点光、强度、面光、体积光、组合、单灯移动、
父 scene 移动、隐藏、恢复、关闭，以及 Blockbench 导出光源、骨骼移动与模型关闭后的画面，共 30 张。
图片及 `report.json` 写入指定运行目录的 `debug/world-lights/`，完成后自动退出。
请使用专用运行目录；该 demo 会修改其测试世界。

独立 GL 回归使用生产 shader 和生产数据布局，验证色温、衰减、强度、面板方向、双面发光、
体积深度遮挡、插入顺序与移除恢复，并保存低分辨率像素验证图。
