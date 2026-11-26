package cn.dawnstring.circe.mixin;

import cn.dawnstring.circe.quest.ItemUnlockService;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
public abstract class AbstractContainerMenuMixin
{
    @Inject(method = "doClick", at = @At("HEAD"), cancellable = true)
    private void circe$preventLockedTransfer(int slot, int button, ClickType type, Player player, CallbackInfo callback)
    {
        if (ItemUnlockService.blockClick(player, (AbstractContainerMenu) (Object) this, slot)
            || type == ClickType.SWAP && button >= 0 && button < player.getInventory().getContainerSize()
                && ItemUnlockService.isLocked(player, player.getInventory().getItem(button)))
        {
            callback.cancel();
        }
    }
}
