package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client → serveur : demande le journal de quêtes (touche J). */
public record RequestJournalPayload() implements CustomPacketPayload {
    public static final RequestJournalPayload INSTANCE = new RequestJournalPayload();
    public static final Type<RequestJournalPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "request_journal"));
    public static final StreamCodec<ByteBuf, RequestJournalPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
