package tremor.client.wasteland;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.network.TremorWastelandPayload;

/**
 * The wasteland's ground as each visit has it (the owner, 2026-11-26: "чтобы типа разные биомы были для игрока"): the
 * plain's blocks stay what they are in the world and keep its rules, and the client draws them in the visit's textures
 * ({@link TremorWastelandPayload#ground}): the pink plain of petals as it was made, a plain of ash, or the dried bed of
 * the creature's oil. The models of the plain's ground and layers, pink and pale, are wrapped once as they are baked,
 * each face drawn with the visit's texture in place of its own; the plain is drawn anew when a visit's ground differs
 * from the one before ({@link WastelandGround#accept}).
 */
public final class WastelandGrounds {
    /** For each ground, the textures in place of the pink ground's and the pale's; none for the petals. */
    private static final String[][] SKINS = {
            null,
            {"wasteland_ground_ash", "wasteland_ground_ash_pale"},
            {"wasteland_ground_soaked_dry", "wasteland_ground_soaked"},
    };

    private WastelandGrounds() {
    }

    /** The plain's models wrapped as they are baked. */
    public static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        Function<Material, TextureAtlasSprite> atlas = event.getTextureGetter();
        TextureAtlasSprite pink = sprite(atlas, "wasteland_ground"), pale = sprite(atlas, "wasteland_ground_pale");
        TextureAtlasSprite[][] skins = new TextureAtlasSprite[SKINS.length][];
        for (int g = 1; g < SKINS.length; g++) {
            skins[g] = new TextureAtlasSprite[]{sprite(atlas, SKINS[g][0]), sprite(atlas, SKINS[g][1])};
        }
        for (Block block : List.of(TremorBlocks.WASTELAND_GROUND.get(), TremorBlocks.WASTELAND_GROUND_PALE.get(),
                TremorBlocks.WASTELAND_LAYER.get(), TremorBlocks.WASTELAND_LAYER_PALE.get())) {
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(state),
                        (at, model) -> new Skinned(model, pink, pale, skins));
            }
        }
    }

    private static TextureAtlasSprite sprite(Function<Material, TextureAtlasSprite> atlas, String name) {
        return atlas.apply(new Material(TextureAtlas.LOCATION_BLOCKS,
                ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/" + name)));
    }

    /** The visit's ground now: the petals' outside a visit. */
    static int ground() {
        int g = WastelandGround.state().ground();
        return g > 0 && g < SKINS.length ? g : TremorWastelandPayload.GROUND_PETALS;
    }

    /** A model of the plain drawn in the visit's textures; its faces for each ground made the first time they are asked for. */
    private static final class Skinned extends BakedModelWrapper<BakedModel> {
        private final TextureAtlasSprite pink, pale;
        private final TextureAtlasSprite[][] skins;
        /** By ground and side (the last: none): the faces as the model gives them, and as drawn for that ground. */
        private final Made[][] made;

        private record Made(List<BakedQuad> from, List<BakedQuad> to) {
        }

        Skinned(BakedModel model, TextureAtlasSprite pink, TextureAtlasSprite pale, TextureAtlasSprite[][] skins) {
            super(model);
            this.pink = pink;
            this.pale = pale;
            this.skins = skins;
            made = new Made[skins.length][7];
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource rand) {
            return skin(originalModel.getQuads(state, side, rand), side);
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource rand, ModelData data, RenderType type) {
            return skin(originalModel.getQuads(state, side, rand, data, type), side);
        }

        @Override
        public TextureAtlasSprite getParticleIcon() {
            return skin(originalModel.getParticleIcon());
        }

        @Override
        public TextureAtlasSprite getParticleIcon(ModelData data) {
            return skin(originalModel.getParticleIcon(data));
        }

        private TextureAtlasSprite skin(TextureAtlasSprite sprite) {
            int g = ground();
            return g == 0 ? sprite : sprite == pink ? skins[g][0] : sprite == pale ? skins[g][1] : sprite;
        }

        private List<BakedQuad> skin(List<BakedQuad> quads, Direction side) {
            int g = ground();
            if (g == 0 || quads.isEmpty()) {
                return quads;
            }
            int s = side == null ? 6 : side.ordinal();
            Made m = made[g][s];
            if (m == null || m.from != quads) {
                List<BakedQuad> to = new ArrayList<>(quads.size());
                for (BakedQuad quad : quads) {
                    TextureAtlasSprite sprite = skin(quad.getSprite());
                    to.add(sprite == quad.getSprite() ? quad : retexture(quad, sprite));
                }
                made[g][s] = m = new Made(quads, List.copyOf(to)); // chunks are meshed on many threads: kept whole
            }
            return m.to;
        }
    }

    /** {@code quad} with its texture {@code to} in place of its own, the same part of it on the same corners. */
    private static BakedQuad retexture(BakedQuad quad, TextureAtlasSprite to) {
        TextureAtlasSprite from = quad.getSprite();
        int[] v = quad.getVertices().clone();
        int stride = v.length / 4; // the block format: position, colour, then the texture's u and v
        for (int i = 0; i < 4; i++) {
            int o = i * stride + 4;
            v[o] = Float.floatToRawIntBits(to.getU(from.getUOffset(Float.intBitsToFloat(v[o]))));
            v[o + 1] = Float.floatToRawIntBits(to.getV(from.getVOffset(Float.intBitsToFloat(v[o + 1]))));
        }
        return new BakedQuad(v, quad.getTintIndex(), quad.getDirection(), to, quad.isShade(), quad.hasAmbientOcclusion());
    }
}
