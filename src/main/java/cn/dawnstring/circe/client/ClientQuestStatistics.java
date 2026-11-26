package cn.dawnstring.circe.client;

import cn.dawnstring.circe.network.StatisticRequestPayload;
import cn.dawnstring.circe.network.StatisticStatePayload;
import cn.dawnstring.circe.quest.QuestDefinition;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

public final class ClientQuestStatistics
{
    private static JsonObject choices = new JsonObject();
    private static final java.util.Map<String, JsonObject> BOARDS = new java.util.HashMap<>();
    private static long sequence;

    private ClientQuestStatistics()
    {
    }

    public static void receive(StatisticStatePayload payload)
    {
        JsonObject response = JsonParser.parseString(payload.json()).getAsJsonObject();
        if (response.get("kind").getAsString().equals("choices"))
        {
            choices = response;
        }
        else
        {
            BOARDS.put(response.get("quest").getAsString() + "#" + response.get("objective").getAsString(), response);
        }
        sequence++;
    }

    public static JsonArray choices(String key)
    {
        return choices.has(key) ? choices.getAsJsonArray(key).deepCopy() : new JsonArray();
    }

    public static JsonObject board(QuestDefinition quest, String objective)
    {
        JsonObject board = BOARDS.get(quest.id() + "#" + objective);
        return board != null && board.get("quest").getAsString().equals(quest.id().toString())
            && board.get("revision").getAsInt() == quest.revision()
            && board.get("catalog").getAsLong() == ClientQuestState.bookRevision()
            && board.get("objective").getAsString().equals(objective) ? board : null;
    }

    public static void request(String operation, ResourceLocation quest, String objective)
    {
        if (net.minecraft.client.Minecraft.getInstance().getConnection() == null)
        {
            return;
        }
        PacketDistributor.sendToServer(new StatisticRequestPayload(operation, quest, objective));
    }

    public static long sequence()
    {
        return sequence;
    }

    public static void clearBoard()
    {
        BOARDS.clear();
    }

    public static void clear()
    {
        choices = new JsonObject();
        BOARDS.clear();
        sequence = 0;
    }
}
