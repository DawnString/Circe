package cn.dawnstring.circe.client;

import cn.dawnstring.circe.quest.ItemUnlockRule;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.List;

public final class ClientItemUnlocks
{
    private record Requirement(String key, Component description)
    {
    }

    private record Snapshot(List<ItemUnlockRule> rules, java.util.Map<String, List<Requirement>> requirements,
        java.util.concurrent.ConcurrentMap<Item, List<ItemUnlockRule>> cache)
    {
    }

    private static volatile Snapshot snapshot = new Snapshot(List.of(), java.util.Map.of(), new java.util.concurrent.ConcurrentHashMap<>());
    private static volatile long generation;

    private ClientItemUnlocks()
    {
    }

    public static void invalidate()
    {
        var locked = ClientQuestState.itemUnlocks().stream().filter(rule -> !rule.isUnlocked(id ->
        {
            var task = ClientQuestState.definition(id);
            return task != null && ClientQuestState.progress(task).isCompleted();
        }, ClientQuestState::isChapterCompleted)).toList();
        java.util.Map<String, List<Requirement>> requirements = new java.util.HashMap<>();
        for (var rule : locked)
        {
            List<Requirement> lines = new java.util.ArrayList<>();
            if (rule.showRequirements())
            {
                for (var id : rule.tasks())
                {
                    var task = ClientQuestState.definition(id);
                    if (task != null && !ClientQuestState.progress(task).isCompleted())
                    {
                        lines.add(new Requirement("task:" + id, Component.translatable("circe.unlock.requires_task",
                            Component.translatable(task.title())).withStyle(ChatFormatting.GRAY)));
                    }
                }
                for (String id : rule.chapters())
                {
                    var chapter = ClientQuestState.chapter(id);
                    if (chapter != null && !ClientQuestState.isChapterCompleted(id))
                    {
                        lines.add(new Requirement("chapter:" + id, Component.translatable("circe.unlock.requires_chapter",
                            Component.translatable(chapter.title())).withStyle(ChatFormatting.GRAY)));
                    }
                }
            }
            requirements.put(rule.id(), List.copyOf(lines));
        }
        // JEI / EMI 可在工作线程建立索引，提示内容也必须取自不可变快照。
        snapshot = new Snapshot(locked, java.util.Map.copyOf(requirements), new java.util.concurrent.ConcurrentHashMap<>());
        generation++;
    }

    public static long generation()
    {
        return generation;
    }

    @SubscribeEvent
    public static void tagsUpdated(net.neoforged.neoforge.event.TagsUpdatedEvent event)
    {
        if (event.getUpdateCause() == net.neoforged.neoforge.event.TagsUpdatedEvent.UpdateCause.CLIENT_PACKET_RECEIVED)
        {
            invalidate();
        }
    }

    public static List<ItemUnlockRule> lockedRules(ItemStack stack)
    {
        if (stack.isEmpty())
        {
            return List.of();
        }
        Snapshot current = snapshot;
        return lockedRules(current, stack);
    }

    private static List<ItemUnlockRule> lockedRules(Snapshot current, ItemStack stack)
    {
        return current.cache().computeIfAbsent(stack.getItem(), item -> current.rules().stream()
            .filter(rule -> rule.matches(stack)).toList());
    }

    public static boolean shouldHide(ItemStack stack)
    {
        return lockedRules(stack).stream().anyMatch(rule -> rule.viewerMode().equals("hide"));
    }

    public static boolean isLocked(ItemStack stack)
    {
        return !lockedRules(stack).isEmpty();
    }

    public static Component displayName(ItemStack stack, Component original)
    {
        List<ItemUnlockRule> rules = lockedRules(stack);
        if (rules.stream().anyMatch(rule -> rule.nameMode().equals("obfuscated")))
        {
            return Component.literal("XXXXXXXX").withStyle(ChatFormatting.OBFUSCATED, ChatFormatting.GRAY);
        }
        if (rules.stream().anyMatch(rule -> rule.nameMode().equals("unknown")))
        {
            return Component.translatable("circe.unlock.unknown").withStyle(ChatFormatting.GRAY);
        }
        return original;
    }

    public static String iconMode(ItemStack stack)
    {
        var rules = lockedRules(stack);
        return rules.stream().anyMatch(rule -> rule.iconMode().equals("question")) ? "question"
            : rules.stream().anyMatch(rule -> rule.iconMode().equals("lock")) ? "lock" : "original";
    }

    public static List<Component> tooltip(ItemStack stack)
    {
        Snapshot current = snapshot;
        List<Component> lines = new java.util.ArrayList<>();
        lines.add(stack.getHoverName());
        lines.add(Component.translatable("circe.unlock.locked").withStyle(ChatFormatting.RED));
        java.util.Set<String> shown = new java.util.HashSet<>();
        for (var rule : lockedRules(current, stack))
        {
            for (Requirement requirement : current.requirements().getOrDefault(rule.id(), List.of()))
            {
                if (shown.add(requirement.key()))
                {
                    lines.add(requirement.description().copy());
                }
            }
        }
        return lines;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tooltip(ItemTooltipEvent event)
    {
        if (isLocked(event.getItemStack()))
        {
            event.getToolTip().clear();
            event.getToolTip().addAll(tooltip(event.getItemStack()));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tooltipComponents(RenderTooltipEvent.GatherComponents event)
    {
        if (isLocked(event.getItemStack()))
        {
            // 一并移除容器内容等图形提示，不能只替换文字。
            event.getTooltipElements().clear();
            tooltip(event.getItemStack()).forEach(line -> event.getTooltipElements()
                .add(com.mojang.datafixers.util.Either.left(line)));
        }
    }
}
