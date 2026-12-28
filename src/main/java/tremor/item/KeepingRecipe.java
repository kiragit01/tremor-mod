package tremor.item;

import java.util.function.Function;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;

/**
 * Eight nests' hearts laid round any helmet ({@code data/tremor/recipe/echo_helmet.json}): it keeps all it had, its
 * enchantments, its trim, its name, its wear, and becomes an {@link EchoHelmet}. Not one that is one already.
 */
public final class KeepingRecipe extends ShapedRecipe {
    KeepingRecipe(ShapedRecipe of) {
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

    /** Reads a recipe as the game's own {@code of} does and makes it one that keeps the helmet, this or {@link ResonantRecipe}. */
    record Serializer<V extends CraftingRecipe, K extends V>(RecipeSerializer<V> of, Function<V, K> keeping) implements RecipeSerializer<K> {
        @Override
        public MapCodec<K> codec() {
            return of.codec().xmap(keeping, recipe -> recipe);
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, K> streamCodec() {
            return of.streamCodec().map(keeping, recipe -> recipe);
        }
    }
}
