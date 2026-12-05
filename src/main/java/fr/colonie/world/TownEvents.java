package fr.colonie.world;

import fr.colonie.ai.JobRules;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRole;
import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * La vie de tous les jours dans les villes de PNJ, autour du joueur : on l'accueille à son arrivée,
 * on lui parle (nouvelles du marché, du maire, petits soucis du métier), on l'appelle à l'aide,
 * deux voisins se disputent et la garde s'en mêle, un ami lui offre un peu de ce qu'il a.
 * Tout vient des habitants présents et de ce qu'ils possèdent : rien n'apparaît de nulle part.
 */
public final class TownEvents {
    private TownEvents() {}

    /** Prochain événement possible, par joueur (temps du jeu). */
    private static final Map<UUID, Long> NEXT = new HashMap<>();
    /** Accueil en cours : le maire (ou un habitant) vient vers le joueur. */
    private static final Map<UUID, UUID> GREETER = new HashMap<>();
    private static final int JOB_LINES = 3, QUARRELS = 3;

    /** Toutes les 5 secondes. */
    public static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        ColonyData data = ColonyData.get(level);
        long now = level.getGameTime();
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !p.isAlive()) continue;
            BlockPos hall = data.nearestTownHall(p.blockPosition(), 140);
            ColonyData.Colony c = data.colony(hall);
            if (c == null || !c.npcOwned) continue;
            if (Math.sqrt(p.blockPosition().distSqr(c.hall)) > ColonyData.radius(c.hall) + 12) continue;
            PlayerProfile prof = PlayerData.get(p);
            if (!prof.welcomed()) {
                welcome(level, p, prof, c);
                continue;
            }
            guide(level, p, prof, c);
            long next = NEXT.computeIfAbsent(p.getUUID(), k -> now + 1200);
            if (now < next) continue;
            RandomSource rnd = level.random;
            NEXT.put(p.getUUID(), now + 2400 + rnd.nextInt(3600)); // toutes les 2 à 5 minutes
            List<ColonistEntity> near = near(level, p, c, 14);
            if (near.isEmpty()) continue;
            boolean done = fame(p, prof, near, rnd);
            for (int tries = 0; tries < 4 && !done; tries++) {
                done = switch (rnd.nextInt(10)) {
                    case 0, 1, 2, 3 -> rumor(level, p, c, near.get(rnd.nextInt(near.size())), rnd);
                    case 4, 5 -> help(p, near, rnd);
                    case 6, 7 -> quarrel(level, p, c, near, rnd);
                    default -> gift(p, near, rnd);
                };
            }
        }
    }

    /** Habitants adultes de cette ville, près du joueur et qui le voient. */
    private static List<ColonistEntity> near(ServerLevel level, ServerPlayer p, ColonyData.Colony c, int r) {
        return new ArrayList<>(level.getEntitiesOfClass(ColonistEntity.class, new AABB(p.blockPosition()).inflate(r, 6, r),
                e -> e.isAlive() && !e.isChild() && !e.ephemeral() && c.hall.equals(e.getTownHall()) && e.hasLineOfSight(p)
                        && e.record().fence() == false));
    }

    private static void say(ServerPlayer p, ColonistEntity npc, Component text) {
        npc.getLookControl().setLookAt(p, 30f, 30f);
        p.sendSystemMessage(Component.translatable("talk.colonie.says", Component.literal(npc.record().fullName()).withStyle(ChatFormatting.YELLOW), text));
    }

    // ---------- accueil ----------

    /** Le maire vient saluer le nouveau venu et lui dit comment vivre ici. */
    private static void welcome(ServerLevel level, ServerPlayer p, PlayerProfile prof, ColonyData.Colony c) {
        if (prof.playerClass() == null) return; // il choisit encore sa classe
        UUID gid = GREETER.get(p.getUUID());
        ColonistEntity greeter = gid != null && level.getEntity(gid) instanceof ColonistEntity e && e.isAlive() ? e : null;
        if (greeter == null) {
            for (ColonistEntity e : level.getEntitiesOfClass(ColonistEntity.class, new AABB(p.blockPosition()).inflate(64, 16, 64),
                    e -> e.isAlive() && c.hall.equals(e.getTownHall()) && e.record().role() == NpcRole.CHEF)) {
                greeter = e;
            }
            if (greeter == null) {
                List<ColonistEntity> n = near(level, p, c, 20);
                if (n.isEmpty()) return;
                greeter = n.get(0);
            }
            GREETER.put(p.getUUID(), greeter.getUUID());
        }
        if (greeter.distanceToSqr(p) > 16) {
            greeter.getNavigation().moveTo(p, 0.8);
            return;
        }
        greeter.getNavigation().stop();
        GREETER.remove(p.getUUID());
        prof.setWelcomed(true);
        PlayerData.store(p);
        boolean mayor = greeter.record().role() == NpcRole.CHEF;
        if (c.reputationOf(p.getUUID()) <= fr.colonie.social.Reputation.COLD) {
            // on sait ce que vous avez fait ici : pas de bienvenue
            say(p, greeter, Component.translatable("talk.colonie.welcome.cold", ColonyData.displayName(c), greeter.record().firstName()));
            NEXT.put(p.getUUID(), level.getGameTime() + 1800);
            return;
        }
        say(p, greeter, Component.translatable(mayor ? "talk.colonie.welcome.mayor" : "talk.colonie.welcome.someone",
                ColonyData.displayName(c), greeter.record().firstName()));
        p.sendSystemMessage(Component.translatable("talk.colonie.welcome.tip1").withStyle(ChatFormatting.GRAY));
        p.sendSystemMessage(Component.translatable("talk.colonie.welcome.tip2").withStyle(ChatFormatting.GRAY));
        p.sendSystemMessage(Component.translatable("talk.colonie.welcome.tip3").withStyle(ChatFormatting.GRAY));
        fr.colonie.npc.NpcInteractions.chat(p, greeter.record()); // un premier pas vers l'amitié
        NEXT.put(p.getUUID(), level.getGameTime() + 1800);
    }

    /** Villes déjà montrées au marchand (une fois par ville et par partie). */
    private static final Map<UUID, java.util.Set<BlockPos>> GUIDED = new HashMap<>();

    /**
     * Un marchand qui arrive dans une grande ville apprend où se tient la guilde des marchands : on lui dit qui
     * en est le maître, à quelle distance et dans quelle direction, et le maître brille un moment pour qu'il le voie.
     */
    private static void guide(ServerLevel level, ServerPlayer p, PlayerProfile prof, ColonyData.Colony c) {
        if (prof.playerClass() != fr.colonie.player.PlayerClass.MERCHANT) return;
        if (!GUIDED.computeIfAbsent(p.getUUID(), k -> new java.util.HashSet<>()).add(c.hall)) return;
        ColonistEntity master = null;
        for (ColonistEntity e : level.getEntitiesOfClass(ColonistEntity.class, new AABB(c.hall).inflate(160, 40, 160),
                e -> e.isAlive() && c.hall.equals(e.getTownHall()) && e.record().role() == NpcRole.MERCHANT_MASTER)) {
            master = e;
        }
        if (master == null) return;
        int dx = (int) Math.round(master.getX() - p.getX()), dz = (int) Math.round(master.getZ() - p.getZ());
        int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
        String dir = Math.abs(dx) > Math.abs(dz) * 2 ? (dx > 0 ? "east" : "west")
                : Math.abs(dz) > Math.abs(dx) * 2 ? (dz > 0 ? "south" : "north")
                : (dz > 0 ? "south" : "north") + "_" + (dx > 0 ? "east" : "west");
        p.sendSystemMessage(Component.translatable("talk.colonie.guild_here", ColonyData.displayName(c), master.record().fullName(),
                dist, Component.translatable("dir.colonie." + dir)).withStyle(ChatFormatting.GOLD));
        master.addEffect(new MobEffectInstance(MobEffects.GLOWING, 1200, 0, false, false));
    }

    // ---------- les événements ----------

    /** Une nouvelle : le marché, le maire, ou un souci du métier. */
    private static boolean rumor(ServerLevel level, ServerPlayer p, ColonyData.Colony c, ColonistEntity npc, RandomSource rnd) {
        int pick = rnd.nextInt(5);
        if (pick == 0) {
            Component market = Caravans.marketLine(level, c.hall);
            if (!market.getString().isEmpty()) {
                say(p, npc, Component.translatable("talk.colonie.market", market));
                return true;
            }
        }
        if (pick == 2 || pick == 3) {
            // une nouvelle qui court en ville (venue d'ailleurs par les caravanes, ou née ici)
            Component news = fr.colonie.social.SocialLife.tell(level, c.hall, rnd, fr.colonie.social.SocialLife.lastTold(level));
            if (news != null) {
                say(p, npc, news);
                return true;
            }
        }
        if (pick == 1) {
            for (NpcRecord r : fr.colonie.ai.WorkSite.members(level, c.hall)) {
                if (r.role() == NpcRole.CHEF && !r.id().equals(npc.getUUID())) {
                    say(p, npc, Component.translatable("talk.colonie.mayor" + rnd.nextInt(3), r.fullName()));
                    return true;
                }
            }
        }
        JobType job = npc.record().job();
        String id = job == null ? "none" : job.name().toLowerCase(java.util.Locale.ROOT);
        say(p, npc, Component.translatable("talk.colonie.job." + id + rnd.nextInt(JOB_LINES)));
        return true;
    }

    /**
     * La renommée : un aventurier de rang C ou plus se fait remarquer (plus son rang est haut, plus on en parle),
     * un noble aussi.
     */
    private static boolean fame(ServerPlayer p, PlayerProfile prof, List<ColonistEntity> near, RandomSource rnd) {
        int rank = prof.guildMember(fr.colonie.social.Guilds.ADVENTURER) ? prof.advRank() : 0;
        boolean noble = prof.hasTitle(fr.colonie.player.Title.NOBLE);
        if (rank < 3 && !noble) return false;
        if (rnd.nextFloat() >= (rank >= 3 ? 0.15f * (rank - 2) : 0) + (noble ? 0.25f : 0)) return false;
        ColonistEntity npc = near.get(rnd.nextInt(near.size()));
        String key = rank >= 3 && (!noble || rnd.nextBoolean())
                ? "talk.colonie.fame." + fr.colonie.social.Guilds.letter(rank).toLowerCase(java.util.Locale.ROOT) + rnd.nextInt(3)
                : "talk.colonie.fame.noble" + rnd.nextInt(3);
        say(p, npc, Component.translatable(key, p.getGameProfile().getName()));
        if (rank >= 5) npc.getLookControl().setLookAt(p, 30f, 30f);
        return true;
    }

    /** Quelqu'un qui a un service à demander appelle le joueur, et vient vers lui. */
    private static boolean help(ServerPlayer p, List<ColonistEntity> near, RandomSource rnd) {
        java.util.Collections.shuffle(near, new java.util.Random(rnd.nextLong()));
        for (ColonistEntity e : near) {
            if (e.isGuard() || fr.colonie.quest.QuestService.offers(p, e).isEmpty()) continue;
            say(p, e, Component.translatable("talk.colonie.help" + rnd.nextInt(3)));
            e.addEffect(new MobEffectInstance(MobEffects.GLOWING, 600, 0, false, false));
            e.getNavigation().moveTo(p, 0.7);
            return true;
        }
        return false;
    }

    /** Deux voisins se disputent ; un garde, s'il y en a un, vient les calmer. */
    private static boolean quarrel(ServerLevel level, ServerPlayer p, ColonyData.Colony c, List<ColonistEntity> near, RandomSource rnd) {
        ColonistEntity a = null, b = null;
        for (ColonistEntity x : near) {
            if (x.isGuard() || x.record().role() != NpcRole.NONE) continue;
            for (ColonistEntity y : near) {
                if (y == x || y.isGuard() || y.record().role() != NpcRole.NONE || x.distanceToSqr(y) > 64) continue;
                a = x;
                b = y;
            }
        }
        if (a == null) return false;
        int k = rnd.nextInt(QUARRELS);
        a.getLookControl().setLookAt(b, 30f, 30f);
        b.getLookControl().setLookAt(a, 30f, 30f);
        p.sendSystemMessage(Component.translatable("talk.colonie.says", Component.literal(a.record().fullName()).withStyle(ChatFormatting.YELLOW),
                Component.translatable("talk.colonie.quarrel" + k + ".a", b.record().firstName())));
        p.sendSystemMessage(Component.translatable("talk.colonie.says", Component.literal(b.record().fullName()).withStyle(ChatFormatting.YELLOW),
                Component.translatable("talk.colonie.quarrel" + k + ".b", a.record().firstName())));
        for (ColonistEntity e : new ColonistEntity[]{a, b}) {
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER, e.getX(), e.getEyeY() + 0.4, e.getZ(), 3, 0.3, 0.2, 0.3, 0);
            e.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        ColonistEntity finalA = a;
        level.getEntitiesOfClass(ColonistEntity.class, a.getBoundingBox().inflate(28, 8, 28),
                        g -> g.isAlive() && g.isGuard() && c.hall.equals(g.getTownHall()))
                .stream().min(java.util.Comparator.comparingDouble(g -> g.distanceToSqr(finalA))).ifPresent(g -> {
                    g.getNavigation().moveTo(finalA, 0.9);
                    p.sendSystemMessage(Component.translatable("talk.colonie.says",
                            Component.literal(g.record().fullName()).withStyle(ChatFormatting.YELLOW), Component.translatable("talk.colonie.quarrel.guard")));
                });
        return true;
    }

    /** Un habitant qui apprécie le joueur lui offre un peu de ce qu'il a (s'il en a assez pour lui). */
    private static boolean gift(ServerPlayer p, List<ColonistEntity> near, RandomSource rnd) {
        for (ColonistEntity e : near) {
            if (e.record().trust(p.getUUID()) < 10) continue;
            ItemStack spare = spare(e);
            if (spare == null) continue;
            ItemStack one = spare.split(1);
            say(p, e, Component.translatable("talk.colonie.gift" + rnd.nextInt(2), one.getHoverName()));
            if (!p.getInventory().add(one)) p.drop(one, false);
            return true;
        }
        return false;
    }

    /** De quoi donner : de la nourriture dont il a au moins trois, ou un produit de son métier dont il a plus de huit. */
    @Nullable
    private static ItemStack spare(ColonistEntity e) {
        for (int i = 0; i < e.getInventory().getContainerSize(); i++) {
            ItemStack s = e.getInventory().getItem(i);
            if (s.isEmpty() || fr.colonie.player.Justice.isStolen(s)) continue;
            if (JobRules.isFood(s) ? s.getCount() >= 3 : s.getCount() > 8 && !JobRules.keeps(e.record().job(), s)) return s;
        }
        return null;
    }
}
