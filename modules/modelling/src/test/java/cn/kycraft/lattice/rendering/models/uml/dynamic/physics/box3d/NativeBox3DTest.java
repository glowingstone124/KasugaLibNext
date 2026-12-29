package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.box3d;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("box3d")
class NativeBox3DTest {
    private static final boolean EXPECT_DEFERRED = Boolean.getBoolean("lattice.box3d.expectDeferredMass");

    @Test
    void dynamicBoxFallsAndRestsOnStaticGround() {
        NativeBox3D.requireAvailable();
        int world = NativeBox3D.createWorld(0f, -10f, 0f, true, true);
        long ground = 0L;
        long box = 0L;
        try {
            ground = body(world, NativeBox3D.STATIC_BODY,
                    50f, 0.5f, 50f, 0f, 0f, -0.5f, 0f);
            box = body(world, NativeBox3D.DYNAMIC_BODY,
                    0.5f, 0.5f, 0.5f, 1f, 0f, 4f, 0f);

            for (int step = 0; step < 180; step++) {
                NativeBox3D.step(world, 1f / 60f, 4);
            }

            float[] state = new float[13];
            NativeBox3D.readBodyState(box, state);
            assertEquals(0.5f, state[1], 0.03f);
            assertTrue(Math.abs(state[8]) < 0.05f, "vertical velocity should settle");
        } finally {
            if (box != 0L) NativeBox3D.destroyBody(box);
            if (ground != 0L) NativeBox3D.destroyBody(ground);
            NativeBox3D.destroyWorld(world);
        }
    }

    @Test
    void raycastReturnsTheDynamicBody() {
        int world = NativeBox3D.createWorld(0f, 0f, 0f, true, true);
        long box = body(world, NativeBox3D.DYNAMIC_BODY,
                0.5f, 0.5f, 0.5f, 1f, 0f, 0f, 0f);
        try {
            float[] hit = new float[7];
            long result = NativeBox3D.raycast(world, 0f, 0f, -3f,
                    0f, 0f, 1f, 10f, hit);
            assertEquals(box, result);
            assertEquals(2.5f, hit[6], 0.001f);
        } finally {
            NativeBox3D.destroyBody(box);
            NativeBox3D.destroyWorld(world);
        }
    }

    @Test
    void characterSweepsToGroundAndSlidesAlongAWall() {
        NativeBox3D.requireAvailable();
        int world = NativeBox3D.createWorld(0f, 0f, 0f, true, true);
        try {
            body(world, NativeBox3D.STATIC_BODY, 12f, .5f, 12f, 0f, 0f, -.5f, 0f);
            body(world, NativeBox3D.STATIC_BODY, .25f, 2f, 5f, 0f, 2f, 2f, 0f);
            float[] result = new float[4];
            assertTrue(NativeBox3D.moveCharacter(world, 0f, 2f, 0f, .35f, 1.8f, .65f, 0f, -4f, 0f, result));
            assertEquals(0f, result[1], .04f);
            assertEquals(1f, result[3], 0f);
            assertTrue(NativeBox3D.moveCharacter(world, result[0], result[1], result[2], .35f, 1.8f, .65f,
                    4f, -.3f, 3f, result));
            assertEquals(1.4f, result[0], .04f);
            assertEquals(0f, result[1], .04f);
            assertEquals(3f, result[2], .04f);
            assertEquals(1f, result[3], 0f);
            assertTrue(NativeBox3D.moveCharacter(world, result[0], result[1], result[2], .35f, 1.8f, .65f,
                    0f, 1f, 0f, result));
            assertEquals(0f, result[3], 0f);
        } finally {
            NativeBox3D.destroyWorld(world);
        }
    }

    @Test
    void smallFastCapsuleStaysOnConvexGround() {
        slideSmallCapsule(false);
    }

    @Test
    void smallFastCapsuleStaysOnMeshGround() {
        slideSmallCapsule(true);
    }

