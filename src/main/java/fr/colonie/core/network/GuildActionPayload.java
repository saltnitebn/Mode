package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client → serveur : un bouton de la Table des plans (commander, annuler, accepter ou refuser une requête) ou le parchemin (demander le plan, valider l'emplacement). */
public record GuildActionPayload(CompoundTag tag) implements CustomPacketPayload {
    public static final Type<GuildActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "guild_action"));

    public static final StreamCodec<ByteBuf, GuildActionPayload> STREAM_CODEC = ByteBufCodecs.COMPOUND_TAG.map(GuildActionPayload::new, GuildActionPayload::tag);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
