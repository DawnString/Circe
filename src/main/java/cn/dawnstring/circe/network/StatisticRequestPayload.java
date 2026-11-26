package cn.dawnstring.circe.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record StatisticRequestPayload(String operation, ResourceLocation questId, String objectiveId) implements CustomPacketPayload
{
    public static final Type<StatisticRequestPayload> TYPE = new Type<>(ResourceLocation.parse("circe:statistic_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StatisticRequestPayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) ->
        {
            buffer.writeUtf(payload.operation(), 16);
            buffer.writeResourceLocation(payload.questId());
            buffer.writeUtf(payload.objectiveId(), 64);
        }, buffer -> new StatisticRequestPayload(buffer.readUtf(16), buffer.readResourceLocation(), buffer.readUtf(64)));

    @Override
    public Type<StatisticRequestPayload> type()
    {
        return TYPE;
    }
}
