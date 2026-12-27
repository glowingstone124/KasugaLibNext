# Train and carriage devices

[中文](./train-carriage-devices.md)

Choose where state belongs before registering a system. A `TrainDeviceManager` coordinates the carriages in one Create train, including its connections, save and synchronization, update phases and train-wide power summary. A `CarriageDeviceManager` owns the devices and local system state of one physical carriage. A third-party device can use these APIs without a dependency on KuaYue.

The carriage UUID identifies the carrier. A local block position identifies a mount; the device UUID identifies the installed instance. A train UUID and a carriage index describe its current route, not its permanent identity. Joining, splitting or reversing a consist keeps the equipment with its carriage and recomputes the connections between carriages. If a physics integration replaces its view of a physical carriage, pass the existing carriage state to the replacement. Unloading, losing sight of the carrier and disassembling it into blocks are different events.

During a server tick the manager collects the carriages' local inputs, delivers local signals, runs monitors, exchanges requests over the connected lines, and runs each carriage's execution phase before the train or physics backend uses the result. A request crossing a carriage boundary does not replay the originating carriage's local event. Unconnected groups can select their own cab. A connection carries only the requests its lines support; each carriage still resolves its own traction and braking.

Save local system state on the carriage. The train manager keeps train-wide data and the relationship between carriages; a carriage-local system does not need a second train-wide map keyed by carriage UUID.

## Register a system and resolve its address

Register train-wide features through `TrainSystemReg`. For a system that belongs to one carriage, implement `CarriageDeviceSystem` and register it once during common initialization. This example assumes an existing device definition and a mod-provided `RadioSystem`:

```java
var radio = CarriageSystemReg.create(ResourceLocation.parse("example:radio"), RadioSystem::new);
radio.register(false);
TrainDeviceReg.bind(transceiver)
        .connect((mount, device) -> radio.get(mount.carriage()).attach(mount.location(), device))
        .register();
```

The radio factory receives the current carriage manager. The example's `attach` method returns a connection that can be closed. Use `register(false)` to create a system on demand. Use `register(true)` for a system that needs to be initialized on every carriage, for example to scan devices. Persist the system's own data through `saveCarriage` and `loadCarriage`; the registration ID supplies its key.

- With a carriage UUID, call `findCarriage` on the train manager; a null result means this train does not contain that carriage. With a full device address, `carriage(location)` also validates the train UUID and the current carriage index.
- Connect devices during the carriage's `scan`; publish inputs in `updateInputs` and evaluate monitors in `updateMonitors`. Other systems on the same carriage can share the scan results. Bind devices by identity rather than relying on update order.
- Refresh route-dependent addresses in `rerouted`. Release old connections in `suspended` when the carriage is handed over or unloaded; blocks may no longer be writable there. Handle actual disassembly into blocks in `notifyDisassemble`.
- Use `cds.circuit().resolution()` for the local result. The train-level entry remains available for existing consumers and shared actuators. When applying per-carriage forces, consume each carriage's result rather than applying the train-wide summary to every axle.

## Migrating to the shared display release

* The first call to `TrainDistanceIntegrator.getAndResetDistance(observer)` after creation or reset returns zero. Each subsequent call returns the current total minus that observer's previous reading and advances only that baseline. The previous implementation subtracted in the opposite order and left the baseline unchanged. Remove compensating negations. Use `getDistance(observer)` for repeated reads from the same baseline.
* `CustomBoundary.onPropagateFinished(side)` runs when propagation initiated by this side publishes a complete section. Incomplete walks withdraw visited assignments and keep the affected sides dirty for retry. Move per-attempt work to your own tick handler.
* `TrainDeviceReg.connect` closes a binding before reconnecting. Use `connectShared` for idempotent bindings that safely overlap on the same route and return either the identical handle or independently releasable handles. Use ordinary `connect` for runtime-wide callbacks such as `runtime::detach`.
* The server logs failed extension decodes by type and preserves the original segment or edge payload NBT for retry after a decoder fix. Missing registrations follow the world loading prompt.
* When reading older `TrainDeviceSystems` tables, the loader uses `CarriageId` to fill missing `Circuit` and `Security` slots independently. A local slot takes precedence even when empty. Unmatched rows, duplicate declarations and unknown versions remain in the train table. Each carriage saves its own imported state.
* The server creates a new railway store only when the file is absent. An unreadable file or invalid railway container stops loading. Back up the world, check the file and field names in the log and restore a known good backup if needed.
