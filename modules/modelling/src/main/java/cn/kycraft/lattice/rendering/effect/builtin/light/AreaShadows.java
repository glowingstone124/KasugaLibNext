package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Integrates a rectangular emitter with stratified, independently occluded projections. */
final class AreaShadows {
    private AreaShadows() {}

    static void append(List<LightFrame> lights, List<LightFrame> panels, Vec3 eye, double density,
                       int[] slots, float[] radii, int used, boolean shadowsReady) {
        if (panels.isEmpty()) return;
        List<Face> faces = new ArrayList<>();
        for (LightFrame panel : panels) {
            faces.add(new Face(panel, eye, density, false));
            if (panel.source().twoSided()) faces.add(new Face(panel, eye, density, true));
        }
        faces.sort(Comparator.comparingDouble(face -> face.distance));
        // Give each nearby face coverage before refining any one of them.
        int remaining = shadowsReady ? slots.length - used : 0;
        while (remaining > 0 && !faces.isEmpty()) {
            int before = remaining;
            for (Face face : faces) {
                if (face.count >= face.requested) continue;
                face.count++;
                if (--remaining == 0) break;
            }
            if (before == remaining) break;
        }
        for (Face face : faces) {
            if (face.count == 0) continue;
            face.append(lights, slots, radii, used);
            used += face.count;
        }
        for (LightFrame panel : panels) {
            boolean sampled = false;
            for (Face face : faces) {
                if (face.panel == panel && face.count > 0) {
                    sampled = true;
                    break;
                }
            }
            if (!sampled) {
                LightSource fallback = panel.source().toBuilder().shadows(false).build();
                lights.add(new LightFrame(fallback, panel.transform()));
            }
        }
    }

    private static final class Face {
        final LightFrame panel;
        final LightSource source;
        final Vector3d center;
        final Vector3d u;
        final Vector3d v;
        final Vector3d normal;
        final float range;
        final double distance;
        final int requested;
        int count;

        Face(LightFrame panel, Vec3 eye, double density, boolean back) {
            this.panel = panel;
            source = panel.source();
            center = panel.position();
            u = panel.axisU().mul(source.width());
            v = panel.axisV().mul(source.height());
            normal = u.cross(v, new Vector3d());
            if (back) normal.negate();
            range = (float) (source.range() * panel.rangeScale());
            Vector3d offset = new Vector3d(eye.x, eye.y, eye.z).sub(center);
            double x = Math.clamp(offset.dot(u) / u.lengthSquared(), -.5, .5);
            double y = Math.clamp(offset.dot(v) / v.lengthSquared(), -.5, .5);
            distance = offset.fma(-x, u).fma(-y, v).lengthSquared();
            requested = (int) (Math.ceil(u.length() * density) * Math.ceil(v.length() * density));
        }

        void append(List<LightFrame> lights, int[] slots, float[] radii, int first) {
            // Each cell has equal area, even when the last row needs an extra column.
            // A smaller budget changes integration accuracy without dimming the panel.
            double cellArea = normal.length() / count;
            float radius = (float) Math.sqrt(cellArea / Math.PI);
            LightSource sample = LightSource.spot(0, 0, 0).color(source.color()).range(range)
                    .intensity((float) (source.intensity() * cellArea)).cone(68, 79)
                    .medium(0, 0).build();
            Matrix4d basis = new Matrix4d().rotateTowards(normal, v);
            int rows = Math.clamp(Math.round(Math.sqrt(count * v.length() / u.length())), 1, count);
            int offset = 0;
            for (int row = 0; row < rows; row++) {
                int columns = (count - offset) / (rows - row);
                double y = (offset + columns * .5) / count - .5;
                for (int col = 0; col < columns; col++) {
                    double x = (col + .5) / columns - .5;
                    Vector3d point = new Vector3d(center).fma(x, u).fma(y, v);
                    int slot = first + offset + col;
                    slots[slot] = lights.size();
                    radii[slot] = radius;
                    lights.add(new LightFrame(sample, basis.setTranslation(point)));
                }
                offset += columns;
            }
        }
    }
}
