package cn.dawnstring.circe.quest;

import cn.dawnstring.circe.Circe;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Shared statistic sources and durable activity ledgers; owned by the world, never a static session. */
public final class QuestStatisticSavedData extends SavedData
{
    private final Map<String, Metric> metrics = new LinkedHashMap<>();
    private final Map<String, Long> activities = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Map<UUID, JsonObject> offlineStats = new HashMap<>();
    private final Map<UUID, Long> fileTimes = new HashMap<>();
    private final Set<UUID> knownPlayers = new HashSet<>();
    private final Map<String, Map<UUID, Integer>> samples = new HashMap<>();
    private long sampledTick = Long.MIN_VALUE;
    private long scannedTick = Long.MIN_VALUE;
    private long updatedTick = Long.MIN_VALUE;

    private static final class Metric
    {
        private final ResourceLocation quest;
        private final int revision;
        private final String objective;
        private final String context;
        private final StatisticContributions ledger;

        private Metric(QuestDefinition quest, QuestDefinition.Objective objective, String context)
        {
            this(quest.id(), quest.revision(), objective.id(), context, new StatisticContributions());
        }

        private Metric(ResourceLocation quest, int revision, String objective, String context, StatisticContributions ledger)
        {
            this.quest = quest;
            this.revision = revision;
            this.objective = objective;
            this.context = context;
            this.ledger = ledger;
        }
    }

    public static QuestStatisticSavedData get(MinecraftServer server)
    {
        return server.overworld().getDataStorage().computeIfAbsent(
            new Factory<>(QuestStatisticSavedData::new, QuestStatisticSavedData::load), "circe_statistics");
    }

    private static String objectiveKey(QuestDefinition quest, QuestDefinition.Objective objective)
    {
        return quest.id() + "#" + quest.revision() + "#" + objective.id();
    }

    private static String owner(ServerPlayer player, QuestDefinition quest)
    {
        var team = quest.isTeamShared() ? QuestTeamSavedData.get(player.server).team(player.getUUID()) : null;
        return team == null ? "player:" + player.getUUID() : "team:" + team.id();
    }

    private static String context(ServerPlayer player, QuestDefinition quest, QuestDefinition.Objective objective)
    {
        String scope = objective.statisticSelection().scope();
        if (scope.equals("player"))
        {
            return "player:" + player.getUUID();
        }
        if (objective.isSinceUnlock() || scope.equals("inherit"))
        {
            return owner(player, quest);
        }
        if (scope.equals("team"))
        {
            var team = QuestTeamSavedData.get(player.server).team(player.getUUID());
            return team == null ? "player:" + player.getUUID() : "team:" + team.id();
        }
        return "shared";
    }

    public StatisticContributions ledger(ServerPlayer player, QuestDefinition quest,
        QuestDefinition.Objective objective, QuestProgress progress)
    {
        if (objective.statisticSelection().sinceActivity() && !activities.containsKey(objectiveKey(quest, objective)))
        {
            return null;
        }
        refresh(player.server, false);
        String context = context(player, quest, objective);
        String key = objectiveKey(quest, objective) + "#" + context;
        Metric metric = metrics.get(key);
        if (metric == null)
        {
            // A pre-upgrade completed task has no trustworthy historical settlement snapshot.
            if (progress.isCompleted())
            {
                return null;
            }
            metric = new Metric(quest, objective, context);
            samples.clear();
            Map<UUID, Integer> values = values(player.server, quest, objective, context);
            metric.ledger.importLegacy(objective, progress.save(), values);
            metric.ledger.update(values, incremental(objective), objective.count());
            metrics.put(key, metric);
            setDirty();
        }
        return metric.ledger;
    }

    private static boolean incremental(QuestDefinition.Objective objective)
    {
        return objective.isSinceUnlock() || objective.statisticSelection().sinceActivity();
    }

