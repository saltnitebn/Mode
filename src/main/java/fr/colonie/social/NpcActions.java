package fr.colonie.social;

import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.colony.Nobility;
import fr.colonie.colony.Recruitment;
import fr.colonie.core.network.QuestOffer;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRole;
import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import fr.colonie.population.PopulationService;
import fr.colonie.skills.Skill;
import fr.colonie.world.Site;
import fr.colonie.world.WorldPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Les actions proposées dans la fiche d'un PNJ selon son rôle : adhérer à une guilde, partir en caravane,
 * recruter un aventurier, prêter serment, demander l'adoubement, protéger un village…
 */
public final class NpcActions {
    private NpcActions() {}

    public static final String PREFIX = "action:";
    public static final int HIRE_COST = 10;
    public static final int HIRE_RANK = 1;
    public static final int HIRE_TRUST = 60;

    private static QuestOffer action(String id, Component title, Component tooltip) {
        return new QuestOffer(PREFIX + id, title, tooltip, QuestOffer.ACTION);
    }

    public static List<QuestOffer> list(ServerPlayer p, ColonistEntity npc) {
        List<QuestOffer> out = new ArrayList<>();
        NpcRole role = npc.record().role();
        PlayerProfile prof = PlayerData.get(p);
        int guild = Guilds.guildOf(role);
        if (guild >= 0) {
            if (!prof.guildMember(guild)) {
                out.add(action("join", Component.translatable("action.colonie.join", Guilds.name(guild)),
                        Component.translatable("action.colonie.join.tip", Guilds.JOIN_COST)));
            } else {
                int rank = Guilds.rank(prof, guild);
                Component rankLine = Component.translatable("action.colonie.rank_tip", Guilds.rankName(guild, rank), prof.guildPoints(guild));
                if (guild == Guilds.MERCHANT) {
                    out.addAll(caravans(p, npc, rank, rankLine));
                    out.add(action("shop_info", Component.translatable("action.colonie.shop_info"), Component.translatable("action.colonie.shop_info.tip")));
                }
                else {
                    out.addAll(adventurer(p, npc, prof));
                    out.addAll(Contracts.actions(p, npc)); // le tableau des contrats des habitants
                    out.addAll(escorts(p, npc));
                    out.add(action("hire", Component.translatable("action.colonie.hire", HIRE_COST),
                            Component.translatable("action.colonie.hire.tip", Guilds.rankName(guild, HIRE_RANK), HIRE_TRUST)));
                }
            }
        }
        if (fr.colonie.player.Party.isMember(p, npc)) {
            out.add(action("party_leave", Component.translatable("action.colonie.party_leave"), Component.translatable("action.colonie.party_leave.tip")));
        } else if (role == NpcRole.NONE && fr.colonie.player.Party.canInvite(p, npc)) {
            out.add(action("party_invite", Component.translatable("action.colonie.party_invite"),
                    Component.translatable("action.colonie.party_invite.tip", prof.party().size(), fr.colonie.player.Party.MAX)));
        }
        out.addAll(Commerce.actions(p, npc));
        out.addAll(Bank.actions(p, npc));
        out.addAll(Ambitions.actions(p, npc));
        out.addAll(fr.colonie.player.Justice.actions(p, npc));
        out.addAll(fr.colonie.player.Bounties.actions(p, npc));
        out.addAll(fr.colonie.world.Bandits.actions(p, npc));
        out.addAll(fr.colonie.transport.Coaches.actions(p, npc));
        out.addAll(fr.colonie.politics.Politics.actions(p, npc));
        if (npc.record().job() == fr.colonie.colony.JobType.BUILDER) {
            ColonyData.Colony c = npc.colony();
            if (c != null && c.isLord(p.getUUID())) {
                out.add(action("orders", Component.translatable("action.colonie.orders"), Component.translatable("action.colonie.orders.tip")));
            }
        }
        if (role == NpcRole.LORD) {
            ColonyData.Colony mine = Recruitment.colonyOf(p.serverLevel(), p);
            if (mine != null && mine.founded) {
                if (Vassalage.isVassalOf(p, npc)) {
                    if (mine.grantedTitle < Nobility.Title.CHEVALIER.ordinal()) {
                        out.add(action("knight", Component.translatable("action.colonie.knight"),
                                Component.translatable("action.colonie.title.tip", Vassalage.TRUST_KNIGHT, Vassalage.QUESTS_KNIGHT,
                                        Vassalage.lordQuestsDone(p))));
                    } else if (mine.grantedTitle < Nobility.Title.BARON.ordinal()) {
                        out.add(action("barony", Component.translatable("action.colonie.barony"),
                                Component.translatable("action.colonie.title.tip", Vassalage.TRUST_BARONY, Vassalage.QUESTS_BARONY,
                                        Vassalage.lordQuestsDone(p))));
                    }
                    out.add(action("break", Component.translatable("action.colonie.break"), Component.translatable("action.colonie.break.tip")));
                } else if (mine.suzerain == null) {
                    out.add(action("swear", Component.translatable("action.colonie.swear"),
                            Component.translatable("action.colonie.swear.tip", Vassalage.TRUST_SWEAR)));
                }
            }
        }
        if (role == NpcRole.LORD && npc.colony() != null && !Vassalage.isVassalOf(p, npc)) {
            // l'aventurier qui a fait ses preuves peut être anobli, colonie ou pas
            if (prof.noble() < Nobility.Title.CHEVALIER.ordinal()) {
                out.add(action("honor_knight", Component.translatable("action.colonie.honor_knight"), Vassalage.honorTip(p, npc, false)));
            } else if (prof.noble() < Nobility.Title.BARON.ordinal()) {
                out.add(action("honor_baron", Component.translatable("action.colonie.honor_baron"), Vassalage.honorTip(p, npc, true)));
            }
        }
        if (role == NpcRole.CHEF) {
            ColonyData.Colony village = npc.colony();
            ColonyData.Colony mine = Recruitment.colonyOf(p.serverLevel(), p);
            if (village != null && mine != null && mine.hall.equals(village.suzerain)) {
                out.add(action("release", Component.translatable("action.colonie.release"), Component.translatable("action.colonie.release.tip")));
            } else if (village != null && Vassalage.canProtect(p, village)) {
                out.add(action("protect", Component.translatable("action.colonie.protect"),
                        Component.translatable("action.colonie.protect.tip", Vassalage.REPUTATION_PROTECT)));
            }
        }
        return out;
    }

