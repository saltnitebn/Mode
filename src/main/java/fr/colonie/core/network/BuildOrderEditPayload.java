package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client → serveur : modifier les ordres du bâtisseur (0 ajouter, 1 retirer, 2 monter, 3 annuler le chantier). */
public record BuildOrderEditPayload(int entityId, int op, int index, String spec, int count)
        implements CustomPacketPayload {

    /** « genre|métier|placement ». */
    public static String spec(String kind, String job, String placement) {
        return kind + "|" + job + "|" + placement;
    }

    public String part(int i) {
        String[] a = spec.split("\\|", -1);
        return i < a.length ? a[i] : "";
    }
    public static final Type<BuildOrderEditPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "build_order_edit"));

    public static final StreamCodec<ByteBuf, BuildOrderEditPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, BuildOrderEditPayload::entityId,
            ByteBufCodecs.VAR_INT, BuildOrderEditPayload::op,
            ByteBufCodecs.VAR_INT, BuildOrderEditPayload::index,
            ByteBufCodecs.STRING_UTF8, BuildOrderEditPayload::spec,
            ByteBufCodecs.VAR_INT, BuildOrderEditPayload::count,
            BuildOrderEditPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
