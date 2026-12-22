# LDLib2 Compose adapter

This optional module uses the official `ldlib2-compose-1.21.1:21.0.0.1:all` distribution,
LDLib2 2.2.44, Kotlin/Compose compiler 2.1.20 and Compose runtime 1.8.2. Its development
clients run NeoForge 21.1.268. The shared Lattice library and the ordinary LDLib2 adapter
do not depend on Compose. Install this adapter together with the LDLib2 adapter, LDLib2
and the official Compose **all** jar, which embeds its runtime dependencies.

Compose controls declarative construction and recomposition. The demo still uses
`StylesheetManager.MODERN`, so its controls share the ordinary LDLib2 appearance.

The upstream APIs (`ComposeElement`, `composeModularUI`, `rememberServerMessenger`,
`UIElementNode`, etc.) remain available. This adapter adds:

- `ComposeWorldUi.attach(...)`: a client-local composition on the existing world canvas.
- `ModelPreview(...)`: a composition-owned preview of a model published by `model_loader`.
- The LDLib2 adapter's `LdMenuElement.attach(...)`: move an already-open, server-backed
  menu into world space while retaining its normal synchronization channel.

See the [Chinese integration guide](../../../doc/reference/ldlib-compose.md) for complete
examples and lifecycle rules. Follow the upstream [state and server-driven UI rules](https://low-drag-mc.github.io/LowDragMC-Doc/zh/ldlib2/ui/compose/state-and-sync.html#server-driven-ui):
register synchronization values and RPCs in `createUI` on both sides, outside the composition;
send named messages from composed controls. Dynamic rows must not register additional slots.

The former Compose client demo and its paired smoke launcher were moved to the
Lattice-Demos source archive. This module only builds the reusable Compose
adapter. The core workspace no longer defines Compose demo launch properties or
demo-specific run configurations.

Runtime validation is platform-specific; macOS arm64 game results do not imply Windows/Linux
or Iris game results. A LAN test is distinct from a physical dedicated-server test.
