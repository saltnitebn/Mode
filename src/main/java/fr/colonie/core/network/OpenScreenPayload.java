package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Serveur → client : ouvre un écran du mod par son nom (« gift » : choix du don). */
public record OpenScreenPayload(String screen) implements CustomPacketPayload {
    public static final Type<OpenScreenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "open_screen"));

    public static final StreamCodec<ByteBuf, OpenScreenPayload> STREAM_CODEC = ByteBufCodecs.STRING_UTF8.map(OpenScreenPayload::new, OpenScreenPayload::screen);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
