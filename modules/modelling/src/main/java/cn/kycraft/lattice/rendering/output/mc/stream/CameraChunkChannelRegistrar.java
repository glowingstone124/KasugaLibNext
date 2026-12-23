package cn.kycraft.lattice.rendering.output.mc.stream;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
/** Initializes camera chunk payload registrations in the application context. */
@Context public final class CameraChunkChannelRegistrar {
    /** Creates the payload channel registrar. */
    public CameraChunkChannelRegistrar() {
    }

    /** Forces the payload registrations to initialize. */
    @PostConstruct public void init() { CameraChunkChannel.REQUEST.getClass(); CameraChunkChannel.CHUNK.getClass(); CameraChunkChannel.ENTITY.getClass(); }
}