    private static List<QuestOffer> caravans(ServerPlayer p, ColonistEntity npc, int rank, Component rankLine) {
        ServerLevel level = p.serverLevel();
        WorldPlan plan = WorldPlan.get(level);
        PlayerProfile prof = PlayerData.get(p);
        Site here = plan.byHall(npc.getTownHall());
        List<Site> dest = new ArrayList<>();
        for (Site s : plan.sites()) {
            if (s == here || !s.kind.populated || !prof.discovered().contains(s.id)) continue;
            dest.add(s);
        }
        dest.sort(Comparator.comparingDouble(s -> s.center.distSqr(npc.blockPosition())));
        List<QuestOffer> out = new ArrayList<>();
        for (Site s : dest.subList(0, Math.min(5, dest.size()))) {
            int cost = caravanCost(npc.blockPosition(), s, rank);
            out.add(action("caravan:" + s.id, Component.translatable("action.colonie.caravan", s.name, cost),
                    Component.translatable("action.colonie.caravan.tip", (int) Math.sqrt(s.center.distSqr(npc.blockPosition())))
                            .append("\n").append(rankLine)));
        }
        if (out.isEmpty()) {
            out.add(action("none", Component.translatable("action.colonie.caravan_none"), rankLine));
        }
        return out;
    }

