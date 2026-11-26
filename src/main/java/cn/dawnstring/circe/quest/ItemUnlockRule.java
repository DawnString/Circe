package cn.dawnstring.circe.quest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** 任务书中的物品规则；客户端与服务端共用匹配及条件语义。 */
public record ItemUnlockRule(String id, String title, List<String> items,
    List<ResourceLocation> tasks, List<String> chapters, String nameMode, String iconMode,
    boolean showRequirements, String viewerMode)
{
    public ItemUnlockRule
    {
        ResourceLocation.parse(id);
        items = List.copyOf(items);
        tasks = List.copyOf(tasks);
        chapters = List.copyOf(chapters);
        if (id.length() > 256 || title.isBlank() || title.length() > 128 || items.isEmpty() || items.size() > 128
            || tasks.size() > 128 || chapters.size() > 64 || tasks.isEmpty() && chapters.isEmpty()
            || !List.of("original", "unknown", "obfuscated").contains(nameMode)
            || !List.of("original", "lock", "question").contains(iconMode)
            || !List.of("hide", "locked").contains(viewerMode))
        {
            throw new IllegalArgumentException("circe.validation.unlock_rule");
        }
        for (String selector : items)
        {
            if (selector.length() > 257)
            {
                throw new IllegalArgumentException("circe.validation.unlock_rule");
            }
            ResourceLocation.parse(selector.startsWith("#") ? selector.substring(1) : selector);
        }
    }

    public boolean matches(ItemStack stack)
    {
        if (stack.isEmpty())
        {
            return false;
        }
        return items.stream().anyMatch(selector -> selector.startsWith("#")
            ? stack.is(TagKey.create(Registries.ITEM, ResourceLocation.parse(selector.substring(1))))
            : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(selector));
    }

    public boolean isUnlocked(Predicate<ResourceLocation> taskCompleted, Predicate<String> chapterCompleted)
    {
        return tasks.stream().allMatch(taskCompleted) && chapters.stream().allMatch(chapterCompleted);
    }

    public static ItemUnlockRule parse(String id, JsonObject json)
    {
        return new ItemUnlockRule(id, GsonHelper.getAsString(json, "title"), strings(json, "items"),
            strings(json, "tasks").stream().map(ResourceLocation::parse).toList(), strings(json, "chapters"),
            GsonHelper.getAsString(json, "name", "obfuscated"), GsonHelper.getAsString(json, "icon", "original"),
            GsonHelper.getAsBoolean(json, "show_requirements", true), GsonHelper.getAsString(json, "viewer", "locked"));
    }

    private static List<String> strings(JsonObject json, String key)
    {
        List<String> values = new ArrayList<>();
        for (var value : GsonHelper.getAsJsonArray(json, key, new JsonArray()))
        {
            values.add(value.getAsString());
        }
        return values.stream().distinct().toList();
    }

    public JsonObject toJson()
    {
        JsonObject json = new JsonObject();
        json.addProperty("title", title);
        JsonArray selectors = new JsonArray();
        items.forEach(selectors::add);
        json.add("items", selectors);
        JsonArray taskEntries = new JsonArray();
        tasks.forEach(task -> taskEntries.add(task.toString()));
        json.add("tasks", taskEntries);
        JsonArray chapterEntries = new JsonArray();
        chapters.forEach(chapterEntries::add);
        json.add("chapters", chapterEntries);
        json.addProperty("name", nameMode);
        json.addProperty("icon", iconMode);
        json.addProperty("show_requirements", showRequirements);
        json.addProperty("viewer", viewerMode);
        return json;
    }
}
