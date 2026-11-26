package cn.dawnstring.circe.compat;

import cn.dawnstring.circe.client.ClientItemUnlocks;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

@JeiPlugin
public final class CirceJeiPlugin implements IModPlugin
{
    private static IJeiRuntime runtime;
    private static List<ItemStack> ingredients = List.of();
    private static List<ItemStack> hidden = List.of();
    private static final List<Runnable> restoreRecipes = new ArrayList<>();
    private static long generation = -1;
    private static boolean warnedAboutSearch;

    @Override
    public ResourceLocation getPluginUid()
    {
        return ResourceLocation.parse("circe:item_unlocks");
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime)
    {
        runtime = jeiRuntime;
        ingredients = List.copyOf(runtime.getIngredientManager().getAllIngredients(VanillaTypes.ITEM_STACK));
        hidden = List.of();
        restoreRecipes.clear();
        generation = -1;
    }

    @Override
    public void onRuntimeUnavailable()
    {
        runtime = null;
        ingredients = List.of();
        hidden = List.of();
        restoreRecipes.clear();
        generation = -1;
    }

    public static void refresh()
    {
        if (runtime == null || generation == ClientItemUnlocks.generation())
        {
            return;
        }
        generation = ClientItemUnlocks.generation();
        var manager = runtime.getIngredientManager();
        if (!hidden.isEmpty())
        {
            manager.addIngredientsAtRuntime(VanillaTypes.ITEM_STACK, hidden);
        }
        hidden = ingredients.stream().filter(ClientItemUnlocks::shouldHide).toList();
        if (!hidden.isEmpty())
        {
            manager.removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, hidden);
        }
        restoreRecipes.forEach(Runnable::run);
        restoreRecipes.clear();
        runtime.getRecipeManager().createRecipeCategoryLookup().get().forEach(CirceJeiPlugin::hideRecipes);
        rebuildSearch();
    }

    private static void rebuildSearch()
    {
        // JEI 的公开增删 API 只更新可见性，不会重建已有条目的名称索引。
        // 将这一处版本相关访问集中隔离，避免解锁后仍只能按乱码名称搜索。
        var filter = runtime.getIngredientFilter();
        try
        {
            var field = filter.getClass().getDeclaredField("ingredientFilter");
            field.setAccessible(true);
            Object index = field.get(filter);
            index.getClass().getMethod("rebuildItemFilter").invoke(index);
            String query = filter.getFilterText();
            filter.setFilterText(query + " ");
            filter.setFilterText(query);
        }
        catch (ReflectiveOperationException exception)
        {
            if (!warnedAboutSearch)
            {
                warnedAboutSearch = true;
                cn.dawnstring.circe.Circe.LOGGER.warn("Cannot refresh JEI item names; item locks remain enforced", exception);
            }
        }
    }

    private static <T> void hideRecipes(IRecipeCategory<T> category)
    {
        var manager = runtime.getRecipeManager();
        var type = category.getRecipeType();
        var recipes = manager.createRecipeLookup(type).get().filter(recipe -> manager.getRecipeIngredients(category, recipe)
            .getIngredients(RecipeIngredientRole.OUTPUT).stream().anyMatch(ingredient ->
                ingredient.getIngredient(VanillaTypes.ITEM_STACK).map(ClientItemUnlocks::shouldHide).orElse(false))).toList();
        if (!recipes.isEmpty())
        {
            manager.hideRecipes(type, recipes);
            restoreRecipes.add(() -> manager.unhideRecipes(type, recipes));
        }
    }
}
