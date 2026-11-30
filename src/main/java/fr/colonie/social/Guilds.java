package fr.colonie.social;

import fr.colonie.npc.NpcRole;
import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Les deux guildes des grandes villes. Une guilde est une seule organisation avec une maison dans chaque ville :
 * on y adhère une fois, ses contrats ou missions font gagner des points, les points donnent un rang.
 */
public final class Guilds {
    private Guilds() {}

    public static final int MERCHANT = 0;
    public static final int ADVENTURER = 1;
    /** Points nécessaires pour chaque rang (0 à 3). */
    public static final int[] THRESHOLDS = {0, 10, 30, 60};
    public static final int JOIN_COST = 5;

    public static int guildOf(NpcRole role) {
        return role == NpcRole.MERCHANT_MASTER ? MERCHANT : role == NpcRole.ADVENTURER_MASTER ? ADVENTURER : -1;
    }

    public static String key(int guild) {
        return guild == MERCHANT ? "merchant" : "adventurer";
    }

    public static Component name(int guild) {
        return Component.translatable("guild.colonie." + key(guild));
    }

    public static int rank(PlayerProfile p, int guild) {
        int pts = p.guildPoints(guild), r = 0;
        for (int i = 0; i < THRESHOLDS.length; i++) if (pts >= THRESHOLDS[i]) r = i;
        return r;
    }

    public static Component rankName(int guild, int rank) {
        return Component.translatable("guild.colonie." + key(guild) + ".rank" + rank);
    }

    public static void addPoints(ServerPlayer player, int guild, int points) {
        if (points <= 0 || guild < 0) return;
        PlayerProfile p = PlayerData.get(player);
        int before = rank(p, guild);
        p.addGuildPoints(guild, points);
        p.markDirty();
        int after = rank(p, guild);
        player.sendSystemMessage(Component.translatable("msg.colonie.guild_points", points, name(guild), p.guildPoints(guild))
                .withStyle(ChatFormatting.AQUA));
        if (after > before) {
            player.sendSystemMessage(Component.translatable("msg.colonie.guild_rank_up", name(guild), rankName(guild, after))
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1f, 1.4f);
        }
    }

    /** Prend des émeraudes dans l'inventaire (rien en créatif). */
    public static boolean pay(ServerPlayer player, int emeralds) {
        if (player.isCreative() || emeralds <= 0) return true;
        var inv = player.getInventory();
        int have = 0;
        for (ItemStack s : inv.items) if (s.is(Items.EMERALD)) have += s.getCount();
        if (have < emeralds) {
            player.sendSystemMessage(Component.translatable("msg.colonie.not_enough_emeralds", emeralds, have).withStyle(ChatFormatting.RED));
            return false;
        }
        int left = emeralds;
        for (ItemStack s : inv.items) {
            if (left == 0) break;
            if (!s.is(Items.EMERALD)) continue;
            int t = Math.min(left, s.getCount());
            s.shrink(t);
            left -= t;
        }
        return true;
    }
}
