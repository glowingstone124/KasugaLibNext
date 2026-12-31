package cn.kycraft.lattice.rendering.models.mc.typo.bbmodel;

import cn.kycraft.lattice.rendering.models.uml.math.QuaternionHelper;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.structure.Pair;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Bindings are indexed by authored vertex key before faces split vertices at UV seams. */
final class BbModelSkin {
    private final Map<String, Bone> groups = new HashMap<>();
    private final Map<String, Map<String, BoneBinding>> meshes = new HashMap<>();

    void group(String id, Bone bone) {
        if (!id.isEmpty()) groups.put(id, bone);
    }

    Map<String, BoneBinding> weights(String mesh) {
        return meshes.getOrDefault(mesh, Map.of());
    }

    void bindGroups(BbModelDefinition definition) {
        JsonObject components = definition.components();
        if (components == null || !components.has("skins")) return;
        JsonObject skins = object(components.get("skins"), "skins");
        for (String id : skins.keySet()) {
            BbModelDefinition.Element mesh = definition.elements().get(id);
            String path = "skins." + id;
            if (mesh == null || !"mesh".equals(mesh.type())) throw invalid(path, "missing mesh");
            if (meshes.containsKey(id)) throw invalid(path, "mesh already has an armature");
            Map<String, BoneBinding> bindings = new HashMap<>();
            JsonObject vertices = object(skins.get(id), path);
            for (String key : vertices.keySet()) {
                String vertexPath = path + "." + key;
                if (!mesh.vertices().containsKey(key)) throw invalid(vertexPath, "missing vertex");
                JsonObject weights = object(vertices.get(key), vertexPath);
                if (weights.size() < 1 || weights.size() > 4) throw invalid(vertexPath, "expected 1–4 bones");
                List<Pair<Bone, Float>> influences = new ArrayList<>(weights.size());
                for (String uuid : weights.keySet()) {
                    Bone bone = groups.get(uuid);
                    if (bone == null) throw invalid(vertexPath, "missing group " + uuid);
                    JsonElement value = weights.get(uuid);
                    if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                            || !Float.isFinite(value.getAsFloat()) || value.getAsFloat() <= 0) {
                        throw invalid(vertexPath, "expected a positive finite weight");
                    }
                    influences.add(Pair.of(bone, value.getAsFloat()));
                }
                bindings.put(key, binding(influences));
            }
            meshes.put(id, bindings);
        }
    }

    private static JsonObject object(JsonElement value, String path) {
        if (!value.isJsonObject()) throw invalid(path, "expected object");
        return value.getAsJsonObject();
    }

    private static IllegalArgumentException invalid(String path, String detail) {
        return new IllegalArgumentException("lattice." + path + ": " + detail);
    }

    void armature(BbModelDefinition.ArmatureNode rig, BbModelDefinition definition, Bone parent, List<Bone> bones) {
        List<Joint> joints = new ArrayList<>();
        for (BbModelDefinition.ArmatureBone source : rig.bones()) addJoint(source, parent, bones, joints);
        for (String id : rig.elements()) {
            BbModelDefinition.Element mesh = definition.elements().get(id);
            if (mesh == null || !"mesh".equals(mesh.type())) continue;
            String prefix = id.substring(0, Math.min(id.length(), 6)) + ":";
            Map<String, BoneBinding> bindings = new HashMap<>();
            for (String key : mesh.vertices().keySet()) {
                String scoped = prefix + key;
                List<Pair<Bone, Float>> influences = new ArrayList<>(4);
                for (Joint joint : joints) {
                    float weight = joint.weights.getOrDefault(scoped, joint.weights.getOrDefault(key, 0f));
                    if (weight == 0) continue;
                    if (weight < 0 || !Float.isFinite(weight)) {
                        throw new IllegalArgumentException("Invalid armature weight on " + id + "." + key);
                    }
                    influences.add(Pair.of(joint.bone, weight));
                }
                if (influences.size() > 4) {
                    influences.sort((a, b) -> Float.compare(b.getSecond(), a.getSecond()));
                    influences.subList(4, influences.size()).clear();
                }
                if (!influences.isEmpty()) bindings.put(key, binding(influences));
            }
            meshes.put(id, bindings);
        }
    }

    private record Joint(Bone bone, Map<String, Float> weights) {}

    private static void addJoint(BbModelDefinition.ArmatureBone source, Bone parent, List<Bone> bones, List<Joint> joints) {
        Transform local = new Transform().translate(new Vector3f(source.origin()).div(16))
                .mul(QuaternionHelper.fromZYXDegrees(source.rotation()));
        Bone bone = new Bone(source.name(), local, null);
        bone.setParent(parent);
        bones.add(bone);
        joints.add(new Joint(bone, source.weights()));
        for (BbModelDefinition.ArmatureBone child : source.children()) addJoint(child, bone, bones, joints);
    }

    @SuppressWarnings("unchecked")
    private static BoneBinding binding(List<Pair<Bone, Float>> weights) {
        return new BoneBinding(weights.toArray(Pair[]::new), BoneBindingFunc.BDEF, null);
    }
}
