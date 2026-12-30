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
 * Serveur → client : le menu de l'hôtel de ville. Le serveur compose tout (lignes et boutons) ; l'écran affiche et
 * renvoie l'action du bouton cliqué ({@link HallActionPayload}).
 *
 * @param title   titre de l'écran, et {@code heading} celui de la liste (l'écran sert aussi au guichet de la banque)
 * @param notice résultat du dernier bouton cliqué (vide à l'ouverture)
 * @param footer boutons du bas (grenier, plans, fonder)
 */
public record HallScreenPayload(BlockPos hall, Component title, Component status, Component notice, Component heading,
                                List<Row> rows, List<Action> footer) implements CustomPacketPayload {
    public static final Type<HallScreenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "hall_screen"));

    /** Un bouton : ce qu'il fait ({@code op}, {@code arg}), son texte et son infobulle (vide : aucune). */
    public record Action(String op, String arg, Component label, Component tip, boolean active) {
        static final StreamCodec<RegistryFriendlyByteBuf, Action> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Action::op, ByteBufCodecs.STRING_UTF8, Action::arg,
                ComponentSerialization.STREAM_CODEC, Action::label, ComponentSerialization.STREAM_CODEC, Action::tip,
                ByteBufCodecs.BOOL, Action::active, Action::new);
    }

    /** Une requête. {@code settled} : déjà satisfaite, on attend seulement que l'habitant vienne se servir. */
    public record Row(ItemStack icon, Component title, Component detail, boolean settled, List<Action> actions) {
        static final StreamCodec<RegistryFriendlyByteBuf, Row> STREAM_CODEC = StreamCodec.composite(
                ItemStack.OPTIONAL_STREAM_CODEC, Row::icon, ComponentSerialization.STREAM_CODEC, Row::title,
                ComponentSerialization.STREAM_CODEC, Row::detail, ByteBufCodecs.BOOL, Row::settled,
                Action.STREAM_CODEC.apply(ByteBufCodecs.list(4)), Row::actions, Row::new);
    }

    /** Au plus autant de lignes dans un message. */
    public static final int MAX_ROWS = 64;

    private static final StreamCodec<RegistryFriendlyByteBuf, List<Row>> ROWS = Row.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_ROWS));
    private static final StreamCodec<RegistryFriendlyByteBuf, List<Action>> ACTIONS = Action.STREAM_CODEC.apply(ByteBufCodecs.list(8));

    public static final StreamCodec<RegistryFriendlyByteBuf, HallScreenPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBlockPos(p.hall);
                ComponentSerialization.STREAM_CODEC.encode(buf, p.title);
                ComponentSerialization.STREAM_CODEC.encode(buf, p.status);
                ComponentSerialization.STREAM_CODEC.encode(buf, p.notice);
                ComponentSerialization.STREAM_CODEC.encode(buf, p.heading);
                ROWS.encode(buf, p.rows);
                ACTIONS.encode(buf, p.footer);
            },
            buf -> new HallScreenPayload(buf.readBlockPos(), ComponentSerialization.STREAM_CODEC.decode(buf),
                    ComponentSerialization.STREAM_CODEC.decode(buf), ComponentSerialization.STREAM_CODEC.decode(buf),
                    ComponentSerialization.STREAM_CODEC.decode(buf), ROWS.decode(buf), ACTIONS.decode(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
