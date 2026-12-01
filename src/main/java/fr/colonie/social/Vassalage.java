package fr.colonie.social;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Nobility;
import fr.colonie.colony.Recruitment;
import fr.colonie.core.ColonieConfig;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.TrustEvent;
import fr.colonie.population.PopulationService;
import fr.colonie.quest.QuestDef;
import fr.colonie.quest.QuestLoader;
import fr.colonie.player.PlayerData;
import fr.colonie.world.Site;
import fr.colonie.world.WorldPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent.ServerTickEvent;

import javax.annotation.Nullable;

/**
 * Vassalité. Le joueur peut prêter serment à un seigneur PNJ (château) : il lui verse un tribut, reçoit ses
 * quêtes, et peut être adoubé chevalier puis fait baron. Devenu baron, il peut à son tour prendre sous sa
 * protection des villages libres, qui lui versent tribut.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class Vassalage {
    private Vassalage() {}

    public static final int TRUST_SWEAR = 30;
    public static final int TRUST_KNIGHT = 60;
    public static final int TRUST_BARONY = 85;
    public static final int QUESTS_KNIGHT = 3;
    public static final int QUESTS_BARONY = 8;
    public static final int REPUTATION_PROTECT = 50;

    @Nullable
    private static ColonyData.Colony mine(ServerPlayer p) {
        ColonyData.Colony c = Recruitment.colonyOf(p.serverLevel(), p);
        return c != null && c.founded ? c : null;
    }

    public static int lordQuestsDone(ServerPlayer p) {
        var log = PlayerData.get(p).quests();
        int n = 0;
        for (QuestDef d : QuestLoader.all()) if (d.giver() == QuestDef.Giver.LORD && log.isCompleted(d.id())) n++;
        return n;
    }

    public static boolean isVassalOf(ServerPlayer p, ColonistEntity lord) {
        ColonyData.Colony c = mine(p);
        return c != null && lord.getTownHall() != null && lord.getTownHall().equals(c.suzerain);
    }

    // ---------------- serment ----------------

    public static void swear(ServerPlayer p, ColonistEntity lord) {
        ColonyData.Colony c = mine(p);
        ColonyData.Colony domain = lord.colony();
        if (c == null || domain == null) {
            p.sendSystemMessage(Component.translatable("msg.colonie.vassal_need_colony"));
            return;
        }
        if (c.suzerain != null) {
            p.sendSystemMessage(Component.translatable("msg.colonie.vassal_already"));
            return;
        }
        int trust = lord.record().trust(p.getUUID());
        if (trust < TRUST_SWEAR) {
            p.sendSystemMessage(Component.translatable("msg.colonie.vassal_trust", lord.record().fullName(), trust, TRUST_SWEAR));
            return;
        }
        ServerLevel level = p.serverLevel();
        c.suzerain = domain.hall;
        domain.addReputation(p.getUUID(), 10);
        // les villages du domaine apprennent la nouvelle
        for (BlockPos h : ColonyData.get(level).townHalls()) {
            ColonyData.Colony v = ColonyData.get(level).colony(h);
            if (v != null && domain.hall.equals(v.suzerain)) v.addReputation(p.getUUID(), 5);
        }
        ColonyData.get(level).markDirty();
        level.getServer().getPlayerList().broadcastSystemMessage(Component.translatable("msg.colonie.vassal_sworn",
                p.getGameProfile().getName(), ColonyData.displayName(c), lord.record().fullName(), ColonyData.ofDomain(domain))
                .withStyle(ChatFormatting.GOLD), false);
        level.playSound(null, lord.blockPosition(), SoundEvents.BELL_BLOCK, SoundSource.NEUTRAL, 1f, 0.8f);
        fr.colonie.quest.QuestService.offerColonyQuests(level, p);
    }

    public static void breakOath(ServerPlayer p, ColonistEntity lord) {
        ColonyData.Colony c = mine(p);
        ColonyData.Colony domain = lord.colony();
        if (c == null || domain == null || !domain.hall.equals(c.suzerain)) return;
        ServerLevel level = p.serverLevel();
        c.suzerain = null;
        domain.addReputation(p.getUUID(), -30);
        for (BlockPos h : ColonyData.get(level).townHalls()) {
            ColonyData.Colony v = ColonyData.get(level).colony(h);
            if (v != null && domain.hall.equals(v.suzerain)) v.addReputation(p.getUUID(), -15);
        }
        NpcInteractions.witness(p, lord, lord.record(), TrustEvent.ABANDON);
        ColonyData.get(level).markDirty();
        level.getServer().getPlayerList().broadcastSystemMessage(Component.translatable("msg.colonie.vassal_broken",
                p.getGameProfile().getName(), lord.record().fullName()).withStyle(ChatFormatting.RED), false);
    }

    /** Adoubement (chevalier) ou baronnie accordés par le suzerain. */
    public static void grantTitle(ServerPlayer p, ColonistEntity lord, Nobility.Title title) {
        ColonyData.Colony c = mine(p);
        if (c == null || !isVassalOf(p, lord)) return;
        int trust = lord.record().trust(p.getUUID());
        int need = title == Nobility.Title.BARON ? TRUST_BARONY : TRUST_KNIGHT;
        int quests = title == Nobility.Title.BARON ? QUESTS_BARONY : QUESTS_KNIGHT;
        int done = lordQuestsDone(p);
        ServerLevel level = p.serverLevel();
        int pop = fr.colonie.ai.WorkSite.members(level, c.hall).size();
        if (trust < need || done < quests || (title == Nobility.Title.BARON && pop < 10)) {
            p.sendSystemMessage(Component.translatable("msg.colonie.title_refused", lord.record().fullName(), title.displayName(),
                    trust, need, done, quests));
            return;
        }
        if (c.grantedTitle >= title.ordinal()) return;
        c.grantedTitle = title.ordinal();
        ColonyData.get(level).markDirty();
        ColonyData.Colony domain = lord.colony();
        level.getServer().getPlayerList().broadcastSystemMessage(Component.translatable(
                title == Nobility.Title.BARON ? "msg.colonie.made_baron" : "msg.colonie.dubbed",
                p.getGameProfile().getName(), lord.record().fullName(), domain == null ? "?" : ColonyData.ofDomain(domain))
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), false);
        level.playSound(null, lord.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1f, 1f);
        Nobility.update(level, c);
    }

    // ---------------- villages sous la protection du joueur ----------------

    public static boolean canProtect(ServerPlayer p, ColonyData.Colony village) {
        ColonyData.Colony c = mine(p);
        if (c == null || village.suzerain != null || !village.npcOwned) return false;
        WorldPlan plan = WorldPlan.get(p.serverLevel());
        Site s = plan.byId(village.siteId);
        return s != null && (s.kind == fr.colonie.world.SiteKind.VILLAGE || s.kind == fr.colonie.world.SiteKind.PORT
                || s.kind == fr.colonie.world.SiteKind.MINE);
    }

    public static void protect(ServerPlayer p, ColonistEntity chef) {
        ColonyData.Colony village = chef.colony();
        ColonyData.Colony c = mine(p);
        if (village == null || c == null || !canProtect(p, village)) return;
        ServerLevel level = p.serverLevel();
        int pop = fr.colonie.ai.WorkSite.members(level, c.hall).size();
        Nobility.Title t = Nobility.titleOf(c, pop);
        int rep = village.reputationOf(p.getUUID());
        if (t.ordinal() < Nobility.Title.BARON.ordinal() || rep < REPUTATION_PROTECT) {
            p.sendSystemMessage(Component.translatable("msg.colonie.protect_refused", ColonyData.displayName(village),
                    t.displayName(), rep, REPUTATION_PROTECT));
            return;
        }
        village.suzerain = c.hall;
        ColonyData.get(level).markDirty();
        level.getServer().getPlayerList().broadcastSystemMessage(Component.translatable("msg.colonie.village_protected",
                ColonyData.displayName(village), p.getGameProfile().getName()).withStyle(ChatFormatting.GOLD), false);
    }

    public static void release(ServerPlayer p, ColonistEntity chef) {
        ColonyData.Colony village = chef.colony();
        ColonyData.Colony c = mine(p);
        if (village == null || c == null || !c.hall.equals(village.suzerain)) return;
        village.suzerain = null;
        village.addReputation(p.getUUID(), -10);
        ColonyData.get(p.serverLevel()).markDirty();
        p.sendSystemMessage(Component.translatable("msg.colonie.village_released", ColonyData.displayName(village)));
    }

    // ---------------- tribut quotidien ----------------

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        if (level.getGameTime() % 200 != 100) return;
        long day = NpcInteractions.today(level);
        ColonyData data = ColonyData.get(level);
        for (BlockPos hall : data.townHalls()) {
            ColonyData.Colony c = data.colony(hall);
            if (c == null || c.suzerain == null || c.lastTributeDay == day) continue;
            c.lastTributeDay = day;
            ColonyData.Colony lord = data.colony(c.suzerain);
            if (lord == null) {
                c.suzerain = null;
                continue;
            }
            long tribute = (long) Math.floor(c.treasury * ColonieConfig.TRIBUTE_RATE.get());
            if (tribute > 0) {
                c.treasury -= tribute;
                lord.treasury += tribute;
            }
            if (!lord.npcOwned && c.npcOwned) {
                lord.renown += 2; // un village vassal fait la renommée de son seigneur
                PopulationService.tellLord(server, lord, Component.translatable("msg.colonie.tribute_received",
                        ColonyData.displayName(c), tribute).withStyle(ChatFormatting.GOLD));
            }
            if (!c.npcOwned) {
                PopulationService.tellLord(server, c, Component.translatable("msg.colonie.tribute_paid",
                        tribute, ColonyData.displayName(lord)).withStyle(ChatFormatting.GRAY));
            }
            data.markDirty();
        }
    }
}
