package cn.dawnstring.circe.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record StatisticStatePayload(String json) implements CustomPacketPayload
{
    public static final Type<StatisticStatePayload> TYPE = new Type<>(ResourceLocation.parse("circe:statistic_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StatisticStatePayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) -> buffer.writeUtf(payload.json(), 131072),
        buffer -> new StatisticStatePayload(buffer.readUtf(131072)));

    @Override
    public Type<StatisticStatePayload> type()
    {
        return TYPE;
    }
}
