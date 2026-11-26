package cn.dawnstring.circe.client;

import cn.dawnstring.circe.network.EditPayload;
import cn.dawnstring.circe.quest.ItemUnlockRule;
import cn.dawnstring.circe.quest.QuestValidationException;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class QuestItemUnlockEditorScreen extends QuestEditingScreen
{
    private final Map<String, String> values = new LinkedHashMap<>();
    private List<String> tasks = List.of();
    private List<String> chapters = List.of();
    private String nameMode = "obfuscated";
    private String iconMode = "original";
    private String viewerMode = "locked";
    private boolean showRequirements = true;
    private String originalId;
    private long baseline;
    private long observed;
    private boolean pending;
    private boolean confirmDelete;
    private int listPage;

    public QuestItemUnlockEditorScreen(Screen parent)
    {
        super(parent, "circe.unlock.editor");
        createDraft();
    }

    private void createDraft()
    {
        originalId = null;
        int suffix = 1;
        while (hasRule("circe:unlock_" + suffix))
        {
            suffix++;
        }
        values.put("id", "circe:unlock_" + suffix);
        values.put("title", QuestTranslations.text("circe.unlock.new"));
        values.put("items", "");
        tasks = List.of();
        chapters = List.of();
        nameMode = "obfuscated";
        iconMode = "original";
        viewerMode = "locked";
        showRequirements = true;
        baseline = ClientQuestState.bookRevision();
        confirmDelete = false;
    }

    private static boolean hasRule(String id)
    {
        return ClientQuestState.itemUnlocks().stream().anyMatch(rule -> rule.id().equals(id));
    }

    private void select(ItemUnlockRule rule)
    {
        originalId = rule.id();
        values.put("id", rule.id());
        values.put("title", rule.title());
        values.put("items", String.join(", ", rule.items()));
        tasks = rule.tasks().stream().map(ResourceLocation::toString).toList();
        chapters = rule.chapters();
        nameMode = rule.nameMode();
        iconMode = rule.iconMode();
        viewerMode = rule.viewerMode();
        showRequirements = rule.showRequirements();
        baseline = ClientQuestState.bookRevision();
        confirmDelete = false;
    }

    @Override
    protected void initEditor()
    {
        button(frameLeft + 12, frameTop + 43, 148, QuestTranslations.text("circe.unlock.new"), () ->
        {
            if (!pending)
            {
                createDraft();
                rebuild();
            }
        }).primary();
        var rules = ClientQuestState.itemUnlocks();
        listPage = Math.clamp(listPage, 0, Math.max(0, (rules.size() - 1) / 10));
        for (int index = listPage * 10; index < Math.min(rules.size(), listPage * 10 + 10); index++)
        {
            var rule = rules.get(index);
            button(frameLeft + 12, frameTop + 74 + index % 10 * 26, 148, Component.translatable(rule.title()).getString(), () ->
            {
                if (!pending)
                {
                    select(rule);
                    rebuild();
                }
            });
        }
        button(frameLeft + 12, frameTop + 342, 70, QuestTranslations.text("circe.button.previous"), () ->
        {
            listPage--;
            rebuild();
        });
        button(frameLeft + 90, frameTop + 342, 70, QuestTranslations.text("circe.button.next"), () ->
        {
            listPage++;
            rebuild();
        });
        int left = frameLeft + 182;
        int width = frameWidth - 200;
        bind("id", left, 57, width, "circe.unlock.id", 256).setEditable(originalId == null);
        bind("title", left, 100, width, "circe.unlock.title", 128);
        bind("items", left, 143, width - 164, "circe.unlock.items", 8192);
        button(left + width - 156, frameTop + 143, 74, QuestTranslations.text("circe.button.pick_item"), () ->
            minecraft.setScreen(new QuestItemPickerScreen(this, false, id ->
            {
                var items = new java.util.LinkedHashSet<>(selectors());
                items.add(id.toString());
                values.put("items", String.join(", ", items));
            })));
        button(left + width - 74, frameTop + 143, 74, QuestTranslations.text("circe.unlock.tags_button"), () ->
            minecraft.setScreen(new QuestUnlockSelectionScreen(this, "circe.unlock.tags",
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getTagNames().map(tag ->
                    new QuestDropdown.Option("#" + tag.location(), Component.literal("#" + tag.location()))).toList(),
                selectors().stream().filter(selector -> selector.startsWith("#")).toList(), selected ->
                {
                    var items = new java.util.ArrayList<>(selectors().stream().filter(selector -> !selector.startsWith("#")).toList());
                    items.addAll(selected);
                    values.put("items", String.join(", ", items));
                })));
        button(left, frameTop + 178, width, QuestTranslations.text("circe.unlock.tasks", tasks.size()), () ->
            minecraft.setScreen(new QuestUnlockSelectionScreen(this, "circe.unlock.select_tasks",
                ClientQuestState.editableDefinitions().stream().filter(task -> !task.isCommissionTemplate()).map(task -> new QuestDropdown.Option(task.id().toString(), task.title())).toList(),
                tasks, selected -> tasks = selected)));
        button(left, frameTop + 208, width, QuestTranslations.text("circe.unlock.chapters", chapters.size()), () ->
            minecraft.setScreen(new QuestUnlockSelectionScreen(this, "circe.unlock.select_chapters",
                ClientQuestState.editableChapters().stream().map(chapter -> new QuestDropdown.Option(chapter.id(), chapter.title())).toList(),
                chapters, selected -> chapters = selected)));
        int half = (width - 8) / 2;
        label(QuestTranslations.text("circe.unlock.name"), left, frameTop + 245);
        label(QuestTranslations.text("circe.unlock.icon"), left + half + 8, frameTop + 245);
        addRenderableWidget(new QuestDropdown(left, frameTop + 258, half,
            options("name", "original", "unknown", "obfuscated"), nameMode, value -> nameMode = value));
        addRenderableWidget(new QuestDropdown(left + half + 8, frameTop + 258, half,
            options("icon", "original", "lock", "question"), iconMode, value -> iconMode = value));
        label(QuestTranslations.text("circe.unlock.viewer"), left, frameTop + 290);
        addRenderableWidget(new QuestDropdown(left, frameTop + 303, half,
            options("viewer", "locked", "hide"), viewerMode, value -> viewerMode = value));
        button(left + half + 8, frameTop + 303, half,
            QuestTranslations.text("circe.unlock.requirements", QuestTranslations.text(showRequirements ? "circe.option.enabled" : "circe.option.disabled")), () ->
            {
                showRequirements = !showRequirements;
                rebuild();
            });
        button(left, frameTop + 405, 76, QuestTranslations.text("circe.button.save"), () -> save(false)).primary();
        button(left + 84, frameTop + 405, 76, QuestTranslations.text("circe.button.delete"), () -> save(true));
        button(left + 168, frameTop + 405, 68, QuestTranslations.text("circe.button.back"), this::onClose);
    }

    private List<QuestDropdown.Option> options(String prefix, String... ids)
    {
        return Arrays.stream(ids).map(id -> new QuestDropdown.Option(id, "circe.unlock." + prefix + "." + id)).toList();
    }

    private net.minecraft.client.gui.components.EditBox bind(String key, int x, int y, int width, String label, int limit)
    {
        var field = field(x, frameTop + y, width, QuestTranslations.text(label), values.get(key), limit);
        field.setResponder(value -> values.put(key, value));
        return field;
    }

    private List<String> selectors()
    {
        return Arrays.stream(values.get("items").split("[,，\\s]+" )).filter(value -> !value.isBlank()).distinct().toList();
    }

    @Override
    protected void renderContent(GuiGraphics graphics)
    {
        int left = frameLeft + 182;
        int width = frameWidth - 200;
        Component name = nameMode.equals("obfuscated") ? Component.literal("XXXXXXXX").withStyle(net.minecraft.ChatFormatting.OBFUSCATED)
            : Component.translatable(nameMode.equals("unknown") ? "circe.unlock.unknown" : "circe.unlock.preview_original");
        graphics.drawString(font, Component.translatable("circe.unlock.preview").append(name), left, frameTop + 342, QuestTheme.gold(), false);
        graphics.drawString(font, QuestTheme.fit(font, Component.translatable("circe.unlock.preview_conditions", tasks.size(), chapters.size()), width),
            left, frameTop + 358, QuestTheme.muted(), false);
    }

    private void save(boolean delete)
    {
        if (pending || delete && originalId == null)
        {
            return;
        }
        if (delete && !confirmDelete)
        {
            confirmDelete = true;
            status = Component.translatable("circe.unlock.confirm_delete");
            return;
        }
        try
        {
            String id = values.get("id").trim();
            if (originalId == null && hasRule(id))
            {
                throw new IllegalArgumentException("circe.validation.unlock_exists");
            }
            String json = delete ? "{}" : new ItemUnlockRule(id, values.get("title"), selectors(),
                tasks.stream().map(ResourceLocation::parse).toList(), chapters, nameMode, iconMode, showRequirements, viewerMode).toJson().toString();
            observed = ClientQuestState.editResultSequence();
            pending = true;
            PacketDistributor.sendToServer(new EditPayload(delete ? "unlock_delete" : "unlock_save", id, json, baseline));
            status = Component.translatable("circe.unlock.saving");
        }
        catch (RuntimeException exception)
        {
            status = QuestValidationException.message(exception);
        }
    }

    @Override
    public void tick()
    {
        super.tick();
        if (pending && observed != ClientQuestState.editResultSequence())
        {
            pending = false;
            status = ClientQuestState.editResult().message();
            if (ClientQuestState.editResult().isSuccessful())
            {
                baseline = ClientQuestState.bookRevision();
                originalId = hasRule(values.get("id")) ? values.get("id") : null;
                rebuild();
            }
        }
    }
}
