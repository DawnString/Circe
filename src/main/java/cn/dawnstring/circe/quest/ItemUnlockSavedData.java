package cn.dawnstring.circe.quest;

import cn.dawnstring.circe.network.CompletionPayload;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 兜底物品保留完整组件；章节通知账本独立于队伍，重登不重放通知。 */
public final class ItemUnlockSavedData extends SavedData
{
    private final Map<UUID, List<ItemStack>> pending = new HashMap<>();
    private final Map<UUID, Set<String>> completedChapters = new HashMap<>();

    public static ItemUnlockSavedData get(MinecraftServer server)
    {
        return server.overworld().getDataStorage().computeIfAbsent(
            new Factory<>(ItemUnlockSavedData::new, ItemUnlockSavedData::load), "circe_item_unlocks");
    }

    public void hold(ServerPlayer player, ItemStack stack)
    {
        if (!stack.isEmpty())
        {
            pending.computeIfAbsent(player.getUUID(), ignored -> new ArrayList<>()).add(stack.copy());
            setDirty();
        }
    }

    public int pendingCount(UUID player)
    {
        return pending.getOrDefault(player, List.of()).stream().mapToInt(ItemStack::getCount).sum();
    }

    public void reclaim(ServerPlayer player)
    {
        List<ItemStack> items = pending.get(player.getUUID());
        if (items == null)
        {
            return;
        }
        boolean changed = false;
        for (var iterator = items.iterator(); iterator.hasNext();)
        {
            ItemStack stack = iterator.next();
            if (!ItemUnlockService.isLocked(player, stack))
            {
                int before = stack.getCount();
                player.getInventory().add(stack);
                changed |= before != stack.getCount();
                if (stack.isEmpty())
                {
                    iterator.remove();
                }
            }
        }
        if (items.isEmpty())
        {
            pending.remove(player.getUUID());
        }
        if (changed)
        {
            setDirty();
            player.containerMenu.broadcastChanges();
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("circe.unlock.returned"), true);
        }
    }

    public void updateChapters(ServerPlayer player)
    {
        Set<String> completed = new HashSet<>();
        QuestService.CATALOG.chaptersJson().entrySet().forEach(entry ->
        {
            if (ChapterProgress.isCompleted(player, entry.getKey()))
            {
                completed.add(entry.getKey());
            }
        });
        Set<String> previous = completedChapters.put(player.getUUID(), completed);
        if (previous == null || !previous.equals(completed))
        {
            setDirty();
        }
        // 首次见到旧存档玩家时只建立基线，不重放历史章节完成提示。
        if (previous != null)
        {
            for (String chapter : completed)
            {
                if (!previous.contains(chapter))
                {
                    ChapterDefinition definition = ChapterDefinition.parse(chapter, QuestService.CATALOG.chaptersJson().getAsJsonObject(chapter));
                    PacketDistributor.sendToPlayer(player, new CompletionPayload(
                        net.minecraft.resources.ResourceLocation.parse("circe:chapter"), definition.title(), true));
                    cn.dawnstring.circe.api.event.QuestLifecycleEvent.publish(
                        new cn.dawnstring.circe.api.event.QuestLifecycleEvent.ChapterCompleted(player, definition));
                }
            }
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries)
    {
        CompoundTag items = new CompoundTag();
        pending.forEach((id, stacks) ->
        {
            ListTag list = new ListTag();
            stacks.forEach(stack -> list.add(stack.save(registries)));
            items.put(id.toString(), list);
        });
        tag.put("pending", items);
        CompoundTag chapters = new CompoundTag();
        completedChapters.forEach((id, completed) ->
        {
            ListTag list = new ListTag();
            completed.forEach(chapter -> list.add(net.minecraft.nbt.StringTag.valueOf(chapter)));
            chapters.put(id.toString(), list);
        });
        tag.put("chapters", chapters);
        return tag;
    }

    public static ItemUnlockSavedData load(CompoundTag tag, HolderLookup.Provider registries)
    {
        ItemUnlockSavedData saved = new ItemUnlockSavedData();
        CompoundTag items = tag.getCompound("pending");
        for (String id : items.getAllKeys())
        {
            List<ItemStack> stacks = new ArrayList<>();
            for (Tag entry : items.getList(id, Tag.TAG_COMPOUND))
            {
                ItemStack stack = ItemStack.parseOptional(registries, (CompoundTag) entry);
                if (!stack.isEmpty())
                {
                    stacks.add(stack);
                }
            }
            saved.pending.put(UUID.fromString(id), stacks);
        }
        CompoundTag chapters = tag.getCompound("chapters");
        for (String id : chapters.getAllKeys())
        {
            Set<String> completed = new HashSet<>();
            for (Tag entry : chapters.getList(id, Tag.TAG_STRING))
            {
                completed.add(entry.getAsString());
            }
            saved.completedChapters.put(UUID.fromString(id), completed);
        }
        return saved;
    }
}
