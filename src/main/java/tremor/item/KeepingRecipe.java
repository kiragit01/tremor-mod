package tremor.item;

import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;

/**
 * A shaped recipe that makes a better armour piece of the one laid in it and keeps what was done to that one: its
 * enchantments, its name, its wear (the echo helmet of a resonant one, {@code data/tremor/recipes/echo_helmet.json}).
 */
public final class KeepingRecipe extends ShapedRecipe {
    private KeepingRecipe(ShapedRecipe of) {
        super(of.getId(), of.getGroup(), of.category(), of.getWidth(), of.getHeight(), of.getIngredients(), of.getResultItem(null),
                of.showNotification());
    }

    @Override
    public ItemStack assemble(CraftingContainer container, RegistryAccess registries) {
        ItemStack made = super.assemble(container, registries);
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack laid = container.getItem(i);
            if (laid.getItem() instanceof ArmorItem && laid.hasTag()) {
                made.setTag(laid.getTag().copy());
            }
        }
        return made;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return TremorItems.KEEPING.get();
    }

    static final class Serializer implements RecipeSerializer<KeepingRecipe> {
        @Override
        public KeepingRecipe fromJson(ResourceLocation id, JsonObject json) {
            return new KeepingRecipe(RecipeSerializer.SHAPED_RECIPE.fromJson(id, json));
        }

        @Override
        public KeepingRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buf) {
            return new KeepingRecipe(RecipeSerializer.SHAPED_RECIPE.fromNetwork(id, buf));
        }

        @Override
        public void toNetwork(FriendlyByteBuf buf, KeepingRecipe recipe) {
            RecipeSerializer.SHAPED_RECIPE.toNetwork(buf, recipe);
        }
    }
}