    /** Les contrats d'escorte affichés par les marchands de passage dans la ville de ce maître de guilde. */
    private static List<QuestOffer> escorts(ServerPlayer p, ColonistEntity master) {
        ServerLevel level = p.serverLevel();
        WorldPlan plan = WorldPlan.get(level);
        List<QuestOffer> out = new ArrayList<>();
        for (fr.colonie.world.Caravans.Caravan c : fr.colonie.world.Caravans.get(level).contractsAt(master.getTownHall(), plan)) {
            Site dest = plan.byId(c.dest());
            out.add(action("escort:" + c.id, Component.translatable("action.colonie.escort", dest == null ? "?" : dest.name, c.reward()),
                    Component.translatable("action.colonie.escort.tip", fr.colonie.world.Caravans.describe(level, c), (int) c.total(), c.reward())));
        }
        return out;
    }

    static int caravanCost(BlockPos from, Site to, int rank) {
        return Math.max(1, (int) (Math.sqrt(to.center.distSqr(from)) / 150) + 1 - rank);
    }

    public static void handle(ServerPlayer p, ColonistEntity npc, String id) {
        String a = id.substring(PREFIX.length());
        NpcRole role = npc.record().role();
        int guild = Guilds.guildOf(role);
        PlayerProfile prof = PlayerData.get(p);
        ServerLevel level = p.serverLevel();
        if (Commerce.handle(p, npc, a) || Bank.handle(p, npc, a) || Ambitions.handle(p, npc, a) || fr.colonie.player.Justice.handle(p, npc, a) || fr.colonie.player.Bounties.handle(p, npc, a)
                || fr.colonie.world.Bandits.handle(p, npc, a) || fr.colonie.transport.Coaches.handle(p, npc, a)
                || Contracts.handle(p, npc, a) || fr.colonie.politics.Politics.handle(p, npc, a)) return;
        if (a.equals("party_invite")) {
            fr.colonie.player.Party.invite(p, npc);
            return;
        }
        if (a.equals("party_leave")) {
            fr.colonie.player.Party.dismiss(p, npc.record());
            return;
        }
        if (a.equals("orders") && npc.record().job() == fr.colonie.colony.JobType.BUILDER) {
            ColonyData.Colony c = npc.colony();
            if (c != null && c.isLord(p.getUUID())) fr.colonie.construction.OrdersUi.open(p, npc);
            return;
        }
        if (a.equals("join") && guild >= 0 && !prof.guildMember(guild)) {
            if (!Guilds.pay(p, Guilds.JOIN_COST)) return;
            prof.setGuildMember(guild, true);
            prof.markDirty();
            p.sendSystemMessage(Component.translatable("msg.colonie.guild_joined", Guilds.name(guild), Guilds.rankName(guild, 0))
                    .withStyle(ChatFormatting.GOLD));
            if (guild == Guilds.ADVENTURER) {
                prof.setAdvRank(0);
                GuildCard.give(p);
                p.sendSystemMessage(Component.translatable("msg.colonie.card_given").withStyle(ChatFormatting.YELLOW));
                fr.colonie.player.Status.notice(p, Component.translatable("status.colonie.rank_up", Guilds.letter(0)), true);
            }
            level.playSound(null, npc.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1f, 1f);
        } else if (a.startsWith("caravan:") && guild == Guilds.MERCHANT && prof.guildMember(guild)) {
            Site s = WorldPlan.get(level).byId(Integer.parseInt(a.substring("caravan:".length())));
            if (s == null || !prof.discovered().contains(s.id)) return;
            if (!Guilds.pay(p, caravanCost(npc.blockPosition(), s, Guilds.rank(prof, guild)))) return;
            travel(p, s);
        } else if (a.startsWith("escort:") && guild == Guilds.ADVENTURER && prof.guildMember(guild)) {
            fr.colonie.world.Caravans data = fr.colonie.world.Caravans.get(level);
            fr.colonie.world.Caravans.Caravan c = data.byId(Integer.parseInt(a.substring("escort:".length())));
            if (c != null && data.contractsAt(npc.getTownHall(), WorldPlan.get(level)).contains(c) && data.accept(p, c)) {
                level.playSound(null, npc.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1f, 1f);
            }
        } else if (a.equals("exam") && guild == Guilds.ADVENTURER && prof.guildMember(guild)) {
            GuildExam.start(p, npc);
        } else if (a.equals("card") && guild == Guilds.ADVENTURER && prof.guildMember(guild)) {
            GuildCard.give(p);
            p.sendSystemMessage(Component.translatable("msg.colonie.card_given").withStyle(ChatFormatting.YELLOW));
        } else if (a.equals("stones") && guild == Guilds.ADVENTURER && prof.guildMember(guild)) {
            sellStones(p, npc);
        } else if (a.equals("exam_info") && guild == Guilds.ADVENTURER) {
            int r = prof.advRank();
            if (r < Guilds.ADV_MAX) p.sendSystemMessage(Component.translatable("msg.colonie.exam_points", Guilds.letter(r + 1),
                    Guilds.ADV_THRESHOLDS[r + 1] - prof.guildPoints(Guilds.ADVENTURER)).withStyle(ChatFormatting.YELLOW));
        } else if (a.startsWith("locked:") && guild == Guilds.ADVENTURER) {
            p.sendSystemMessage(Component.translatable("msg.colonie.quest_locked", Guilds.letter(prof.advRank() + 1)).withStyle(ChatFormatting.YELLOW));
        } else if (a.equals("shop_info") && guild == Guilds.MERCHANT) {
            p.sendSystemMessage(Component.translatable("msg.colonie.shop_info", PlayerShops.REACH, PlayerShops.MAX_SHOPS).withStyle(ChatFormatting.YELLOW));
            for (PlayerShops.Shop sh : PlayerShops.of(level, p.getUUID())) {
                p.sendSystemMessage(Component.translatable("msg.colonie.shop_line", sh.pos.getX(), sh.pos.getY(), sh.pos.getZ(), sh.sales, sh.earned)
                        .withStyle(ChatFormatting.GOLD));
            }
        } else if (a.equals("mercenary") && guild == Guilds.ADVENTURER && prof.guildMember(guild)) {
            fr.colonie.player.Party.hire(p, npc);
        } else if (a.equals("hire") && guild == Guilds.ADVENTURER && prof.guildMember(guild)) {
            hire(p, npc, prof);
        } else if (role == NpcRole.LORD) {
            switch (a) {
                case "swear" -> Vassalage.swear(p, npc);
                case "break" -> Vassalage.breakOath(p, npc);
                case "knight" -> Vassalage.grantTitle(p, npc, Nobility.Title.CHEVALIER);
                case "barony" -> Vassalage.grantTitle(p, npc, Nobility.Title.BARON);
                case "honor_knight" -> Vassalage.honor(p, npc, false);
                case "honor_baron" -> Vassalage.honor(p, npc, true);
                default -> {
                }
            }
        } else if (role == NpcRole.CHEF) {
            if (a.equals("protect")) Vassalage.protect(p, npc);
            else if (a.equals("release")) Vassalage.release(p, npc);
        }
    }

