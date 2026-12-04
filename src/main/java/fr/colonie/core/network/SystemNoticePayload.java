package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Serveur → client : un message « système » (fenêtre bleue en haut de l'écran) : compétence améliorée,
 * niveau supérieur, titre obtenu… {@code big} : plus grand, plus long (niveau, rang).
 */
public record SystemNoticePayload(Component text, boolean big) implements CustomPacketPayload {
    public static final Type<SystemNoticePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "system_notice"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SystemNoticePayload> STREAM_CODEC = StreamCodec.composite(
            ComponentSerialization.TRUSTED_STREAM_CODEC, SystemNoticePayload::text,
            ByteBufCodecs.BOOL, SystemNoticePayload::big,
            SystemNoticePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
