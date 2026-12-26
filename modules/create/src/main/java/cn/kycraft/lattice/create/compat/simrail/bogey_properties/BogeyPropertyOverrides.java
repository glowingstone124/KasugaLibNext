package cn.kycraft.lattice.create.compat.simrail.bogey_properties;

import java.util.Set;

import com.crystaelix.simurail.api.bogey.BogeyType;
import com.simibubi.create.content.trains.track.TrackMaterial.TrackType;

import cn.kycraft.lattice.create.compat.simrail.bogey_properties.PropertyBuilder.SimpleConnectorAnchorOffset;

/**
 * Mirrors every override entry of Simurail's
 * {@code com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides} as one {@link OverrideFunc}
 * implementation per override type. Apply through the shared singleton fields or the static
 * convenience methods; both delegate straight to Simurail's registry.
 */
public final class BogeyPropertyOverrides {

    private BogeyPropertyOverrides() {}

    public static final LogicalAxleSpacing LOGICAL_AXLE_SPACING = new LogicalAxleSpacing();
    public static final VisualAxleSpacing VISUAL_AXLE_SPACING = new VisualAxleSpacing();
    public static final AxleSpacing AXLE_SPACING = new AxleSpacing();
    public static final AxleCount AXLE_COUNT = new AxleCount();
    public static final AxlePositions AXLE_POSITIONS = new AxlePositions();
    public static final WheelRadius WHEEL_RADIUS = new WheelRadius();
    public static final ConnectorAnchorOffset CONNECTOR_ANCHOR_OFFSET = new ConnectorAnchorOffset();
    public static final TrackTypes TRACK_TYPES = new TrackTypes();
    public static final TrackWidth TRACK_WIDTH = new TrackWidth();
    public static final TrackHeight TRACK_HEIGHT = new TrackHeight();
    public static final GroundDrivable GROUND_DRIVABLE = new GroundDrivable();

    public static void logicalAxleSpacing(BogeyType type, int value) { LOGICAL_AXLE_SPACING.override(type, value); }

    public static void visualAxleSpacing(BogeyType type, double value) { VISUAL_AXLE_SPACING.override(type, value); }

    public static void axleSpacing(BogeyType type, double value) { AXLE_SPACING.override(type, value); }

    public static void axleCount(BogeyType type, int value) { AXLE_COUNT.override(type, value); }

    public static void axlePositions(BogeyType type, Double[] value) { AXLE_POSITIONS.override(type, value); }

    public static void wheelRadius(BogeyType type, double value) { WHEEL_RADIUS.override(type, value); }

    public static void connectorAnchorOffset(BogeyType type, SimpleConnectorAnchorOffset value) { CONNECTOR_ANCHOR_OFFSET.override(type, value); }

    public static void trackTypes(BogeyType type, Set<TrackType> value) { TRACK_TYPES.override(type, value); }

    public static void trackWidth(BogeyType type, double value) { TRACK_WIDTH.override(type, value); }

    public static void trackHeight(BogeyType type, double value) { TRACK_HEIGHT.override(type, value); }

    public static void groundDrivable(BogeyType type, boolean value) { GROUND_DRIVABLE.override(type, value); }

    /** Logical axle spacing used by the physics constraint, in blocks. */
    public static class LogicalAxleSpacing implements OverrideFunc.Int {
        @Override
        public void override(BogeyType type, java.lang.Integer value) {
            com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides.setLogicalAxleSpacingOverride(type, value);
        }
    }

    /** Visual axle spacing used for rendering, in blocks. */
    public static class VisualAxleSpacing implements OverrideFunc.Double {
        @Override
        public void override(BogeyType type, java.lang.Double value) {
            com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides.setVisualAxleSpacingOverride(type, value);
        }
    }

    /** Both the logical and visual axle spacing, derived from the same visual value. */
    public static class AxleSpacing implements OverrideFunc.Double {
        @Override
        public void override(BogeyType type, java.lang.Double value) {
            com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides.setAxleSpacingOverride(type, value);
        }
    }

    /** Number of axles the bogey spawns. */
    public static class AxleCount implements OverrideFunc.Int {
        @Override
        public void override(BogeyType type, java.lang.Integer value) {
            com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides.setAxleCountOverride(type, value);
        }
    }

    /** Exact axle offsets along the bogey's travel axis, in blocks. */
    public static class AxlePositions implements OverrideFunc.DoubleArray {
        @Override
        public void override(BogeyType type, java.lang.Double[] values) {
            double[] primitives = new double[values == null ? 0 : values.length];
            if (values != null) {
                for (int i = 0; i < values.length; i++) {
                    primitives[i] = values[i];
                }
            }
            com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides.setAxlePositionsOverride(type, primitives);
        }
    }

    /** Wheel radius, in blocks. */
    public static class WheelRadius implements OverrideFunc.Double {
        @Override
        public void override(BogeyType type, java.lang.Double value) {
            com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides.setWheelRadiusOverride(type, value);
        }
    }

    /** Connector anchor offset, optionally differing between upright and inverted placement. */
    public static class ConnectorAnchorOffset implements OverrideFunc<SimpleConnectorAnchorOffset> {
        @Override
        public void override(BogeyType type, SimpleConnectorAnchorOffset value) {
            com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides.setConnectorAnchorOffsetOverride(type, value.asOverride());
        }
    }

    /** Track types the bogey may traverse. */
    public static class TrackTypes implements OverrideFunc<Set<TrackType>> {
        @Override
        public void override(BogeyType type, Set<TrackType> value) {
            com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides.setTrackTypesOverride(type, value);
        }
    }

    /** Track gauge width, in blocks. */
    public static class TrackWidth implements OverrideFunc.Double {
        @Override
        public void override(BogeyType type, java.lang.Double value) {
            com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides.setTrackWidthOverride(type, value);
        }
    }

    /** Track surface height, in blocks. */
    public static class TrackHeight implements OverrideFunc.Double {
        @Override
        public void override(BogeyType type, java.lang.Double value) {
            com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides.setTrackHeightOverride(type, value);
        }
    }

    /** Whether the bogey may roll on bare ground instead of a track. */
    public static class GroundDrivable implements OverrideFunc<Boolean> {
        @Override
        public void override(BogeyType type, Boolean value) {
            com.crystaelix.simurail.api.bogey.BogeyPropertyOverrides.setGroundDrivableOverride(type, value);
        }
    }
}
