package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Serveur → client : contenu du journal de quêtes. Envoyé vide par le client pour le demander. */
public record JournalPayload(List<Component> lines) implements CustomPacketPayload {
    public static final Type<JournalPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "journal"));

    public static final StreamCodec<RegistryFriendlyByteBuf, JournalPayload> STREAM_CODEC = StreamCodec.composite(
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(1024)), JournalPayload::lines,
            JournalPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