    private static void slideSmallCapsule(boolean meshGround) {
        int world = NativeBox3D.createWorld(0f, -10f, 0f, false, true);
        long capsule = 0L;
        long ground = 0L;
        long[] mesh = null;
        try {
            if (meshGround) {
                mesh = NativeBox3D.createStaticMesh(world,
                        new float[]{-50f, 0f, -50f, 50f, 0f, -50f,
                                50f, 0f, 50f, -50f, 0f, 50f},
                        new int[]{0, 2, 1, 0, 3, 2}, 0f, 0f);
            } else {
                ground = body(world, NativeBox3D.STATIC_BODY,
                        50f, 0.5f, 50f, 0f, 0f, -0.5f, 0f);
            }
            capsule = NativeBox3D.createBody(world, NativeBox3D.DYNAMIC_BODY,
                    0f, 0.02f, 0f, 0f, 0f, 0f, 1f,
                    2f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, false);
            NativeBox3D.addCapsuleShape(capsule,
                    -0.05f, 0f, 0f, 0.05f, 0f, 0f, 0.02f,
                    1f, 0f, 0f, 0f, -1L, -1L, 0);
            NativeBox3D.finalizeBodyMass(capsule, 1f);

            for (int step = 0; step < 60; step++) {
                NativeBox3D.step(world, 1f / 120f, 4);
            }
            float[] state = new float[13];
            NativeBox3D.readBodyState(capsule, state);
            assertTrue(state[0] > 0.5f, "the capsule must keep sliding across the floor");
            assertTrue(state[1] > 0f && state[1] < 0.05f,
                    "the moving capsule must remain in contact without tunnelling: y=" + state[1]);
            assertTrue(NativeBox3D.contactCount(world) > 0);
        } finally {
            if (capsule != 0L) NativeBox3D.destroyBody(capsule);
            if (ground != 0L) NativeBox3D.destroyBody(ground);
            if (mesh != null) NativeBox3D.destroyStaticMesh(mesh[0], mesh[1]);
            NativeBox3D.destroyWorld(world);
        }
    }

    @Test
    void compoundMassMatchesIncrementalAssembly() {
        NativeBox3D.requireAvailable();
        for (float spin : new float[]{0f,.5f}) {
            for (float mass : new float[]{0f,22f}) {
                float[] expected = compoundMotion(false,spin,mass);
                float[] actual = compoundMotion(true,spin,mass);
                assertArrayEquals(expected,actual,0f);
            }
        }
    }

    private static float[] compoundMotion(boolean batch, float spin, float mass) {
        int world = NativeBox3D.createWorld(0,0,0,false,true);
        try {
            long handle = NativeBox3D.createBody(world,NativeBox3D.DYNAMIC_BODY,1,0,2,
                    0,0,0,1,0,0,0,spin,-spin,0,0,0,true);
            if (batch) {
                assertEquals(EXPECT_DEFERRED && spin == 0f, NativeBox3D.beginShapeBatch(handle));
            }
            NativeBox3D.addSphereShape(handle,1,0,0,.3f,0,.5f,0,0,-1,-1,0);
            NativeBox3D.addBoxShape(handle,-1,2,3,0,0,.6f,.8f,.5f,1,.75f,3,.5f,0,0,-1,-1,0);
            NativeBox3D.addCapsuleShape(handle,2,1,0,2,2,0,.5f,5,.5f,0,0,-1,-1,0);
            NativeBox3D.finalizeBodyMass(handle,mass);
            assertFalse(NativeBox3D.beginShapeBatch(handle));
            NativeBox3D.applyImpulse(handle,4,5,6,0,1,2);
            NativeBox3D.applyAngularImpulse(handle,2,-3,5);
            float[] result = new float[13 * 11];
            float[] state = new float[13];
            for (int step = 0; step <= 10; step++) {
                if (step > 0) NativeBox3D.step(world,.01f,4);
                NativeBox3D.readBodyState(handle,state);
                System.arraycopy(state,0,result,step * 13,13);
            }
            assertTrue(Math.abs(state[7]) > 0);
            assertTrue(Math.abs(state[12]) > 0);
            return result;
        } finally {
            NativeBox3D.destroyWorld(world);
        }
    }

