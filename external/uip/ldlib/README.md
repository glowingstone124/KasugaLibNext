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
