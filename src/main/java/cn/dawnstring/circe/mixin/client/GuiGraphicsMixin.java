package cn.dawnstring.circe.mixin.client;

import cn.dawnstring.circe.client.ClientItemUnlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsMixin
{
    @Inject(method = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;IIII)V",
        at = @At("HEAD"), cancellable = true)
    private void circe$unknownIcon(LivingEntity entity, Level level, ItemStack stack, int x, int y, int seed, int offset,
        CallbackInfo callback)
    {
        if (ClientItemUnlocks.iconMode(stack).equals("question"))
        {
            GuiGraphics graphics = (GuiGraphics) (Object) this;
            graphics.fill(x, y, x + 16, y + 16, 0xDD252936);
            graphics.drawCenteredString(Minecraft.getInstance().font, "?", x + 8, y + 4, 0xFFD6BA75);
            callback.cancel();
        }
    }

    @Inject(method = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;IIII)V",
        at = @At("TAIL"))
    private void circe$lockOverlay(LivingEntity entity, Level level, ItemStack stack, int x, int y, int seed, int offset,
        CallbackInfo callback)
    {
        if (ClientItemUnlocks.iconMode(stack).equals("lock"))
        {
            GuiGraphics graphics = (GuiGraphics) (Object) this;
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 200);
            graphics.fill(x + 9, y + 9, x + 16, y + 16, 0xFF332C1F);
            graphics.fill(x + 11, y + 6, x + 15, y + 10, 0xFFE5C46B);
            graphics.fill(x + 10, y + 10, x + 16, y + 15, 0xFFE5C46B);
            graphics.pose().popPose();
        }
    }
}