    /** Guilde des aventuriers : examen de rang, carte de guilde, rachat des pierres magiques, quêtes des rangs au-dessus. */
    private static List<QuestOffer> adventurer(ServerPlayer p, ColonistEntity npc, PlayerProfile prof) {
        List<QuestOffer> out = new ArrayList<>();
        int rank = prof.advRank();
        if (Guilds.examReady(prof) && !GuildExam.running(p)) {
            out.add(action("exam", Component.translatable("action.colonie.exam", Guilds.letter(rank + 1)),
                    Component.translatable("action.colonie.exam.tip", Guilds.letter(rank + 1))));
        } else if (rank < Guilds.ADV_MAX && !GuildExam.running(p)) {
            out.add(action("exam_info", Component.translatable("action.colonie.exam_info", Guilds.letter(rank + 1),
                    prof.guildPoints(Guilds.ADVENTURER), Guilds.ADV_THRESHOLDS[rank + 1]),
                    Component.translatable("action.colonie.exam_info.tip")));
        }
        out.add(action("mercenary", Component.translatable("action.colonie.mercenary", fr.colonie.player.Party.MERC_BASE),
                Component.translatable("action.colonie.mercenary.tip", prof.party().size(), fr.colonie.player.Party.MAX)));
        if (!GuildCard.has(p)) {
            out.add(action("card", Component.translatable("action.colonie.card"), Component.translatable("action.colonie.card.tip")));
        }
        int value = stoneValue(p);
        if (value > 0) {
            out.add(action("stones", Component.translatable("action.colonie.stones", value), Component.translatable("action.colonie.stones.tip")));
        }
        // le tableau : les contrats des rangs au-dessus, qu'on voit sans pouvoir les prendre
        int shown = 0;
        for (fr.colonie.quest.QuestDef def : fr.colonie.quest.QuestLoader.all()) {
            if (shown >= 3) break;
            if (def.giver() != fr.colonie.quest.QuestDef.Giver.ADVENTURER_GUILD || def.minRank() <= rank || def.minRank() > rank + 2) continue;
            out.add(action("locked:" + def.id(), Component.translatable("action.colonie.locked", Guilds.letter(def.minRank()), def.title()),
                    Component.translatable("action.colonie.locked.tip", Guilds.letter(def.minRank()), def.description())));
            shown++;
        }
        return out;
    }

