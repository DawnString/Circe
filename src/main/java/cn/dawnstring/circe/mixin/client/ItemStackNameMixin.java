package cn.dawnstring.circe.mixin.client;

import cn.dawnstring.circe.client.ClientItemUnlocks;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
public abstract class ItemStackNameMixin
{
    @Inject(method = "getHoverName", at = @At("RETURN"), cancellable = true)
    private void circe$hideLockedName(CallbackInfoReturnable<Component> callback)
    {
        ItemStack stack = (ItemStack) (Object) this;
        if (ClientItemUnlocks.isLocked(stack))
        {
            var minecraft = net.minecraft.client.Minecraft.getInstance();
            var server = minecraft == null ? null : minecraft.getSingleplayerServer();
            if (server == null || !server.isSameThread())
            {
                callback.setReturnValue(ClientItemUnlocks.displayName(stack, callback.getReturnValue()));
            }
        }
    }
}
