package cn.dawnstring.circe.mixin;

import cn.dawnstring.circe.quest.ItemUnlockSavedData;
import cn.dawnstring.circe.quest.ItemUnlockService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Inventory.class)
public abstract class InventoryMixin
{
    @Shadow @Final public Player player;

    @Inject(method = "add(ILnet/minecraft/world/item/ItemStack;)Z", at = @At("HEAD"), cancellable = true)
    private void circe$storeDirectGrant(int slot, ItemStack stack, CallbackInfoReturnable<Boolean> callback)
    {
        if (player instanceof ServerPlayer serverPlayer && ItemUnlockService.isLocked(player, stack))
        {
            ItemUnlockSavedData.get(serverPlayer.server).hold(serverPlayer, stack);
            stack.setCount(0);
            ItemUnlockService.notifyLocked(serverPlayer);
            callback.setReturnValue(true);
        }
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void circe$checkBeforePassiveEffects(CallbackInfo callback)
    {
        if (player instanceof ServerPlayer serverPlayer)
        {
            ItemUnlockService.quarantine(serverPlayer);
        }
    }
}
