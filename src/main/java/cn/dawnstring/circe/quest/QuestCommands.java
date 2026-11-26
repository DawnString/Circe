package cn.dawnstring.circe.quest;

import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class QuestCommands
{
    private QuestCommands()
    {
    }

    public static void register(RegisterCommandsEvent event)
    {
        var personal = Commands.literal("personal");
        for (String operation : new String[]{"accept", "remove", "status"})
        {
            personal.then(Commands.literal(operation)
                .then(Commands.argument("players", EntityArgument.players())
                    .then(Commands.argument("quest", ResourceLocationArgument.id())
                        .suggests((context, builder) ->
                        {
                            if (operation.equals("accept"))
                            {
                                return SharedSuggestionProvider.suggestResource(
                                    QuestService.CATALOG.all().stream().map(QuestDefinition::id), builder);
                            }
                            return SharedSuggestionProvider.suggestResource(
                                EntityArgument.getPlayers(context, "players").stream()
                                    .flatMap(player -> PersonalQuestSavedData.get(player.server).definitions(player.getUUID()).stream())
                                    .map(quest -> sourceId(quest.id())).distinct(), builder);
                        })
                        .executes(context -> execute(context, operation)))));
        }
        personal.then(Commands.literal("list")
            .then(Commands.argument("players", EntityArgument.players()).executes(context ->
            {
                int count = 0;
                for (ServerPlayer player : EntityArgument.getPlayers(context, "players"))
                {
                    var quests = PersonalQuestSavedData.get(player.server).definitions(player.getUUID());
                    context.getSource().sendSuccess(() -> Component.translatable("circe.personal.command.list",
                        player.getGameProfile().getName(), quests.size()), false);
                    for (var quest : quests)
                    {
                        sendStatus(context.getSource(), player, quest);
                        count++;
                    }
                }
                return count;
            })));
        event.getDispatcher().register(Commands.literal("circe").requires(source -> source.hasPermission(2))
            .then(Commands.literal("quest").then(personal)));
    }

    private static ResourceLocation sourceId(ResourceLocation personal)
    {
        String path = personal.getPath();
        int separator = path.indexOf('/');
        return ResourceLocation.fromNamespaceAndPath(path.substring(0, separator), path.substring(separator + 1));
    }

    private static int execute(CommandContext<CommandSourceStack> context, String operation)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException
    {
        ResourceLocation sourceId = ResourceLocationArgument.getId(context, "quest");
        ResourceLocation personalId = PersonalQuestSavedData.personalId(sourceId);
        QuestDefinition source = QuestService.CATALOG.get(sourceId);
        if (operation.equals("accept") && source == null)
        {
            context.getSource().sendFailure(Component.translatable("circe.personal.error.unknown", sourceId.toString()));
            return 0;
        }
        int changed = 0;
        int skipped = 0;
        for (ServerPlayer player : EntityArgument.getPlayers(context, "players"))
        {
            var saved = PersonalQuestSavedData.get(player.server);
            QuestDefinition assigned = saved.definition(player.getUUID(), personalId);
            if (operation.equals("status"))
            {
                if (assigned == null)
                {
                    context.getSource().sendFailure(Component.translatable("circe.personal.error.missing",
                        player.getGameProfile().getName(), sourceId.toString()));
                }
                else
                {
                    QuestService.reconcile(player);
                    sendStatus(context.getSource(), player, assigned);
                    changed++;
                }
                continue;
            }
            boolean success;
            try
            {
                success = operation.equals("accept") ? saved.accept(player, source) : saved.remove(player, personalId);
            }
            catch (QuestValidationException exception)
            {
                context.getSource().sendFailure(Component.translatable("circe.personal.error.player",
                    player.getGameProfile().getName(), QuestValidationException.message(exception)));
                skipped++;
                continue;
            }
            if (success)
            {
                QuestService.synchronizeAll(player);
                player.displayClientMessage(Component.translatable("circe.personal.message." + operation,
                    Component.translatable(operation.equals("accept") ? source.title() : assigned.title())), false);
                changed++;
            }
            else
            {
                String reason = operation.equals("accept")
                    ? saved.wasClaimed(player.getUUID(), personalId) ? "claimed" : "exists" : "missing";
                context.getSource().sendFailure(Component.translatable("circe.personal.error." + reason,
                    player.getGameProfile().getName(), sourceId.toString()));
                skipped++;
            }
        }
        if (!operation.equals("status"))
        {
            int count = changed;
            int ignored = skipped;
            context.getSource().sendSuccess(() -> Component.translatable("circe.personal.command.result", count, ignored), true);
        }
        return changed;
    }

    private static void sendStatus(CommandSourceStack source, ServerPlayer player, QuestDefinition quest)
    {
        var progress = QuestSavedData.get(player.server).peekFor(player, quest);
        Component state = Component.translatable(progress.isClaimed() ? "circe.personal.state.claimed"
            : progress.isCompleted() ? "circe.personal.state.completed" : "circe.personal.state.active");
        source.sendSuccess(() -> Component.translatable("circe.personal.command.status", player.getGameProfile().getName(),
            Component.translatable(quest.title()), sourceId(quest.id()).toString(), state), false);
        for (var objective : quest.objectives())
        {
            source.sendSuccess(() -> Component.translatable("circe.personal.command.objective",
                Component.translatable(objective.title()), progress.count(objective.id()), objective.count()), false);
        }
    }
}
