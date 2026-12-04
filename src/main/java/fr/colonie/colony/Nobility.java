package fr.colonie.colony;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.player.PlayerEvent;

import java.util.UUID;

/**
 * Renommée et titres. Personne ne naît noble : le seigneur d'une colonie est anobli quand sa colonie
 * est assez renommée et peuplée (quêtes, donjons, taille). Plus tard (phase 6), un suzerain pourra aussi anoblir.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class Nobility {
    private Nobility() {}

    public enum Title {
        CHEF_DE_CAMP("camp_chief", 0, 0, false),
        SEIGNEUR("lord", 0, 0, false),
        CHEVALIER("knight", 100, 8, true),
        BARON("baron", 300, 15, true),
        VICOMTE("viscount", 600, 22, true),
        COMTE("count", 1000, 30, true),
        MARQUIS("marquis", 1800, 45, true),
        DUC("duke", 3000, 60, true);

        public final String id;
        public final long renown;
        public final int population;
        public final boolean noble;

        Title(String id, long renown, int population, boolean noble) {
            this.id = id;
            this.renown = renown;
            this.population = population;
            this.noble = noble;
        }

        public Component displayName() {
            return Component.translatable("title.colonie." + id);
        }

        public Component displayName(boolean female) {
            return Component.translatable("title.colonie." + id + (female ? "_f" : ""));
        }
    }

    public static Title titleOf(ColonyData.Colony c, int population) {
        if (!c.founded) return Title.CHEF_DE_CAMP;
        Title best = Title.SEIGNEUR;
        for (Title t : Title.values()) {
            if (t.noble && c.renown >= t.renown && population >= t.population) best = t;
        }
        // titre accordé par un suzerain (adoubement)
        if (c.grantedTitle > best.ordinal() && c.grantedTitle < Title.values().length) best = Title.values()[c.grantedTitle];
        return best;
    }

    /** Titre d'un joueur : le meilleur parmi ses colonies, ou null s'il n'en a pas. */
    public static Title titleOf(ServerLevel level, UUID player) {
        ColonyData data = ColonyData.get(level);
        Title best = null;
        for (BlockPos hall : data.townHalls()) {
            ColonyData.Colony c = data.colony(hall);
            if (c == null || !player.equals(c.owner)) continue;
            Title t = Title.values()[Math.min(c.titleRank, Title.values().length - 1)];
            if (!c.founded) t = Title.CHEF_DE_CAMP;
            if (best == null || t.ordinal() > best.ordinal()) best = t;
        }
        return best;
    }

    public static void addRenown(ServerLevel level, ColonyData.Colony c, long amount, String reasonKey) {
        if (amount == 0) return;
        c.renown = Math.max(0, c.renown + amount);
        ColonyData.get(level).markDirty();
        fr.colonie.population.PopulationService.tellLord(level.getServer(), c,
                Component.translatable("msg.colonie.renown_gain", amount, Component.translatable(reasonKey), c.renown)
                        .withStyle(ChatFormatting.GOLD));
        update(level, c);
    }

    /** Recalcule le titre du seigneur et annonce une promotion. */
    public static void update(ServerLevel level, ColonyData.Colony c) {
        // le titre reçu en personne (anoblissement pour exploits) vaut pour ses terres
        ServerPlayer owner = c.owner == null ? null : level.getServer().getPlayerList().getPlayer(c.owner);
        if (owner != null && fr.colonie.player.PlayerData.get(owner).noble() > c.grantedTitle) {
            c.grantedTitle = fr.colonie.player.PlayerData.get(owner).noble();
            ColonyData.get(level).markDirty();
        }
        int pop = WorkSite.members(level, c.hall).size();
        Title t = titleOf(c, pop);
        if (t.ordinal() == c.titleRank) return;
        boolean promoted = t.ordinal() > c.titleRank;
        c.titleRank = t.ordinal();
        ColonyData.get(level).markDirty();
        MinecraftServer server = level.getServer();
        ServerPlayer lord = c.owner == null ? null : server.getPlayerList().getPlayer(c.owner);
        if (lord != null) {
            lord.refreshDisplayName();
            lord.refreshTabListName();
            if (promoted && t.noble) {
                server.getPlayerList().broadcastSystemMessage(Component.translatable("msg.colonie.ennobled",
                        lord.getGameProfile().getName(), t.displayName(), ColonyData.displayName(c))
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), false);
                level.playSound(null, lord.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1f, 1f);
            }
        }
    }

    /** Une fois par jour : la taille de la colonie apporte un peu de renommée, et le titre est revu. */
    public static void daily(ServerLevel level, ColonyData.Colony c, int population) {
        if (c.founded && population >= 5) {
            c.renown += population / 5;
            ColonyData.get(level).markDirty();
        }
        update(level, c);
    }

    /** Le titre affiché devant le nom : celui de ses terres, ou celui reçu en personne s'il est plus haut. */
    private static Title shown(ServerLevel level, Player p) {
        Title t = titleOf(level.getServer().overworld(), p.getUUID());
        int personal = fr.colonie.player.PlayerData.get(p).noble();
        if (personal > 0 && (t == null || personal > t.ordinal())) t = Title.values()[Math.min(personal, Title.values().length - 1)];
        return t;
    }

    /** Le titre précède le nom du joueur (chat, liste des joueurs). */
    @SubscribeEvent
    public static void onName(PlayerEvent.NameFormat event) {
        Player p = event.getEntity();
        if (!(p.level() instanceof ServerLevel level)) return;
        Title t = shown(level, p);
        if (t == null || !t.noble) return;
        event.setDisplayname(Component.empty().append(t.displayName().copy().withStyle(ChatFormatting.GOLD))
                .append(" ").append(event.getDisplayname()));
    }

    @SubscribeEvent
    public static void onTabName(PlayerEvent.TabListNameFormat event) {
        Player p = event.getEntity();
        if (!(p.level() instanceof ServerLevel level)) return;
        Title t = shown(level, p);
        if (t == null || !t.noble) return;
        event.setDisplayName(Component.empty().append(t.displayName().copy().withStyle(ChatFormatting.GOLD))
                .append(" ").append(p.getName()));
    }
}
