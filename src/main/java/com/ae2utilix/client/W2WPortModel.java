package com.ae2utilix.client;

import appeng.client.render.model.AutoRotatingModel;
import com.ae2utilix.AE2Utilix;
import com.ae2utilix.block.BlockW2WIOPort;
import com.ae2utilix.block.TileW2WIOPort;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BakedQuadRetextured;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.common.property.IExtendedBlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Rotate the cube once per orientation, then select the jack texture on the world face. */
final class W2WPortModel extends BakedModelWrapper<IBakedModel> {
    private static final String[] JACKS = { "side_input", "side_output", "top_input", "top_output" };
    private final TextureAtlasSprite[] sprites = new TextureAtlasSprite[JACKS.length];
    private final Map<Integer, List<BakedQuad>> cache = new ConcurrentHashMap<>();

    private static ResourceLocation texture(String name) {
        return new ResourceLocation(AE2Utilix.MODID, "blocks/w2w_io_port_" + name);
    }

    static void stitch(TextureMap atlas) {
        for (String name : JACKS) atlas.registerSprite(texture(name));
    }

    W2WPortModel(IBakedModel base) {
        super(new AutoRotatingModel(base));
        TextureMap atlas = Minecraft.getMinecraft().getTextureMapBlocks();
        for (int i = 0; i < JACKS.length; i++) sprites[i] = atlas.getAtlasSprite(texture(JACKS[i]).toString());
    }

    // Match cube_column's two end caps after the block has rotated.
    private static int jackIndex(EnumFacing side, EnumFacing up, int role) {
        return (side.getAxis() == up.getAxis() ? 2 : 0) + role - 1;
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable IBlockState state, @Nullable EnumFacing side, long rand) {
        if (!(state instanceof IExtendedBlockState) || side == null) return super.getQuads(state, side, rand);
        IExtendedBlockState ext = (IExtendedBlockState) state;
        EnumFacing front = ext.getValue(BlockW2WIOPort.FORWARD);
        EnumFacing up = ext.getValue(BlockW2WIOPort.UP);
        Integer ports = ext.getValue(BlockW2WIOPort.PORTS);
        if (front == null || up == null || ports == null) return super.getQuads(state, side, rand);
        int role = (ports >>> (2 * side.ordinal())) & 3;
        int key = (front.ordinal() << 8) | (up.ordinal() << 5) | (side.ordinal() << 2) | role;
        return cache.computeIfAbsent(key, ignored -> {
            List<BakedQuad> base = originalModel.getQuads(state, side, rand);
            if (role != TileW2WIOPort.INPUT && role != TileW2WIOPort.OUTPUT) return base;
            TextureAtlasSprite sprite = sprites[jackIndex(side, up, role)];
            List<BakedQuad> result = new ArrayList<>(base.size());
            for (BakedQuad quad : base) result.add(new BakedQuadRetextured(quad, sprite));
            return result;
        });
    }
}
