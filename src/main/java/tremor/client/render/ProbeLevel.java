package tremor.client.render;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * The world as the game's tesselator sees it while a block copy is baked, two ways. As the level itself
 * ({@link #ground}): the faces of a copy the game draws in the ground come out lit and shaded by their real neighbours,
 * its ambient occlusion with them, as the chunk's own mesh has them. Or empty all around and uniformly lit with a given
 * light ({@link #set}), its faces' directional shading times a factor, with the real biome tint: the faces buried in
 * the ground, which show only once a copy rises, whose real neighbours (solid ground) would leave them black; and the
 * blocks baked once for any place.
 */
final class ProbeLevel implements BlockAndTintGetter {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private ClientLevel level;
    private int skyLight;
    private int blockLight;
    /** The faces' shading is the level's times this (empty world only). */
    private float dim = 1;
    private boolean ground;

    /** An empty world lit by {@code skyLight} and {@code blockLight}, the faces' own shading. */
    void set(ClientLevel level, int skyLight, int blockLight) {
        set(level, skyLight, blockLight, 1);
    }

    /** An empty world lit by {@code skyLight} and {@code blockLight}, the faces' shading times {@code dim}. */
    void set(ClientLevel level, int skyLight, int blockLight, float dim) {
        this.level = level;
        this.skyLight = skyLight;
        this.blockLight = blockLight;
        this.dim = dim;
        this.ground = false;
    }

    /** The level itself, its blocks and its light. */
    void ground(ClientLevel level) {
        this.level = level;
        this.dim = 1;
        this.ground = true;
    }

    @Override
    public int getBrightness(LightLayer lightType, BlockPos blockPos) {
        if (ground) {
            return level.getBrightness(lightType, blockPos);
        }
        return lightType == LightLayer.SKY ? skyLight : blockLight;
    }

    @Override
    public int getRawBrightness(BlockPos blockPos, int amount) {
        return ground ? level.getRawBrightness(blockPos, amount) : Math.max(blockLight, skyLight - amount);
    }

    @Override
    public float getShade(Direction direction, boolean shade) {
        return level.getShade(direction, shade) * dim;
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return level.getLightEngine();
    }

    @Override
    public int getBlockTint(BlockPos blockPos, ColorResolver colorResolver) {
        return level.getBlockTint(blockPos, colorResolver);
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        return null;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        return ground ? level.getBlockState(pos) : AIR;
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return ground ? level.getFluidState(pos) : Fluids.EMPTY.defaultFluidState();
    }

    @Override
    public int getHeight() {
        return level.getHeight();
    }

    @Override
    public int getMinBuildHeight() {
        return level.getMinBuildHeight();
    }
}
