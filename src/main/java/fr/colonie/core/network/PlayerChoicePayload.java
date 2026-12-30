package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client → serveur : un choix du joueur dans un écran ou par une touche. {@code kind} : « gift » (le don),
 * « title » (le titre affiché), « bag » (ouvrir le sac sans fond), « tuto_skip » (passer une étape du tutoriel), « talk » et « bye » (fiche d'un PNJ encore ouverte, ou refermée).
 */
public record PlayerChoicePayload(String kind, String value) implements CustomPacketPayload {
    public static final Type<PlayerChoicePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "player_choice"));

    public static final StreamCodec<ByteBuf, PlayerChoicePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, PlayerChoicePayload::kind,
            ByteBufCodecs.STRING_UTF8, PlayerChoicePayload::value,
            PlayerChoicePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
