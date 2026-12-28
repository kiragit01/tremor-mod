package tremor.item;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;

/**
 * A shaped recipe that makes a better armour piece of the one laid in it and keeps what was done to that one: its
 * enchantments, its name, its wear (the echo helmet of a resonant one, {@code data/tremor/recipe/echo_helmet.json}).
 */
public final class KeepingRecipe extends ShapedRecipe {
    private KeepingRecipe(ShapedRecipe of) {
        super(of.getGroup(), of.category(), of.pattern, of.getResultItem(null), of.showNotification());
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        ItemStack made = super.assemble(input, registries);
        for (int i = 0; i < input.size(); i++) {
            if (input.getItem(i).getItem() instanceof ArmorItem) {
                return input.getItem(i).transmuteCopy(made.getItem(), made.getCount());
            }
        }
        return made;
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
