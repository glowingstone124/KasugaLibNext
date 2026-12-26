package cn.kycraft.lattice.rendering.models.mc.scene.display;

import cn.kycraft.lattice.rendering.models.mc.scene.*;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.ModelDisplayPanel;
import cn.kycraft.lattice.rendering.models.mc.backend.UmlPreviewSource;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import java.util.*;

/**
 * Owns a Minecraft model source, the selected layer layout and its progressive stacking clock.
 * Screen and world panels can control the same model and source statistics.
 */
public final class ModelDisplayTarget extends WorldDisplayTarget {
    private final MinecraftModelSource source;
    private final LayerStackAnimation stacking;
    private LayerLayout layout=LayerLayout.ASSEMBLED;
    private ModelDisplayPanel panel;
    private Matrix4f panelPlacement=new Matrix4f();
    private List<Integer> coordinates;
    /**
     * Takes ownership of the source, reads its initial layer coordinates and installs a stacking
     * controller for that layer count. If initialization throws, the source is closed.
     * @param source model source supplying snapshots, block statistics and layers
     * @throws NullPointerException when the source is null
     */
    public ModelDisplayTarget(MinecraftModelSource source) {
        this.source=Objects.requireNonNull(source);
        try { coordinates=source.layerCoordinates(layout.axis());stacking=new LayerStackAnimation(coordinates.size());controller(stacking); }
        catch(RuntimeException|Error failure){source.close();throw failure;}
    }
    /**
     * Returns the progressive layer clock registered with this target's controller scope.
     * @return this model's stacking controller
     */
    public LayerStackAnimation stacking() { return stacking; }
    /**
     * Reads the currently selected layout.
     * @return current axis, layer range and separation
     */
    public LayerLayout layers() { return layout; }
    /**
     * Replaces the layout. Changing axis rereads the source's coordinates and resets the stacking
     * clock to show all of those layers; changing only range or separation preserves the clock.
     * @param next layout to install
     * @return this target
     * @throws IllegalStateException when the target is closed
     * @throws NullPointerException when the layout is null
     */
    public ModelDisplayTarget layers(LayerLayout next) {
        requireOpen();Objects.requireNonNull(next);
        if(next.axis()!=layout.axis()) { coordinates=source.layerCoordinates(next.axis());stacking.layers(coordinates.size()); }
        layout=next;return this;
    }
    /**
     * Reads the source layer coordinates cached for the current layout axis.
     * @return cached coordinates used by the stacking controller and model panel
     */
    public List<Integer> coordinates() { return coordinates; }
    /**
     * Asks the underlying source for its nonempty layers, independently of the selected layout axis.
     * @param axis axis to query
     * @return source layer coordinates on that axis
     */
    @Override public List<Integer> layerCoordinates(LayerLayout.Axis axis) { return source.layerCoordinates(axis); }
    /**
     * Queries source block counts on the requested axis, rather than counting rendered faces.
     * @param axis axis to query
     * @return per-layer maps of block identifiers to counts, empty for sources without this data
     */
    @Override public Map<Integer,Map<ResourceLocation,Integer>> blockStatistics(LayerLayout.Axis axis) { return source.blockStatistics(axis); }
    /**
     * Queries the underlying source for block counts along the currently selected axis.
     * @return counts grouped by source layer coordinate and block identifier
     */
    public Map<Integer,Map<ResourceLocation,Integer>> statistics() { return blockStatistics(layout.axis()); }
    /**
     * Replaces the built-in world panel. Its affine placement is copied in target-local space, so
     * a parent scene can move the panel together with the model.
     * @param placement finite, affine, invertible panel-to-target transform
     * @param width panel width in GUI pixels, at least 240
     * @param height panel height in GUI pixels, at least 130
     * @return this target
     * @throws IllegalStateException when the target is closed
     * @throws IllegalArgumentException when the transform or dimensions are invalid
     */
    public ModelDisplayTarget panel(Matrix4f placement,int width,int height) {
        requireOpen();
        if(!placement.isFinite()||!placement.isAffine()||placement.determinant()==0)throw new IllegalArgumentException("Invalid panel placement");
        panel=new ModelDisplayPanel(this,width,height);panelPlacement=new Matrix4f(placement);return this;
    }
    /**
     * Returns the built-in panel when one has been placed.
     * @return current panel, or null until it is created
     */
    public ModelDisplayPanel panel() { return panel; }
    /**
     * Places a 260-by-240-pixel panel beside the currently displayed model snapshot and scales it
     * relative to the model's largest extent.
     * @return this target
     * @throws IllegalArgumentException when the source has no displayable snapshot
     */
    public ModelDisplayTarget autoPanel() {
        var frame=snapshot(LayerLayout.ASSEMBLED,0);
        if(frame==null)throw new IllegalArgumentException("Model source is empty");
        var b=frame.bounds();
        double span=Math.max(.1,Math.max(b.maxX()-b.minX(),Math.max(b.maxY()-b.minY(),b.maxZ()-b.minZ())));
        float pixels=(float)(span/900);
        var placement=new Matrix4f(transform()).invert().mul(new Matrix4f().translation((float)(b.maxX()+span*.05),
                (float)b.maxY(),(float)(b.maxZ()+span*.05)).scale(pixels,-pixels,pixels));
        return panel(placement,260,240);
    }
    /**
     * Contributes this target's optional built-in panel to display traversal.
     * @return empty list before placement, otherwise a single local panel placement
     */
    @Override protected List<Panel> contentPanels() { return panel==null?List.of():List.of(new Panel(panel,panelPlacement)); }
    /**
     * Advances the private instance for UML-backed sources using the logical tick duration.
     * @param tick logical tick identifier supplied by display traversal
     * @param deltaSeconds elapsed logical time in seconds
     */
    @Override protected void tickChildren(long tick, double deltaSeconds) {
        if (!(source instanceof UmlPreviewSource uml)) return;
        ModelInstance instance = uml.instance();
        if (instance != null) instance.animate((float) deltaSeconds);
    }
    /**
     * Builds the visible source snapshot. An assembled request uses the selected layout. During
     * stacking, the completed layers stay in place and the entering layer eases along the current
     * axis; picking and rendering use the resulting part transforms.
     * @param requested caller's requested layer layout
     * @param partial interpolation fraction for sampling source and stacking progress
     * @return model snapshot, or null when the underlying source supplies none
     */
    @Override protected Snapshot contentSnapshot(LayerLayout requested,float partial) {
        LayerLayout selected=requested.equals(LayerLayout.ASSEMBLED)?layout:requested;
        if(stacking.state()==LayerStackAnimation.State.COMPLETE || coordinates.isEmpty())return source.snapshot(selected,partial);
        double progress=stacking.progress(partial);
        var full=source.snapshotLayers(selected,partial);if(full==null)return null;
        int completed=(int)Math.floor(progress);
        var parts=new ArrayList<Part>();
        if(progress>0)for(var p:full.parts()) {
            int index=Collections.binarySearch(coordinates,p.layer());
            if(index<0 || index>completed)continue;
            if(index==completed) {
                double f=progress-completed;
                if(f<=0)continue;
                // Smoothstep settles with zero velocity. Geometry and picking use the same placement.
                double offset=(1-f*f*(3-2*f))*.8;
                var move=new Matrix4f().translation(selected.axis()==LayerLayout.Axis.X?(float)offset:0,
                        selected.axis()==LayerLayout.Axis.Y?(float)offset:0,selected.axis()==LayerLayout.Axis.Z?(float)offset:0);
                var one=placed(new Snapshot(p.bounds(),List.of(p)),move,"");parts.addAll(one.parts());
            } else parts.add(p);
        }
        return new Snapshot(full.bounds(),parts);
    }
    /**
     * Replaces the target transform so the assembled source is centered and its largest extent
     * fits the specified world size. Source coordinates remain unchanged.
     * @param extent finite positive side length in world units
     * @return this target
     * @throws IllegalArgumentException when extent is not finite and positive, or the source has no snapshot
     */
    public ModelDisplayTarget fit(double extent) {
        if(!Double.isFinite(extent)||extent<=0)throw new IllegalArgumentException("Invalid fit extent");
        var frame=source.snapshot(LayerLayout.ASSEMBLED,0);
        if(frame==null)throw new IllegalArgumentException("Model source is empty");
        var b=frame.bounds();var center=b.minimum().add(b.maximum()).mul(.5f);
        double span=Math.max(.001,Math.max(b.maxX()-b.minX(),Math.max(b.maxY()-b.minY(),b.maxZ()-b.minZ())));
        transform(new Matrix4f().scale((float)(extent/span)).translate(-center.x,-center.y,-center.z));return this;
    }
    /**
     * Releases the model source owned by this target.
     */
    @Override protected void closeContent() { source.close(); }
}