    /** Called once per server sampling interval, and on both sides of membership changes. */
    public void refresh(MinecraftServer server, boolean force)
    {
        long tick = server.overworld().getGameTime();
        if (!force && updatedTick != Long.MIN_VALUE && tick - updatedTick < 10)
        {
            return;
        }
        updatedTick = tick;
        if (force || sampledTick != tick)
        {
            samples.clear();
            sampledTick = tick;
        }
        if (force)
        {
            scannedTick = Long.MIN_VALUE;
        }
        discover(server);
        ensureActivityContexts(server);
        var iterator = metrics.entrySet().iterator();
        while (iterator.hasNext())
        {
            Metric metric = iterator.next().getValue();
            QuestDefinition quest = QuestService.CATALOG.get(metric.quest);
            var objective = quest == null || quest.revision() != metric.revision ? null : quest.objectives().stream()
                .filter(candidate -> candidate.id().equals(metric.objective) && candidate.type() == ObjectiveType.STATISTIC)
                .findFirst().orElse(null);
            if (objective == null)
            {
                iterator.remove();
                setDirty();
            }
            else if (!metric.ledger.settled())
            {
                try
                {
                    if (metric.ledger.update(values(server, quest, objective, metric.context), incremental(objective), objective.count()))
                    {
                        setDirty();
                    }
                }
                catch (RuntimeException exception)
                {
                    Circe.LOGGER.error("Cannot sample shared statistic {} / {}", metric.quest, metric.objective, exception);
                }
            }
        }
        Set<String> validActivities = new HashSet<>();
        for (var quest : QuestService.CATALOG.all())
        {
            quest.objectives().stream().filter(objective -> objective.statisticSelection().sinceActivity())
                .forEach(objective -> validActivities.add(objectiveKey(quest, objective)));
        }
        if (activities.keySet().removeIf(key -> !validActivities.contains(key)))
        {
            setDirty();
        }
    }

    public boolean start(MinecraftServer server, QuestDefinition quest, QuestDefinition.Objective objective)
    {
        String key = objectiveKey(quest, objective);
        if (!objective.statisticSelection().sinceActivity() || activities.containsKey(key))
        {
            return false;
        }
        refresh(server, true);
        // Capture every existing context now; an offline owner must share the same activity start.
        Set<String> contexts = new HashSet<>();
        contexts.add("shared");
        String scope = objective.statisticSelection().scope();
        if (scope.equals("inherit") || scope.equals("player") || scope.equals("team"))
        {
            contexts.clear();
            for (UUID id : knownPlayers)
            {
                var team = (scope.equals("team") || scope.equals("inherit") && quest.isTeamShared())
                    ? QuestTeamSavedData.get(server).team(id) : null;
                contexts.add(team == null ? "player:" + id : "team:" + team.id());
            }
        }
        Map<String, Metric> pending = new HashMap<>();
        for (String context : contexts)
        {
            Metric metric = new Metric(quest, objective, context);
            metric.ledger.update(values(server, quest, objective, context), true, objective.count());
            pending.put(key + "#" + context, metric);
        }
        metrics.putAll(pending);
        activities.put(key, System.currentTimeMillis());
        setDirty();
        return true;
    }

    private void ensureActivityContexts(MinecraftServer server)
    {
        for (var quest : QuestService.CATALOG.all())
        {
            for (var objective : quest.objectives())
            {
                if (!activities.containsKey(objectiveKey(quest, objective)))
                {
                    continue;
                }
                String scope = objective.statisticSelection().scope();
                if (!scope.equals("player") && !scope.equals("team") && !scope.equals("inherit"))
                {
                    continue;
                }
                for (UUID id : knownPlayers)
                {
                    var team = (scope.equals("team") || scope.equals("inherit") && quest.isTeamShared())
                        ? QuestTeamSavedData.get(server).team(id) : null;
                    String context = team == null ? "player:" + id : "team:" + team.id();
                    String key = objectiveKey(quest, objective) + "#" + context;
                    if (!metrics.containsKey(key))
                    {
                        try
                        {
                            Metric metric = new Metric(quest, objective, context);
                            metric.ledger.update(values(server, quest, objective, context), true, objective.count());
                            metrics.put(key, metric);
                            setDirty();
                        }
                        catch (RuntimeException exception)
                        {
                            Circe.LOGGER.error("Cannot initialize statistic activity context {}", key, exception);
                        }
                    }
                }
            }
        }
    }

