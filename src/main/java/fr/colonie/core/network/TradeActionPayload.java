package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client → serveur : acheter ou vendre à une échoppe (voir {@link TradeScreenPayload.Line}). */
public record TradeActionPayload(BlockPos stall, boolean buy, String arg, int count) implements CustomPacketPayload {
    public static final Type<TradeActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "trade_action"));

    public static final StreamCodec<ByteBuf, TradeActionPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, TradeActionPayload::stall, ByteBufCodecs.BOOL, TradeActionPayload::buy,
            ByteBufCodecs.stringUtf8(256), TradeActionPayload::arg, ByteBufCodecs.VAR_INT, TradeActionPayload::count,
            TradeActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
