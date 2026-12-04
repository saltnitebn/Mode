package fr.colonie.social;

import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * La carte de guilde des aventuriers : nom, classe, rang, points, don et titre écrits dessus. Donnée à
 * l'adhésion (ou redemandée au maître de guilde), mise à jour à chaque nouveau rang. Clic droit : on la montre.
 */
public final class GuildCard {
    private GuildCard() {}

    private static final String KEY = "colonie_guild_card";

    public static boolean isCard(ItemStack s) {
        if (!s.is(Items.PAPER)) return false;
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d != null && d.contains(KEY);
    }

    public static boolean has(ServerPlayer p) {
        for (ItemStack s : p.getInventory().items) if (isCard(s) && owner(s).equals(p.getStringUUID())) return true;
        return isCard(p.getOffhandItem());
    }

    private static String owner(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d == null ? "" : d.copyTag().getString(KEY);
    }

    public static List<Component> lines(ServerPlayer p) {
        PlayerProfile prof = PlayerData.get(p);
        int rank = prof.advRank();
        List<Component> out = new ArrayList<>();
        out.add(Component.translatable("card.colonie.name", p.getGameProfile().getName()).withStyle(ChatFormatting.WHITE));
        out.add(Component.translatable("card.colonie.class",
                prof.playerClass() == null ? Component.literal("—") : prof.playerClass().displayName(), prof.heroLevel()).withStyle(ChatFormatting.GRAY));
        out.add(Component.translatable("card.colonie.rank", Guilds.letter(rank), Guilds.rankName(Guilds.ADVENTURER, rank)).withStyle(ChatFormatting.GOLD));
        out.add(rank < Guilds.ADV_MAX
                ? Component.translatable("card.colonie.points", prof.guildPoints(Guilds.ADVENTURER), Guilds.ADV_THRESHOLDS[rank + 1],
                        Guilds.letter(rank + 1)).withStyle(ChatFormatting.GRAY)
                : Component.translatable("card.colonie.points_max", prof.guildPoints(Guilds.ADVENTURER)).withStyle(ChatFormatting.GRAY));
        if (prof.gift() != null) out.add(Component.translatable("card.colonie.gift", prof.gift().displayName()).withStyle(ChatFormatting.AQUA));
        if (prof.shownTitle() != null) {
            out.add(Component.translatable("card.colonie.title", prof.shownTitle().displayName()).withStyle(ChatFormatting.LIGHT_PURPLE));
        }
        return out;
    }

    public static ItemStack make(ServerPlayer p) {
        ItemStack s = new ItemStack(Items.PAPER);
        int rank = PlayerData.get(p).advRank();
        s.set(DataComponents.CUSTOM_NAME, Component.translatable("card.colonie.item", Guilds.letter(rank))
                .withStyle(rank >= Guilds.ADV_MAX ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GOLD));
        s.set(DataComponents.LORE, new ItemLore(lines(p)));
        CompoundTag tag = new CompoundTag();
        tag.putString(KEY, p.getStringUUID());
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        s.set(DataComponents.MAX_STACK_SIZE, 1);
        s.set(DataComponents.RARITY, rank >= 4 ? Rarity.EPIC : Rarity.RARE);
        return s;
    }

    public static void give(ServerPlayer p) {
        ItemStack card = make(p);
        if (!p.getInventory().add(card)) p.drop(card, false);
    }

    /** Remet à jour les cartes du joueur (après un nouveau rang, un nouveau titre…). */
    public static void refresh(ServerPlayer p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (isCard(s) && owner(s).equals(p.getStringUUID())) inv.setItem(i, make(p));
        }
    }

    /** Clic droit avec la carte : on la montre (à soi, et aux joueurs proches). */
    public static void show(ServerPlayer p, ItemStack card) {
        refresh(p);
        List<Component> lines = lines(p);
        for (ServerPlayer other : p.serverLevel().players()) {
            if (other.distanceToSqr(p) > 8 * 8) continue;
            other.sendSystemMessage(Component.translatable("card.colonie.shown", p.getGameProfile().getName()).withStyle(ChatFormatting.GOLD));
            for (Component c : lines) other.sendSystemMessage(Component.literal("  ").append(c));
        }
    }
}
