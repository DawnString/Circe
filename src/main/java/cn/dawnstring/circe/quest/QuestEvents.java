package cn.dawnstring.circe.quest;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public class QuestEvents
{
    private int externalCheckTicks;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void beforePlayerTick(PlayerTickEvent.Pre event)
    {
        if (event.getEntity() instanceof ServerPlayer player)
        {
            ItemUnlockService.quarantine(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void pickup(net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent.Pre event)
    {
        if (event.getPlayer() instanceof ServerPlayer player && ItemUnlockService.isLocked(player, event.getItemEntity().getItem()))
        {
            event.setCanPickup(net.neoforged.neoforge.common.util.TriState.FALSE);
            ItemUnlockService.notifyLocked(player);
        }
    }

    private void blockInteraction(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent event,
        net.neoforged.bus.api.ICancellableEvent cancellable)
    {
        if (event.getEntity() instanceof ServerPlayer player && ItemUnlockService.isLocked(player, event.getItemStack()))
        {
            cancellable.setCanceled(true);
            ItemUnlockService.notifyLocked(player);
        }
    }

    @SubscribeEvent
    public void rightClickItem(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem event)
    {
        blockInteraction(event, event);
    }

    @SubscribeEvent
    public void rightClickBlock(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event)
    {
        blockInteraction(event, event);
    }

    @SubscribeEvent
    public void interactEntity(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract event)
    {
        blockInteraction(event, event);
    }

    @SubscribeEvent
    public void interactEntitySpecific(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteractSpecific event)
    {
        blockInteraction(event, event);
    }

    @SubscribeEvent
    public void leftClickBlock(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock event)
    {
        blockInteraction(event, event);
    }

    @SubscribeEvent
    public void attack(net.neoforged.neoforge.event.entity.player.AttackEntityEvent event)
    {
        if (event.getEntity() instanceof ServerPlayer player && ItemUnlockService.isLocked(player, player.getMainHandItem()))
        {
            event.setCanceled(true);
            ItemUnlockService.notifyLocked(player);
        }
    }

    @SubscribeEvent
    public void serverTick(ServerTickEvent.Post event)
    {
        if (event.getServer().getTickCount() % 10 == 0)
        {
            QuestStatisticSavedData.get(event.getServer()).refresh(event.getServer(), false);
        }
        if (++externalCheckTicks < 20)
        {
            return;
        }
        externalCheckTicks = 0;
        if (QuestService.CATALOG.reloadExternalChanges())
        {
            event.getServer().getPlayerList().getPlayers().forEach(QuestService::synchronizeAll);
        }
    }

    @SubscribeEvent
    public void addReloadListener(AddReloadListenerEvent event)
    {
        event.addListener(QuestService.CATALOG);
        QuestService.CATALOG.setLookup(event.getRegistryAccess());
    }

    @SubscribeEvent
    public void synchronizeDatapack(OnDatapackSyncEvent event)
    {
        event.getRelevantPlayers().forEach(QuestService::synchronizeAll);
    }

    @SubscribeEvent
    public void playerTick(PlayerTickEvent.Post event)
    {
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 10 == 0)
        {
            ItemUnlockService.quarantine(player);
            QuestService.tick(player);
            ItemUnlockSavedData.get(player.server).reclaim(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void livingDeath(LivingDeathEvent event)
    {
        if (event.getSource().getEntity() instanceof ServerPlayer player && !event.isCanceled())
        {
            QuestService.record(player, ObjectiveType.KILL,
                BuiltInRegistries.ENTITY_TYPE.getKey(event.getEntity().getType()), 1);
        }
    }

    @SubscribeEvent
    public void playerLogout(PlayerEvent.PlayerLoggedOutEvent event)
    {
        if (event.getEntity() instanceof ServerPlayer player)
        {
            QuestStatisticSavedData.get(player.server).refresh(player.server, true);
        }
        QuestService.forget(event.getEntity().getUUID());
        QuestStatisticService.forget(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public void playerRespawn(PlayerEvent.PlayerRespawnEvent event)
    {
        if (event.getEntity() instanceof ServerPlayer player)
        {
            QuestService.synchronizeAll(player);
        }
    }

    @SubscribeEvent
    public void serverStopped(ServerStoppedEvent event)
    {
        externalCheckTicks = 0;
        QuestService.clearSession();
        QuestStatisticService.clear();
    }
}
