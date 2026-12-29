package cn.kycraft.lattice.mixins.modelling;

import com.mojang.blaze3d.audio.Channel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Internal bridge for configuring a source during its playback event on the sound thread. */
@Mixin(Channel.class)
public interface ChannelSourceAccessor {
    /** Returns the channel-owned OpenAL name. Only use it while this channel is live. */
    @Accessor("source")
    int lattice$getAudioSource();
}
