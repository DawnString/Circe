package cn.dawnstring.circe.compat;

import cn.dawnstring.circe.client.ClientItemUnlocks;
import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.runtime.EmiReloadManager;

@EmiEntrypoint
public final class CirceEmiPlugin implements EmiPlugin
{
    private static volatile long generation = -1;

    @Override
    public void register(EmiRegistry registry)
    {
        registry.removeEmiStacks(stack -> ClientItemUnlocks.shouldHide(stack.getItemStack()));
        registry.removeRecipes(recipe -> recipe.getOutputs().stream()
            .anyMatch(stack -> ClientItemUnlocks.shouldHide(stack.getItemStack())));
        generation = ClientItemUnlocks.generation();
    }

    public static void refresh()
    {
        if (generation != ClientItemUnlocks.generation() && EmiReloadManager.isLoaded())
        {
            generation = ClientItemUnlocks.generation();
            // API 的移除谓词在索引建立时执行；完整重建也会恢复已解锁条目与搜索名称。
            EmiReloadManager.reload();
        }
    }
}
