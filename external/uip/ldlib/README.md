# LDLib2 world-space UI

`LdElement` hosts an LDLib2 `ModularUI` on Lattice's world-space canvas. The same
LDLib2 controls, styles and local state are rendered into the panel and receive
input through the existing world-plane picking and capture path.

Create the UI after client resources have loaded, then attach it on the client thread:

```java
var root = new UIElement().addClass("panel_bg")
        .layout(layout -> layout.width(320).height(180));
root.addChild(new Button().setText("World button", false));
var ui = ModularUI.of(UI.of(root, StylesheetManager.MODERN));
var transform = new Matrix4f().translation(10, 65, 10).scale(.006f, -.006f, 1);
var panel = LdElement.attach(Constants.UI_BACKEND, ui, 320, 180, transform);

// Move the existing panel; the backend copies this matrix.
Constants.UI_BACKEND.setTransform(panel, nextTransform);

// Call on the client thread when the owner removes its panel.
panel.close();
```

Dimensions and LDLib2 element positions are host GUI pixels. The matrix maps them
to absolute world coordinates; the backend handles camera-relative rendering.
Local +X points right and local +Y points down. A negative world Y scale produces
an upright panel. Each attached `ModularUI` must have its own widget tree and no
existing screen host.

The adapter ticks each panel once per client tick and temporarily disables
LDLib2's optional render-driven ticking. Closing is idempotent, restores that
policy and clears the UI's screen reference and internal focus. Removing the
backend registration, leaving its world or disconnecting also closes the panel.

LDLib2-specific rendering compatibility lives in this module's `compat` package.
Its client-only hook uses premultiplied blending for LDLib2's SDF rectangles and
preserves destination alpha in both ordinary screens and world panels. Transparent
hover/focus outlines and rounded corners therefore retain the existing background.
The hook restores the caller's blend factors after each draw.
The shared world-UI backend contains no LDLib2 hooks or dependencies.

`ModelPreviewElement` displays a model published by the model loader inside either
kind of LDLib2 UI. It uses the shared `GuiModelPreview` renderer and closes its
private model/GPU resources when removed. See [UI model previews](../../../doc/reference/ui-model-preview.en.md).

With no active Minecraft screen, the crosshair can select the panel. Editable
LDLib2 `TextField` and `TextArea` focus temporarily captures keyboard input;
Escape clears it and returns to gameplay. For a free cursor, call
`Constants.UI_BACKEND.openPointer()` from gameplay. Escape leaves cursor mode
while the world panel remains in place. Application actions that change server
state still need the application's own networking and validation.

The former interactive clients and world-UI smoke launcher were moved to the
Lattice-Demos source archive. This adapter project only builds the reusable
integration API and its ordinary tests. The core library has no LDLib2 demo
startup properties or demo-specific run configurations.

For declarative controls, see the separate [Compose adapter](../ldlib-compose/README.md).
`LdMenuElement` can move a normally opened server-backed menu to the same world canvas while
retaining its menu synchronization; the Compose guide describes ownership and cleanup.
LDLib2 2.2.44 rendering uses its public `UISurface` contract for canvas size, clipping and visual
layers. SDF compatibility is scoped to its internal rectangle draw, with strict injection targets.

## Server-owned shared screens

Create one `SharedModularUI` per running application on the logical server thread.
Store it on the device. Give each viewer a separate menu by calling `attach`.
The server checks the two predicates for viewing and operating respectively.

```java
var root = new UIElement().addClass("panel_bg");
var screen = SharedModularUI.create(UI.of(root), StylesheetManager.MODERN,
        player -> device.canView(player), player -> device.canOperate(player));
var draft = new TextField();
var saved = new Label();
var save = new Button().setText("Save", false);
screen.validate(draft, text -> text.length() <= 64);
screen.onClick(save, draft, actor -> {
    device.save(actor, draft.getValue());
    saved.setText(draft.getValue(), false);
});
root.addChildren(draft, save, saved);
screen.attach(player, Component.literal("Editor"));
```

