package cn.kycraft.lattice.create.compat.simrail.bogey_properties;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.simibubi.create.content.trains.track.TrackMaterial.TrackType;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PropertyBuilderCodecTest {

    @Test
    void emptyJsonYieldsAFullyDisabledForm() {
        PropertyBuilder decoded = PropertyBuilder.JSON_CODEC.parse(JsonOps.INSTANCE, new JsonObject())
                .getOrThrow();

        assertFalse(decoded.logicalAxleSpacing.enabled());
        assertFalse(decoded.visualAxleSpacing.enabled());
        assertFalse(decoded.axleSpacing.enabled());
        assertFalse(decoded.axleCount.enabled());
        assertFalse(decoded.axlePositions.enabled());
        assertFalse(decoded.wheelRadius.enabled());
        assertFalse(decoded.connectorAnchorOffset.enabled());
        assertFalse(decoded.trackTypes.enabled());
        assertFalse(decoded.trackWidth.enabled());
        assertFalse(decoded.trackHeight.enabled());
        assertFalse(decoded.groundDrivable.enabled());
    }

    @Test
    void presentFieldsEnableEntriesAndRoundTrip() {
        PropertyBuilder form = new PropertyBuilder();
        form.logicalAxleSpacing.set(1);
        form.axleCount.set(3);
        form.axlePositions.set(new Double[]{-1.6875, 0.0, 2.375});
        form.wheelRadius.set(0.5);
        form.connectorAnchorOffset.set(new PropertyBuilder.SimpleConnectorAnchorOffset(new Vector3f(0, 0.5f, 0)));
        form.trackTypes.set(new HashSet<>(Set.of(TrackType.STANDARD)));
        form.groundDrivable.set(true);

        JsonElement json = PropertyBuilder.JSON_CODEC.encodeStart(JsonOps.INSTANCE, form).getOrThrow();
        PropertyBuilder decoded = PropertyBuilder.JSON_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();

        assertTrue(decoded.logicalAxleSpacing.enabled());
        assertEquals(1, decoded.logicalAxleSpacing.value());
        assertTrue(decoded.axleCount.enabled());
        assertEquals(3, decoded.axleCount.value());
        assertTrue(decoded.axlePositions.enabled());
        assertEquals(2.375, decoded.axlePositions.value()[2]);
        assertTrue(decoded.wheelRadius.enabled());
        assertEquals(0.5, decoded.wheelRadius.value());
        assertTrue(decoded.connectorAnchorOffset.enabled());
        assertEquals(0.5f, ((PropertyBuilder.SimpleConnectorAnchorOffset) decoded.connectorAnchorOffset.value()).offset().y);
        assertTrue(decoded.trackTypes.enabled());
        assertEquals(Set.of(TrackType.STANDARD), decoded.trackTypes.value());
        assertTrue(decoded.groundDrivable.enabled());
        assertEquals(true, decoded.groundDrivable.value());

        // Untouched entries stay disabled and are omitted from the encoded JSON.
        assertFalse(decoded.axleSpacing.enabled());
        assertFalse(decoded.trackWidth.enabled());
        assertFalse(json.getAsJsonObject().has("axle_spacing"));
        assertFalse(json.getAsJsonObject().has("track_width"));
    }
}
