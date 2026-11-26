package cn.dawnstring.circe.quest;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

import java.util.function.Predicate;

public final class ItemUnlockService
{
    // 由客户端入口安装，专用服务器不引用任何客户端类。
    private static Predicate<ItemStack> clientLocked = stack -> false;

    private ItemUnlockService()
    {
    }

    public static void installClientQuery(Predicate<ItemStack> query)
    {
        clientLocked = query;
    }

    public static boolean isLocked(Player player, ItemStack stack)
    {
        if (stack.isEmpty() || player == null)
        {
            return false;
        }
        if (!(player instanceof ServerPlayer serverPlayer))
        {
            return player.level().isClientSide && clientLocked.test(stack);
        }
        return QuestService.CATALOG.itemUnlocks().stream().anyMatch(rule -> rule.matches(stack)
            && !rule.isUnlocked(id ->
            {
                QuestDefinition task = QuestService.CATALOG.get(id);
                return task != null && QuestSavedData.get(serverPlayer.server).isCompletedFor(serverPlayer, task);
            }, chapter -> ChapterProgress.isCompleted(serverPlayer, chapter)));
    }

    public static boolean blockClick(Player player, AbstractContainerMenu menu, int slot)
    {
        boolean locked = isLocked(player, menu.getCarried())
            || slot >= 0 && slot < menu.slots.size() && isLocked(player, menu.slots.get(slot).getItem());
        if (locked && player instanceof ServerPlayer serverPlayer)
        {
            notifyLocked(serverPlayer);
            menu.sendAllDataToRemote();
        }
        return locked;
    }

    public static void notifyLocked(ServerPlayer player)
    {
        long tick = player.server.overworld().getGameTime();
        var data = player.getPersistentData();
        if (!data.contains("circe:lock_notice") || tick - data.getLong("circe:lock_notice") >= 40)
        {
            data.putLong("circe:lock_notice", tick);
            player.displayClientMessage(Component.translatable("circe.unlock.blocked"), true);
        }
    }

    /** 在背包物品执行被动逻辑前清理，包括主背包、盔甲、副手和鼠标持有。 */
    public static void quarantine(ServerPlayer player)
    {
        if (QuestService.CATALOG.itemUnlocks().isEmpty())
        {
            return;
        }
        boolean changed = false;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++)
        {
            ItemStack stack = inventory.getItem(slot);
            if (isLocked(player, stack))
            {
                ItemUnlockSavedData.get(player.server).hold(player, stack);
                inventory.setItem(slot, ItemStack.EMPTY);
                changed = true;
            }
        }
        ItemStack carried = player.containerMenu.getCarried();
        if (isLocked(player, carried))
        {
            ItemUnlockSavedData.get(player.server).hold(player, carried);
            player.containerMenu.setCarried(ItemStack.EMPTY);
            changed = true;
        }
        if (changed)
        {
            inventory.setChanged();
            player.containerMenu.broadcastChanges();
            player.displayClientMessage(Component.translatable("circe.unlock.stored"), true);
        }
    }
}
