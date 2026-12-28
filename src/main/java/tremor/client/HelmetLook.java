package tremor.client;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

import javax.annotation.Nullable;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.entity.ArmorStandRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import tremor.Tremor;
import tremor.item.EchoHelmet;
import tremor.item.ResonantHelmetItem;

/**
 * What lies over whatever helmet it was put in, as a trim lies on it, on the head and on its picture, in the inventory as in
 * the hand, on the ground and in a frame: the nests' flesh creeping over an {@link EchoHelmet}, the two lenses of a resonant
 * one ({@link ResonantHelmetItem}). (shortcut: not on a mob's head; on a modded helmet of its own shape it lies where the
 * game's helmet would be)
 */
public final class HelmetLook {
    /** The lower first: on the picture the lenses lie over the flesh and leave its sides to be seen. */
    private enum Over {
        FLESH("echo", EchoHelmet::is), LENSES("resonant", ResonantHelmetItem::is);

        final ResourceLocation worn;
        final ModelResourceLocation picture;
        final Predicate<ItemStack> on;

        Over(String name, Predicate<ItemStack> on) {
            worn = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "textures/models/armor/" + name + "_layer_1.png");
            picture = ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "item/" + name + "_overlay"));
            this.on = on;
        }
    }

    private HelmetLook() {
    }

    public static void onAddLayers(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) {
            if (event.getSkin(skin) instanceof PlayerRenderer renderer) {
                renderer.addLayer(new Layer<>(renderer, event.getEntityModels()));
            }
        }
        if (event.getRenderer(EntityType.ARMOR_STAND) instanceof ArmorStandRenderer stand) {
            stand.addLayer(new Layer<>(stand, event.getEntityModels()));
        }
    }

    public static void onRegisterModels(ModelEvent.RegisterAdditional event) {
        for (Over over : Over.values()) {
            event.register(over.picture);
        }
    }

    public static void onModelsBaked(ModelEvent.ModifyBakingResult event) {
        Map<Over, BakedModel> pictures = new EnumMap<>(Over.class);
        for (Over over : Over.values()) {
            pictures.put(over, event.getModels().get(over.picture));
        }
        BuiltInRegistries.ITEM.stream().filter(item -> item instanceof ArmorItem armor && armor.getType() == ArmorItem.Type.HELMET)
                .forEach(item -> event.getModels().computeIfPresent(ModelResourceLocation.inventory(BuiltInRegistries.ITEM.getKey(item)),
                        (at, own) -> new Picture(own, pictures)));
    }

    /** A helmet's picture: its own, trimmed or not, and what was put in it over that. */
    private static final class Picture extends BakedModelWrapper<BakedModel> {
        private final ItemOverrides overrides;

        Picture(BakedModel own, Map<Over, BakedModel> pictures) {
            super(own);
            overrides = new ItemOverrides() {
                @Override
                public BakedModel resolve(BakedModel model, ItemStack stack, @Nullable ClientLevel level, @Nullable LivingEntity holder, int seed) {
                    BakedModel now = own.getOverrides().resolve(own, stack, level, holder, seed);
                    List<BakedModel> over = Arrays.stream(Over.values()).filter(o -> o.on.test(stack)).map(pictures::get).toList();
                    return now == null || over.isEmpty() ? now : new Covered(now, over);
                }
            };
        }

        @Override
        public ItemOverrides getOverrides() {
            return overrides;
        }
    }

    /**
     * One pass more for each thing over it. Each lies a hair out of the one below ({@code models/item/*_overlay.json}): in one
     * plane an enchanted helmet's shimmer would be drawn on it once for every pass.
     */
    private static final class Covered extends BakedModelWrapper<BakedModel> {
        private final List<BakedModel> over;

        Covered(BakedModel own, List<BakedModel> over) {
            super(own);
            this.over = over;
        }

        @Override
        public BakedModel applyTransform(ItemDisplayContext where, PoseStack pose, boolean left) {
            return new Covered(super.applyTransform(where, pose, left), over);
        }

        @Override
        public List<BakedModel> getRenderPasses(ItemStack stack, boolean fabulous) {
            return Stream.concat(super.getRenderPasses(stack, fabulous).stream(), over.stream()).toList();
        }
    }

    private static final class Layer<T extends LivingEntity, M extends HumanoidModel<T>> extends RenderLayer<T, M> {
        private final HumanoidModel<T> armor;

        Layer(RenderLayerParent<T, M> parent, EntityModelSet models) {
            super(parent);
            armor = new HumanoidModel<>(models.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR));
            armor.setAllVisible(false);
            armor.head.visible = true;
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, T entity, float swing, float amount, float partialTick,
                           float age, float yaw, float pitch) {
            ItemStack helmet = entity.getItemBySlot(EquipmentSlot.HEAD);
            for (Over over : Over.values()) {
                if (over.on.test(helmet)) {
                    getParentModel().copyPropertiesTo(armor);
                    armor.renderToBuffer(pose, buffers.getBuffer(RenderType.armorCutoutNoCull(over.worn)), light, OverlayTexture.NO_OVERLAY);
                }
            }
        }
    }
}
