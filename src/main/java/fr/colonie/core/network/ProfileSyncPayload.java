package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Serveur → client : copie du profil RPG du joueur (classe, compétences, mana, talents, recharges). */
public record ProfileSyncPayload(net.minecraft.nbt.CompoundTag tag) implements CustomPacketPayload {
    public static final Type<ProfileSyncPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "profile_sync"));

    public static final StreamCodec<ByteBuf, ProfileSyncPayload> STREAM_CODEC = ByteBufCodecs.COMPOUND_TAG.map(ProfileSyncPayload::new, ProfileSyncPayload::tag);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
