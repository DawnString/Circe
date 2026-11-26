package cn.dawnstring.circe.compat;

import cn.dawnstring.circe.client.ClientItemUnlocks;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

@WailaPlugin
public final class CirceJadePlugin implements IWailaPlugin
{
    @Override
    public void registerClient(IWailaClientRegistration registration)
    {
        registration.addTooltipCollectedCallback(Integer.MAX_VALUE, (root, accessor) ->
        {
            var stack = accessor.getPickedResult();
            if (ClientItemUnlocks.isLocked(stack))
            {
                root.getTooltip().clear();
                ClientItemUnlocks.tooltip(stack).forEach(root.getTooltip()::add);
                root.clearBoxProgress();
                if (ClientItemUnlocks.iconMode(stack).equals("question"))
                {
                    root.setIcon(null);
                }
            }
        });
    }
}
