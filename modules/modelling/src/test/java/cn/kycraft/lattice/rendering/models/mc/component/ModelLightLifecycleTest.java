package cn.kycraft.lattice.rendering.models.mc.component;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.models.mc.dynamic.ModelLightRuntime;
import cn.kycraft.lattice.rendering.models.mc.dynamic.ModelParticleRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstanceFixture;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ModelLightLifecycleTest {
    private static final String DATA = """
        {"version":1,"bones":[{"id":"bone","name":"bone","parent":null,"pivot":[0,16,0],"components":{}}],
         "bindings":[],"emitters":[],"lights":[{"id":"lamp","bone":"bone","type":"area","position":[16,0,0],
         "rotation":[0,0,90],"color":"#ff8000","width":32,"height":16,"range":128,"intensity":12}]}
        """;

    private static Model model(ModelComponents components) {
        Skeleton skeleton = components.createSkeleton();
        components.apply(skeleton);
        return new Model(new Vertex[0], new Mesh[0], skeleton.getBones(), skeleton,
                ModelInstanceFixture.minimal().getModel().getMaterialSet(), MeshMode.QUADS, new ModelComponentsData(components), null);
    }

    @Test void previewsKeepAnchorsButOnlyWorldInstancesInstallEffectsAtTheOrigin() {
        JsonObject data = JsonParser.parseString(DATA).getAsJsonObject();
        data.getAsJsonArray("emitters").add(JsonParser.parseString("""
                {"id":"exhaust","bone":"bone","particle":{}}
                """));
        ModelComponents components = ModelComponents.parse(data);
        Model model = model(components);
        try (ModelInstance preview = new ModelInstance(model, null, ModelComponentsHolder.PREVIEW, null, null, null);
             ModelInstance world = new ModelInstance(model, null, null, null, null, null)) {
            preview.tick(0);
            assertNotNull(ModelLightRuntime.frame(preview.getSkeletonInstance(), components.lights().getFirst()));
            assertNull(ModelLightRuntime.module(preview));
            assertNull(ModelParticleRuntime.module(preview));
            assertNotNull(ModelLightRuntime.module(world));
            assertNotNull(ModelParticleRuntime.module(world));
        }
    }

    @Test void visibilityGateFollowsThisInstancesBoneAndAncestorsIndependentlyOfAttachment() {
        JsonObject data = JsonParser.parseString(DATA).getAsJsonObject();
        data.getAsJsonArray("bones").add(JsonParser.parseString("""
                {"id":"switch-id","name":"switch","parent":"bone","pivot":[0,0,0]}
                """));
        JsonObject lamp = data.getAsJsonArray("lights").get(0).getAsJsonObject();
        JsonObject ungated = lamp.deepCopy();
        ungated.addProperty("id", "always");
        data.getAsJsonArray("lights").add(ungated);
        lamp.addProperty("visible_when_bone", "switch");
        ModelComponents components = ModelComponents.parse(data);
        Model model = model(components);
        var gated = components.lights().get(0);
        var always = components.lights().get(1);
        try (ModelInstance first = new ModelInstance(model, null, null, null, null, null);
             ModelInstance second = new ModelInstance(model, null, null, null, null, null)) {
            first.tick(0);
            second.tick(0);
            var skeleton = first.getSkeletonInstance();
            assertNotNull(ModelLightRuntime.frame(skeleton, gated));
            skeleton.setBoneVisible("switch", false);
            assertNull(ModelLightRuntime.frame(skeleton, gated));
            assertNotNull(ModelLightRuntime.frame(second.getSkeletonInstance(), gated));
            assertNotNull(ModelLightRuntime.frame(skeleton, always));
            skeleton.setBoneVisible("switch", true);
            skeleton.setBoneVisible("bone", false);
            assertNull(ModelLightRuntime.frame(skeleton, gated));
            assertNotNull(ModelLightRuntime.frame(skeleton, always));
            skeleton.setBoneVisible("bone", true);
            assertNotNull(ModelLightRuntime.frame(skeleton, gated));
        }
    }

    @Test void visibilityGateRequiresANonblankExistingSkeletonBoneName() {
        JsonObject data = JsonParser.parseString(DATA).getAsJsonObject();
        JsonObject lamp = data.getAsJsonArray("lights").get(0).getAsJsonObject();
        for (String invalid : new String[]{"null", "false", "12", "[]", "\" \""}) {
            lamp.add("visible_when_bone", JsonParser.parseString(invalid));
            assertThrows(IllegalArgumentException.class, () -> ModelComponents.parse(data));
        }
        lamp.addProperty("visible_when_bone", "missing");
        var components = ModelComponents.parse(data);
        assertThrows(IllegalArgumentException.class, () -> model(components));
    }

    @Test void daylightDimmingIsOptInAndRequiresAFraction() {
        JsonObject data = JsonParser.parseString(DATA).getAsJsonObject();
        JsonObject lamp = data.getAsJsonArray("lights").get(0).getAsJsonObject();
        assertEquals(1f, ModelComponents.parse(data).lights().getFirst().daylightFactor());
        for (float factor : new float[]{0f, .002f, 1f}) {
            lamp.addProperty("daylight_factor", factor);
            ModelComponents.LightDefinition light = ModelComponents.parse(data).lights().getFirst();
            assertEquals(factor, light.daylightFactor());
            assertEquals(12f, light.source().intensity());
        }
        for (String value : new String[]{"null", "false", "-0.1", "1.1", "1e100", "[0]", "\"0\""}) {
            lamp.add("daylight_factor", JsonParser.parseString(value));
            assertThrows(IllegalArgumentException.class, () -> ModelComponents.parse(data), value);
        }
    }

    @Test void modelOwnsLightModuleAndBoneMotionChangesTheSameAnchorFrame() {
        ModelComponents components = ModelComponents.parse(JsonParser.parseString(DATA));
        Model model = model(components);
        ModelLightRuntime.LightModule module;
        try (ModelInstance instance = new ModelInstance(model, null, null, null, null, null)) {
            module = ModelLightRuntime.module(instance);
            assertNotNull(module);
            instance.tick(0);
            ModelComponents.LightDefinition definition = components.lights().getFirst();
            LightFrame initial = ModelLightRuntime.frame(instance.getSkeletonInstance(), definition);
            assertNotNull(initial);
            assertEquals(0, initial.position().distance(new Vector3d(1, 1, 0)), 1e-6);
            assertEquals(2, initial.source().width(), 1e-6);
            assertEquals(8, initial.source().range(), 1e-6);
            assertTrue(initial.source().color().green() < .3f, "HEX color must be converted to linear RGB");
            instance.getSkeletonInstance().transform("bone", new Transform().rotate(0, 0, 90, true));
            instance.tick(0);
            LightFrame moved = ModelLightRuntime.frame(instance.getSkeletonInstance(), definition);
            assertTrue(moved.position().distance(initial.position()) > .5);
            assertEquals(0, initial.position().distance(new Vector3d(1, 1, 0)), 1e-6, "Earlier samples must remain immutable");
        }
        assertTrue(module.closed());
    }

    @Test void spotProfileAndRainDensityAreOptIn() {
        JsonObject model = JsonParser.parseString(DATA).getAsJsonObject();
        JsonObject lamp = model.getAsJsonArray("lights").get(0).getAsJsonObject();
        lamp.addProperty("type", "spot");
        lamp.addProperty("density", .001f);
        var plain = ModelComponents.parse(model).lights().getFirst().source();
        assertFalse(plain.gaussianBeam());
        assertEquals(plain.density(), plain.rainDensity());
        lamp.addProperty("beam_profile", "gaussian");
        lamp.addProperty("rain_density", .004f);
        var tuned = ModelComponents.parse(model).lights().getFirst().source();
        assertEquals(plain.toBuilder().gaussianBeam(true).rainDensity(.004f).build(), tuned);
        lamp.addProperty("type", "volumetric");
        assertThrows(IllegalArgumentException.class, () -> ModelComponents.parse(model));
        lamp.remove("beam_profile");
        assertEquals(.004f, ModelComponents.parse(model).lights().getFirst().source().rainDensity());
        lamp.addProperty("type", "area");
        assertThrows(IllegalArgumentException.class, () -> ModelComponents.parse(model));
    }

    @Test void invalidProfileAndRainSettingsAreRejected() {
        JsonObject model = JsonParser.parseString(DATA).getAsJsonObject();
        JsonObject lamp = model.getAsJsonArray("lights").get(0).getAsJsonObject();
        lamp.addProperty("type", "spot");
        for (String value : new String[]{"null", "true", "1", "\"unknown\"", "[\"gaussian\"]"}) {
            lamp.add("beam_profile", JsonParser.parseString(value));
            assertThrows(IllegalArgumentException.class, () -> ModelComponents.parse(model), value);
        }
        lamp.remove("beam_profile");
        for (String value : new String[]{"null", "-1", "101", "1e100", "[1]", "\"1\""}) {
            lamp.add("rain_density", JsonParser.parseString(value));
            assertThrows(IllegalArgumentException.class, () -> ModelComponents.parse(model), value);
        }
    }

    @Test void invalidLightSettingsFailAndUnknownFieldsSurviveParsing() {
        JsonObject original = JsonParser.parseString(DATA).getAsJsonObject();
        JsonObject snapshot = original.deepCopy();
        ModelComponents components = ModelComponents.parse(original);
        assertEquals(snapshot, original);
        components.lights().getFirst().position().set(999);
        assertEquals(16, components.lights().getFirst().position().x);
        for (String invalid : new String[]{DATA.replace("\"type\":\"area\"", "\"type\":\"bad\""),
                DATA.replace("\"color\":\"#ff8000\"", "\"color\":\"red\""),
                DATA.replace("\"range\":128", "\"range\":0"), DATA.replace("\"bone\":\"bone\"", "\"bone\":\"missing\"")}) {
            assertThrows(IllegalArgumentException.class, () -> ModelComponents.parse(JsonParser.parseString(invalid)));
        }
    }
}
