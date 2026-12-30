package fr.colonie.player;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Founding;
import fr.colonie.colony.JobType;
import fr.colonie.colony.Recruitment;
import fr.colonie.core.Reg;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.quest.QuestDef;
import fr.colonie.quest.QuestLoader;
import fr.colonie.quest.QuestLog;
import fr.colonie.quest.QuestService;
import fr.colonie.social.Shops;
import fr.colonie.social.Trades;
import fr.colonie.world.ColonieWorld;
import fr.colonie.world.Site;
import fr.colonie.world.SiteKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Le tutoriel « Premiers pas » : une suite d'étapes affichées en haut à gauche de l'écran, qui avancent toutes
 * seules. D'abord la vie en ville (parler, rendre un service, le marché, la guilde, le journal), avec une flèche
 * vers la personne ou l'endroit à trouver ; ensuite seulement, fonder sa colonie, avec la vraie grille de fabrication.
 * Le serveur suit l'étape et cherche la cible ; le client affiche ({@code TutorialHud}).
 */
public final class Tutorial {
    private Tutorial() {}

    public static final int TALK = 0, ACCEPT = 1, DELIVER = 2, MARKET = 3, GUILD = 4, JOURNAL = 5;
    /** Première étape du second chapitre : fonder sa colonie. */
    public static final int CRAFT_HALL = 6, PLACE_HALL = 7, CRAFT_BUILDER = 8, PLACE_BUILDER = 9, OTHER_HUTS = 10, FOUND = 11, DONE = 12;

    /** L'habitant montré à chaque joueur : on garde le même tant qu'il convient. */
    private static final Map<UUID, UUID> SHOWN = new HashMap<>();

    /** Vérifié une fois par seconde. */
    static void update(ServerPlayer player, PlayerProfile p) {
        int step = p.tutorialStep();
        if (step >= DONE || p.playerClass() == null) return;
        ServerLevel level = player.serverLevel();
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony mine = Recruitment.colonyOf(level, player);
        int huts = mine == null ? 0 : data.hutsOf(mine.hall).size();
        boolean builderHut = mine != null && data.hutsOf(mine.hall).stream().anyMatch(h -> data.jobOf(h) == JobType.BUILDER);
        int before = step;
        // qui se lance tout de suite dans sa colonie n'a pas à finir la visite de la ville
        if (step < CRAFT_HALL && (mine != null || has(player, Reg.TOWN_HALL_ITEM.get()))) step = CRAFT_HALL;
        boolean served = p.questsDone() > 0, busy = !p.quests().active().isEmpty();
        if ((step == TALK || step == ACCEPT) && busy) step = DELIVER;
        if (step <= DELIVER && served) step = MARKET;
        if (step == DELIVER && !busy) step = ACCEPT; // quête abandonnée
        if (step == GUILD && guildMaster(level, player, p, data) == null) step = JOURNAL; // pas de guilde dans ce bourg
        if (step == CRAFT_HALL && (has(player, Reg.TOWN_HALL_ITEM.get()) || mine != null)) step = PLACE_HALL;
        if (step == PLACE_HALL && mine != null) step = CRAFT_BUILDER;
        if (step == CRAFT_BUILDER && (has(player, Reg.HUT_BUILDER_ITEM.get()) || builderHut)) step = PLACE_BUILDER;
        if (step == PLACE_BUILDER && builderHut) step = OTHER_HUTS;
        if (step == OTHER_HUTS && huts >= 2) step = FOUND;
        if (step >= CRAFT_BUILDER && mine != null && mine.founded) step = DONE;
        if (step != before) moveTo(player, p, step);
        if (step == DONE) {
            Status.notice(player, Component.translatable("tuto.colonie.done"), true);
            return;
        }
        p.setTutorialHint(hint(level, player, p, data, mine, step));
    }