    public long startedAt(QuestDefinition quest, QuestDefinition.Objective objective)
    {
        return activities.getOrDefault(objectiveKey(quest, objective), 0L);
    }

    private Map<UUID, Integer> values(MinecraftServer server, QuestDefinition quest,
        QuestDefinition.Objective objective, String context)
    {
        Set<UUID> members = new HashSet<>();
        var selection = objective.statisticSelection();
        switch (selection.scope())
        {
            case "server" -> members.addAll(knownPlayers);
            case "players" -> members.addAll(selection.players());
            case "teams" -> selection.teams().forEach(id -> addTeam(server, id, members));
            case "player", "inherit", "team" ->
            {
                if (context.startsWith("team:"))
                {
                    addTeam(server, UUID.fromString(context.substring(5)), members);
                }
                else if (context.startsWith("player:"))
                {
                    UUID id = UUID.fromString(context.substring(7));
                    if ((selection.scope().equals("team") || selection.scope().equals("inherit") && quest.isTeamShared())
                        && !objective.isSinceUnlock())
                    {
                        var team = QuestTeamSavedData.get(server).team(id);
                        if (team == null)
                        {
                            members.add(id);
                        }
                    }
                    else if (selection.scope().equals("team"))
                    {
                        var team = QuestTeamSavedData.get(server).team(id);
                        members.addAll(team == null ? Set.of(id) : team.members().keySet());
                    }
                    else
                    {
                        members.add(id);
                    }
                }
            }
            default -> throw new IllegalArgumentException("circe.stat.error.scope");
        }
        String sampleKey = objective.statisticType() + "/" + objective.target();
        Map<UUID, Integer> cache = samples.computeIfAbsent(sampleKey, ignored -> new HashMap<>());
        Map<UUID, Integer> result = new HashMap<>();
        for (UUID id : members)
        {
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            if (online != null && online.isSpectator())
            {
                continue;
            }
            result.put(id, cache.computeIfAbsent(id, ignored ->
            {
                if (online != null)
                {
                    return online.getStats().getValue(QuestStatistics.resolve(objective.statisticType(), objective.target()));
                }
                readOffline(server, id);
                JsonObject stats = offlineStats.getOrDefault(id, new JsonObject());
                var category = stats.getAsJsonObject(objective.statisticType().toString());
                return category == null || !category.has(objective.target().toString()) ? 0
                    : Math.max(0, category.get(objective.target().toString()).getAsInt());
            }));
        }
        return result;
    }

    private void addTeam(MinecraftServer server, UUID id, Set<UUID> members)
    {
        var team = QuestTeamSavedData.get(server).byId(id);
        if (team != null)
        {
            members.addAll(team.members().keySet());
        }
    }

    private void discover(MinecraftServer server)
    {
        long tick = server.overworld().getGameTime();
        if (scannedTick == Long.MIN_VALUE || tick - scannedTick >= 20)
        {
            scannedTick = tick;
            Path directory = server.getWorldPath(LevelResource.PLAYER_STATS_DIR);
            if (Files.isDirectory(directory))
            {
                try (var files = Files.list(directory))
                {
                    files.filter(path -> path.getFileName().toString().endsWith(".json")).forEach(path ->
                    {
                        String filename = path.getFileName().toString();
                        try
                        {
                            knownPlayers.add(UUID.fromString(filename.substring(0, filename.length() - 5)));
                        }
                        catch (IllegalArgumentException ignored)
                        {
                            // Other files in the stats directory are not player statistics.
                        }
                    });
                }
                catch (IOException exception)
                {
                    Circe.LOGGER.warn("Cannot discover offline statistic files", exception);
                }
            }
        }
        for (var team : QuestTeamSavedData.get(server).all())
        {
            knownPlayers.addAll(team.members().keySet());
            team.members().forEach(this::rememberName);
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers())
        {
            knownPlayers.add(player.getUUID());
            rememberName(player.getUUID(), player.getGameProfile().getName());
        }
    }

