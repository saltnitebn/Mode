package fr.colonie.quest;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Founding;
import fr.colonie.colony.Nobility;
import fr.colonie.colony.Recruitment;
import fr.colonie.core.network.QuestOffer;
import fr.colonie.dungeon.DungeonData;
import fr.colonie.dungeon.DungeonDef;
import fr.colonie.dungeon.DungeonLoader;
import fr.colonie.dungeon.DungeonService;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.TrustEvent;
import fr.colonie.player.PlayerData;
import fr.colonie.player.ProfileService;
import fr.colonie.population.PopulationService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.TickEvent.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Les quêtes en jeu. Deux sortes :
 * <ul>
 *   <li><b>quêtes de PNJ</b> : proposées dans la fiche d'un colon (selon son métier et sa confiance),
 *       à lui rendre une fois les objectifs remplis ;</li>
 *   <li><b>objectifs de colonie</b> : donnés automatiquement au seigneur (après la fondation), terminés
 *       automatiquement dès que la colonie remplit les conditions.</li>
 * </ul>
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class QuestService {
    private QuestService() {}

    /** Nombre de quêtes nouvelles qu'un même PNJ propose à la fois. */
    private static final int OFFERS_PER_NPC = 2;

    private static long today(ServerLevel level) {
        return NpcInteractions.today(level);
    }

    private static QuestLog log(ServerPlayer p) {
        return PlayerData.get(p).quests();
    }

    private static void save(ServerPlayer p) {
        PlayerData.get(p).markDirty();
    }

    // ---------------- conditions ----------------

    private static boolean requirementsMet(QuestLog log, QuestDef def, long day) {
        if (log.isActive(def.id())) return false;
        Long done = log.completedDay(def.id());
        if (done != null && (!def.repeatable() || day - done < def.cooldownDays())) return false;
        for (ResourceLocation r : def.requires()) if (!log.isCompleted(r)) return false;
        for (QuestDef.Objective o : def.objectives()) {
            if (o.type() == QuestDef.ObjectiveType.DUNGEON && DungeonLoader.get(o.dungeon()) == null) return false;
        }
        return true;
    }

    /** Quêtes nouvelles qu'un PNJ peut proposer à ce joueur (au plus {@value #OFFERS_PER_NPC}, qui changent chaque semaine). */
    public static List<QuestDef> available(ServerPlayer player, ColonistEntity npc) {
        ServerLevel level = player.serverLevel();
        NpcRecord r = npc.record();
        long now = fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks();
        if (r.stage(now) == NpcRecord.LifeStage.ENFANT || npc.isDowned()) return List.of();
        QuestLog log = log(player);
        long day = today(level);
        int trust = r.trust(player.getUUID());
        ColonyData.Colony colony = npc.colony();
        // qui donne quoi : les maîtres de guilde leurs contrats, le seigneur à ses vassaux, les autres leurs services
        fr.colonie.npc.NpcRole role = r.role();
        QuestDef.Giver kind = switch (role) {
            case MERCHANT_MASTER -> QuestDef.Giver.MERCHANT_GUILD;
            case ADVENTURER_MASTER -> QuestDef.Giver.ADVENTURER_GUILD;
            case LORD -> QuestDef.Giver.LORD;
            default -> QuestDef.Giver.NPC;
        };
        int guild = kind.guild();
        fr.colonie.player.PlayerProfile prof = PlayerData.get(player);
        if (guild >= 0 && !prof.guildMember(guild)) return List.of();
        if (kind == QuestDef.Giver.LORD && !fr.colonie.social.Vassalage.isVassalOf(player, npc)) return List.of();
        int rank = guild >= 0 ? fr.colonie.social.Guilds.rank(prof, guild) : 0;
        List<QuestDef> out = new ArrayList<>();
        for (QuestDef def : QuestLoader.all()) {
            if (def.giver() != kind) continue;
            if (guild >= 0 && def.minRank() > rank) continue;
            if (kind == QuestDef.Giver.NPC && def.job() != null && def.job() != r.job()) continue;
            if (trust < def.minTrust()) continue;
            if (def.requiresFounded() && (colony == null || !colony.founded)) continue;
            if (!requirementsMet(log, def, day)) continue;
            out.add(def);
        }
        long week = day / 7;
        long seed = npc.getUUID().getLeastSignificantBits() ^ week * 0x9E3779B97F4A7C15L;
        out.sort(Comparator.comparingLong(d -> mix(seed ^ d.id().hashCode())));
        int max = guild >= 0 ? 3 + rank : kind == QuestDef.Giver.LORD ? 3 : OFFERS_PER_NPC;
        return out.size() > max ? out.subList(0, max) : out;
    }

    /** Ce PNJ peut-il recevoir cette quête en cours ? (son donneur, ou tout maître de la même guilde) */
    private static boolean canReceive(ColonistEntity npc, QuestDef def, QuestLog.Active a) {
        if (npc.getUUID().equals(a.giver)) return true;
        fr.colonie.npc.NpcRole role = npc.record().role();
        return (def.giver() == QuestDef.Giver.MERCHANT_GUILD && role == fr.colonie.npc.NpcRole.MERCHANT_MASTER)
                || (def.giver() == QuestDef.Giver.ADVENTURER_GUILD && role == fr.colonie.npc.NpcRole.ADVENTURER_MASTER);
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 33)) * 0xff51afd7ed558ccdL;
        z = (z ^ (z >>> 33)) * 0xc4ceb9fe1a85ec53L;
        return z ^ (z >>> 33);
    }

    /** Titre d'une quête ; celles de la guilde des aventuriers portent leur rang, comme sur un tableau d'affichage. */
    private static Component boardTitle(QuestDef def) {
        if (def.giver() != QuestDef.Giver.ADVENTURER_GUILD) return Component.literal(def.title());
        return Component.literal("[" + fr.colonie.social.Guilds.letter(def.minRank()) + "] " + def.title());
    }

    /** Ce que la fiche du PNJ affiche : quêtes à rendre / en cours auprès de lui, puis quêtes proposées. */
    public static List<QuestOffer> offers(ServerPlayer player, ColonistEntity npc) {
        List<QuestOffer> out = new ArrayList<>();
        for (QuestLog.Active a : log(player).active().values()) {
            QuestDef def = QuestLoader.get(a.id);
            if (def == null || !canReceive(npc, def, a)) continue;
            boolean ready = complete(player, a, def) && !(def.deliverElsewhere() && npc.getTownHall() != null
                    && npc.getTownHall().equals(a.hall));
            out.add(new QuestOffer(def.id().toString(), boardTitle(def), tooltip(player, def, a),
                    ready ? QuestOffer.READY : QuestOffer.IN_PROGRESS));
        }
        for (QuestDef def : available(player, npc)) {
            out.add(new QuestOffer(def.id().toString(), boardTitle(def), tooltip(player, def, null), QuestOffer.NEW));
        }
        out.addAll(fr.colonie.social.NpcActions.list(player, npc));
        return out;
    }

    private static Component tooltip(ServerPlayer player, QuestDef def, @Nullable QuestLog.Active a) {
        MutableComponent t = Component.literal(def.description()).withStyle(ChatFormatting.GRAY);
        for (int i = 0; i < def.objectives().size(); i++) {
            t.append("\n").append(objectiveLine(player, def, a, i));
        }
        Component rewards = rewardsLine(def.rewards());
        if (rewards != null) t.append("\n").append(rewards);
        return t;
    }

    // ---------------- accepter / rendre ----------------

    public static void accept(ServerPlayer player, ColonistEntity npc, ResourceLocation id) {
        QuestDef def = QuestLoader.get(id);
        if (def == null || available(player, npc).stream().noneMatch(d -> d.id().equals(id))) return;
        QuestLog log = log(player);
        if (log.active().size() >= QuestLog.MAX_ACTIVE) {
            player.sendSystemMessage(Component.translatable("msg.colonie.quest_too_many", QuestLog.MAX_ACTIVE));
            return;
        }
        ServerLevel level = player.serverLevel();
        QuestLog.Active a = new QuestLog.Active(def.id(), def.objectives().size(), npc.getUUID(), npc.getTownHall(), today(level));
        start(player, def, a, npc.blockPosition());
        player.sendSystemMessage(Component.translatable("msg.colonie.quest_accepted", def.title(), npc.record().firstName())
                .withStyle(ChatFormatting.YELLOW));
    }

    /** Démarre une quête (crée son donjon si besoin) et l'inscrit au journal. */
    private static void start(ServerPlayer player, QuestDef def, QuestLog.Active a, BlockPos origin) {
        ServerLevel level = player.serverLevel();
        for (QuestDef.Objective o : def.objectives()) {
            if (o.type() == QuestDef.ObjectiveType.VISIT) {
                fr.colonie.world.SiteKind k = "any".equals(o.site()) ? null : fr.colonie.world.SiteKind.byId(o.site());
                fr.colonie.world.Site target = fr.colonie.world.ColonieWorld.nearest(level, origin, k, true, PlayerData.get(player));
                if (target == null) target = fr.colonie.world.ColonieWorld.nearest(level, origin, k, false, null);
                if (target != null) {
                    a.site = target.id;
                    ItemStack compass = new ItemStack(Items.COMPASS);
                    compass.set(net.minecraft.core.component.DataComponents.LODESTONE_TRACKER, new net.minecraft.world.item.component.LodestoneTracker(
                            java.util.Optional.of(net.minecraft.core.GlobalPos.of(level.dimension(), target.center)), false));
                    compass.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                            Component.translatable("item.colonie.dungeon_compass", target.name).withStyle(ChatFormatting.GOLD));
                    if (!player.addItem(compass)) player.drop(compass, false);
                    player.sendSystemMessage(Component.translatable("msg.colonie.visit_target", target.name,
                            (int) Math.sqrt(target.center.distSqr(player.blockPosition())), direction(player.blockPosition(), target.center))
                            .withStyle(ChatFormatting.GOLD));
                }
                continue;
            }
            if (o.type() != QuestDef.ObjectiveType.DUNGEON) continue;
            DungeonDef dd = DungeonLoader.get(o.dungeon());
            if (dd == null) continue;
            DungeonData.Instance inst = DungeonService.create(level, dd, origin, player.getUUID());
            a.dungeon = inst.id;
            ItemStack compass = DungeonService.compass(level, inst);
            if (!player.addItem(compass)) player.drop(compass, false);
            int dist = (int) Math.sqrt(inst.entrance.distSqr(player.blockPosition()));
            player.sendSystemMessage(Component.translatable("msg.colonie.dungeon_located", inst.name, dist,
                    direction(player.blockPosition(), inst.entrance)).withStyle(ChatFormatting.GOLD));
        }
        log(player).start(a);
        save(player);
        level.playSound(null, player.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1f, 1f);
    }

    public static Component direction(BlockPos from, BlockPos to) {
        double a = Math.toDegrees(Math.atan2(to.getZ() - from.getZ(), to.getX() - from.getX()));
        String[] dirs = {"east", "south_east", "south", "south_west", "west", "north_west", "north", "north_east"};
        int idx = (int) Math.round(((a % 360) + 360) % 360 / 45.0) % 8;
        return Component.translatable("dir.colonie." + dirs[idx]);
    }

    public static void turnIn(ServerPlayer player, ColonistEntity npc, ResourceLocation id) {
        QuestLog log = log(player);
        QuestLog.Active a = log.active().get(id);
        QuestDef def = QuestLoader.get(id);
        if (a == null || def == null || !canReceive(npc, def, a)) return;
        if (def.deliverElsewhere() && npc.getTownHall() != null && npc.getTownHall().equals(a.hall)) {
            player.sendSystemMessage(Component.translatable("msg.colonie.deliver_elsewhere", def.title()));
            return;
        }
        if (!complete(player, a, def)) {
            player.sendSystemMessage(Component.translatable("msg.colonie.quest_not_done", def.title()));
            return;
        }
        // retire les objets livrés
        for (QuestDef.Objective o : def.objectives()) {
            if (o.type() != QuestDef.ObjectiveType.DELIVER) continue;
            int left = o.count();
            var inv = player.getInventory();
            for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
                ItemStack s = inv.getItem(i);
                if (!o.matchesItem(s)) continue;
                int take = Math.min(left, s.getCount());
                s.shrink(take);
                left -= take;
            }
        }
        finish(player, def, a, npc);
    }

    /** Termine la quête et donne les récompenses. */
    private static void finish(ServerPlayer player, QuestDef def, QuestLog.Active a, @Nullable ColonistEntity npc) {
        ServerLevel level = player.serverLevel();
        log(player).complete(def.id(), today(level));
        PlayerData.get(player).addQuestDone();
        fr.colonie.player.Status.checkTitles(player);
        save(player);
        fr.colonie.player.Outlaw.goodDeed(player, 10); // service rendu
        QuestDef.Rewards rw = def.rewards();
        ColonyData.Colony mine = Recruitment.colonyOf(level, player);
        int guild = def.giver().guild();
        int coins = rw.treasury();
        if (guild >= 0) {
            coins = (int) Math.round(coins * (1 + 0.15 * fr.colonie.social.Guilds.rank(PlayerData.get(player), guild)));
            fr.colonie.social.Guilds.addPoints(player, guild, rw.guildPoints());
        }
        if (coins > 0) {
            // la récompense sort de la caisse de celui qui donne la quête (sa ville, sinon sa bourse)
            ColonyData.Colony payerTown = npc != null ? npc.colony() : null;
            long paid = fr.colonie.colony.Funds.withdraw(level, payerTown, npc != null ? npc.record() : null, coins);
            if (paid < coins) {
                player.sendSystemMessage(Component.translatable("msg.colonie.quest_short_pay", paid, coins).withStyle(ChatFormatting.GRAY));
            }
            if (paid > 0 && mine != null) {
                mine.treasury += paid; // versé au trésor de votre colonie
                ColonyData.get(level).markDirty();
            } else if (paid > 0) {
                fr.colonie.colony.Funds.giveCoins(player, paid);
            }
        }
        // les objets aussi sortent d'une vraie réserve : celle de celui qui donne la quête, puis le grenier de sa ville
        for (ItemStack s : rw.items()) {
            ItemStack got = fromStock(level, npc, s);
            if (!got.isEmpty()) give(player, got);
            if (got.getCount() < s.getCount()) {
                player.sendSystemMessage(Component.translatable("msg.colonie.quest_short_items", got.getCount(), s.getCount(),
                        s.getHoverName()).withStyle(ChatFormatting.GRAY));
            }
        }
        if (rw.skill() != null && rw.xp() > 0) ProfileService.grantXp(player, rw.skill(), rw.xp());
        if (npc != null) {
            if (rw.trust() > 0) NpcInteractions.witness(player, npc, npc.record(), TrustEvent.QUETE);
            ColonyData.Colony theirs = npc.colony();
            if (theirs != null && rw.reputation() != 0) {
                theirs.addReputation(player.getUUID(), rw.reputation());
                ColonyData.get(level).markDirty();
            }
        }
        player.sendSystemMessage(Component.translatable("msg.colonie.quest_done", def.title()).withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
        Component rl = rewardsLine(rw);
        if (rl != null) player.sendSystemMessage(rl);
        level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8f, 1.2f);
        if (mine != null && rw.renown() > 0) Nobility.addRenown(level, mine, rw.renown(), "renown.colonie.quest");
        offerColonyQuests(level, player);
    }

    /** Test / administration : donne une quête de la part d'un PNJ, sans vérifier les conditions. */
    public static boolean forceStart(ServerPlayer player, ColonistEntity npc, ResourceLocation id) {
        QuestDef def = QuestLoader.get(id);
        if (def == null || log(player).isActive(id)) return false;
        QuestLog.Active a = new QuestLog.Active(def.id(), def.objectives().size(),
                def.giver() == QuestDef.Giver.NPC ? npc.getUUID() : null, npc.getTownHall(), today(player.serverLevel()));
        start(player, def, a, npc.blockPosition());
        player.sendSystemMessage(Component.translatable("msg.colonie.quest_accepted", def.title(), npc.record().firstName())
                .withStyle(ChatFormatting.YELLOW));
        return true;
    }

    /** Test / administration : termine une quête en cours sans vérifier les objectifs. */
    public static boolean forceComplete(ServerPlayer player, ResourceLocation id) {
        QuestLog.Active a = log(player).active().get(id);
        QuestDef def = QuestLoader.get(id);
        if (a == null || def == null) return false;
        finish(player, def, a, null);
        return true;
    }

    /**
     * Prend la récompense promise dans de vraies réserves : le sac du donneur, son coffre de travail, puis le grenier
     * (hôtel de ville) de sa ville. Ce qui manque n'est pas donné : rien ne naît de rien. Sans donneur (objectifs de la
     * colonie), il n'y a personne pour donner, donc rien.
     */
    private static ItemStack fromStock(ServerLevel level, @Nullable ColonistEntity npc, ItemStack promised) {
        if (npc == null || promised.isEmpty()) return ItemStack.EMPTY;
        int want = promised.getCount();
        java.util.function.Predicate<ItemStack> same = s -> ItemStack.isSameItemSameComponents(s, promised)
                && !fr.colonie.player.Justice.isStolen(s);
        int got = npc.remove(same, want);
        if (got < want) {
            net.minecraft.world.Container chest = fr.colonie.ai.WorkSite.container(level, npc.record().chest());
            if (chest != null) got += fr.colonie.colony.Economy.take(chest, same, want - got).getCount();
        }
        if (got < want && npc.colony() != null) {
            net.minecraft.world.Container granary = fr.colonie.ai.WorkSite.container(level, npc.colony().hall);
            if (granary != null) got += fr.colonie.colony.Economy.take(granary, same, want - got).getCount();
        }
        return got <= 0 ? ItemStack.EMPTY : promised.copyWithCount(got);
    }

    private static void give(ServerPlayer player, ItemStack s) {
        if (!player.addItem(s)) player.drop(s, false);
    }

    public static boolean abandon(ServerPlayer player, ResourceLocation id) {
        QuestLog log = log(player);
        if (!log.isActive(id)) return false;
        QuestDef def = QuestLoader.get(id);
        if (def != null && def.giver() == QuestDef.Giver.COLONY) return false; // les objectifs de colonie restent
        log.abandon(id);
        save(player);
        return true;
    }

    // ---------------- avancement ----------------

    /** Valeur actuelle et cible d'un objectif. */
    public record Status(int current, int needed) {
        public boolean done() {
            return current >= needed;
        }
    }

    public static Status status(ServerPlayer player, QuestDef def, @Nullable QuestLog.Active a, int i) {
        QuestDef.Objective o = def.objectives().get(i);
        ServerLevel level = player.serverLevel();
        return switch (o.type()) {
            case DELIVER -> {
                int n = 0;
                if (def.giver() == QuestDef.Giver.COLONY) {
                    ColonyData.Colony c = colonyFor(level, player, a);
                    Container hall = c == null ? null : WorkSite.container(level, c.hall);
                    if (hall != null) for (int k = 0; k < hall.getContainerSize(); k++) {
                        if (o.matchesItem(hall.getItem(k))) n += hall.getItem(k).getCount();
                    }
                } else {
                    for (ItemStack s : player.getInventory().items) if (o.matchesItem(s)) n += s.getCount();
                }
                yield new Status(Math.min(n, o.count()), o.count());
            }
            case KILL, DUNGEON, VISIT -> new Status(a == null ? 0 : Math.min(a.progress[i], o.count()), o.count());
            case COLONY -> {
                ColonyData.Colony c = colonyFor(level, player, a);
                yield new Status(c == null ? 0 : (int) Math.min(o.count(), stat(level, c, o.stat())), o.count());
            }
        };
    }

    @Nullable
    private static ColonyData.Colony colonyFor(ServerLevel level, ServerPlayer player, @Nullable QuestLog.Active a) {
        if (a != null && a.hall != null) {
            ColonyData.Colony c = ColonyData.get(level).colony(a.hall);
            if (c != null) return c;
        }
        return Recruitment.colonyOf(level, player);
    }

    public static long stat(ServerLevel level, ColonyData.Colony c, QuestDef.ColonyStat stat) {
        return switch (stat) {
            case POPULATION -> WorkSite.members(level, c.hall).size();
            case HOMES -> WorkSite.members(level, c.hall).stream().filter(r -> r.home() != null).count();
            case HUTS -> ColonyData.get(level).hutsOf(c.hall).size();
            case CEMETERY -> c.cemetery != null ? 1 : 0;
            case TREASURY -> c.treasury;
            case FOUNDED -> c.founded ? 1 : 0;
            case RENOWN -> c.renown;
        };
    }

    public static boolean complete(ServerPlayer player, QuestLog.Active a, QuestDef def) {
        for (int i = 0; i < def.objectives().size(); i++) if (!status(player, def, a, i).done()) return false;
        return true;
    }

    @SubscribeEvent
    public static void onKill(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        LivingEntity dead = event.getEntity();
        QuestLog log = log(player);
        boolean changed = false;
        for (QuestLog.Active a : log.active().values()) {
            QuestDef def = QuestLoader.get(a.id);
            if (def == null) continue;
            for (int i = 0; i < def.objectives().size(); i++) {
                QuestDef.Objective o = def.objectives().get(i);
                if (o.type() != QuestDef.ObjectiveType.KILL || a.progress[i] >= o.count() || !o.matchesEntity(dead.getType())) continue;
                a.progress[i]++;
                changed = true;
                player.displayClientMessage(Component.translatable("msg.colonie.quest_progress", def.title(),
                        a.progress[i], o.count(), dead.getType().getDescription()), true);
            }
        }
        if (changed) save(player);
    }

    public static void onDungeonCleared(ServerPlayer player, DungeonData.Instance inst) {
        QuestLog log = log(player);
        boolean changed = false;
        for (QuestLog.Active a : log.active().values()) {
            QuestDef def = QuestLoader.get(a.id);
            if (def == null) continue;
            for (int i = 0; i < def.objectives().size(); i++) {
                QuestDef.Objective o = def.objectives().get(i);
                if (o.type() != QuestDef.ObjectiveType.DUNGEON || !o.dungeon().equals(inst.def)) continue;
                if (a.dungeon != -1 && a.dungeon != inst.id) continue;
                a.progress[i] = 1;
                changed = true;
                player.sendSystemMessage(Component.translatable("msg.colonie.quest_objective_done", def.title()).withStyle(ChatFormatting.YELLOW));
            }
        }
        if (changed) save(player);
    }

    // ---------------- objectifs de colonie ----------------

    /** Donne au seigneur les objectifs de colonie disponibles (enchaînés via « requires »). */
    public static void offerColonyQuests(ServerLevel level, ServerPlayer player) {
        ColonyData.Colony c = Recruitment.colonyOf(level, player);
        if (c == null) return;
        QuestLog log = log(player);
        long day = today(level);
        for (QuestDef def : QuestLoader.all()) {
            if (def.giver() != QuestDef.Giver.COLONY) continue;
            if (def.requiresFounded() && !c.founded) continue;
            if (!requirementsMet(log, def, day) || log.active().size() >= QuestLog.MAX_ACTIVE + 5) continue;
            QuestLog.Active a = new QuestLog.Active(def.id(), def.objectives().size(), null, c.hall, day);
            start(player, def, a, c.hall);
            player.sendSystemMessage(Component.translatable("msg.colonie.colony_objective", def.title(), def.description())
                    .withStyle(ChatFormatting.AQUA));
        }
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.overworld().getGameTime() % 100 != 40) return;
        ServerLevel level = server.overworld();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            QuestLog log = log(p);
            for (QuestLog.Active a : List.copyOf(log.active().values())) {
                QuestDef def = QuestLoader.get(a.id);
                if (def == null) continue;
                if (a.site != -1) visitProgress(p, def, a);
                if (def.giver() == QuestDef.Giver.COLONY && complete(p, a, def)) finish(p, def, a, null);
            }
            if (server.overworld().getGameTime() % 1200 == 40) offerColonyQuests(level, p);
            ColonyData.Colony mine = Recruitment.colonyOf(level, p);
            if (mine != null) Nobility.update(level, mine); // titre à jour (naissances, arrivées, recrutements)
        }
    }

    private static void visitProgress(ServerPlayer p, QuestDef def, QuestLog.Active a) {
        fr.colonie.world.Site s = fr.colonie.world.WorldPlan.get(p.serverLevel()).byId(a.site);
        if (s == null) return;
        double dx = s.center.getX() - p.getX(), dz = s.center.getZ() - p.getZ();
        if (dx * dx + dz * dz > (double) (s.radius() + 8) * (s.radius() + 8)) return;
        for (int i = 0; i < def.objectives().size(); i++) {
            if (def.objectives().get(i).type() == QuestDef.ObjectiveType.VISIT && a.progress[i] == 0) {
                a.progress[i] = 1;
                save(p);
                p.sendSystemMessage(Component.translatable("msg.colonie.quest_objective_done", def.title()).withStyle(ChatFormatting.YELLOW));
            }
        }
    }

    // ---------------- journal ----------------

    /** Journal structuré pour l'écran (touche J). */
    public static fr.colonie.core.network.JournalPayload journalPayload(ServerPlayer player) {
        List<fr.colonie.core.network.JournalPayload.Entry> entries = new ArrayList<>();
        QuestLog log = log(player);
        NpcRegistry reg = NpcRegistry.get(player.server);
        for (Map.Entry<ResourceLocation, QuestLog.Active> e : log.active().entrySet()) {
            QuestDef def = QuestLoader.get(e.getKey());
            if (def == null) continue;
            QuestLog.Active a = e.getValue();
            boolean ready = complete(player, a, def);
            List<Component> lines = new ArrayList<>();
            if (!def.description().isEmpty()) lines.add(Component.literal(def.description()).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
            for (int i = 0; i < def.objectives().size(); i++) lines.add(objectiveLine(player, def, a, i));
            if (a.giver != null) {
                NpcRecord g = reg.find(a.giver);
                lines.add(Component.translatable(ready ? "quest.colonie.return_to_ready" : "quest.colonie.return_to",
                        g == null ? "?" : g.fullName()).withStyle(ChatFormatting.DARK_AQUA));
            } else {
                lines.add(Component.translatable("quest.colonie.colony_auto").withStyle(ChatFormatting.DARK_AQUA));
            }
            if (a.dungeon != -1) {
                DungeonData.Instance inst = DungeonData.get(player.server.overworld()).byId(a.dungeon);
                if (inst != null && !inst.cleared) {
                    int dist = (int) Math.sqrt(inst.entrance.distSqr(player.blockPosition()));
                    lines.add(Component.translatable("quest.colonie.dungeon_where", inst.name, dist,
                            direction(player.blockPosition(), inst.entrance)).withStyle(ChatFormatting.GOLD));
                }
            }
            if (a.site != -1) {
                fr.colonie.world.Site s = fr.colonie.world.WorldPlan.get(player.server.overworld()).byId(a.site);
                if (s != null) lines.add(Component.translatable("quest.colonie.dungeon_where", s.name,
                        (int) Math.sqrt(s.center.distSqr(player.blockPosition())), direction(player.blockPosition(), s.center))
                        .withStyle(ChatFormatting.GOLD));
            }
            if (def.deliverElsewhere()) lines.add(Component.translatable("quest.colonie.deliver_elsewhere").withStyle(ChatFormatting.DARK_AQUA));
            Component rl = rewardsLine(def.rewards());
            if (rl != null) lines.add(rl);
            entries.add(new fr.colonie.core.network.JournalPayload.Entry(def.id().toString(), Component.literal(def.title()), ready,
                    def.giver() != QuestDef.Giver.COLONY, lines));
        }

        List<Component> footer = new ArrayList<>();
        footer.add(Component.translatable("quest.colonie.completed_count", log.completedCount()).withStyle(ChatFormatting.GRAY));
        ServerLevel level = player.serverLevel();
        ColonyData.Colony c = Recruitment.colonyOf(level, player);
        if (c != null) {
            int pop = WorkSite.members(level, c.hall).size();
            Nobility.Title t = Nobility.titleOf(c, pop);
            footer.add(Component.translatable("quest.colonie.title_line", t.displayName(), ColonyData.displayName(c), c.renown)
                    .withStyle(ChatFormatting.GOLD));
            Nobility.Title next = null;
            for (Nobility.Title n : Nobility.Title.values()) if (n.noble && n.ordinal() > t.ordinal()) { next = n; break; }
            if (next != null) footer.add(Component.translatable("quest.colonie.next_title", next.displayName(), next.renown, next.population)
                    .withStyle(ChatFormatting.GRAY));
            if (!c.founded) footer.add(Founding.progress(level, c).describe());
        }
        fr.colonie.player.PlayerProfile prof = PlayerData.get(player);
        for (int g = 0; g < 2; g++) {
            if (!prof.guildMember(g)) continue;
            footer.add(Component.translatable("quest.colonie.guild_line", fr.colonie.social.Guilds.name(g),
                    fr.colonie.social.Guilds.rankName(g, fr.colonie.social.Guilds.rank(prof, g)), prof.guildPoints(g))
                    .withStyle(ChatFormatting.AQUA));
        }
        if (c != null && c.suzerain != null) {
            ColonyData.Colony lord = ColonyData.get(level).colony(c.suzerain);
            if (lord != null) footer.add(Component.translatable("quest.colonie.vassal_line", ColonyData.displayName(lord))
                    .withStyle(ChatFormatting.GOLD));
        }
        return new fr.colonie.core.network.JournalPayload(entries, footer);
    }

    /** Journal en lignes de texte (commande {@code /colonie quete journal}). */
    public static List<Component> journal(ServerPlayer player) {
        fr.colonie.core.network.JournalPayload p = journalPayload(player);
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("quest.colonie.journal").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        if (p.quests().isEmpty()) lines.add(Component.translatable("quest.colonie.journal_empty").withStyle(ChatFormatting.GRAY));
        for (fr.colonie.core.network.JournalPayload.Entry e : p.quests()) {
            lines.add(Component.empty());
            lines.add(Component.literal(e.ready() ? "✔ " : "• ").append(e.title()).withStyle(e.ready() ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
            for (Component l : e.lines()) lines.add(Component.literal("  ").append(l));
        }
        lines.add(Component.empty());
        lines.addAll(p.footer());
        lines.add(Component.translatable("quest.colonie.journal_help").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    private static Component objectiveLine(ServerPlayer player, QuestDef def, @Nullable QuestLog.Active a, int i) {
        QuestDef.Objective o = def.objectives().get(i);
        Status s = status(player, def, a, i);
        String count = s.needed() <= 1 ? "" : " (" + s.current() + "/" + s.needed() + ")";
        return Component.literal(s.done() ? "☑ " : "☐ ").append(o.describe()).append(count)
                .withStyle(s.done() ? ChatFormatting.GREEN : ChatFormatting.WHITE);
    }

    @Nullable
    private static Component rewardsLine(QuestDef.Rewards rw) {
        List<Component> parts = new ArrayList<>();
        if (rw.treasury() > 0) parts.add(Component.translatable("quest.colonie.reward.coins", rw.treasury()));
        for (ItemStack s : rw.items()) parts.add(Component.literal(s.getCount() + " × ").append(s.getHoverName()));
        if (rw.renown() > 0) parts.add(Component.translatable("quest.colonie.reward.renown", rw.renown()));
        if (rw.skill() != null && rw.xp() > 0) parts.add(Component.translatable("quest.colonie.reward.xp", rw.xp(), rw.skill().displayName()));
        if (rw.guildPoints() > 0) parts.add(Component.translatable("quest.colonie.reward.guild", rw.guildPoints()));
        if (parts.isEmpty()) return null;
        MutableComponent line = Component.translatable("quest.colonie.rewards").withStyle(ChatFormatting.GOLD);
        for (int i = 0; i < parts.size(); i++) line.append(i == 0 ? " " : ", ").append(parts.get(i).copy().withStyle(ChatFormatting.WHITE));
        return line;
    }
}
