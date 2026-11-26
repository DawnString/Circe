package cn.dawnstring.circe.quest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.util.GsonHelper;

import java.util.List;
import java.util.UUID;

/** The contributors to an objective are independent of its progress and reward owners. */
public record StatisticSelection(String scope, List<UUID> players, List<UUID> teams, boolean sinceActivity)
{
    public static final List<String> SCOPES = List.of("inherit", "player", "team", "server", "players", "teams");
    public static final StatisticSelection DEFAULT = new StatisticSelection("inherit", List.of(), List.of(), false);

    public StatisticSelection
    {
        if (!SCOPES.contains(scope))
        {
            throw new IllegalArgumentException("circe.stat.error.scope");
        }
        players = players.stream().distinct().sorted().toList();
        teams = teams.stream().distinct().sorted().toList();
        if (players.size() > 64 || teams.size() > 64
            || scope.equals("players") && players.isEmpty() || scope.equals("teams") && teams.isEmpty())
        {
            throw new IllegalArgumentException("circe.stat.error.selection");
        }
    }

    public static StatisticSelection parse(JsonObject json)
    {
        return new StatisticSelection(GsonHelper.getAsString(json, "statistic_scope", "inherit"),
            ids(json, "statistic_players"), ids(json, "statistic_teams"),
            GsonHelper.getAsString(json, "statistic_mode", "total").equals("since_activity"));
    }

    private static List<UUID> ids(JsonObject json, String key)
    {
        if (!json.has(key))
        {
            return List.of();
        }
        JsonArray entries = json.getAsJsonArray(key);
        if (entries.size() > 64)
        {
            throw new IllegalArgumentException("circe.stat.error.selection");
        }
        return java.util.stream.StreamSupport.stream(entries.spliterator(), false)
            .map(entry -> UUID.fromString(entry.getAsString())).toList();
    }

    public void write(JsonObject json)
    {
        json.addProperty("statistic_scope", scope);
        JsonArray playerIds = new JsonArray();
        players.forEach(id -> playerIds.add(id.toString()));
        json.add("statistic_players", playerIds);
        JsonArray teamIds = new JsonArray();
        teams.forEach(id -> teamIds.add(id.toString()));
        json.add("statistic_teams", teamIds);
    }
}
