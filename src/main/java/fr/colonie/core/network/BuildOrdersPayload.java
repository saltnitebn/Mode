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

/** Serveur → client : l'écran des ordres du bâtisseur (état du chantier, ordres en cours). */
public record BuildOrdersPayload(int entityId, List<Component> status, List<Component> orders) implements CustomPacketPayload {
    public static final Type<BuildOrdersPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "build_orders"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BuildOrdersPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, BuildOrdersPayload::entityId,
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(16)), BuildOrdersPayload::status,
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(32)), BuildOrdersPayload::orders,
            BuildOrdersPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
