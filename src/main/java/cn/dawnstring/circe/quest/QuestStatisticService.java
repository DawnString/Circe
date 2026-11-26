package cn.dawnstring.circe.quest;

import cn.dawnstring.circe.network.StatisticRequestPayload;
import cn.dawnstring.circe.network.StatisticStatePayload;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class QuestStatisticService
{
    private static final Map<UUID, Map<String, Long>> REQUESTS = new HashMap<>();

    private QuestStatisticService()
    {
    }

    public static void handle(ServerPlayer player, StatisticRequestPayload request)
    {
        long tick = player.server.overworld().getGameTime();
        if (!java.util.List.of("choices", "board", "start").contains(request.operation()))
        {
            return;
        }
        var requests = REQUESTS.computeIfAbsent(player.getUUID(), ignored -> new HashMap<>());
        Long previous = requests.get(request.operation());
        if (previous != null && tick - previous < 10)
        {
            return;
        }
        requests.put(request.operation(), tick);
        var saved = QuestStatisticSavedData.get(player.server);
        if (request.operation().equals("choices"))
        {
            if (QuestService.canEdit(player))
            {
                sendChoices(player, saved);
            }
            return;
        }
        var quest = QuestService.definitionFor(player, request.questId());
        var objective = quest == null ? null : quest.objectives().stream()
            .filter(entry -> entry.id().equals(request.objectiveId()) && entry.type() == ObjectiveType.STATISTIC)
            .findFirst().orElse(null);
        if (objective == null)
        {
            return;
        }
        if (request.operation().equals("start"))
        {
            if (!QuestService.canEdit(player) || player.isSpectator() || PersonalQuestSavedData.isPersonal(quest.id()))
            {
                return;
            }
            saved.start(player.server, quest, objective);
            player.server.getPlayerList().getPlayers().forEach(QuestService::tick);
        }
        else if (!request.operation().equals("board"))
        {
            return;
        }
        PacketDistributor.sendToPlayer(player, new StatisticStatePayload(board(player, quest, objective).toString()));
    }

    static JsonObject board(ServerPlayer player, QuestDefinition quest, QuestDefinition.Objective objective)
    {
        var saved = QuestStatisticSavedData.get(player.server);
        QuestService.reconcile(player);
        var progress = QuestSavedData.get(player.server).progressFor(player, quest);
        if (PersonalQuestSavedData.isPersonal(quest.id()))
        {
            JsonObject response = new JsonObject();
            response.addProperty("kind", "board");
            response.addProperty("quest", quest.id().toString());
            response.addProperty("revision", quest.revision());
            response.addProperty("catalog", QuestService.CATALOG.revision());
            response.addProperty("objective", objective.id());
            response.addProperty("started_at", 0L);
            response.addProperty("available", true);
            response.addProperty("settled", progress.isCompleted());
            int count = progress.count(objective.id());
            response.addProperty("total", count);
            JsonObject self = row(player.getUUID(), player.getGameProfile().getName(), count > 0 ? 1 : 0, count, count);
            JsonArray top = new JsonArray();
            top.add(self);
            response.add("top", top);
            response.add("self", self.deepCopy());
            return response;
        }
        var ledger = objective.isSinceUnlock() && !QuestService.isUnlocked(player, quest)
            ? null : saved.ledger(player, quest, objective, progress);
        JsonObject response = new JsonObject();
        response.addProperty("kind", "board");
        response.addProperty("quest", quest.id().toString());
        response.addProperty("revision", quest.revision());
        response.addProperty("catalog", QuestService.CATALOG.revision());
        response.addProperty("objective", objective.id());
        response.addProperty("started_at", saved.startedAt(quest, objective));
        response.addProperty("available", ledger != null);
        response.addProperty("settled", ledger != null && ledger.settled());
        response.addProperty("total", ledger == null ? 0 : ledger.total());
        JsonArray top = new JsonArray();
        JsonObject self = row(player.getUUID(), saved.playerName(player.server, player.getUUID()), 0, 0, 0);
        if (ledger != null)
        {
            var ranking = ledger.ranking();
            int rank = 0;
            long last = -1;
            for (int i = 0; i < ranking.size(); i++)
            {
                var entry = ranking.get(i);
                if (entry.getValue() != last)
                {
                    rank = i + 1;
                    last = entry.getValue();
                }
                boolean isSelf = entry.getKey().equals(player.getUUID());
                if (i < 10 || isSelf)
                {
                    JsonObject row = row(entry.getKey(), saved.playerName(player.server, entry.getKey()), rank,
                        entry.getValue(), ledger.total());
                    if (i < 10)
                    {
                        top.add(row);
                    }
                    if (isSelf)
                    {
                        self = row;
                    }
                }
            }
        }
        response.add("top", top);
        response.add("self", self);
        return response;
    }

    private static JsonObject row(UUID id, String name, int rank, long count, long total)
    {
        JsonObject row = new JsonObject();
        row.addProperty("id", id.toString());
        row.addProperty("name", name);
        row.addProperty("rank", rank);
        row.addProperty("count", count);
        row.addProperty("percent", total == 0 ? 0 : 100.0 * count / total);
        return row;
    }

    private static void sendChoices(ServerPlayer player, QuestStatisticSavedData saved)
    {
        JsonObject response = new JsonObject();
        response.addProperty("kind", "choices");
        JsonArray players = new JsonArray();
        saved.playerChoices(player.server).entrySet().stream()
            .sorted(Map.Entry.<UUID, String>comparingByValue().thenComparing(entry -> entry.getKey().toString()))
            .limit(512).forEach(entry -> players.add(choice(entry.getKey(), entry.getValue())));
        JsonArray teams = new JsonArray();
        QuestTeamSavedData.get(player.server).all().stream().sorted(java.util.Comparator.comparing(QuestTeamSavedData.Team::name))
            .limit(512).forEach(team -> teams.add(choice(team.id(), team.name())));
        response.add("players", players);
        response.add("teams", teams);
        PacketDistributor.sendToPlayer(player, new StatisticStatePayload(response.toString()));
    }

    private static JsonObject choice(UUID id, String name)
    {
        JsonObject entry = new JsonObject();
        entry.addProperty("id", id.toString());
        entry.addProperty("name", name);
        return entry;
    }

    public static void forget(UUID id)
    {
        REQUESTS.remove(id);
    }

    public static void clear()
    {
        REQUESTS.clear();
    }
}
