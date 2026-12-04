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

/**
 * Serveur → client : contenu du journal de quêtes. Chaque quête en cours a son titre, son état et ses lignes
 * (description, objectifs, où la rendre, récompenses) ; le pied de page donne titre, renommée et guildes.
 */
public record JournalPayload(List<Entry> quests, List<Component> footer) implements CustomPacketPayload {
    public static final Type<JournalPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "journal"));

    /** Une quête du journal. {@code canAbandon} : le joueur peut l'abandonner depuis le journal. */
    public record Entry(String id, Component title, boolean ready, boolean canAbandon, List<Component> lines) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Entry::id,
                ComponentSerialization.STREAM_CODEC, Entry::title,
                ByteBufCodecs.BOOL, Entry::ready,
                ByteBufCodecs.BOOL, Entry::canAbandon,
                ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(128)), Entry::lines,
                Entry::new);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, JournalPayload> STREAM_CODEC = StreamCodec.composite(
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list(64)), JournalPayload::quests,
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(128)), JournalPayload::footer,
            JournalPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
