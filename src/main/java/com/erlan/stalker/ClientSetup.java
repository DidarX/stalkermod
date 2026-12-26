package com.erlan.stalker;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import net.minecraft.core.BlockPos;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

@Mod.EventBusSubscriber(modid = StalkerMod.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ClientSetup {
    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(StalkerMod.STALKER.get(), Renderer::new);
    }

    static class Renderer extends GeoEntityRenderer<StalkerEntity> {
        Renderer(EntityRendererProvider.Context context) {
            super(context, new DefaultedEntityGeoModel<>(new ResourceLocation(StalkerMod.ID, "stalker")));
            withScale(1.0F);
        }

        private static final ResourceLocation EYES = new ResourceLocation(StalkerMod.ID, "textures/entity/stalker_eyes.png");

        @Override
        public void preRender(PoseStack pose, StalkerEntity e, BakedGeoModel model, MultiBufferSource buffers, VertexConsumer buffer,
                              boolean isReRender, float partialTick, int light, int overlay, float r, float g, float b, float a) {
            boolean armOnly = e.mode() == StalkerEntity.Mode.WINDOW;
            for (GeoBone bone : model.topLevelBones()) show(bone, armOnly);
            super.preRender(pose, e, model, buffers, buffer, isReRender, partialTick, light, overlay, r, g, b, a);
        }

        private static void show(GeoBone bone, boolean armOnly) {
            String n = bone.getName();
            boolean arm = n.equals("arm_r") || n.equals("forearm_r") || n.equals("hand_r");
            boolean parentOfArm = n.equals("root") || n.equals("body") || n.equals("chest");
            bone.setHidden(armOnly && !arm);
            bone.setChildrenHidden(armOnly && !arm && !parentOfArm);
            for (GeoBone child : bone.getChildBones()) show(child, armOnly);
        }

        @Override
        protected int getBlockLightLevel(StalkerEntity e, BlockPos pos) {
            return e.mode() == StalkerEntity.Mode.WINDOW ? 7 : super.getBlockLightLevel(e, pos);
        }

        @Override
        public ResourceLocation getTextureLocation(StalkerEntity e) {
            return e.mode() == StalkerEntity.Mode.EYES ? EYES : super.getTextureLocation(e);
        }

        @Override
        public RenderType getRenderType(StalkerEntity e, ResourceLocation texture, MultiBufferSource buffers, float partialTick) {
            return e.mode() == StalkerEntity.Mode.EYES ? RenderType.eyes(texture) : super.getRenderType(e, texture, buffers, partialTick);
        }
    }
}
