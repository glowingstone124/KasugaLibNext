# 列车与车厢设备

[English](./train-carriage-devices.en.md)

Lattice 提供两种生命周期。TrainDeviceManager（TDS）随 Train 收集车厢、组织存档与同步、维护线路关系、推进计算阶段和汇总全列动力。CarriageDeviceManager（CDS）随 Carriage 管理设备、局部系统及其持久状态。全列扩展按 Train 注册，本车扩展按 Carriage 注册。第三方设备无需引用跨越。

车厢 UUID 标识载体，局部方块坐标和设备 UUID 标识安装位置与实例。列车 UUID 和车厢下标随编组改变。合列、解编和翻转时保留车内设备，更新路由并重新计算车际通路。物理模组更换镜像时应让同一台物理车体继续拥有原来的车厢状态。解体、卸载和暂时无法观察车辆应分别处理。

一个服务端游戏刻内，先收齐全部车厢的本地输入，再投递本车信号，运行监控，交换线路允许的请求，各车独立执行，最后交给全列动力或物理后端。跨车传递不重播本车事件。未连重联线的车厢独立选择驾驶台。连接线只传递其支持的请求，最终牵引和制动仍由各车决定。

持久化随车厢写入。TDS 只维护全列内容和车厢关系。单车系统不必另存一张按车厢 UUID 索引的全列状态表。

## 注册和寻址

全列功能继续通过 `TrainSystemReg` 注册。车内功能实现 `CarriageDeviceSystem`，在公共初始化阶段注册一次。下面以已有设备定义和自定义的车内系统为例。

```java
var radio = CarriageSystemReg.create(ResourceLocation.parse("example:radio"), RadioSystem::new);
radio.register(false);
TrainDeviceReg.bind(transceiver)
        .connect((mount, device) -> radio.get(mount.carriage()).attach(mount.location(), device))
        .register();
```

`RadioSystem` 的构造参数是当前 CDS，`attach` 返回可关闭的连接。按需创建的系统使用 `register(false)`。需要每车主动扫描设备的系统使用 `register(true)`。局部系统通过 `saveCarriage` 和 `loadCarriage` 读写独立的数据。键名来自注册 ID。

- 已知车厢 UUID 时用 `findCarriage` 找到当前车厢。没有找到表示本列不含这节车。已知完整设备地址时用 `carriage(location)`，它还检查列车 UUID 和当前下标。
- 在本车的 `scan` 中建立连接，在 `updateInputs` 中发布输入，在 `updateMonitors` 中计算保护。扫描结果可由同车系统共享。不要用运行顺序决定设备之间的绑定。
- 换序后在 `rerouted` 中更新地址。移交或卸载会先调用 `suspended` 释放旧连接。此时方块可能已经不可写。实际拆回方块由 `notifyDisassemble` 处理。
- `cds.circuit().resolution()` 是本车的执行结果。整列入口保留给既有调用者和共享执行机构。逐车施力时使用各车的结果，不能把整列摘要分别施加到每一根车轴。

## 共享显示版本的接口迁移

* `TrainDistanceIntegrator.getAndResetDistance(observer)` 首次读取或重置后首次读取返回 0。以后每次读取返回当前累计距离减去该观察者上次读取值，仅推进该观察者的基准。旧实现按相反顺序相减，读取后基准不变。曾手动取反的调用方应去掉取反。需要重复查看同一段累计距离时，用 `getDistance(observer)`。
* `CustomBoundary.onPropagateFinished(side)` 在本端发起的传播成功发布区段后调用。遇到不完整的图，已访问的端点和边会撤回旧区段，端点保持待更新。重试期间不会触发完成回调。依赖每次尝试的逻辑应放到自己的更新周期。
* `TrainDeviceReg.connect` 在重新挂载前关闭原绑定。仅当同一路由的注册可以安全重叠，且旧句柄可以独立释放或返回完全相同的句柄时，使用 `connectShared`。绑定到运行对象整体的 `runtime::detach` 应使用普通 `connect`。
* 铁路扩展读取发生异常时，服务端按类型记录错误，被拒绝的区段或边载荷保留原 NBT。修复解码器后再加载存档即可重试。缺少已注册类型的存档仍按世界加载提示处理。
* 读取旧版 `TrainDeviceSystems` 时，按 `CarriageId` 将旧记录补入车厢缺少的 `Circuit` 或 `Security`。车厢已有的各项分别优先，即使内容为空也保留。未匹配的行、重复声明和无法识别的版本留在列车表中。下次保存时，已转入车厢的记录只由该车厢写出。
* 只有铁路文件确实不存在时，服务器才会新建铁路库。若现有文件无法解压或铁路容器结构错误，服务器会停止加载。请先备份世界并检查日志中的文件和字段，必要时从完好的备份恢复。
