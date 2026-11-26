package cn.dawnstring.circe.quest;

import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Durable per-player ledger. Incremental contributions stay with the activity after a member leaves. */
public final class StatisticContributions
{
    private final Map<UUID, Long> contributions = new HashMap<>();
    private final Map<UUID, Integer> previous = new HashMap<>();
    private final Map<UUID, Integer> baselines = new HashMap<>();
    private final Map<UUID, Long> carried = new HashMap<>();
    private boolean initialized;
    private boolean settled;
    private long total;
    private List<Map.Entry<UUID, Long>> ranking;

    public boolean update(Map<UUID, Integer> values, boolean incremental, int target)
    {
        if (settled)
        {
            return false;
        }
        boolean changed = !initialized;
        Map<UUID, Long> updated = new HashMap<>(contributions);
        if (!incremental)
        {
            updated.clear();
            values.forEach((id, value) -> updated.put(id, (long) Math.max(0, value)));
        }
        else
        {
            values.forEach((id, raw) ->
            {
                int value = Math.max(0, raw);
                // A newly selected member starts at their current statistic, never imports past work.
                if (!previous.containsKey(id))
                {
                    baselines.put(id, value);
                    carried.put(id, contributions.getOrDefault(id, 0L));
                }
                long old = carried.getOrDefault(id, 0L);
                long delta = Math.max(0L, (long) value - baselines.getOrDefault(id, value));
                updated.put(id, old > Long.MAX_VALUE - delta ? Long.MAX_VALUE : old + delta);
            });
            changed |= !previous.equals(values);
            baselines.keySet().retainAll(values.keySet());
            carried.keySet().retainAll(values.keySet());
            previous.clear();
            values.forEach((id, raw) -> previous.put(id, Math.max(0, raw)));
        }
        if (!contributions.equals(updated))
        {
            contributions.clear();
            contributions.putAll(updated);
            ranking = null;
            changed = true;
        }
        initialized = true;
        recalculate();
        settled = total >= target;
        changed |= settled;
        return changed;
    }

    public void importLegacy(QuestDefinition.Objective objective, CompoundTag progress, Map<UUID, Integer> values)
    {
        if (initialized || !objective.isSinceUnlock() || !objective.statisticSelection().equals(StatisticSelection.DEFAULT))
        {
            return;
        }
        CompoundTag baselineTag = progress.getCompound("statisticBaselines");
        CompoundTag counts = progress.getCompound("teamStatisticCounts");
        values.forEach((id, raw) ->
        {
            String key = objective.id() + "/" + id;
            if (baselineTag.contains(key))
            {
                int baseline = baselineTag.getInt(key);
                long count = Math.max(counts.getInt(key), Math.max(0L, (long) raw - baseline));
                contributions.put(id, count);
                previous.put(id, raw);
                baselines.put(id, baseline);
            }
            else if (values.size() == 1 && baselineTag.contains(objective.id()))
            {
                contributions.put(id, Math.max(0L, (long) raw - baselineTag.getInt(objective.id())));
                previous.put(id, raw);
                baselines.put(id, baselineTag.getInt(objective.id()));
            }
        });
    }

    private void recalculate()
    {
        total = 0;
        for (long value : contributions.values())
        {
            total = total > Long.MAX_VALUE - value ? Long.MAX_VALUE : total + value;
        }
    }

    public long total()
    {
        return total;
    }

    public boolean settled()
    {
        return settled;
    }

    public List<Map.Entry<UUID, Long>> ranking()
    {
        if (ranking == null)
        {
            var entries = new ArrayList<>(contributions.entrySet());
            entries.removeIf(entry -> entry.getValue() <= 0);
            entries.sort(Comparator.<Map.Entry<UUID, Long>>comparingLong(Map.Entry::getValue).reversed()
                .thenComparing(entry -> entry.getKey().toString()));
            ranking = entries.stream().map(entry -> Map.entry(entry.getKey(), entry.getValue())).toList();
        }
        return ranking;
    }

    public CompoundTag save()
    {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("initialized", initialized);
        tag.putBoolean("settled", settled);
        CompoundTag counts = new CompoundTag();
        contributions.forEach((id, count) -> counts.putLong(id.toString(), count));
        tag.put("contributions", counts);
        CompoundTag last = new CompoundTag();
        previous.forEach((id, count) -> last.putInt(id.toString(), count));
        tag.put("previous", last);
        CompoundTag starts = new CompoundTag();
        baselines.forEach((id, count) -> starts.putInt(id.toString(), count));
        tag.put("baselines", starts);
        CompoundTag carry = new CompoundTag();
        carried.forEach((id, count) -> carry.putLong(id.toString(), count));
        tag.put("carried", carry);
        return tag;
    }

    public static StatisticContributions load(CompoundTag tag)
    {
        StatisticContributions ledger = new StatisticContributions();
        ledger.initialized = tag.getBoolean("initialized");
        ledger.settled = tag.getBoolean("settled");
        CompoundTag counts = tag.getCompound("contributions");
        counts.getAllKeys().forEach(key -> ledger.contributions.put(UUID.fromString(key), Math.max(0, counts.getLong(key))));
        CompoundTag last = tag.getCompound("previous");
        last.getAllKeys().forEach(key -> ledger.previous.put(UUID.fromString(key), Math.max(0, last.getInt(key))));
        CompoundTag starts = tag.getCompound("baselines");
        starts.getAllKeys().forEach(key -> ledger.baselines.put(UUID.fromString(key), Math.max(0, starts.getInt(key))));
        CompoundTag carry = tag.getCompound("carried");
        carry.getAllKeys().forEach(key -> ledger.carried.put(UUID.fromString(key), Math.max(0, carry.getLong(key))));
        ledger.recalculate();
        return ledger;
    }
}
