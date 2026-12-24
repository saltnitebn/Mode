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
 * Serveur → client : ouvre la fiche d'un PNJ. Nom, sous-titre (métier, colonie), faim et confiance (pour les
 * jauges), lignes « à propos » déjà composées, XP de chaque compétence (ordre de {@code Skill.values()}),
 * souvenirs, quêtes et actions proposées. Le seigneur peut y choisir son métier.
 */
public record NpcInfoPayload(int entityId, boolean canAssign, Component name, Component subtitle, int food, int trust,
                             Component trustLabel, List<Component> about, List<Long> skillXp, List<Component> memories,
                             List<QuestOffer> quests) implements CustomPacketPayload {
    public static final Type<NpcInfoPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "npc_info"));

    /** Au-delà, l'envoi échoue et la fiche ne s'ouvre pas : le serveur coupe la liste avant. */
    public static final int MAX_OFFERS = 24;

    private static final StreamCodec<RegistryFriendlyByteBuf, List<Component>> LINES =
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(256));
    private static final StreamCodec<io.netty.buffer.ByteBuf, List<Long>> XP = ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list(64));
    private static final StreamCodec<RegistryFriendlyByteBuf, List<QuestOffer>> QUESTS =
            QuestOffer.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_OFFERS));

    public static final StreamCodec<RegistryFriendlyByteBuf, NpcInfoPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.entityId);
                buf.writeBoolean(p.canAssign);
                ComponentSerialization.STREAM_CODEC.encode(buf, p.name);
                ComponentSerialization.STREAM_CODEC.encode(buf, p.subtitle);
                buf.writeVarInt(p.food);
                buf.writeVarInt(p.trust);
                ComponentSerialization.STREAM_CODEC.encode(buf, p.trustLabel);
                LINES.encode(buf, p.about);
                XP.encode(buf, p.skillXp);
                LINES.encode(buf, p.memories);
                QUESTS.encode(buf, p.quests);
            },
            buf -> new NpcInfoPayload(buf.readVarInt(), buf.readBoolean(),
                    ComponentSerialization.STREAM_CODEC.decode(buf), ComponentSerialization.STREAM_CODEC.decode(buf),
                    buf.readVarInt(), buf.readVarInt(), ComponentSerialization.STREAM_CODEC.decode(buf),
                    LINES.decode(buf), XP.decode(buf), LINES.decode(buf), QUESTS.decode(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
