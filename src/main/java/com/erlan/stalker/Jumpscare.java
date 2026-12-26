package com.erlan.stalker;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Full screen face for one second when the scream reaches this player. */
@Mod.EventBusSubscriber(modid = StalkerMod.ID, value = Dist.CLIENT)
public class Jumpscare {
    private static final ResourceLocation FACE = new ResourceLocation(StalkerMod.ID, "textures/gui/scare.png");
    private static long until;

    @SubscribeEvent
    public static void sound(PlaySoundEvent e) {
        if (e.getOriginalSound().getLocation().equals(new ResourceLocation(StalkerMod.ID, "scream"))) {
            until = System.currentTimeMillis() + 1100;
        }
    }

    @SubscribeEvent
    public static void draw(RenderGuiEvent.Post e) {
        if (System.currentTimeMillis() >= until) return;
        GuiGraphics g = e.getGuiGraphics();
        int w = g.guiWidth(), h = g.guiHeight();
        int size = (int) (h * 1.3);
        int dx = (int) (Math.random() * 16) - 8, dy = (int) (Math.random() * 16) - 8;
        g.fill(0, 0, w, h, 0xFF000000);
        g.blit(FACE, (w - size) / 2 + dx, (h - size) / 2 + dy, size, size, 0, 0, 256, 256, 256, 256);
    }
}
