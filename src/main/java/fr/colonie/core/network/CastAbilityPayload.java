package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client → serveur : lancer la compétence active n° slot (0 à 3). */
public record CastAbilityPayload(int slot) implements CustomPacketPayload {
    public static final Type<CastAbilityPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "cast_ability"));

    public static final StreamCodec<ByteBuf, CastAbilityPayload> STREAM_CODEC = ByteBufCodecs.VAR_INT.map(CastAbilityPayload::new, CastAbilityPayload::slot);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
