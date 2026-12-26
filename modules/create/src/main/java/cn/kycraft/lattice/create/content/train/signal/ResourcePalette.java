package cn.kycraft.lattice.create.content.train.signal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

// @TODO: Add LICENSE, Inspired by Create
/**
 * Maps feature IDs to compact, zero-based positions for track data serialization. Write and restore the palette alongside any edge data encoded with it.
 */
public class ResourcePalette {
    List<ResourceLocation> resourceLocations = new ArrayList<>();

    /**
     * Starts an empty palette; the first distinct ID receives index zero.
     */
    public ResourcePalette(){

    }

    /**
     * Finds an equal ID or appends it at the end of this palette.
     *
     * @param location feature ID to encode
     * @return existing index or the position assigned on first insertion
     */
    public int encode(ResourceLocation location){
        int index = resourceLocations.indexOf(location);
        if(index == -1){
            index = resourceLocations.size();
            resourceLocations.add(location);
        }
        return index;
    }

    /**
     * Resolves an index against the current ordering.
     *
     * @param index zero-based position in this palette
     * @return ID stored at the position
     * @throws IllegalArgumentException if the index is negative or beyond the last entry
     */
    public ResourceLocation decode(int index){
        if(index >= this.resourceLocations.size() || index < 0)
            throw new IllegalArgumentException("Illegal ResourceLocation Encoding Value.");
        return this.resourceLocations.get(index);
    }

    /**
     * Writes the IDs as ordered strings under {@code ResourcePalette}, preserving other keys in the destination compound.
     *
     * @param tag compound receiving the palette list
     */
    public void write(CompoundTag tag){
        ListTag listTag = new ListTag();
        for (ResourceLocation resourceLocation : resourceLocations) {
            listTag.add(StringTag.valueOf(resourceLocation.toString()));
        }
        tag.put("ResourcePalette", listTag);
    }

    /**
     * Restores a new palette in the saved order. A missing list yields an empty palette.
     *
     * @param tag compound containing the {@code ResourcePalette} string list
     * @return a new palette capable of decoding indices written with that ordering
     */
    public static ResourcePalette read(CompoundTag tag){
        ResourcePalette palette = new ResourcePalette();
        ListTag listTag = tag.getList("ResourcePalette", Tag.TAG_STRING);
        for(int i=0;i<listTag.size();i++){
            palette.addResourceString(listTag.getString(i));
        }
        return palette;
    }

    private void addResourceString(String string) {
        this.resourceLocations.add(ResourceLocation.parse(string));
    }
}
