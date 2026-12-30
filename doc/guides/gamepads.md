# 手柄输入

在客户端主线程完成 GLFW 初始化后创建一个 `Gamepads`。宿主处理完平台事件后，每帧或每个客户端 tick 调用一次 `poll(active)`。把返回的不可变快照分发给需要这一轮按键边沿的消费者，应用自行配置操作绑定。

```java
import cn.kycraft.lattice.client.input.Gamepads;
import cn.kycraft.lattice.client.input.GamepadState;

final class ControllerMonitor {
    private final Gamepads pads = Gamepads.glfw();

    void sample(boolean active) {
        for (GamepadState pad : pads.poll(active)) {
            if (pad.status() != GamepadState.Status.PRESENT) {
                System.out.println(pad.device().name() + " " + pad.status());
            }
            if (pad.pressed(GamepadState.Button.A)) {
                System.out.println(pad.leftStick().x() + " " + pad.rightTrigger());
            }
        }
    }
}
```

## 接入和断开

- `CONNECTED` 是新连接的首次读数，`PRESENT` 用于后续采样。`DISCONNECTED` 在断开时出现一次，摇杆与扳机归零，原先按住的按钮产生释放边沿。
- 用同一轮询器的 `device().connection()` 跟踪一次连接。槽位可复用，同型号设备可共用 GUID。槽位中的 GUID 变化时，同一轮先返回旧设备断开，再返回新连接。两次轮询之间若同一 GUID 在原槽位断开又接回，轮询器只看到最终状态。
- 将窗口焦点和当前上下文是否接受输入合成 `active`。失焦期间继续轮询并传入 `false`。初次连接和恢复焦点时，各个按键、摇杆和扳机分别在回中或释放后启用。
- 宿主管理 GLFW 事件、设备映射和回调。关闭 GLFW 前停止轮询，丢弃轮询器即可释放它的状态。

## 读数

`down` 表示当前按住，`pressed` 和 `released` 只在状态改变的那一轮为真。两个摇杆均以右、下为正，输出限制在单位圆内。扳机从释放到按到底为 0 到 1。`Gamepads.glfw(0.15f, 0.05f)` 给出默认摇杆径向死区和扳机空行程，剩余行程线性映射到满量程。

使用 [GLFW 标准手柄映射](https://www.glfw.org/docs/3.3/input_guide.html#gamepad)的设备会自动出现在轮询结果里。宿主可在初始化后通过 `glfwUpdateGamepadMappings` 补充映射。

## 验证

```sh
./gradlew :modules:core:test --tests 'cn.kycraft.lattice.client.input.GamepadsTest'
./gradlew :modules:core:gamepadGlfwTest
```

第一项用构造的 LWJGL 手柄状态验证按钮、轴、焦点和设备生命周期。第二项需要图形桌面，在独立进程中初始化 GLFW、检查宿主回调和轮询结果。输出中的 `mapped` 是第一次采样时识别到的手柄数。
