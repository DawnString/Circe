package cn.dawnstring.circe.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** 复用任务编辑器的分页和按钮样式，选择值保留稳定 ID。 */
public final class QuestUnlockSelectionScreen extends QuestEditingScreen
{
    private final List<QuestDropdown.Option> options;
    private final Set<String> selected;
    private final Consumer<List<String>> save;
    private String query = "";
    private int page;

    public QuestUnlockSelectionScreen(Screen parent, String title, List<QuestDropdown.Option> options,
        List<String> selected, Consumer<List<String>> save)
    {
        super(parent, title);
        this.options = List.copyOf(options);
        this.selected = new LinkedHashSet<>(selected);
        this.save = save;
    }

    @Override
    protected void initEditor()
    {
        var search = field(frameLeft + 14, frameTop + 54, frameWidth - 28,
            QuestTranslations.text("circe.unlock.search"), query, 256);
        search.setResponder(value ->
        {
            query = value;
            page = 0;
        });
        var filtered = options.stream().filter(option -> (option.id() + " " + option.title().getString())
            .toLowerCase(java.util.Locale.ROOT).contains(query.toLowerCase(java.util.Locale.ROOT))).toList();
        page = Math.clamp(page, 0, Math.max(0, (filtered.size() - 1) / 9));
        for (int index = page * 9; index < Math.min(filtered.size(), page * 9 + 9); index++)
        {
            var option = filtered.get(index);
            button(frameLeft + 14, frameTop + 88 + index % 9 * 29, frameWidth - 28,
                (selected.contains(option.id()) ? "☑ " : "☐ ") + option.title().getString() + " · " + option.id(), () ->
                {
                    if (!selected.remove(option.id()))
                    {
                        selected.add(option.id());
                    }
                    rebuild();
                });
        }
        button(frameLeft + 14, frameTop + 353, 72, QuestTranslations.text("circe.button.previous"), () ->
        {
            page--;
            rebuild();
        });
        button(frameLeft + 94, frameTop + 353, 72, QuestTranslations.text("circe.button.next"), () ->
        {
            page++;
            rebuild();
        });
        button(frameLeft + 174, frameTop + 353, 72, QuestTranslations.text("circe.unlock.filter"), this::rebuild);
        button(frameLeft + frameWidth - 170, frameTop + 405, 72, QuestTranslations.text("circe.button.done"), () ->
        {
            save.accept(List.copyOf(selected));
            onClose();
        }).primary();
        button(frameLeft + frameWidth - 90, frameTop + 405, 72, QuestTranslations.text("circe.button.back"), this::onClose);
        status = Component.translatable("circe.unlock.selection_count", selected.size());
    }
}
