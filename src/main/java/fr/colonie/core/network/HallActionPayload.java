package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client → serveur : un bouton du menu de l'hôtel de ville (voir {@link HallScreenPayload.Action}). */
public record HallActionPayload(BlockPos hall, String op, String arg) implements CustomPacketPayload {
    public static final Type<HallActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "hall_action"));

    public static final StreamCodec<ByteBuf, HallActionPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, HallActionPayload::hall, ByteBufCodecs.stringUtf8(32), HallActionPayload::op,
            ByteBufCodecs.stringUtf8(256), HallActionPayload::arg, HallActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
