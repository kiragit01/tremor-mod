package tremor.item;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;

/**
 * Eight nests' hearts laid round any helmet ({@code data/tremor/recipe/echo_helmet.json}): it keeps all it had, its
 * enchantments, its trim, its name, its wear, and becomes an {@link EchoHelmet}. Not one that is one already.
 */
public final class KeepingRecipe extends ShapedRecipe {
    private KeepingRecipe(ShapedRecipe of) {
        super(of.getGroup(), of.category(), of.pattern, of.getResultItem(null), of.showNotification());
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        return input.items().stream().filter(stack -> !stack.is(TremorItems.NEST_HEART.get())).findFirst().map(EchoHelmet::of)
                .orElseGet(() -> super.assemble(input, registries));
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return super.matches(input, level) && input.items().stream().noneMatch(EchoHelmet::is);
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return TremorItems.KEEPING.get();
    }

    static final class Serializer implements RecipeSerializer<KeepingRecipe> {
        private static final MapCodec<KeepingRecipe> CODEC = ShapedRecipe.Serializer.CODEC.xmap(KeepingRecipe::new, recipe -> recipe);
        private static final StreamCodec<RegistryFriendlyByteBuf, KeepingRecipe> STREAM_CODEC =
                ShapedRecipe.Serializer.STREAM_CODEC.map(KeepingRecipe::new, recipe -> recipe);

        @Override
        public MapCodec<KeepingRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, KeepingRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
