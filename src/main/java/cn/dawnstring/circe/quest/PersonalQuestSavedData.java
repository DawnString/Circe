package cn.dawnstring.circe.quest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Private definition snapshots. Progress and claims use these IDs in the player ledger. */
public final class PersonalQuestSavedData extends SavedData
{
    public static final String CHAPTER = "circe:personal_commissions";
    public static final String NAMESPACE = "circe_personal";
    private final Map<UUID, Map<ResourceLocation, QuestDefinition>> assignments = new HashMap<>();
    private final Map<UUID, Set<ResourceLocation>> retiredClaims = new HashMap<>();

    public static PersonalQuestSavedData get(MinecraftServer server)
    {
        return server.overworld().getDataStorage().computeIfAbsent(
            new Factory<>(PersonalQuestSavedData::new, PersonalQuestSavedData::load), "circe_personal_quests");
    }

    public static boolean isPersonal(ResourceLocation id)
    {
        return id.getNamespace().equals(NAMESPACE);
    }

    public static ResourceLocation personalId(ResourceLocation source)
    {
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, source.getNamespace() + "/" + source.getPath());
    }

    public List<QuestDefinition> definitions(UUID player)
    {
        return List.copyOf(assignments.getOrDefault(player, Map.of()).values());
    }

    public QuestDefinition definition(UUID player, ResourceLocation id)
    {
        return assignments.getOrDefault(player, Map.of()).get(id);
    }

    public boolean wasClaimed(UUID player, ResourceLocation id)
    {
        return retiredClaims.getOrDefault(player, Set.of()).contains(id);
    }

    public boolean accept(ServerPlayer player, QuestDefinition source)
    {
        ResourceLocation id = personalId(source.id());
        if (definition(player.getUUID(), id) != null || wasClaimed(player.getUUID(), id))
        {
            return false;
        }
        var existing = assignments.computeIfAbsent(player.getUUID(), ignored -> new LinkedHashMap<>());
        JsonObject snapshot = source.toJson();
        snapshot.addProperty("chapter", CHAPTER);
        snapshot.addProperty("usage", "public");
        snapshot.addProperty("progress_scope", "player");
        snapshot.addProperty("reward_scope", "player");
        snapshot.add("prerequisites", new JsonArray());
        snapshot.remove("position");
        for (var entry : snapshot.getAsJsonArray("objectives"))
        {
            JsonObject objective = entry.getAsJsonObject();
            if (ObjectiveType.parse(objective.get("type").getAsString()) == ObjectiveType.STATISTIC)
            {
                objective.addProperty("statistic_scope", "player");
                objective.add("statistic_players", new JsonArray());
                objective.add("statistic_teams", new JsonArray());
                if (objective.get("statistic_mode").getAsString().equals("since_activity"))
                {
                    objective.addProperty("statistic_mode", "since_unlock");
                }
            }
        }
        if (existing.size() >= 32 || snapshot.toString().length()
            + existing.values().stream().mapToInt(quest -> quest.toJson().toString().length()).sum() > 100_000)
        {
            throw new QuestValidationException("circe.personal.error.limit");
        }
        existing.put(id, QuestDefinition.parse(id, snapshot));
        setDirty();
        return true;
    }

    public boolean remove(ServerPlayer player, ResourceLocation id)
    {
        QuestDefinition definition = definition(player.getUUID(), id);
        if (definition == null)
        {
            return false;
        }
        QuestSavedData progress = QuestSavedData.get(player.server);
        if (progress.isClaimed(player, definition))
        {
            retiredClaims.computeIfAbsent(player.getUUID(), ignored -> new HashSet<>()).add(id);
        }
        assignments.get(player.getUUID()).remove(id);
        progress.removePersonal(player.getUUID(), id);
        setDirty();
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries)
    {
        tag.putInt("format", 1);
        CompoundTag entries = new CompoundTag();
        assignments.forEach((player, quests) ->
        {
            CompoundTag definitions = new CompoundTag();
            quests.forEach((id, quest) -> definitions.put(id.toString(), com.mojang.serialization.JsonOps.INSTANCE.convertTo(
                net.minecraft.nbt.NbtOps.INSTANCE, quest.toJson())));
            entries.put(player.toString(), definitions);
        });
        tag.put("assignments", entries);
        CompoundTag retired = new CompoundTag();
        retiredClaims.forEach((player, ids) ->
        {
            CompoundTag claims = new CompoundTag();
            ids.forEach(id -> claims.putBoolean(id.toString(), true));
            retired.put(player.toString(), claims);
        });
        tag.put("retiredClaims", retired);
        return tag;
    }

    public static PersonalQuestSavedData load(CompoundTag tag, HolderLookup.Provider registries)
    {
        if (tag.getInt("format") != 1)
        {
            throw new IllegalArgumentException("Unsupported Circe personal quest save format");
        }
        PersonalQuestSavedData saved = new PersonalQuestSavedData();
        CompoundTag entries = tag.getCompound("assignments");
        for (String player : entries.getAllKeys())
        {
            Map<ResourceLocation, QuestDefinition> quests = new LinkedHashMap<>();
            CompoundTag definitions = entries.getCompound(player);
            for (String key : definitions.getAllKeys())
            {
                ResourceLocation id = ResourceLocation.parse(key);
                quests.put(id, QuestDefinition.parse(id, net.minecraft.nbt.NbtOps.INSTANCE.convertTo(
                    com.mojang.serialization.JsonOps.INSTANCE, definitions.getCompound(key)).getAsJsonObject()));
            }
            saved.assignments.put(UUID.fromString(player), quests);
        }
        CompoundTag retired = tag.getCompound("retiredClaims");
        for (String player : retired.getAllKeys())
        {
            Set<ResourceLocation> ids = new HashSet<>();
            retired.getCompound(player).getAllKeys().forEach(key -> ids.add(ResourceLocation.parse(key)));
            saved.retiredClaims.put(UUID.fromString(player), ids);
        }
        return saved;
    }
}
