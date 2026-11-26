package cn.dawnstring.circe.client;

import cn.dawnstring.circe.quest.ObjectiveType;
import cn.dawnstring.circe.quest.QuestDefinition;
import cn.dawnstring.circe.quest.QuestStatistics;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Locale;

public final class QuestContributionScreen extends QuestEditingScreen
{
    private final ResourceLocation questId;
    private String objectiveId = "";
    private int ticks;
    private long observedRevision;
    private QuestEditorButton startButton;

    public QuestContributionScreen(Screen parent, ResourceLocation questId)
    {
        super(parent, "circe.stat.board.title");
        this.questId = questId;
        ClientQuestStatistics.clearBoard();
    }

    @Override
    protected boolean requiresEditPermission()
    {
        return false;
    }

    @Override
    protected void configureFrame(int viewWidth)
    {
        frameWidth = Math.min(760, frameWidth);
        frameLeft = (viewWidth - frameWidth) / 2;
    }

    private List<QuestDefinition.Objective> objectives()
    {
        var quest = ClientQuestState.definition(questId);
        return quest == null ? List.of() : quest.objectives().stream().filter(entry -> entry.type() == ObjectiveType.STATISTIC).toList();
    }

    private QuestDefinition.Objective objective()
    {
        return objectives().stream().filter(entry -> entry.id().equals(objectiveId)).findFirst().orElse(null);
    }

    @Override
    protected void initEditor()
    {
        observedRevision = ClientQuestState.bookRevision();
        var objectives = objectives();
        if (objectives.stream().noneMatch(entry -> entry.id().equals(objectiveId)))
        {
            objectiveId = objectives.isEmpty() ? "" : objectives.getFirst().id();
        }
        int left = frameLeft + 20;
        int y = frameTop + 48;
        addRenderableWidget(new QuestDropdown(left, y, frameWidth - 40, objectives.stream()
            .map(entry -> new QuestDropdown.Option(entry.id(), entry.title())).toList(), objectiveId, value ->
            {
                objectiveId = value;
                ClientQuestStatistics.clearBoard();
                ticks = 0;
            }));
        button(left, frameTop + frameHeight - 26, 90, QuestTranslations.text("circe.button.back"), this::onClose);
        button(left + 100, frameTop + frameHeight - 26, 100, text("refresh"), () -> request("board"));
        startButton = button(left + 210, frameTop + frameHeight - 26, 140, text("start"), () -> request("start"));
        updateStartButton();
    }

    private void updateStartButton()
    {
        var quest = ClientQuestState.definition(questId);
        var objective = objective();
        JsonObject board = quest == null ? null : ClientQuestStatistics.board(quest, objectiveId);
        startButton.visible = ClientQuestState.canEdit() && objective != null && objective.statisticSelection().sinceActivity();
        startButton.active = board != null && board.get("started_at").getAsLong() == 0;
    }

    private String text(String key)
    {
        return QuestTranslations.text("circe.stat.board." + key);
    }

    private void request(String operation)
    {
        if (!objectiveId.isEmpty())
        {
            ClientQuestStatistics.request(operation, questId, objectiveId);
        }
    }

    @Override
    public void tick()
    {
        super.tick();
        if (ClientQuestState.definition(questId) == null)
        {
            onClose();
            return;
        }
        if (observedRevision != ClientQuestState.bookRevision())
        {
            ClientQuestStatistics.clearBoard();
            ticks = 0;
            rebuild();
        }
        if (++ticks == 1 || ticks % 40 == 0)
        {
            request("board");
        }
        updateStartButton();
    }

    @Override
    protected void renderContent(GuiGraphics graphics)
    {
        var quest = ClientQuestState.definition(questId);
        var objective = objective();
        if (quest == null || objective == null)
        {
            return;
        }
        int left = frameLeft + 20;
        int y = frameTop + 84;
        String mode = objective.statisticSelection().sinceActivity() ? "since_activity" : objective.isSinceUnlock() ? "since_unlock" : "total";
        Component context = Component.translatable("circe.stat.scope." + objective.statisticSelection().scope())
            .append(" · ").append(Component.translatable("circe.stat.mode." + mode));
        graphics.drawString(font, QuestTheme.fit(font, context, frameWidth - 40), left, y, QuestTheme.muted(), false);
        JsonObject board = ClientQuestStatistics.board(quest, objectiveId);
        if (board == null)
        {
            graphics.drawString(font, text("loading"), left, y + 24, QuestTheme.muted(), false);
            return;
        }
        if (!board.get("available").getAsBoolean())
        {
            String message = objective.statisticSelection().sinceActivity() && board.get("started_at").getAsLong() == 0
                ? "waiting" : "unavailable";
            graphics.drawString(font, QuestTheme.fit(font, Component.translatable("circe.stat.board." + message), frameWidth - 40),
                left, y + 24, QuestTheme.gold(), false);
            return;
        }
        long total = board.get("total").getAsLong();
        String counter = QuestStatistics.amount(objective, total) + " / " + QuestStatistics.amount(objective, objective.count());
        graphics.drawString(font, text(board.get("settled").getAsBoolean() ? "settled" : "live") + " · " + counter,
            left, y + 18, QuestTheme.accent(), false);
        if (board.get("started_at").getAsLong() != 0)
        {
            String date = java.time.Instant.ofEpochMilli(board.get("started_at").getAsLong()).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            graphics.drawString(font, QuestTranslations.text("circe.stat.board.started", date), left, y + 33, QuestTheme.muted(), false);
        }
        int tableY = y + 53;
        graphics.drawString(font, text("player"), left, tableY, QuestTheme.muted(), false);
        drawRight(graphics, text("amount"), frameLeft + frameWidth - 110, tableY, QuestTheme.muted());
        drawRight(graphics, text("percent"), frameLeft + frameWidth - 20, tableY, QuestTheme.muted());
        tableY += 18;
        for (var entry : board.getAsJsonArray("top"))
        {
            renderRow(graphics, objective, entry.getAsJsonObject(), tableY, false);
            tableY += 18;
        }
        if (board.getAsJsonArray("top").isEmpty())
        {
            graphics.drawString(font, text("empty"), left, tableY, QuestTheme.muted(), false);
        }
        int selfY = frameTop + frameHeight - 83;
        graphics.fill(left, selfY - 10, frameLeft + frameWidth - 20, selfY - 9, QuestTheme.border());
        renderRow(graphics, objective, board.getAsJsonObject("self"), selfY, true);
    }

    private void renderRow(GuiGraphics graphics, QuestDefinition.Objective objective, JsonObject row, int y, boolean self)
    {
        int rank = row.get("rank").getAsInt();
        String name = (self ? text("self") + " · " : "") + (rank == 0 ? "—" : "#" + rank) + " " + row.get("name").getAsString();
        int color = self ? QuestTheme.gold() : QuestTheme.text();
        int nameWidth = Math.max(40, (frameWidth - 40) / 2);
        graphics.drawString(font, QuestTheme.fit(font, Component.literal(name), nameWidth), frameLeft + 20, y, color, false);
        drawRight(graphics, QuestStatistics.amount(objective, row.get("count").getAsLong()), frameLeft + frameWidth - 110, y, color);
        drawRight(graphics, String.format(Locale.ROOT, "%.1f%%", row.get("percent").getAsDouble()), frameLeft + frameWidth - 20, y, color);
    }

    private void drawRight(GuiGraphics graphics, String text, int right, int y, int color)
    {
        graphics.drawString(font, text, right - font.width(text), y, color, false);
    }
}