Use the stylesheet argument to load a client resource such as
`example:lss/editor.lss`. LDLib skips layout and style lambdas on the server.
This adapter handles plain panels, labels, buttons, scroller content, switches,
string selectors and plain text fields. Use distinct, stable string keys for
selector choices. The native dropdown and scroll offset belong to each viewer.
All attached viewers receive the shared fields. Keep secrets out of this tree.

- Bind application buttons through `onClick`. Callbacks receive the actual actor.
  Use the draft overload for actions that require an accepted edit. Register
  server validation with `validate`. A field has one editor at a time.
- Add list rows with `addScrollViewChild`, clear with
  `clearAllScrollViewChildren` and sort with `screen.reorder(list, order)`.
  Pass a mounted confirmation panel to `screen.modal(panel)`. Removal revokes
  the associated actions. Bind callbacks again when remounting buttons.
- Wrap background results on the server thread in `screen.update(...)` or call
  `screen.changed(element)` after changing a value. A dirty batch compares the
  supported node values and publishes only changed nodes and removals. Large
  snapshots and patches use `SharedFrames` in Lattice core. Each compressed part
  holds up to 24,000 bytes. A frame allows 16 MiB compressed and 64 MiB of
  accounted NBT. A gap or a 15-second timeout triggers a fresh snapshot.
  The application owns the revision. Opaque request keys identify resends
  among the last 256 requests without ordering gestures from different viewers.
- The device owns its tasks. Closing a viewer's menu releases that viewer's
  editing and pointer state. Call `screen.close()` when the application ends.

### Multiplayer development check

Run the module's server and client development configurations with the VM option
`-Dlattice.sharedTest=true`, separate game directories and distinct player names.
Use an isolated test world. `SharedFileDemo` creates a fresh temporary directory
under the server working directory. `SharedFileProbe` opens `/sharedtest` after
joining and logs actual widget ids, values, order and input acknowledgements.
Both classes and the demo stylesheet belong to `contentTesting`.

1. Click Next from two clients. Row 5 advances to row 7. Press F6 on the first
   client to replay its last request key as another Next. The row stays at 7.
2. Reverse the list, select a file, change the dropdown and edit a draft.
   F8 inserts two committed Chinese characters into the focused field.
   Save from the editor, open Delete and connect a third client.
3. Compare `SHARED state` entries across viewers. The same revision, modal and
   ordered nodes should appear with different local coordinates. Confirm from
   two clients. Check the directory and the single deletion in the server log.
4. F7 drops the next patch on one client. Make two changes from another client.
   The first client requests a snapshot and catches up. Disconnect an editor
   and continue editing on another client. Reopen with `/sharedtest`.

Use `-Dlattice.sharedLarge=true` on the test server to include incompressible
test labels. Set `-Dlattice.dropPart=true` on a test client to drop one part
and check recovery. Both options are confined to the development fixture.

### Input and snapshot limits

Keep shared `TextField` values within 2,048 UTF-16 code units on both sides, including initial values and updates inside `update`. A longer value fails snapshot validation and closes the affected application. Use a custom view with `SharedFields` and its explicit per-field limit for longer notes. A failed application callback returns an error acknowledgement and releases the matching text edit. The next update shows the authoritative value.

Pass only application children to `reorder`. LDLib keeps its internal children in their existing slots. Each NBT key and string must fit 65,535 modified UTF-8 bytes. Snapshots are limited to 64 MiB of accounted NBT and 16 MiB compressed.

A full resync clears focus in the requesting view. The server releases that view's text edit before sending the snapshot. Other viewers keep their edits. For custom controls using `SharedFields`, the 128 KiB accounted NBT limit applies to the entire merged snapshot. If an update exceeds it, `apply` returns false and the previous values and revision remain available.
