# Built-in Effects and Spatial Audio

Modelling and Render Core provide reusable post-processing, water simulation, and spatial audio. They integrate with scenes through the managed rendering pipeline. Java configuration and lifecycle contracts live in [Javadoc](https://lib.kycraft.cn/en/docs/reference/README).

## Automatic camera exposure

Register an `AutoExposurePass` during client pipeline setup. Give the pipeline its own `ResourceLocation` as `owner`. Retain the scope and call `scope.close()` on the render thread when the pipeline ends. For a camera cut, call `exposure.reset()` to start each view from its next reading.

```java
RenderPipelineScope scope = RenderPipelineScope.create(owner);
CameraExposure.Settings response =
        new CameraExposure.Settings(0.18, -6, 3, 0.10, 0.50);
AutoExposurePass exposure = scope.own(new AutoExposurePass(
        scope, owner.withSuffix("/meter"), response, AutoExposurePass.Encoding.SRGB));
scope.postProcess(RenderPipelineDescriptor.builder(
        owner.withSuffix("/exposure"), RenderPhase.POST_PROCESS).build(), exposure);
```

These frames use the same Lattice cloud image and start at +2 stops. From left to right they show 0, 100 and 1,000 ms after the light changes. The target grey is 0.18 and the exposure range is −6 to +3 stops. The remaining gap in stops halves every 0.10 seconds while darkening and every 0.50 seconds while brightening.

![One cloud field at three exposure times](../assets/camera-exposure.jpg)

Each view alternates between two 1×1 floating-point targets. The GPU meters mean linear luminance on an evenly spaced 16×16 grid and preserves alpha. Use `SRGB` when the shader must decode and encode sRGB. Use `LINEAR` for floating-point HDR or hardware conversions. Apply exposure before tone mapping.

To adjust a single layer, give it a separate pass and call `exposure.apply(post, source, output, nowNanos)` with distinct targets. Keep using the input if the call returns `false`. Small lights can fall between grid samples. If the scene supplies its own estimate, create one `new CameraExposure(response)` per camera. Pass linear luminance and a monotonic nanosecond timestamp to `update` each frame and multiply the desired linear colours by the returned gain.

## Black-hole lensing

The black-hole effect feeds scene color and depth into a post-processing pass, distorts the background through gravitational lensing, and can add an accretion disk and halo. Attach the effect to the active world or scene and release its handle when the host closes.

## Shallow-water simulation and optics

A shallow-water grid can advance surface height and velocity on the CPU, then pass the result to client effects for waves and refraction. Grid size, resolution, and update frequency affect performance; start with a small area and a lower update rate while tuning.

## Scene tracks and spatial audio

Scene tracks manage synchronized audio clips. Spatial audio derives playback from the source and listener positions in a scene. Close audio objects with their scene to avoid retaining resources after a world change.

On the client thread, call `SpatialAudio.play(sound, category, position, gain, pitch, loop, airAbsorption)` with a mono clip and a world position in blocks. The final argument sets the OpenAL air absorption factor from 0 to 10. A value of 1 uses the mixer's reference setting, which reduces high frequencies with distance. Pass 0 or omit the argument to preserve the original tone. Devices without EFX retain standard distance attenuation. For loops, call `Voice.move` on the returned handle as the source moves and `Voice.close` when the scene ends.

For continuous synthesis, call `SpatialAudio.playPcm(sound, category, position, gain, airAbsorption, source)`. Give each voice its own `PcmSource`. The sound thread requests up to 1,536 mono samples per call at 48 kHz. Fill the borrowed array with amplitudes from −1 to 1 and return the sample count. Return zero to finish playback. Publish immutable controls from client ticks and keep oscillator state on the sound thread.

## Scene transitions

To carry an instrument display across a level change, call `UIBackend.stageSnapshot(panel, fallbackPainter)` on the render thread while the source is registered. Register the returned panel at its destination after the switch. The snapshot inherits the source resolution and can reuse its cached pixels. Its painter supplies the image after invalidation. Keep interaction on the live panel and call `removeRenderable(snapshot)` when the live display takes over or the transition is cancelled.

When retiring a large set of meshes, call `VertexBufferRetirement.spread(() -> releaseMeshes())` on the render thread. The callback runs immediately and closed Minecraft vertex buffers become invalid at once. Lattice deletes their GL objects at the end of subsequent frames with a target budget of 0.75 ms per frame. Check `pending()` for the remaining count. The queue holds up to 262,144 object names and deletes excess names synchronously.

When the next camera position is known, call `TerrainGridPreparation.begin(renderer, distance, minY, sectionCount, near)` on the render thread. Use chunks for the distance, blocks for `minY`, and vertical sections for `sectionCount`. If it returns null, use the ordinary rebuild. Keep one plan per view and call `plan.advance(nanos)` each frame. The soft budget is checked every 32 empty sections. Wrap one native rebuild in `plan.install(rebuild)`. The plan only applies to a matching dispatcher, grid size and height range. Any remaining sections are constructed during installation. Discard an uninstalled plan on cancellation. Preparation requests no chunks and transfers no blocks, entities or compilation jobs.

Preparation supports native grids at 2 to 32 chunks, up to 101,400 sections. The camera position is a hint. Vanilla moves the grid if the actual placement differs. Each plan can be installed once. Unfinished sections still have to be built synchronously at the switch.

Native grids built inside `spread` keep the Java buffer for each layer and allocate GL names on first bind. At retirement only sections that compiled, changed or exposed a buffer need a release pass. A first lookup on an already retired section also yields an invalid buffer. Regular grids keep the full release pass. Both paths reject late compilation results and block entity list updates from a retired grid. Use an explicit snapshot to retain meshes for drawing.

Several jobs can run between section compilation and drawing. A dispatcher stops accepting uploads before draining its queue. Cancelled uploads release the mesh or index data and let the associated future finish. A rebuild defers translucent sorting. If a write replaces the vertices and publication then fails, sorting resumes only when a new translucent layer has been published. This keeps the old indices from being used with new vertices.

To keep nearby terrain on screen, check `CameraTerrainSections.lattice$canRetainTerrain()` and call `lattice$retainTerrain(include, limit)` while the source still has visible sections. The predicate receives packed section coordinates. Exclude geometry that will move, such as a ship. The source can still update these buffers until the switch. Afterwards, call `snapshot.draw(anchor, modelView, projection)` with the source point corresponding to the local origin. Once a slot moves, that snapshot skips it even if the slot later returns to its original coordinates. Draw dynamic block entities separately. Call `snapshot.close()` on the render thread when finished, replacing a view or cancelling. Retired buffers enter the frame queue when their last reader closes. Use `lattice$hasTerrainMesh(block)` to check compilation at a known nonempty position. Check block identity and frustum visibility separately.

For a dimension where the scene supplies all geometry, call `VoxyCompat.excludeTerrain(dimensionKey)` on the client before entering it. The registration lasts for the client process. On compatible ports, Lattice applies the exclusion when `LevelRenderer` creates a Voxy terrain renderer. Iris still reads the original `VoxyConfig.isRenderingEnabled()` setting and registers the shader pack's matrix and view distance uniforms after dimension changes and resource reloads. Use `VoxyCompat.hasActiveTerrainPass(levelRenderer)` to check for a live terrain renderer in the current view. Ports with a compatible `VoxelIngestService.tryIngestChunk` also skip automatic ingestion of its chunks. The filter matches the dimension key. Other dimensions retain the player's settings.

When the main view is about to change dimensions, call `IrisCompat.prepareLevelChange()` on the render thread. If the transition is cancelled, call `IrisCompat.cancelLevelChange()`. These calls need no Iris imports. Preparation is optional and requires an active shader pack and a compatible Iris version.

At the end of each frame Lattice compiles at most one candidate in the main view's GL context. The plan is limited to 192 candidates, 1 MiB per source and 16 MiB of cached source bytes. Plans expire after 30 seconds or when the source pipeline becomes invalid. The target may adopt a compiled stage only if its type, name, GL context and exact source bytes match. Iris still links programs and creates render targets, history buffers and view state. Driver compilation time varies and the first target frame can still stall.

If fragment compilation fails, Lattice rolls back a newly created unpaired vertex shader. Cleanup checks the wrapper, native name and owning context. If an extension switches GL contexts during imports, return to the original context for end-of-frame cleanup before replacing its GL capabilities. Losing the old identity can leave pending native names allocated until context destruction. The JVM option `-Dlattice.iris.disableStagePreparation=true` disables both the preparation hooks and their failure cleanup.

## Debugging and integration

The client command /lattice_effects can inspect registered effects and open the parameter debugging view. Custom effects should use the managed render pipeline and follow the host frame lifecycle. Keep shader source in separate resource files.

See [Shader DSL](shader-dsl.md), [world-space lights](world-lights.md), and [offscreen output](offline-rendering.md) for related workflows. Javadoc is the source of truth for effect classes, resource handles, and adjustable parameters.
