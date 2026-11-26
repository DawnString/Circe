package cn.dawnstring.circe.quest;

import cn.dawnstring.circe.Circe;
import cn.dawnstring.circe.network.EditPayload;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;

import java.io.Reader;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class QuestCatalog extends SimpleJsonResourceReloadListener
{
    public static final int MAX_CATALOG_CHARACTERS = 262_144;
    private Map<ResourceLocation, QuestDefinition> definitions = Map.of();
    private List<QuestDefinition> sortedDefinitions = List.of();
    private String serialized = "{}";
    private Map<ResourceLocation, QuestDefinition> baseDefinitions = Map.of();
    private JsonObject book;
    private String observedFileFingerprint = "";
    private net.minecraft.core.HolderLookup.Provider lookup;

    public void setLookup(net.minecraft.core.HolderLookup.Provider lookup)
    {
        this.lookup = lookup;
    }

    public QuestCatalog()
    {
        super(new Gson(), "circe/quests");
    }

    @Override
    protected Map<ResourceLocation, JsonElement> prepare(ResourceManager resourceManager, ProfilerFiller profiler)
    {
        Map<ResourceLocation, JsonElement> entries = new LinkedHashMap<>();
        FileToIdConverter converter = FileToIdConverter.json("circe/quests");
        for (var entry : converter.listMatchingResources(resourceManager).entrySet())
        {
            ResourceLocation id = converter.fileToId(entry.getKey());
            try (Reader reader = entry.getValue().openAsReader())
            {
                entries.put(id, JsonParser.parseReader(reader));
            }
            catch (Exception exception)
            {
                throw new IllegalArgumentException("Cannot read Circe quest " + id, exception);
            }
        }
        return entries;
    }

    @Override
    protected void apply(
        Map<ResourceLocation, JsonElement> entries,
        ResourceManager resourceManager,
        ProfilerFiller profiler)
    {
        Map<ResourceLocation, QuestDefinition> candidate = new LinkedHashMap<>();
        try
        {
            if (entries.size() > 128)
            {
                throw new IllegalArgumentException("At most 128 quests are supported in this version");
            }
            for (var entry : entries.entrySet())
            {
                try
                {
                    QuestDefinition definition = QuestDefinition.parse(entry.getKey(), entry.getValue().getAsJsonObject());
                    validateResources(definition);
                    candidate.put(entry.getKey(), definition);
                }
                catch (RuntimeException exception)
                {
                    throw new IllegalArgumentException("Invalid quest " + entry.getKey(), exception);
                }
            }
            JsonObject loadedBook = QuestBookStore.read();
            if (loadedBook == null)
            {
                loadedBook = new JsonObject();
                loadedBook.addProperty("title", "circe.screen.title");
                loadedBook.addProperty("revision", 1L);
                JsonObject overrides = new JsonObject();
                candidate.forEach((id, definition) -> overrides.add(id.toString(), definition.toJson()));
                loadedBook.add("quests", overrides);
                loadedBook.add("deleted", new JsonArray());
            }
            boolean hasMigration = migrateChapters(loadedBook, candidate);
            Map<ResourceLocation, QuestDefinition> merged = validateBook(loadedBook, candidate);
            if (hasMigration || !java.nio.file.Files.exists(QuestBookStore.path()))
            {
                QuestBookStore.write(loadedBook);
            }
            baseDefinitions = Map.copyOf(candidate);
            publish(loadedBook, merged, cn.dawnstring.circe.api.event.QuestLifecycleEvent.CatalogReloaded.Reason.DATA_RELOAD);
            observedFileFingerprint = fileFingerprint();
            Circe.LOGGER.info("Loaded {} Circe quests", definitions.size());
        }
        catch (Exception exception)
        {
            throw new IllegalArgumentException("Circe quest reload rejected; previous catalog retained", exception);
        }
    }

    public QuestDefinition get(ResourceLocation id)
    {
        return definitions.get(id);
    }

    public List<QuestDefinition> all()
    {
        return sortedDefinitions;
    }

    public String serialized()
    {
        return serialized;
    }

    public long revision()
    {
        return book == null ? 0 : GsonHelper.getAsLong(book, "revision", 1);
    }

    public String title()
    {
        return book == null ? "circe.screen.title" : GsonHelper.getAsString(book, "title");
    }

    public JsonObject chaptersJson()
    {
        return book == null ? new JsonObject() : book.getAsJsonObject("chapters").deepCopy();
    }

    public JsonObject itemUnlocksJson()
    {
        return book == null ? new JsonObject() : book.getAsJsonObject("item_unlocks").deepCopy();
    }

    private List<ItemUnlockRule> itemUnlocks = List.of();

    public List<ItemUnlockRule> itemUnlocks()
    {
        return itemUnlocks;
    }

    private static boolean migrateChapters(JsonObject book, Map<ResourceLocation, QuestDefinition> defaults)
    {
        boolean hasChanges = !book.has("chapters");
        if (hasChanges)
        {
            book.add("chapters", new JsonObject());
        }
        if (!book.has("item_unlocks"))
        {
            book.add("item_unlocks", new JsonObject());
            hasChanges = true;
        }
        JsonObject chapters = book.getAsJsonObject("chapters");
        Map<ResourceLocation, QuestDefinition> merged = new LinkedHashMap<>(defaults);
        book.getAsJsonObject("quests").entrySet().forEach(entry ->
            merged.put(ResourceLocation.parse(entry.getKey()), QuestDefinition.parse(ResourceLocation.parse(entry.getKey()), entry.getValue().getAsJsonObject())));
        for (var entry : book.getAsJsonArray("deleted"))
        {
            merged.remove(ResourceLocation.parse(entry.getAsString()));
        }
        for (var definition : merged.values())
        {
            if (!chapters.has(definition.chapter()))
            {
                chapters.add(definition.chapter(), new ChapterDefinition(definition.chapter(), definition.chapter(),
                    chapters.size(), ResourceLocation.parse("minecraft:book")).toJson());
                hasChanges = true;
            }
        }
        if (hasChanges)
        {
            book.addProperty("revision", GsonHelper.getAsLong(book, "revision", 1) + 1);
        }
        return hasChanges;
    }

    public void edit(EditPayload payload) throws java.io.IOException
    {
        if (payload.revision() != revision())
        {
            throw new IllegalArgumentException("circe.validation.book_changed");
        }
        if (!book.equals(QuestBookStore.read()))
        {
            throw new IllegalArgumentException("circe.validation.file_changed");
        }
        JsonObject candidateBook = book.deepCopy();
        JsonObject quests = candidateBook.getAsJsonObject("quests");
        JsonArray deleted = candidateBook.getAsJsonArray("deleted");
        switch (payload.operation())
        {
            case "unlock_save" -> candidateBook.getAsJsonObject("item_unlocks").add(payload.questId(),
                JsonParser.parseString(payload.json()).getAsJsonObject());
            case "unlock_delete" -> candidateBook.getAsJsonObject("item_unlocks").remove(payload.questId());
            case "chapter_save" ->
            {
                if (!candidateBook.getAsJsonObject("chapters").has(payload.questId()))
                {
                    ResourceLocation.parse(payload.questId());
                }
                candidateBook.getAsJsonObject("chapters").add(payload.questId(), JsonParser.parseString(payload.json()).getAsJsonObject());
            }
            case "chapter_delete" -> candidateBook.getAsJsonObject("chapters").remove(payload.questId());
            case "title" -> candidateBook.addProperty("title", payload.json());
            case "move" ->
            {
                ResourceLocation id = ResourceLocation.parse(payload.questId());
                QuestDefinition definition = definitions.get(id);
                if (definition == null)
                {
                    throw new IllegalArgumentException("circe.validation.quest_missing");
                }
                var position = QuestDefinition.GraphPosition.parse(JsonParser.parseString(payload.json()).getAsJsonObject());
                JsonObject edited = definition.toJson();
                edited.add("position", position.toJson());
                quests.add(id.toString(), edited);
            }
            case "auto_layout" ->
            {
                if (!candidateBook.getAsJsonObject("chapters").has(payload.questId()))
                {
                    throw new IllegalArgumentException("circe.validation.chapter_missing");
                }
                for (QuestDefinition definition : all())
                {
                    if (definition.chapter().equals(payload.questId()))
                    {
                        JsonObject edited = definition.toJson();
                        edited.remove("position");
                        quests.add(definition.id().toString(), edited);
                    }
                }
            }
            case "save" ->
            {
                ResourceLocation id = ResourceLocation.parse(payload.questId());
                JsonObject edited = JsonParser.parseString(payload.json()).getAsJsonObject();
                QuestDefinition definition = QuestDefinition.parse(id, edited);
                QuestDefinition existing = definitions.get(id);
                if (existing != null && (definition.revision() < existing.revision()
                    || (definition.revision() == existing.revision()
                    && (!sameObjectives(definition.objectives(), existing.objectives())
                    || !definition.prerequisites().equals(existing.prerequisites())
                    || definition.isTeamShared() != existing.isTeamShared()
                    || definition.isTeamReward() != existing.isTeamReward()
                    || definition.isCommissionTemplate() != existing.isCommissionTemplate()))))
                {
                    throw new IllegalArgumentException("circe.validation.revision");
                }
                quests.add(id.toString(), edited);
                deleted.remove(new com.google.gson.JsonPrimitive(id.toString()));
            }
            case "delete" ->
            {
                ResourceLocation id = ResourceLocation.parse(payload.questId());
                if (!definitions.containsKey(id))
                {
                    throw new IllegalArgumentException("circe.validation.quest_missing");
                }
                quests.remove(id.toString());
                if (!deleted.contains(new com.google.gson.JsonPrimitive(id.toString())))
                {
                    deleted.add(id.toString());
                }
            }
            default -> throw new IllegalArgumentException("circe.validation.edit_action");
        }
        candidateBook.addProperty("revision", revision() + 1);
        Map<ResourceLocation, QuestDefinition> candidate = validateBook(candidateBook, baseDefinitions);
        QuestBookStore.write(candidateBook);
        publish(candidateBook, candidate, cn.dawnstring.circe.api.event.QuestLifecycleEvent.CatalogReloaded.Reason.EDIT);
        observedFileFingerprint = fileFingerprint();
    }

    public boolean reloadExternalChanges()
    {
        if (book == null)
        {
            return false;
        }
        try
        {
            String fingerprint = fileFingerprint();
            if (fingerprint.equals(observedFileFingerprint))
            {
                return false;
            }
            observedFileFingerprint = fingerprint;
            JsonObject loaded = QuestBookStore.read();
            if (loaded == null || loaded.equals(book))
            {
                return false;
            }
            migrateChapters(loaded, baseDefinitions);
            loaded.addProperty("revision", Math.max(revision() + 1, GsonHelper.getAsLong(loaded, "revision", 1)));
            Map<ResourceLocation, QuestDefinition> candidate = validateBook(loaded, baseDefinitions);
            QuestBookStore.write(loaded);
            publish(loaded, candidate, cn.dawnstring.circe.api.event.QuestLifecycleEvent.CatalogReloaded.Reason.EXTERNAL_RELOAD);
            observedFileFingerprint = fileFingerprint();
            Circe.LOGGER.info("Reloaded external Circe quest book revision {}", revision());
            return true;
        }
        catch (Exception exception)
        {
            Circe.LOGGER.warn("External Circe quest book rejected; active catalog retained", exception);
            return false;
        }
    }

    private static String fileFingerprint() throws java.io.IOException
    {
        var path = QuestBookStore.path();
        if (!java.nio.file.Files.exists(path))
        {
            return "missing";
        }
        return java.nio.file.Files.getLastModifiedTime(path) + ":" + java.nio.file.Files.size(path);
    }

    private Map<ResourceLocation, QuestDefinition> validateBook(
        JsonObject book, Map<ResourceLocation, QuestDefinition> defaults)
    {
        String title = GsonHelper.getAsString(book, "title");
        if (title.isBlank() || title.length() > 128 || GsonHelper.getAsLong(book, "revision", 1) < 1)
        {
            throw new IllegalArgumentException("circe.validation.book_header");
        }
        Map<ResourceLocation, QuestDefinition> candidate = new LinkedHashMap<>(defaults);
        JsonObject quests = GsonHelper.getAsJsonObject(book, "quests");
        if (quests.size() > 128)
        {
            throw new IllegalArgumentException("circe.validation.quest_limit");
        }
        for (var entry : quests.entrySet())
        {
            ResourceLocation id = ResourceLocation.parse(entry.getKey());
            candidate.put(id, QuestDefinition.parse(id, entry.getValue().getAsJsonObject()));
        }
        JsonArray deleted = GsonHelper.getAsJsonArray(book, "deleted");
        if (deleted.size() > 256)
        {
            throw new IllegalArgumentException("circe.validation.deletion_limit");
        }
        for (var entry : deleted)
        {
            candidate.remove(ResourceLocation.parse(entry.getAsString()));
        }
        if (candidate.size() > 128)
        {
            throw new IllegalArgumentException("circe.validation.quest_limit");
        }
        candidate.values().forEach(this::validateResources);
        JsonObject chapters = GsonHelper.getAsJsonObject(book, "chapters");
        if (chapters.size() > 64)
        {
            throw new IllegalArgumentException("circe.validation.chapter_limit");
        }
        for (var entry : chapters.entrySet())
        {
            if (entry.getKey().equals(PersonalQuestSavedData.CHAPTER))
            {
                throw new IllegalArgumentException("circe.personal.error.reserved");
            }
            ChapterDefinition chapter = ChapterDefinition.parse(entry.getKey(), entry.getValue().getAsJsonObject());
            if (!BuiltInRegistries.ITEM.containsKey(chapter.icon()))
            {
                throw new IllegalArgumentException("circe.validation.chapter_icon");
            }
        }
        for (var definition : candidate.values())
        {
            if (!definition.isCommissionTemplate() && definition.prerequisites().stream().anyMatch(id ->
                candidate.containsKey(id) && candidate.get(id).isCommissionTemplate()))
            {
                throw new IllegalArgumentException("circe.personal.error.template_dependency");
            }
            if (!chapters.has(definition.chapter()))
            {
                throw new IllegalArgumentException("circe.validation.chapter_required");
            }
            if (!definition.image().isEmpty())
            {
                ResourceLocation.parse(definition.image());
            }
            definition.rewards().forEach(reward -> reward.type().handler().validate(reward, lookup));
        }
        validateGraph(candidate);
        validateItemUnlocks(book, candidate);
        if (serialize(candidate).length() + chapters.toString().length() + book.getAsJsonObject("item_unlocks").toString().length()
            > MAX_CATALOG_CHARACTERS - 2048)
        {
            throw new IllegalArgumentException("circe.validation.book_size");
        }
        return candidate;
    }

    private static void validateItemUnlocks(JsonObject book, Map<ResourceLocation, QuestDefinition> definitions)
    {
        JsonObject entries = GsonHelper.getAsJsonObject(book, "item_unlocks");
        if (entries.size() > 128)
        {
            throw new IllegalArgumentException("circe.validation.unlock_limit");
        }
        Map<ResourceLocation, QuestDefinition> dependencies = new LinkedHashMap<>(definitions);
        for (var entry : entries.entrySet())
        {
            ItemUnlockRule rule = ItemUnlockRule.parse(entry.getKey(), entry.getValue().getAsJsonObject());
            Set<ResourceLocation> required = new HashSet<>(rule.tasks());
            if (required.stream().anyMatch(id -> definitions.containsKey(id) && definitions.get(id).isCommissionTemplate())
                || !definitions.keySet().containsAll(required)
                || rule.chapters().stream().anyMatch(chapter -> !book.getAsJsonObject("chapters").has(chapter)))
            {
                throw new IllegalArgumentException("circe.validation.unlock_reference");
            }
            for (String chapter : rule.chapters())
            {
                var chapterTasks = definitions.values().stream().filter(task -> !task.isCommissionTemplate() && task.chapter().equals(chapter)).toList();
                if (chapterTasks.isEmpty())
                {
                    throw new IllegalArgumentException("circe.validation.unlock_empty_chapter");
                }
                chapterTasks.forEach(task -> required.add(task.id()));
            }
            for (String item : rule.items())
            {
                if (!item.startsWith("#") && (!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(item))
                    || item.equals("minecraft:air")))
                {
                    throw new IllegalArgumentException("circe.validation.unlock_item");
                }
            }
            for (QuestDefinition task : definitions.values())
            {
                boolean needsLockedItem = task.objectives().stream().anyMatch(objective ->
                    (objective.type().targetKind() == ObjectiveType.TargetKind.ITEM
                        || objective.type() == ObjectiveType.STATISTIC && Set.of("minecraft:picked_up", "minecraft:crafted",
                            "minecraft:used", "minecraft:dropped", "minecraft:broken").contains(objective.statisticType().toString()))
                        && rule.matches(new net.minecraft.world.item.ItemStack(BuiltInRegistries.ITEM.get(objective.target()))));
                if (needsLockedItem)
                {
                    QuestDefinition previous = dependencies.get(task.id());
                    Set<ResourceLocation> prerequisites = new HashSet<>(previous.prerequisites());
                    prerequisites.addAll(required);
                    // 此图只用于检测，不改变任务定义，也不受任务编辑器的前置数量限制。
                    dependencies.put(task.id(), new QuestDefinition(previous.id(), previous.revision(), previous.chapter(),
                        previous.order(), previous.title(), previous.description(), previous.image(), List.copyOf(prerequisites),
                        previous.objectives(), previous.rewards()));
                }
            }
        }
        try
        {
            validateGraph(dependencies);
        }
        catch (IllegalArgumentException exception)
        {
            throw new IllegalArgumentException("circe.validation.unlock_cycle", exception);
        }
    }

    private static boolean sameObjectives(List<QuestDefinition.Objective> first, List<QuestDefinition.Objective> second)
    {
        if (first.size() != second.size())
        {
            return false;
        }
        for (var objective : first)
        {
            boolean hasMatch = second.stream().anyMatch(previous -> previous.id().equals(objective.id())
                && previous.type() == objective.type() && previous.target().equals(objective.target())
                && previous.count() == objective.count()
                && previous.configuration().equals(objective.configuration())
                && (objective.type() != ObjectiveType.STATISTIC
                    || previous.statisticType().equals(objective.statisticType())
                        && previous.isSinceUnlock() == objective.isSinceUnlock()
                        && previous.statisticSelection().equals(objective.statisticSelection())));
            if (!hasMatch)
            {
                return false;
            }
        }
        return true;
    }

    private void publish(JsonObject book, Map<ResourceLocation, QuestDefinition> candidate,
        cn.dawnstring.circe.api.event.QuestLifecycleEvent.CatalogReloaded.Reason reason)
    {
        List<QuestDefinition> previous = all();
        this.book = book;
        itemUnlocks = book.getAsJsonObject("item_unlocks").entrySet().stream()
            .map(entry -> ItemUnlockRule.parse(entry.getKey(), entry.getValue().getAsJsonObject())).toList();
        definitions = Map.copyOf(candidate);
        sortedDefinitions = sorted(candidate);
        serialized = serialize(candidate);
        cn.dawnstring.circe.api.event.QuestLifecycleEvent.publish(
            new cn.dawnstring.circe.api.event.QuestLifecycleEvent.CatalogReloaded(previous, all(), revision(), reason));
    }

    private static String serialize(Map<ResourceLocation, QuestDefinition> definitions)
    {
        JsonObject json = new JsonObject();
        sorted(definitions).forEach(definition -> json.add(definition.id().toString(), definition.toJson()));
        return json.toString();
    }

    public static void validateGraph(Map<ResourceLocation, QuestDefinition> definitions)
    {
        Set<ResourceLocation> visited = new HashSet<>();
        Set<ResourceLocation> visiting = new HashSet<>();
        for (ResourceLocation id : definitions.keySet())
        {
            visit(id, definitions, visiting, visited);
        }
    }

    private static void visit(
        ResourceLocation id,
        Map<ResourceLocation, QuestDefinition> definitions,
        Set<ResourceLocation> visiting,
        Set<ResourceLocation> visited)
    {
        if (visited.contains(id))
        {
            return;
        }
        QuestDefinition definition = definitions.get(id);
        if (definition == null)
        {
            throw new IllegalArgumentException("Missing prerequisite " + id);
        }
        if (!visiting.add(id))
        {
            throw new IllegalArgumentException("Dependency cycle at " + id);
        }
        for (ResourceLocation prerequisite : definition.prerequisites())
        {
            visit(prerequisite, definitions, visiting, visited);
        }
        visiting.remove(id);
        visited.add(id);
    }

    private static List<QuestDefinition> sorted(Map<ResourceLocation, QuestDefinition> definitions)
    {
        return definitions.values().stream()
            .sorted(Comparator.comparing(QuestDefinition::chapter)
                .thenComparingInt(QuestDefinition::order)
                .thenComparing(definition -> definition.id().toString()))
            .toList();
    }

    private void validateResources(QuestDefinition definition)
    {
        if (PersonalQuestSavedData.isPersonal(definition.id()) || definition.chapter().equals(PersonalQuestSavedData.CHAPTER))
        {
            throw new IllegalArgumentException("circe.personal.error.reserved");
        }
        for (var objective : definition.objectives())
        {
            objective.type().validate(objective);
            boolean isValid = switch (objective.type().targetKind())
            {
                case ITEM -> BuiltInRegistries.ITEM.containsKey(objective.target())
                    && !objective.target().equals(ResourceLocation.withDefaultNamespace("air"));
                case ENTITY -> BuiltInRegistries.ENTITY_TYPE.containsKey(objective.target());
                case EVENT -> true;
                case STRUCTURE -> lookup != null && lookup.lookupOrThrow(net.minecraft.core.registries.Registries.STRUCTURE)
                    .get(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.STRUCTURE, objective.target())).isPresent();
                case STATISTIC -> QuestStatistics.resolve(objective.statisticType(), objective.target()) != null;
            };
            if (!isValid)
            {
                if (objective.type().targetKind() == ObjectiveType.TargetKind.STRUCTURE)
                {
                    throw new QuestValidationException("circe.validation.structure_target", objective.target().toString());
                }
                throw new IllegalArgumentException("Unknown objective target " + objective.target());
            }
        }
        for (var reward : definition.rewards())
        {
            if (reward.type().hasItem() && (!BuiltInRegistries.ITEM.containsKey(reward.item())
                || reward.item().equals(ResourceLocation.withDefaultNamespace("air"))))
            {
                throw new IllegalArgumentException("Unknown reward item " + reward.item());
            }
        }
    }
}
