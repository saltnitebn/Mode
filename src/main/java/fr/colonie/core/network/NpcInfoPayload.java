package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Serveur → client : ouvre la fiche d'un PNJ (lignes déjà composées) ; le seigneur peut y choisir son métier. */
public record NpcInfoPayload(int entityId, boolean canAssign, List<Component> lines, List<QuestOffer> quests) implements CustomPacketPayload {
    public static final Type<NpcInfoPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "npc_info"));

    public static final StreamCodec<RegistryFriendlyByteBuf, NpcInfoPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, NpcInfoPayload::entityId,
            ByteBufCodecs.BOOL, NpcInfoPayload::canAssign,
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(256)), NpcInfoPayload::lines,
            QuestOffer.STREAM_CODEC.apply(ByteBufCodecs.list(24)), NpcInfoPayload::quests,
            NpcInfoPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
