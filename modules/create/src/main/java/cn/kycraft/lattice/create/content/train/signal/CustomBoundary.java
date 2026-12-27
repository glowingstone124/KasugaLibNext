package cn.kycraft.lattice.create.content.train.signal;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackGraph;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import com.simibubi.create.content.trains.signal.SingleBlockEntityEdgePoint;
import jakarta.inject.Inject;
import cn.kycraft.lattice.Lattice;
import net.createmod.catnip.data.Iterate;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public abstract class CustomBoundary extends SingleBlockEntityEdgePoint {
    private final @Inject() CustomTrackSegmentPropagator propagator;
    Map<Boolean, UUID> sidedSegments = new HashMap<>();
    Map<Boolean, Boolean> dirty = new HashMap<>();

    protected CustomBoundary(){
        this(Lattice.getBean(CustomTrackSegmentPropagator.class));
    }

    CustomBoundary(CustomTrackSegmentPropagator propagator) {
        this.propagator = propagator;
        dirty.put(false,true);
        dirty.put(true,true);
    }

    @Override
    public void onRemoved(TrackGraph graph) {
        super.onRemoved(graph);
        if (RailwayManager.isServerThread()) propagator.onRemoved(graph, this);
    }

    public void setSegment(boolean direction, UUID segmentId) {
        sidedSegments.put(direction, segmentId);
    }

    public void setSegmentAndUpdate(boolean direction, UUID segmentId){
        sidedSegments.put(direction, segmentId);
        dirty.put(direction, false);
    }

    public void markDirty(boolean direction) {
        dirty.put(direction, true);
    }

    public UUID getGroupId(boolean direction) {
        return sidedSegments.get(direction);
    }

    @Override
    public void tick(TrackGraph graph, boolean preTrains) {
        if (!RailwayManager.isServerThread()) return;
        for (boolean i : Iterate.trueAndFalse){
            if(shouldUpdate(i)){
                propagator.propagate(graph, this, i);
                if (!shouldUpdate(i)) onPropagateFinished(i);
            }
        }
    }

    /**
     * Runs after this boundary's own propagation attempt publishes a complete side.
     * Incomplete walks keep the side dirty and retry on later graph ticks without calling this hook.
     *
     * @param direction side whose group has just been assigned
     */
    protected void onPropagateFinished(boolean direction) {}

    public boolean shouldUpdate(boolean direction) {
        return dirty.get(direction);
    }

    @Override
    public void write(CompoundTag nbt, HolderLookup.Provider registries, DimensionPalette dimensions) {
        super.write(nbt, registries, dimensions);
        for (boolean i : Iterate.trueAndFalse){
            if(shouldUpdate(i)){
               nbt.putBoolean("ShouldUpdate" + (i ? "Front" : "Back"), true);
            }
            UUID segmentId = sidedSegments.get(i);
            if (segmentId != null) {
                nbt.putUUID("SignalGroup" + (i ? "Front" : "Back"), segmentId);
            }
        }
    }

    @Override
    public void read(CompoundTag nbt, HolderLookup.Provider provider, boolean migration, DimensionPalette dimensions) {
        super.read(nbt, provider, migration, dimensions);
        for (boolean i : Iterate.trueAndFalse){
            this.dirty.put(i, nbt.getBoolean("ShouldUpdate" + (i ? "Front" : "Back")));
            String key = "SignalGroup" + (i ? "Front" : "Back");
            if (nbt.hasUUID(key)) {
                this.sidedSegments.put(i, nbt.getUUID(key));
            } else {
                this.sidedSegments.remove(i);
                this.dirty.put(i, true);
            }
        }
    }

    public void clearDirty() {
        this.dirty.put(false, false);
        this.dirty.put(true, false);
    }
}