    private static int stoneValue(ServerPlayer p) {
        int v = 0;
        for (ItemStack s : p.getInventory().items) {
            fr.colonie.player.ManaStones.Tier t = fr.colonie.player.ManaStones.tier(s);
            if (t != null) v += t.price * s.getCount();
        }
        return v;
    }

    /** La guilde rachète les pierres magiques, payées par la caisse de la ville (autant qu'elle peut). */
    private static void sellStones(ServerPlayer p, ColonistEntity npc) {
        ColonyData.Colony town = npc.colony();
        long cash = town == null ? 0 : town.treasury;
        int paid = 0, sold = 0;
        var inv = p.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            fr.colonie.player.ManaStones.Tier t = fr.colonie.player.ManaStones.tier(s);
            if (t == null) continue;
            while (!s.isEmpty() && paid + t.price <= cash) {
                s.shrink(1);
                paid += t.price;
                sold++;
            }
        }
        if (sold == 0) {
            p.sendSystemMessage(Component.translatable("msg.colonie.stones_no_cash").withStyle(ChatFormatting.YELLOW));
            return;
        }
        town.treasury -= paid;
        ColonyData.get(p.serverLevel()).markDirty();
        Commerce.give(p, paid);
        p.sendSystemMessage(Component.translatable("msg.colonie.stones_sold", sold, paid).withStyle(ChatFormatting.GREEN));
        p.serverLevel().playSound(null, npc.blockPosition(), SoundEvents.VILLAGER_TRADE, SoundSource.NEUTRAL, 1f, 1f);
        Guilds.addPoints(p, Guilds.ADVENTURER, Math.max(1, paid / 30));
    }

    private static void travel(ServerPlayer p, Site s) {
        ServerLevel level = p.serverLevel();
        fr.colonie.player.Justice.breakPilgrimage(p, "msg.colonie.pilgrim_cart");
        BlockPos spot = safeSpot(level, s.center);
        p.teleportTo(level, spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, p.getYRot(), p.getXRot());
        p.sendSystemMessage(Component.translatable("msg.colonie.caravan_arrived", s.name).withStyle(ChatFormatting.YELLOW));
        level.playSound(null, p.blockPosition(), SoundEvents.HORSE_GALLOP, SoundSource.PLAYERS, 1f, 1f);
    }

    /** Une case de rue dégagée près du centre d'un lieu (pas dans un mur ni sur un toit). */
    public static BlockPos safeSpot(ServerLevel level, BlockPos center) {
        for (int r = 5; r <= 16; r++) {
            for (int a = 0; a < 16; a++) {
                double ang = a * Math.PI / 8;
                int x = center.getX() + (int) Math.round(Math.cos(ang) * r), z = center.getZ() + (int) Math.round(Math.sin(ang) * r);
                level.getChunk(x >> 4, z >> 4);
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos ground = new BlockPos(x, y - 1, z);
                var gs = level.getBlockState(ground);
                boolean street = gs.is(net.minecraft.world.level.block.Blocks.DIRT_PATH) || gs.is(net.minecraft.world.level.block.Blocks.COBBLESTONE)
                        || gs.is(net.minecraft.world.level.block.Blocks.GRAVEL) || gs.is(net.minecraft.world.level.block.Blocks.STONE_BRICKS)
                        || gs.is(net.minecraft.world.level.block.Blocks.SMOOTH_SANDSTONE) || gs.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK);
                if (street && level.getBlockState(ground.above()).isAir() && level.getBlockState(ground.above(2)).isAir()
                        && Math.abs(y - center.getY()) < 6) {
                    return ground.above();
                }
            }
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + 6, center.getZ());
        return new BlockPos(center.getX() + 6, y, center.getZ());
    }

    private static void hire(ServerPlayer p, ColonistEntity master, PlayerProfile prof) {
        ServerLevel level = p.serverLevel();
        int rank = Guilds.rank(prof, Guilds.ADVENTURER);
        int trust = master.record().trust(p.getUUID());
        ColonyData.Colony mine = Recruitment.colonyOf(level, p);
        if (mine == null) {
            p.sendSystemMessage(Component.translatable("msg.colonie.recruit_no_colony"));
            return;
        }
        if (rank < HIRE_RANK || trust < HIRE_TRUST) {
            p.sendSystemMessage(Component.translatable("msg.colonie.hire_refused", Guilds.rankName(Guilds.ADVENTURER, HIRE_RANK),
                    HIRE_TRUST, trust));
            return;
        }
        if (!Guilds.pay(p, HIRE_COST)) return;
        ColonistEntity npc = PopulationService.spawnNewcomer(level, mine);
        if (npc == null) return;
        npc.record().skills().addXp(Skill.COMBAT, 15_000);
        npc.record().skills().addXp(Skill.TIR, 8_000);
        npc.assignJob(JobType.GUARD);
        p.sendSystemMessage(Component.translatable("msg.colonie.hired", npc.record().fullName(), ColonyData.displayName(mine))
                .withStyle(ChatFormatting.GREEN));
    }

    /** Lignes d'état ajoutées à la fiche d'un PNJ à rôle (rang de guilde, vassalité). */
    public static List<Component> infoLines(ServerPlayer p, ColonistEntity npc) {
        List<Component> lines = new ArrayList<>();
        fr.colonie.player.Justice.infoLines(p, npc, lines);
        Ambitions.infoLines(p, npc, lines);
        Bank.infoLines(npc, lines);
        fr.colonie.population.Apprenticeship.infoLines(p, npc, lines);
        NpcRole role = npc.record().role();
        if (role == NpcRole.NONE) return lines;
        lines.add(Component.translatable("npc.colonie.role_line", role.displayName(npc.record().female())).withStyle(ChatFormatting.LIGHT_PURPLE));
        if (npc.record().fightClass() != null) {
            lines.add(Component.translatable("npc.colonie.class_line", npc.record().fightClass().displayName()).withStyle(ChatFormatting.AQUA));
        }
        int guild = Guilds.guildOf(role);
        PlayerProfile prof = PlayerData.get(p);
        if (guild >= 0) {
            lines.add(prof.guildMember(guild)
                    ? Component.translatable("npc.colonie.guild_member", Guilds.rankName(guild, Guilds.rank(prof, guild)), prof.guildPoints(guild))
                    : Component.translatable("npc.colonie.guild_not_member", Guilds.name(guild)));
        }
        if (role == NpcRole.LORD) {
            ColonyData.Colony c = npc.colony();
            if (c != null && c.lordTitle > 0) {
                lines.add(Component.translatable("npc.colonie.lord_title",
                        Nobility.Title.values()[c.lordTitle].displayName(npc.record().female()), ColonyData.ofDomain(c)));
            }
            if (Vassalage.isVassalOf(p, npc)) {
                lines.add(Component.translatable("npc.colonie.your_suzerain", Vassalage.lordQuestsDone(p)).withStyle(ChatFormatting.GOLD));
            }
        }
        return lines;
    }

    /** Utilitaire : ce PNJ propose-t-il des quêtes « de seigneur » à ce joueur ? */
    public static boolean lordQuestsFor(ServerPlayer p, ColonistEntity npc) {
        return npc.record().role() == NpcRole.LORD && Vassalage.isVassalOf(p, npc);
    }
}
