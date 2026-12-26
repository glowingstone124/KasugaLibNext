package cn.kycraft.lattice.create.compat.simrail.bogey_properties;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.crystaelix.simurail.api.bogey.BogeyType;
import com.crystaelix.simurail.api.bogey.ConnectorAnchorOffsetOverride;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackMaterial.TrackType;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Collects override values into a form and applies them to a {@link BogeyType}. Each entry carries
 * an enabled flag that defaults to {@code false}; {@link Property#set(Object)} stores a value and
 * flips the flag, and {@link #applyTo(BogeyType)} then applies only the enabled entries.
 */
public class PropertyBuilder {

    // ---- JSON codec ----

    /** Axle positions as a JSON number array, converted to the boxed array used by {@link Property}. */
    private static final Codec<Double[]> AXLE_POSITIONS_CODEC =
            Codec.DOUBLE.listOf().xmap(list -> list.toArray(Double[]::new), Arrays::asList);

    /**
     * A connector anchor offset serialized as a Vec3. {@link SimpleConnectorAnchorOffset}
     * deliberately does not implement the simurail interface, so this codec and the whole
     * {@code PropertyBuilder} class init stay loadable without simurail installed; the
     * interface conversion happens in {@code BogeyPropertyOverrides} at apply time only.
     */
    private static final Codec<SimpleConnectorAnchorOffset> CONNECTOR_OFFSET_CODEC = Vec3.CODEC.xmap(
            vec -> new SimpleConnectorAnchorOffset(new Vector3f((float) vec.x, (float) vec.y, (float) vec.z)),
            offset -> new Vec3(offset.offset().x, offset.offset().y, offset.offset().z));

    /** Track types as their {@link TrackType#id}, resolved back through {@link TrackMaterial#ALL}. */
    private static final Codec<Set<TrackType>> TRACK_TYPES_CODEC =
            ResourceLocation.CODEC.listOf().xmap(PropertyBuilder::resolveTrackTypes,
                    types -> types.stream().map(type -> type.id).toList());

    /**
     * JSON form codec. Every override is an optional field; an absent field leaves that entry
     * disabled, a present field fills it and enables it. Encoding omits disabled entries.
     */
    public static final Codec<PropertyBuilder> JSON_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.optionalFieldOf("logical_axle_spacing").forGetter(builder -> value(builder.logicalAxleSpacing)),
            Codec.DOUBLE.optionalFieldOf("visual_axle_spacing").forGetter(builder -> value(builder.visualAxleSpacing)),
            Codec.DOUBLE.optionalFieldOf("axle_spacing").forGetter(builder -> value(builder.axleSpacing)),
            Codec.INT.optionalFieldOf("axle_count").forGetter(builder -> value(builder.axleCount)),
            AXLE_POSITIONS_CODEC.optionalFieldOf("axle_positions").forGetter(builder -> value(builder.axlePositions)),
            Codec.DOUBLE.optionalFieldOf("wheel_radius").forGetter(builder -> value(builder.wheelRadius)),
            CONNECTOR_OFFSET_CODEC.optionalFieldOf("connector_anchor_offset").forGetter(builder -> value(builder.connectorAnchorOffset)),
            TRACK_TYPES_CODEC.optionalFieldOf("track_types").forGetter(builder -> value(builder.trackTypes)),
            Codec.DOUBLE.optionalFieldOf("track_width").forGetter(builder -> value(builder.trackWidth)),
            Codec.DOUBLE.optionalFieldOf("track_height").forGetter(builder -> value(builder.trackHeight)),
            Codec.BOOL.optionalFieldOf("ground_drivable").forGetter(builder -> value(builder.groundDrivable))
    ).apply(instance, PropertyBuilder::from));

    private static <T> Optional<T> value(Property<T> property) {
        return property.enabled() ? Optional.ofNullable(property.value()) : Optional.empty();
    }

    private static PropertyBuilder from(
            Optional<Integer> logicalAxleSpacing,
            Optional<Double> visualAxleSpacing,
            Optional<Double> axleSpacing,
            Optional<Integer> axleCount,
            Optional<Double[]> axlePositions,
            Optional<Double> wheelRadius,
            Optional<SimpleConnectorAnchorOffset> connectorAnchorOffset,
            Optional<Set<TrackType>> trackTypes,
            Optional<Double> trackWidth,
            Optional<Double> trackHeight,
            Optional<Boolean> groundDrivable) {
        PropertyBuilder builder = new PropertyBuilder();
        logicalAxleSpacing.ifPresent(builder.logicalAxleSpacing::set);
        visualAxleSpacing.ifPresent(builder.visualAxleSpacing::set);
        axleSpacing.ifPresent(builder.axleSpacing::set);
        axleCount.ifPresent(builder.axleCount::set);
        axlePositions.ifPresent(builder.axlePositions::set);
        wheelRadius.ifPresent(builder.wheelRadius::set);
        connectorAnchorOffset.ifPresent(builder.connectorAnchorOffset::set);
        trackTypes.ifPresent(builder.trackTypes::set);
        trackWidth.ifPresent(builder.trackWidth::set);
        trackHeight.ifPresent(builder.trackHeight::set);
        groundDrivable.ifPresent(builder.groundDrivable::set);
        return builder;
    }

    private static Set<TrackType> resolveTrackTypes(List<ResourceLocation> ids) {
        Set<TrackType> types = new HashSet<>();
        for (ResourceLocation id : ids) {
            for (TrackMaterial material : TrackMaterial.ALL.values()) {
                if (material.trackType.id.equals(id)) {
                    types.add(material.trackType);
                    break;
                }
            }
        }
        return types;
    }

    // ---- Form entries ----

    // Decoding an override form can happen without Simurail. Resolve its handlers only when applying it.
    public final Property<Integer> logicalAxleSpacing = new Property<>(() -> BogeyPropertyOverrides.LOGICAL_AXLE_SPACING);
    public final Property<Double> visualAxleSpacing = new Property<>(() -> BogeyPropertyOverrides.VISUAL_AXLE_SPACING);
    public final Property<Double> axleSpacing = new Property<>(() -> BogeyPropertyOverrides.AXLE_SPACING);
    public final Property<Integer> axleCount = new Property<>(() -> BogeyPropertyOverrides.AXLE_COUNT);
    public final Property<Double[]> axlePositions = new Property<>(() -> BogeyPropertyOverrides.AXLE_POSITIONS);
    public final Property<Double> wheelRadius = new Property<>(() -> BogeyPropertyOverrides.WHEEL_RADIUS);
    public final Property<SimpleConnectorAnchorOffset> connectorAnchorOffset =
            new Property<>(() -> BogeyPropertyOverrides.CONNECTOR_ANCHOR_OFFSET);
    public final Property<Set<TrackType>> trackTypes = new Property<>(() -> BogeyPropertyOverrides.TRACK_TYPES);
    public final Property<Double> trackWidth = new Property<>(() -> BogeyPropertyOverrides.TRACK_WIDTH);
    public final Property<Double> trackHeight = new Property<>(() -> BogeyPropertyOverrides.TRACK_HEIGHT);
    public final Property<Boolean> groundDrivable = new Property<>(() -> BogeyPropertyOverrides.GROUND_DRIVABLE);

    /** Applies every enabled entry to the given bogey type and returns this builder. */
    public PropertyBuilder applyTo(BogeyType type) {
        logicalAxleSpacing.applyTo(type);
        visualAxleSpacing.applyTo(type);
        axleSpacing.applyTo(type);
        axleCount.applyTo(type);
        axlePositions.applyTo(type);
        wheelRadius.applyTo(type);
        connectorAnchorOffset.applyTo(type);
        trackTypes.applyTo(type);
        trackWidth.applyTo(type);
        trackHeight.applyTo(type);
        groundDrivable.applyTo(type);
        return this;
    }

    /** One form entry: an override function paired with its value and enabled flag. */
    public static class Property<T> {

        private final Supplier<OverrideFunc<T>> override;
        private boolean enabled = false;
        private T value;

        /** Creates a disabled entry that invokes the supplied override when enabled and applied. */
        public Property(OverrideFunc<T> override) {
            this(() -> override);
        }

        private Property(Supplier<OverrideFunc<T>> override) {
            this.override = override;
        }

        /** True once a value has been set. */
        public boolean enabled() {
            return enabled;
        }

        /** The last stored value, or null if none. */
        public T value() {
            return value;
        }

        /** Stores the value and marks this entry for application. */
        public Property<T> set(T value) {
            this.value = value;
            this.enabled = true;
            return this;
        }

        /** Clears the flag so this entry is skipped by {@link #applyTo(BogeyType)}. */
        public Property<T> disable() {
            this.enabled = false;
            return this;
        }

        /** Applies the stored value to the given bogey type if this entry is enabled. */
        public void applyTo(BogeyType type) {
            if (enabled) {
                override.get().override(type, value);
            }
        }
    }

    /**
     * Fixed connector anchor offset that survives JSON round-trips through {@link #JSON_CODEC}.
     * Deliberately does not implement the simurail interface so this class (and everything that
     * references it in signatures) loads without simurail installed; call {@link #asOverride()}
     * when applying, which implies simurail is present.
     */
    public static class SimpleConnectorAnchorOffset {

        private final Vector3f offset;

        public SimpleConnectorAnchorOffset(Vector3f offset) {
            this.offset = new Vector3f(offset);
        }

        public Vector3f offset() {
            return offset;
        }

        /** Adapts this fixed offset to simurail's functional interface. Only callable with simurail present. */
        public ConnectorAnchorOffsetOverride asOverride() {
            return (inverted, extra, dest) -> dest.set(offset);
        }
    }
}
