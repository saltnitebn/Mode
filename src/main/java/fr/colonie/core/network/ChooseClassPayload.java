package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client → serveur : le joueur choisit sa classe (refusé s'il en a déjà une). */
public record ChooseClassPayload(String classId) implements CustomPacketPayload {
    public static final Type<ChooseClassPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "choose_class"));

    public static final StreamCodec<ByteBuf, ChooseClassPayload> STREAM_CODEC = ByteBufCodecs.STRING_UTF8.map(ChooseClassPayload::new, ChooseClassPayload::classId);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
