package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Serveur → client : la Table des plans de la Guilde des bâtisseurs (ou le tableau des requêtes). */
public record GuildScreenPayload(CompoundTag tag) implements CustomPacketPayload {
    public static final Type<GuildScreenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "guild_screen"));

    public static final StreamCodec<ByteBuf, GuildScreenPayload> STREAM_CODEC = ByteBufCodecs.COMPOUND_TAG.map(GuildScreenPayload::new, GuildScreenPayload::tag);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