    @Test
    void onlyEmptyNonSpinningDynamicBodiesCanOpenOneBatch() {
        NativeBox3D.requireAvailable();
        int world = NativeBox3D.createWorld(0, 0, 0, false, true);
        try {
            assertFalse(NativeBox3D.beginShapeBatch(empty(world, NativeBox3D.STATIC_BODY)));
            assertFalse(NativeBox3D.beginShapeBatch(empty(world, NativeBox3D.KINEMATIC_BODY)));
            long filled = body(world, NativeBox3D.DYNAMIC_BODY, 1, 1, 1, 1, 0, 0, 0);
            assertFalse(NativeBox3D.beginShapeBatch(filled));
            long handle = empty(world, NativeBox3D.DYNAMIC_BODY);
            NativeBox3D.setBodyVelocity(handle, 0, 0, 0, 1, 0, 0);
            assertFalse(NativeBox3D.beginShapeBatch(handle));
            NativeBox3D.setBodyVelocity(handle, 0, 0, 0, 0, -1, 0);
            assertFalse(NativeBox3D.beginShapeBatch(handle));
            NativeBox3D.setBodyVelocity(handle, 0, 0, 0, 0, 0, 1);
            assertFalse(NativeBox3D.beginShapeBatch(handle));
            NativeBox3D.setBodyVelocity(handle, 1, 2, 3, 0, 0, 0);
            if (EXPECT_DEFERRED) {
                assertTrue(NativeBox3D.beginShapeBatch(handle), "Source JNI must export deferShapeMass");
                assertFalse(NativeBox3D.beginShapeBatch(handle));
                NativeBox3D.finalizeBodyMass(handle, 0);
                assertTrue(NativeBox3D.beginShapeBatch(handle), "Finalization must clear the body tag");
            } else {
                assertFalse(NativeBox3D.beginShapeBatch(handle), "The pinned JNI uses incremental mass");
            }
            NativeBox3D.destroyBody(handle);
            assertFalse(NativeBox3D.beginShapeBatch(handle));
        } finally {
            NativeBox3D.destroyWorld(world);
        }
    }

    @Test
    void partialBatchIsScopedToOneDynamicBody() {
        NativeBox3D.requireAvailable();
        int world = NativeBox3D.createWorld(0,-10,0,true,true);
        try {
            long abandoned = empty(world,NativeBox3D.DYNAMIC_BODY);
            assertEquals(EXPECT_DEFERRED, NativeBox3D.beginShapeBatch(abandoned));
            assertFalse(NativeBox3D.beginShapeBatch(abandoned));
            long floor = empty(world,NativeBox3D.STATIC_BODY);
            assertFalse(NativeBox3D.beginShapeBatch(floor));
            NativeBox3D.addBoxShape(floor,0,-.5f,0,0,0,0,1,10,.5f,10,0,.5f,0,0,-1,-1,0);
            NativeBox3D.destroyBody(abandoned);
            long handle = empty(world,NativeBox3D.DYNAMIC_BODY);
            assertEquals(EXPECT_DEFERRED, NativeBox3D.beginShapeBatch(handle));
            for (int side : new int[]{-1,1}) {
                NativeBox3D.addBoxShape(handle,side*.5f,2,0,0,0,0,1,
                        .5f,.5f,.5f,1,.5f,0,0,-1,-1,0);
            }
            NativeBox3D.finalizeBodyMass(handle,2);
            for (int step = 0; step < 120; step++) NativeBox3D.step(world,1f/60,4);
            float[] state = new float[13];
            NativeBox3D.readBodyState(handle,state);
            assertEquals(-1.5f,state[1],.03f);
            assertTrue(NativeBox3D.contactCount(world)>0);
        } finally {
            NativeBox3D.destroyWorld(world);
        }
    }

    private static long empty(int world, int type) {
        return NativeBox3D.createBody(world,type,0,0,0,0,0,0,1,0,0,0,0,0,0,0,0,false);
    }

    private static long body(int world, int type, float sx, float sy, float sz,
                             float mass, float px, float py, float pz) {
        long body = NativeBox3D.createBody(world, type,
                px, py, pz, 0f, 0f, 0f, 1f,
                0f, 0f, 0f, 0f, 0f, 0f,
                0f, 0f, false);
        NativeBox3D.addBoxShape(body, 0f, 0f, 0f,
                0f, 0f, 0f, 1f, sx, sy, sz,
                type == NativeBox3D.DYNAMIC_BODY ? 1f : 0f,
                0.5f, 0f, 0f, -1L, -1L, 0);
        NativeBox3D.finalizeBodyMass(body, mass);
        return body;
    }
}
