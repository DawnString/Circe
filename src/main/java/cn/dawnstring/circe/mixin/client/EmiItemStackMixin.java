package cn.dawnstring.circe.mixin.client;

import cn.dawnstring.circe.client.ClientItemUnlocks;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Pseudo
@Mixin(targets = "dev.emi.emi.api.stack.ItemEmiStack", remap = false)
public abstract class EmiItemStackMixin
{
    @Shadow public abstract ItemStack getItemStack();

    @Inject(method = "getTooltip", at = @At("HEAD"), cancellable = true)
    private void circe$replaceTooltip(CallbackInfoReturnable<List<ClientTooltipComponent>> callback)
    {
        if (ClientItemUnlocks.isLocked(getItemStack()))
        {
            callback.setReturnValue(ClientItemUnlocks.tooltip(getItemStack()).stream()
                .map(line -> ClientTooltipComponent.create(line.getVisualOrderText())).toList());
        }
    }

    @Inject(method = "isUnbatchable", at = @At("HEAD"), cancellable = true)
    private void circe$renderHiddenIconNormally(CallbackInfoReturnable<Boolean> callback)
    {
        if (!ClientItemUnlocks.iconMode(getItemStack()).equals("original"))
        {
            // 使用 GuiGraphics 绘制时，统一的问号和锁标记逻辑才有机会执行。
            callback.setReturnValue(true);
        }
    }
}
