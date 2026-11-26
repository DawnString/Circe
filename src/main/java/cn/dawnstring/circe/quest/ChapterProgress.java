package cn.dawnstring.circe.quest;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.function.Predicate;

public final class ChapterProgress
{
    private ChapterProgress()
    {
    }

    public static boolean isCompleted(String chapter, Collection<QuestDefinition> definitions,
        Predicate<ResourceLocation> completed)
    {
        boolean hasTasks = false;
        for (QuestDefinition definition : definitions)
        {
            if (!definition.isCommissionTemplate() && definition.chapter().equals(chapter))
            {
                hasTasks = true;
                if (!completed.test(definition.id()))
                {
                    return false;
                }
            }
        }
        return hasTasks;
    }

    public static boolean isCompleted(ServerPlayer player, String chapter)
    {
        return isCompleted(chapter, QuestService.CATALOG.all(), id ->
            QuestSavedData.get(player.server).isCompletedFor(player, QuestService.CATALOG.get(id)));
    }
}