    private static void moveTo(ServerPlayer player, PlayerProfile p, int step) {
        boolean forward = step > p.tutorialStep();
        p.setTutorialStep(step);
        if (forward) player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6f, 1.2f);
        if (step == DONE) {
            SHOWN.remove(player.getUUID());
            p.setTutorialHint(new CompoundTag());
        }
    }

    /** Une étape faite par un geste (ouvrir une fiche, un comptoir, le journal). */
    private static void did(ServerPlayer player, int step) {
        PlayerProfile p = PlayerData.get(player);
        if (p.playerClass() != null && p.tutorialStep() == step) moveTo(player, p, step + 1);
    }

    /** Le joueur a ouvert la fiche de cet habitant. */
    public static void sheetOpened(ServerPlayer player, ColonistEntity npc) {
        did(player, TALK);
        NpcRole role = npc.record().role();
        if (role == NpcRole.MERCHANT_MASTER || role == NpcRole.ADVENTURER_MASTER) did(player, GUILD);
    }

    /** Le joueur a ouvert l'écran d'échange d'une échoppe. */
    public static void shopOpened(ServerPlayer player) {
        did(player, MARKET);
    }

    public static void journalOpened(ServerPlayer player) {
        did(player, JOURNAL);
    }

    /** Maj + touche du tutoriel : passer l'étape ; dans le chapitre de la colonie, finir le tutoriel. */
    static void skip(ServerPlayer player) {
        PlayerProfile p = PlayerData.get(player);
        int step = p.tutorialStep();
        if (step >= DONE || p.playerClass() == null) return;
        moveTo(player, p, step >= CRAFT_HALL ? DONE : step <= DELIVER ? MARKET : step + 1);
    }

    // ---------- la cible montrée par la flèche ----------

    private static CompoundTag hint(ServerLevel level, ServerPlayer player, PlayerProfile p, ColonyData data,
                                    @Nullable ColonyData.Colony mine, int step) {
        CompoundTag tag = new CompoundTag();
        if (step == FOUND && mine != null) {
            Founding.Progress f = Founding.progress(level, mine);
            tag.putIntArray("found", new int[]{f.members(), f.membersNeeded(), f.builder() ? 1 : 0, f.provisions(), f.provisionsNeeded()});
            point(tag, mine.hall, Component.literal(ColonyData.displayName(mine)));
        }
        if (step == GUILD) {
            NpcRecord r = guildMaster(level, player, p, data);
            if (r == null) return tag;
            if (level.getEntity(r.id()) instanceof ColonistEntity e && e.isAlive()) show(tag, e);
            else point(tag, r.workplace() != null ? r.workplace() : r.home() != null ? r.home() : r.hall(), Component.literal(r.fullName()));
        } else if (step == JOURNAL) {
            // la grande ville la plus proche, où sont les guildes
            Site city = ColonieWorld.nearest(level, player.blockPosition(), SiteKind.VILLE, false, null);
            if (city != null) point(tag, city.center, Component.literal(city.name));
        } else if (step <= MARKET) {
            if (step == DELIVER && deliver(level, player, p, tag)) return tag;
            ColonyData.Colony town = nearestTown(data, player.blockPosition());
            if (town == null) return tag;
            double r = ColonyData.radius(town.hall) + 12;
            boolean found = town.hall.distSqr(player.blockPosition()) <= r * r
                    && (step == MARKET ? shop(level, player, town, tag) : hungry(level, player, town, tag));
            if (!found) point(tag, town.hall, Component.literal(ColonyData.displayName(town)));
        }
        return tag;
    }

    private static void point(CompoundTag tag, BlockPos at, Component name) {
        tag.putLong("pos", at.asLong());
        tag.putString("name", name.getString());
    }

    private static void show(CompoundTag tag, ColonistEntity npc) {
        point(tag, npc.blockPosition(), Component.literal(npc.record().fullName()));
        npc.addEffect(new MobEffectInstance(MobEffects.GLOWING, 45, 0, false, false));
    }

    @Nullable
    private static ColonyData.Colony nearestTown(ColonyData data, BlockPos from) {
        ColonyData.Colony best = null;
        for (BlockPos hall : data.townHalls()) {
            ColonyData.Colony c = data.colony(hall);
            if (c != null && c.npcOwned && (best == null || hall.distSqr(from) < best.hall.distSqr(from))) best = c;
        }
        return best;
    }

    /** L'habitant le plus proche qui a un service facile à demander (du pain, que tout le monde a au départ). */
    private static boolean hungry(ServerLevel level, ServerPlayer player, ColonyData.Colony town, CompoundTag tag) {
        UUID last = SHOWN.get(player.getUUID());
        if (last != null && level.getEntity(last) instanceof ColonistEntity e && e.isAlive() && e.distanceToSqr(player) < 64 * 64
                && easy(player, e) != null) {
            show(tag, e);
            tag.putString("quest", easy(player, e).title());
            return true;
        }
        List<ColonistEntity> near = level.getEntitiesOfClass(ColonistEntity.class, new AABB(player.blockPosition()).inflate(48, 12, 48),
                e -> e.isAlive() && !e.isChild() && !e.ephemeral() && town.hall.equals(e.getTownHall()));
        near.sort(Comparator.comparingDouble(e -> e.distanceToSqr(player)));
        for (ColonistEntity e : near) {
            QuestDef q = easy(player, e);
            if (q == null) continue;
            SHOWN.put(player.getUUID(), e.getUUID());
            show(tag, e);
            tag.putString("quest", q.title());
            return true;
        }
        return false;
    }

    /** Une quête de cet habitant que le joueur peut rendre tout de suite, avec ce qu'il a dans son sac. */
    @Nullable
    private static QuestDef easy(ServerPlayer player, ColonistEntity npc) {
        for (QuestDef def : QuestService.available(player, npc)) {
            boolean ok = !def.deliverElsewhere();
            for (int i = 0; ok && i < def.objectives().size(); i++) {
                ok = def.objectives().get(i).type() == QuestDef.ObjectiveType.DELIVER && QuestService.status(player, def, null, i).done();
            }
            if (ok) return def;
        }
        return null;
    }

    /** La quête en cours : son titre, si elle est prête, et celui qui l'attend. */
    private static boolean deliver(ServerLevel level, ServerPlayer player, PlayerProfile p, CompoundTag tag) {
        for (QuestLog.Active a : p.quests().active().values()) {
            QuestDef def = QuestLoader.get(a.id);
            if (def == null || a.giver == null) continue;
            tag.putString("quest", def.title());
            tag.putBoolean("ready", QuestService.complete(player, a, def));
            NpcRecord r = NpcRegistry.get(level.getServer()).find(a.giver);
            if (level.getEntity(a.giver) instanceof ColonistEntity e && e.isAlive()) show(tag, e);
            else if (r != null && r.hall() != null) point(tag, r.home() != null ? r.home() : r.hall(), Component.literal(r.fullName()));
            return true;
        }
        return false;
    }

    /** La plus proche d'abord, mais un marchand (il achète et vend un peu de tout) plutôt qu'un artisan. */
    private static double shopRank(ServerPlayer player, NpcRecord r) {
        return Math.sqrt(r.chest().distSqr(player.blockPosition())) + (r.job() == JobType.MERCHANT ? 0 : 1000);
    }

    private static boolean shop(ServerLevel level, ServerPlayer player, ColonyData.Colony town, CompoundTag tag) {
        NpcRecord best = null;
        for (NpcRecord r : Trades.shops(level, town.hall)) {
            if (r.chest() == null || fr.colonie.social.Reputation.refuses(player, r)) continue;
            if (best == null || shopRank(player, r) < shopRank(player, best)) best = r;
        }
        if (best == null) return false;
        BlockPos at = best.chest();
        if (level.isLoaded(at)) {
            BlockPos scale = Shops.scale(level, at);
            if (scale != null) at = scale;
            level.sendParticles(player, ParticleTypes.HAPPY_VILLAGER, true, at.getX() + 0.5, at.getY() + 0.7, at.getZ() + 0.5, 4, 0.25, 0.25, 0.25, 0);
        }
        point(tag, at, Component.literal(best.fullName()));
        return true;
    }

    /** Le maître de guilde de la ville où l'on est (celui des marchands pour un marchand), ou null : les bourgs n'en ont pas. */
    @Nullable
    private static NpcRecord guildMaster(ServerLevel level, ServerPlayer player, PlayerProfile p, ColonyData data) {
        ColonyData.Colony town = nearestTown(data, player.blockPosition());
        if (town == null) return null;
        NpcRole role = p.playerClass() == PlayerClass.MERCHANT ? NpcRole.MERCHANT_MASTER : NpcRole.ADVENTURER_MASTER;
        for (NpcRecord r : WorkSite.members(level, town.hall)) if (r.role() == role) return r;
        return null;
    }

    private static boolean has(ServerPlayer player, Item item) {
        return player.getInventory().contains(new net.minecraft.world.item.ItemStack(item));
    }
}
