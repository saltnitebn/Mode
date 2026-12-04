package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client → serveur : le seigneur donne un métier à un colon (jobId vide = sans emploi). */
public record AssignJobPayload(int entityId, String jobId) implements CustomPacketPayload {
    public static final Type<AssignJobPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "assign_job"));

    public static final StreamCodec<ByteBuf, AssignJobPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, AssignJobPayload::entityId,
            ByteBufCodecs.STRING_UTF8, AssignJobPayload::jobId,
            AssignJobPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
