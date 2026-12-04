package fr.colonie.core.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** Une quête affichée dans la fiche d'un PNJ : nouvelle (à accepter), prête à rendre, ou en cours. */
public record QuestOffer(String id, Component title, Component tooltip, int state) {
    public static final int NEW = 0;
    public static final int READY = 1;
    public static final int IN_PROGRESS = 2;
    public static final int ACTION = 3;

    public static final StreamCodec<RegistryFriendlyByteBuf, QuestOffer> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, QuestOffer::id,
            ComponentSerialization.STREAM_CODEC, QuestOffer::title,
            ComponentSerialization.STREAM_CODEC, QuestOffer::tooltip,
            ByteBufCodecs.VAR_INT, QuestOffer::state,
            QuestOffer::new);
}
