package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client → serveur : accepter (turnIn = faux) ou rendre (vrai) une quête auprès d'un PNJ. */
public record QuestActionPayload(int entityId, String questId, boolean turnIn) implements CustomPacketPayload {
    public static final Type<QuestActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "quest_action"));

    public static final StreamCodec<ByteBuf, QuestActionPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, QuestActionPayload::entityId,
            ByteBufCodecs.STRING_UTF8, QuestActionPayload::questId,
            ByteBufCodecs.BOOL, QuestActionPayload::turnIn,
            QuestActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
