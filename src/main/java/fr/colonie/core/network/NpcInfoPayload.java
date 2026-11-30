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

/** Serveur → client : ouvre la fiche d'un PNJ (lignes déjà composées, traduites côté client). */
public record NpcInfoPayload(List<Component> lines) implements CustomPacketPayload {
    public static final Type<NpcInfoPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "npc_info"));

    public static final StreamCodec<RegistryFriendlyByteBuf, NpcInfoPayload> STREAM_CODEC =
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(256))
                    .map(NpcInfoPayload::new, NpcInfoPayload::lines);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
