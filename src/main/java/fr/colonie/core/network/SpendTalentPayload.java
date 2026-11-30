package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client → serveur : dépenser un point dans une branche de talents (0 à 2). */
public record SpendTalentPayload(int branch) implements CustomPacketPayload {
    public static final Type<SpendTalentPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "spend_talent"));

    public static final StreamCodec<ByteBuf, SpendTalentPayload> STREAM_CODEC = ByteBufCodecs.VAR_INT.map(SpendTalentPayload::new, SpendTalentPayload::branch);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
