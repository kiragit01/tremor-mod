package tremor.client.echo;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ArmorStandRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.neoforged.neoforge.client.IItemDecorator;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterItemDecorationsEvent;
import tremor.Tremor;
import tremor.item.EchoHelmet;

/**
 * The nests' flesh creeping over whatever helmet their hearts were put in ({@link EchoHelmet}), as a trim lies on it: on the
 * head and on its picture. (shortcut: not on one held in the hand or lying about; on a modded helmet of its own shape it lies
 * where the game's helmet would be)
 */
public final class EchoLook {
    private static final ResourceLocation WORN = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "textures/models/armor/echo_layer_1.png");
    private static final ResourceLocation PICTURE = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "textures/item/echo_overlay.png");

    private EchoLook() {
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

    public static void onItemDecorations(RegisterItemDecorationsEvent event) {
        IItemDecorator flesh = (graphics, font, stack, x, y) -> {
            if (EchoHelmet.is(stack)) {
                graphics.pose().pushPose();
                graphics.pose().translate(0, 0, 200); // over the thing, as its count is
                graphics.blit(PICTURE, x, y, 0, 0, 16, 16, 16, 16);
                graphics.pose().popPose();
            }
            return false;
        };
        BuiltInRegistries.ITEM.stream().filter(item -> item instanceof ArmorItem armor && armor.getType() == ArmorItem.Type.HELMET)
                .forEach(item -> event.register(item, flesh));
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
            if (EchoHelmet.worn(entity)) {
                getParentModel().copyPropertiesTo(armor);
                armor.renderToBuffer(pose, buffers.getBuffer(RenderType.armorCutoutNoCull(WORN)), light, OverlayTexture.NO_OVERLAY);
            }
        }
    }
}
