package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Serveur → client : ouvre l'écran de choix de classe. */
public record OpenClassChoicePayload() implements CustomPacketPayload {
    public static final Type<OpenClassChoicePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "open_class_choice"));

    public static final StreamCodec<ByteBuf, OpenClassChoicePayload> STREAM_CODEC = StreamCodec.unit(new OpenClassChoicePayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
