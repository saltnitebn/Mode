package fr.colonie.core.network;

import fr.colonie.ColonieMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Serveur → client : l'écran d'échange d'une échoppe (clic sur la balance du comptoir). Les prix sont calculés par le
 * serveur, qui les recalcule à chaque achat : l'écran ne fait qu'afficher.
 *
 * @param stall  le coffre (ou la table de métier) de l'échoppe
 * @param notice résultat du dernier échange (vide à l'ouverture)
 * @param buys   ce que l'échoppe vend au joueur
 * @param sells  ce qu'elle lui achète, parmi ce qu'il porte
 */
public record TradeScreenPayload(BlockPos stall, Component title, Component status, Component notice,
                                 List<Line> buys, List<Line> sells) implements CustomPacketPayload {
    public static final Type<TradeScreenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "trade_screen"));

    /**
     * Une marchandise. {@code few} : le petit lot proposé (coûte {@code fewPrice} pièces), {@code many} : le grand
     * (0 : pas proposé) ; {@code arg} : ce que l'écran renvoie (l'objet à l'achat, la case du sac à la vente).
     */
    public record Line(ItemStack item, int count, String arg, int few, long fewPrice, int many, long manyPrice) {
        static final StreamCodec<RegistryFriendlyByteBuf, Line> STREAM_CODEC = StreamCodec.of((buf, l) -> {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, l.item);
            buf.writeVarInt(l.count);
            buf.writeUtf(l.arg);
            buf.writeVarInt(l.few);
            buf.writeVarLong(l.fewPrice);
            buf.writeVarInt(l.many);
            buf.writeVarLong(l.manyPrice);
        }, buf -> new Line(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readVarInt(), buf.readUtf(), buf.readVarInt(),
                buf.readVarLong(), buf.readVarInt(), buf.readVarLong()));
    }

    public static final int MAX_LINES = 64;

    private static final StreamCodec<RegistryFriendlyByteBuf, List<Line>> LINES = Line.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_LINES));

    public static final StreamCodec<RegistryFriendlyByteBuf, TradeScreenPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, TradeScreenPayload::stall,
            ComponentSerialization.STREAM_CODEC, TradeScreenPayload::title,
            ComponentSerialization.STREAM_CODEC, TradeScreenPayload::status,
            ComponentSerialization.STREAM_CODEC, TradeScreenPayload::notice,
            LINES, TradeScreenPayload::buys,
            LINES, TradeScreenPayload::sells,
            TradeScreenPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
