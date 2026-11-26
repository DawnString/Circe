package cn.dawnstring.circe.client;

import cn.dawnstring.circe.quest.StatisticSelection;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** A separate page keeps the statistic objective form within the editor viewport. */
public final class QuestStatisticScopeScreen extends QuestEditingScreen
{
    private final Consumer<JsonObject> onSave;
    private final JsonObject draft;
    private final Set<UUID> players = new LinkedHashSet<>();
    private final Set<UUID> teams = new LinkedHashSet<>();
    private String scope;
    private String candidate = "";
    private String selected = "";
    private String manual = "";
    private String search = "";
    private long observed;
    private int ticks;

    public QuestStatisticScopeScreen(Screen parent, JsonObject entry, Consumer<JsonObject> onSave)
    {
        super(parent, "circe.stat.scope.title");
        this.onSave = onSave;
        draft = entry.deepCopy();
        var selection = StatisticSelection.parse(entry);
        scope = selection.scope();
        players.addAll(selection.players());
        teams.addAll(selection.teams());
        observed = ClientQuestStatistics.sequence();
    }

    @Override
    protected void initEditor()
    {
        int left = frameLeft + 24;
        int width = frameWidth - 48;
        int y = frameTop + 60;
        label(text("source"), left, y - 12);
        addRenderableWidget(new QuestDropdown(left, y, width, StatisticSelection.SCOPES.stream()
            .map(id -> new QuestDropdown.Option(id, "circe.stat.scope." + id)).toList(), scope, value ->
            {
                scope = value;
                candidate = "";
                selected = "";
                rebuild();
            }));
        if (scope.equals("players") || scope.equals("teams"))
        {
            int half = (width - 10) / 2;
            var searchBox = field(left, y + 44, width, text("search"), search, 128);
            searchBox.setResponder(value -> search = value);
            button(left, y + 76, 100, text("filter"), this::rebuild);
            var options = candidates();
            candidate = choose(options, candidate);
            label(text("available"), left, y + 110);
            addRenderableWidget(new QuestDropdown(left, y + 124, half, options, candidate, value -> candidate = value));
            button(left + half + 10, y + 124, half, text("add"), () -> add(candidate));
            var chosen = ids().stream().map(id -> new QuestDropdown.Option(id.toString(), Component.literal(displayName(id)))).toList();
            selected = choose(chosen, selected);
            label(QuestTranslations.text("circe.stat.scope.selected", ids().size()), left, y + 157);
            addRenderableWidget(new QuestDropdown(left, y + 170, half, chosen, selected, value -> selected = value));
            button(left + half + 10, y + 170, half, text("remove"), () ->
            {
                if (!selected.isEmpty())
                {
                    ids().remove(UUID.fromString(selected));
                    rebuild();
                }
            });
            var uuid = field(left, y + 218, width - 110, text("uuid"), manual, 36);
            uuid.setResponder(value -> manual = value);
            button(left + width - 100, y + 218, 100, text("add"), () -> add(manual));
            label(text("limit_hint"), left, y + 251);
        }
        else
        {
            label(text("hint"), left, y + 45);
        }
        button(left, frameTop + frameHeight - 26, 80, QuestTranslations.text("circe.button.ok"), () ->
        {
            try
            {
                new StatisticSelection(scope, scope.equals("players") ? List.copyOf(players) : List.of(),
                    scope.equals("teams") ? List.copyOf(teams) : List.of(), false).write(draft);
                onSave.accept(draft);
                onClose();
            }
            catch (RuntimeException exception)
            {
                status = cn.dawnstring.circe.quest.QuestValidationException.message(exception);
            }
        }).primary();
        button(left + 88, frameTop + frameHeight - 26, 80, QuestTranslations.text("circe.button.cancel"), this::onClose);
        button(left + 176, frameTop + frameHeight - 26, 100, text("refresh"), this::requestChoices);
    }

    private String text(String key)
    {
        return QuestTranslations.text("circe.stat.scope." + key);
    }

    private Set<UUID> ids()
    {
        return scope.equals("teams") ? teams : players;
    }

    private void add(String value)
    {
        try
        {
            UUID id = UUID.fromString(value);
            if (ids().size() >= 64 && !ids().contains(id))
            {
                throw new IllegalArgumentException("circe.stat.error.selection");
            }
            ids().add(id);
            manual = "";
            rebuild();
            status = Component.empty();
        }
        catch (RuntimeException exception)
        {
            status = Component.translatable("circe.stat.error.selection");
        }
    }

    private List<QuestDropdown.Option> candidates()
    {
        JsonArray entries = ClientQuestStatistics.choices(scope.equals("teams") ? "teams" : "players");
        String query = search.toLowerCase(java.util.Locale.ROOT);
        return java.util.stream.StreamSupport.stream(entries.spliterator(), false).map(entry -> entry.getAsJsonObject())
            .filter(entry -> entry.get("name").getAsString().toLowerCase(java.util.Locale.ROOT).contains(query)
                || entry.get("id").getAsString().contains(query))
            .map(entry -> new QuestDropdown.Option(entry.get("id").getAsString(), Component.literal(entry.get("name").getAsString())))
            .toList();
    }

    private String displayName(UUID id)
    {
        for (var entry : ClientQuestStatistics.choices(scope.equals("teams") ? "teams" : "players"))
        {
            var object = entry.getAsJsonObject();
            if (object.get("id").getAsString().equals(id.toString()))
            {
                return object.get("name").getAsString();
            }
        }
        return id.toString();
    }

    private static String choose(List<QuestDropdown.Option> options, String current)
    {
        return options.stream().anyMatch(option -> option.id().equals(current)) ? current : options.isEmpty() ? "" : options.getFirst().id();
    }

    private void requestChoices()
    {
        ClientQuestStatistics.request("choices", ResourceLocation.parse("circe:selection"), "");
    }

    @Override
    public void tick()
    {
        super.tick();
        if (++ticks == 1 || ticks % 100 == 0)
        {
            requestChoices();
        }
        if (observed != ClientQuestStatistics.sequence())
        {
            observed = ClientQuestStatistics.sequence();
            rebuild();
        }
    }
}