    private void rememberName(UUID id, String name)
    {
        if (!name.equals(names.put(id, name)))
        {
            setDirty();
        }
    }

    private void readOffline(MinecraftServer server, UUID id)
    {
        Path file = server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(id + ".json");
        if (!Files.isRegularFile(file))
        {
            return;
        }
        try
        {
            long modified = Files.getLastModifiedTime(file).toMillis();
            if (fileTimes.getOrDefault(id, Long.MIN_VALUE) == modified)
            {
                return;
            }
            try (var reader = Files.newBufferedReader(file))
            {
                JsonObject document = JsonParser.parseReader(reader).getAsJsonObject();
                offlineStats.put(id, document.has("stats") ? document.getAsJsonObject("stats") : new JsonObject());
                fileTimes.put(id, modified);
            }
        }
        catch (IOException | RuntimeException exception)
        {
            throw new IllegalStateException("Cannot read player statistics: " + id, exception);
        }
    }

    public Map<UUID, String> playerChoices(MinecraftServer server)
    {
        discover(server);
        Map<UUID, String> result = new HashMap<>();
        knownPlayers.forEach(id -> result.put(id, playerName(server, id)));
        return result;
    }

    public String playerName(MinecraftServer server, UUID id)
    {
        String name = names.get(id);
        if (name == null && server.getProfileCache() != null)
        {
            name = server.getProfileCache().get(id).map(com.mojang.authlib.GameProfile::getName).orElse(id.toString());
            rememberName(id, name);
        }
        return name == null ? id.toString() : name;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries)
    {
        tag.putInt("format", 1);
        CompoundTag entries = new CompoundTag();
        metrics.forEach((key, metric) ->
        {
            CompoundTag entry = new CompoundTag();
            entry.putString("quest", metric.quest.toString());
            entry.putInt("revision", metric.revision);
            entry.putString("objective", metric.objective);
            entry.putString("context", metric.context);
            entry.put("ledger", metric.ledger.save());
            entries.put(key, entry);
        });
        tag.put("metrics", entries);
        CompoundTag starts = new CompoundTag();
        activities.forEach(starts::putLong);
        tag.put("activities", starts);
        CompoundTag playerNames = new CompoundTag();
        names.forEach((id, name) -> playerNames.putString(id.toString(), name));
        tag.put("names", playerNames);
        return tag;
    }

    public static QuestStatisticSavedData load(CompoundTag tag, HolderLookup.Provider registries)
    {
        if (tag.getInt("format") != 1)
        {
            throw new IllegalArgumentException("Unsupported Circe statistics save format");
        }
        QuestStatisticSavedData saved = new QuestStatisticSavedData();
        CompoundTag entries = tag.getCompound("metrics");
        entries.getAllKeys().forEach(key ->
        {
            CompoundTag entry = entries.getCompound(key);
            saved.metrics.put(key, new Metric(ResourceLocation.parse(entry.getString("quest")), entry.getInt("revision"),
                entry.getString("objective"), entry.getString("context"), StatisticContributions.load(entry.getCompound("ledger"))));
        });
        CompoundTag starts = tag.getCompound("activities");
        starts.getAllKeys().forEach(key -> saved.activities.put(key, starts.getLong(key)));
        CompoundTag names = tag.getCompound("names");
        names.getAllKeys().forEach(key -> saved.names.put(UUID.fromString(key), names.getString(key)));
        return saved;
    }
}
