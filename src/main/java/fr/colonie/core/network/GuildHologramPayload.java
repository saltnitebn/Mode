package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Serveur → client : le plan d'une commande, pour l'hologramme du parchemin de chantier. */
public record GuildHologramPayload(CompoundTag tag) implements CustomPacketPayload {
    public static final Type<GuildHologramPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "guild_hologram"));

    public static final StreamCodec<ByteBuf, GuildHologramPayload> STREAM_CODEC = ByteBufCodecs.COMPOUND_TAG.map(GuildHologramPayload::new, GuildHologramPayload::tag);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
