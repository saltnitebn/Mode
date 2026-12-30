package fr.colonie.politics;

import fr.colonie.ColonieMod;
import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.Funds;
import fr.colonie.colony.Ranks;
import fr.colonie.core.ColonieConfig;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.player.Party;
import fr.colonie.player.PlayerData;
import fr.colonie.population.PopulationService;
import fr.colonie.social.Commerce;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.world.Caravans;
import fr.colonie.world.Site;
import fr.colonie.world.Wanderers;
import fr.colonie.world.WorldPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * La vie politique, jour après jour : les humeurs entre puissances, les traités, les déclarations de guerre, les
 * batailles et les sièges. Loin des joueurs, la guerre se joue sur le papier, comme les embuscades des brigands ;
 * mais tout y est vrai :
 * <ul>
 *   <li>les soldats sont les gardes, chevaliers et barons des terres de chaque camp ; ceux qui tombent meurent
 *       pour de bon (leur bourse va à leurs héritiers, voir {@code Inheritance}) ;</li>
 *   <li>la solde sort du trésor de la puissance et va dans la bourse des soldats ; les mercenaires sont des
 *       habitants des villes qui ont une guilde des aventuriers, payés de la même façon ; sans solde, ils
 *       désertent ;</li>
 *   <li>une ville assiégée ne reçoit plus ni caravane ni livraison des fermes : elle vit sur son grenier et se
 *       rend quand il est vide ;</li>
 *   <li>le vainqueur prend la mine ou le port disputé (son tribut lui revient), et le pillage ou les réparations
 *       passent d'un trésor à l'autre. Rien ne naît de rien, rien ne se perd.</li>
 * </ul>
 */
public final class Wars {
    private Wars() {
    }

    /** Une puissance s'intéresse aux mines et aux ports à moins de tant de blocs. */
    static final int COVET_RANGE = 900;
    /** Seuils d'humeur. */
    static final int WAR_MOOD = -60, ALLIANCE_MOOD = 60, TRADE_MOOD = 30, RIVAL_MOOD = -40;
    /** Ce qu'il faut au trésor pour entrer en guerre (la solde des premiers jours). */
    static final long WAR_CHEST = 150;
    /** Solde d'un soldat et d'un mercenaire, par jour (en pièces). */
    static final long PAY = 1, MERC_PAY = 3;
    static final int MAX_MERCS = 8, BATTLE_EVERY = 3, MAX_DAYS = 45;
    /** Durée des traités (jours). */
    static final int TRUCE_DAYS = 40, TREATY_DAYS = 60;

    static long today(ServerLevel level) {
        return ColonieCalendar.get(level.getServer()).totalTicks() / ColonieCalendar.TICKS_PER_DAY;
    }

    // ================================================================ chaque jour

    static void daily(ServerLevel level, Diplomacy d, long day) {
        List<ColonyData.Colony> powers = Realms.powers(level);
        meet(level, d, powers);
        moods(level, d, powers, day);
        treaties(level, d, powers, day);
        for (Diplomacy.War w : new ArrayList<>(d.wars)) step(level, d, w, day);
        declarations(level, d, powers, day);
        d.setDirty();
    }

    /** Deux puissances qui se découvrent : une humeur de départ (vieilles querelles, vieilles amitiés). */
    private static void meet(ServerLevel level, Diplomacy d, List<ColonyData.Colony> powers) {
        for (int i = 0; i < powers.size(); i++) {
            for (int j = i + 1; j < powers.size(); j++) {
                Diplomacy.Relation r = d.relation(powers.get(i).hall, powers.get(j).hall);
                if (r.met) continue;
                r.met = true;
                Random rnd = new Random(Diplomacy.key(powers.get(i).hall, powers.get(j).hall).hashCode() * 31L + level.getSeed());
                r.score = rnd.nextInt(61) - 30;
            }
        }
    }

    /**
     * Les humeurs bougent pour de vraies raisons : le commerce rapproche (chaque caravane qui fait la route), la
     * convoitise d'une même mine ou d'un même port oppose, le temps apaise.
     */
    private static void moods(ServerLevel level, Diplomacy d, List<ColonyData.Colony> powers, long day) {
        WorldPlan plan = WorldPlan.get(level);
        // le commerce
        for (Caravans.Caravan c : Caravans.get(level).all()) {
            Site a = plan.byId(c.from), b = plan.byId(c.to);
            if (a == null || b == null) continue;
            BlockPos pa = Realms.sovereign(level, a.hall), pb = Realms.sovereign(level, b.hall);
            if (pa == null || pb == null || pa.equals(pb) || d.between(pa, pb) != null) continue;
            d.add(pa, pb, d.treaty(pa, pb) == Diplomacy.Treaty.COMMERCE ? 2 : 1);
        }
        // la convoitise des ressources rares
        for (Site s : plan.sites()) {
            if (!Realms.prize(s)) continue;
            BlockPos owner = Realms.sovereign(level, s.hall);
            List<BlockPos> covet = new ArrayList<>();
            for (ColonyData.Colony p : powers) {
                if (p.hall.equals(owner)) continue;
                if (p.hall.distSqr(new BlockPos(s.center.getX(), p.hall.getY(), s.center.getZ())) > (double) COVET_RANGE * COVET_RANGE) continue;
                covet.add(p.hall);
            }
            if (owner != null) {
                for (BlockPos p : covet) if (d.treaty(p, owner) == Diplomacy.Treaty.NONE) d.add(p, owner, -1);
            } else {
                for (int i = 0; i < covet.size(); i++)
                    for (int j = i + 1; j < covet.size(); j++)
                        if (d.treaty(covet.get(i), covet.get(j)) == Diplomacy.Treaty.NONE) d.add(covet.get(i), covet.get(j), -1);
            }
        }
        // les alliés se rapprochent ; sans traité, le temps apaise peu à peu
        for (Diplomacy.Relation r : d.relations.values()) {
            if (r.treaty == Diplomacy.Treaty.ALLIANCE) r.score = Math.min(100, r.score + 1);
            else if (r.treaty == Diplomacy.Treaty.NONE && day % 4 == 0 && r.score != 0) r.score -= Integer.signum(r.score);
        }
    }

    /** Les traités arrivent à échéance ; les amis signent un pacte de commerce, ceux qui ont un ennemi commun s'allient. */
    private static void treaties(ServerLevel level, Diplomacy d, List<ColonyData.Colony> powers, long day) {
        for (Diplomacy.Relation r : d.relations.values()) {
            if (r.treaty == Diplomacy.Treaty.NONE || r.until > day) continue;
            boolean keep = (r.treaty == Diplomacy.Treaty.ALLIANCE && r.score >= ALLIANCE_MOOD - 10)
                    || (r.treaty == Diplomacy.Treaty.COMMERCE && r.score >= TRADE_MOOD - 10);
            if (keep) r.until = day + TREATY_DAYS;
            else r.treaty = Diplomacy.Treaty.NONE;
        }
        for (int i = 0; i < powers.size(); i++) {
            for (int j = i + 1; j < powers.size(); j++) {
                ColonyData.Colony a = powers.get(i), b = powers.get(j);
                if (!a.npcOwned || !b.npcOwned) continue; // les joueurs signent eux-mêmes leurs traités
                Diplomacy.Relation r = d.relation(a.hall, b.hall);
                if (r.treaty == Diplomacy.Treaty.TREVE || d.between(a.hall, b.hall) != null) continue;
                if (r.treaty != Diplomacy.Treaty.ALLIANCE && r.score >= ALLIANCE_MOOD && commonFoe(d, powers, a.hall, b.hall)) {
                    d.sign(a.hall, b.hall, Diplomacy.Treaty.ALLIANCE, day + TREATY_DAYS);
                    announce(level, a.hall, b.hall, Component.translatable("politics.colonie.alliance",
                            Realms.name(level, a.hall), Realms.name(level, b.hall)).withStyle(ChatFormatting.AQUA));
                } else if (r.treaty == Diplomacy.Treaty.NONE && r.score >= TRADE_MOOD) {
                    d.sign(a.hall, b.hall, Diplomacy.Treaty.COMMERCE, day + TREATY_DAYS);
                    announce(level, a.hall, b.hall, Component.translatable("politics.colonie.trade_pact",
                            Realms.name(level, a.hall), Realms.name(level, b.hall)).withStyle(ChatFormatting.GREEN));
                }
            }
        }
    }

    private static boolean commonFoe(Diplomacy d, List<ColonyData.Colony> powers, BlockPos a, BlockPos b) {
        for (ColonyData.Colony x : powers) {
            if (x.hall.equals(a) || x.hall.equals(b)) continue;
            if (d.score(a, x.hall) <= RIVAL_MOOD && d.score(b, x.hall) <= RIVAL_MOOD) return true;
        }
        return false;
    }

    // ================================================================ déclarer la guerre

    /** Une puissance qui hait sa voisine, qui convoite sa mine et qui a de quoi payer ses soldats peut lui déclarer la guerre. */
    private static void declarations(ServerLevel level, Diplomacy d, List<ColonyData.Colony> powers, long day) {
        if (d.wars.size() >= ColonieConfig.MAX_WARS.get()) return;
        RandomSource rnd = level.random;
        List<ColonyData.Colony> order = new ArrayList<>(powers);
        Collections.shuffle(order, new Random(rnd.nextLong()));
        WorldPlan plan = WorldPlan.get(level);
        for (ColonyData.Colony a : order) {
            if (!a.npcOwned || a.treasury < WAR_CHEST || !d.warsOf(a.hall).isEmpty()) continue;
            if (rnd.nextFloat() > 0.25f) continue;
            for (Site s : plan.sites()) {
                if (!Realms.prize(s)) continue;
                if (a.hall.distSqr(new BlockPos(s.center.getX(), a.hall.getY(), s.center.getZ())) > (double) COVET_RANGE * COVET_RANGE) continue;
                BlockPos owner = Realms.sovereign(level, s.hall);
                if (a.hall.equals(owner)) continue;
                BlockPos foe = owner != null ? owner : rival(level, d, powers, a.hall, s);
                if (foe == null || !canAttack(level, d, a.hall, foe)) continue;
                declare(level, d, a.hall, foe, s.id, day);
                return;
            }
        }
    }

    /** Pour une mine libre : la puissance la plus détestée qui la convoite aussi. */
    @Nullable
    private static BlockPos rival(ServerLevel level, Diplomacy d, List<ColonyData.Colony> powers, BlockPos a, Site s) {
        BlockPos best = null;
        int worst = 0;
        for (ColonyData.Colony p : powers) {
            if (p.hall.equals(a)) continue;
            if (p.hall.distSqr(new BlockPos(s.center.getX(), p.hall.getY(), s.center.getZ())) > (double) COVET_RANGE * COVET_RANGE) continue;
            int sc = d.score(a, p.hall);
            if (sc < worst) {
                worst = sc;
                best = p.hall;
            }
        }
        return best;
    }

    private static boolean canAttack(ServerLevel level, Diplomacy d, BlockPos a, BlockPos b) {
        if (d.score(a, b) > WAR_MOOD || d.treaty(a, b) != Diplomacy.Treaty.NONE || d.between(a, b) != null) return false;
        ColonyData.Colony cb = ColonyData.get(level).colony(b);
        if (cb == null || (!cb.npcOwned && !ColonieConfig.WARS_ON_PLAYERS.get())) return false;
        double sa = Realms.strength(Realms.army(level, a)), sb = Realms.strength(Realms.army(level, b));
        return sa >= 15 && sa >= sb * 0.9;
    }

    /** La guerre est déclarée : les hérauts partent, les alliés sont appelés. */
    static Diplomacy.War declare(ServerLevel level, Diplomacy d, BlockPos attacker, BlockPos defender, int goal, long day) {
        Diplomacy.War w = d.open(attacker, defender, goal, day);
        d.add(attacker, defender, -20);
        // les alliés de chacun (sauf ceux qui sont alliés des deux)
        for (ColonyData.Colony p : Realms.powers(level)) {
            if (p.hall.equals(attacker) || p.hall.equals(defender)) continue;
            boolean withA = d.treaty(p.hall, attacker) == Diplomacy.Treaty.ALLIANCE;
            boolean withD = d.treaty(p.hall, defender) == Diplomacy.Treaty.ALLIANCE;
            if (withD && !withA) w.defenderAllies.add(p.hall.immutable());
            else if (withA && !withD) w.attackerAllies.add(p.hall.immutable());
        }
        Site target = WorldPlan.get(level).byId(goal);
        w.battlefield = field(level, attacker, target != null ? target.center : defender);
        w.nextBattleDay = day + 2;
        Component goalName = target != null ? Component.literal(target.name) : Component.literal(Realms.name(level, defender));
        Component msg = Component.translatable("politics.colonie.war_declared", Realms.name(level, attacker),
                Realms.name(level, defender), goalName).withStyle(ChatFormatting.RED, ChatFormatting.BOLD);
        announce(level, attacker, defender, msg);
        for (BlockPos ally : w.defenderAllies) announceAt(level, ally, Component.translatable("politics.colonie.ally_joins",
                Realms.name(level, ally), Realms.name(level, defender)).withStyle(ChatFormatting.GOLD));
        for (BlockPos ally : w.attackerAllies) announceAt(level, ally, Component.translatable("politics.colonie.ally_joins",
                Realms.name(level, ally), Realms.name(level, attacker)).withStyle(ChatFormatting.GOLD));
        ColonieMod.LOGGER.info("Guerre {} : {} contre {} (enjeu {})", w.id, Realms.name(level, attacker), Realms.name(level, defender),
                goalName.getString());
        return w;
    }

    /** Le champ de bataille : sur le chemin de l'attaquant vers son but, aux deux tiers. */
    private static BlockPos field(ServerLevel level, BlockPos from, BlockPos to) {
        int x = from.getX() + (to.getX() - from.getX()) * 2 / 3, z = from.getZ() + (to.getZ() - from.getZ()) * 2 / 3;
        return Wanderers.surface(level, x, z);
    }

    // ================================================================ la guerre, jour après jour

    private static void step(ServerLevel level, Diplomacy d, Diplomacy.War w, long day) {
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony ca = data.colony(w.attacker), cd = data.colony(w.defender);
        if (ca == null || cd == null) {
            end(level, d, w, day, null);
            return;
        }
        prune(level, w);
        pay(level, w, ca, true);
        pay(level, w, cd, false);
        if (ca.npcOwned) hire(level, d, w, ca, true);
        if (cd.npcOwned) hire(level, d, w, cd, false);

        List<NpcRecord> armyA = army(level, w, true), armyD = army(level, w, false);
        // une armée dissoute (morte ou partie faute de solde) a perdu
        if (armyA.isEmpty() || w.unpaidA >= 5) {
            defeat(level, d, w, day);
            return;
        }
        if (armyD.isEmpty() || w.unpaidD >= 5) {
            victory(level, d, w, day);
            return;
        }
        if (day - w.startDay > MAX_DAYS) {
            Component msg = Component.translatable("politics.colonie.white_peace", Realms.name(level, w.attacker), Realms.name(level, w.defender))
                    .withStyle(ChatFormatting.YELLOW);
            announce(level, w.attacker, w.defender, msg);
            end(level, d, w, day, null);
            return;
        }
        if (w.siege) {
            w.siegeDays++;
            if (famine(level, w.siegeOf)) {
                victory(level, d, w, day);
                return;
            }
        }
        if (day < w.nextBattleDay) return;
        w.nextBattleDay = day + BATTLE_EVERY;
        boolean won = battle(level, d, w, armyA, armyD);
        w.score = Math.max(-100, Math.min(100, w.score + (won ? 25 : -25)));
        if (w.siege) {
            if (won) {
                victory(level, d, w, day); // l'assaut a pris la ville
                return;
            }
            if (w.score < 20) {
                w.siege = false;
                announceAt(level, w.siegeOf, Component.translatable("politics.colonie.siege_lifted", place(level, w.siegeOf),
                        Realms.name(level, w.attacker)).withStyle(ChatFormatting.GREEN));
                w.siegeOf = null;
                w.siegeDays = 0;
            }
        } else if (w.score >= 50) {
            besiege(level, d, w, day);
        } else if (w.score <= -50) {
            defeat(level, d, w, day);
        }
    }

    /** Les mercenaires morts ou partis, les volontaires qui ne sont plus là. */
    private static void prune(ServerLevel level, Diplomacy.War w) {
        w.mercs.keySet().removeIf(u -> Realms.alive(level, u) == null);
    }

    /** Toute l'armée d'un camp : les terres du chef et de ses alliés, et les mercenaires. */
    static List<NpcRecord> army(ServerLevel level, Diplomacy.War w, boolean attackerSide) {
        List<NpcRecord> out = new ArrayList<>(Realms.army(level, attackerSide ? w.attacker : w.defender));
        for (BlockPos ally : attackerSide ? w.attackerAllies : w.defenderAllies) {
            List<NpcRecord> theirs = Realms.army(level, ally);
            out.addAll(theirs.subList(0, theirs.size() / 2)); // un allié envoie la moitié de ses hommes
        }
        for (Map.Entry<UUID, Boolean> e : w.mercs.entrySet()) {
            if (e.getValue() != attackerSide) continue;
            NpcRecord r = Realms.alive(level, e.getKey());
            if (r != null) out.add(r);
        }
        return out;
    }

    /** La solde du jour : du trésor du chef de camp à la bourse de chaque soldat. Faute d'argent, les mercenaires s'en vont. */
    private static void pay(ServerLevel level, Diplomacy.War w, ColonyData.Colony leader, boolean attackerSide) {
        List<NpcRecord> own = Realms.army(level, leader.hall);
        boolean short_ = false;
        for (NpcRecord r : own) {
            long got = Funds.withdraw(level, leader, null, PAY);
            if (got > 0) r.addCoins(got);
            else short_ = true;
        }
        for (Iterator<Map.Entry<UUID, Boolean>> it = w.mercs.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Boolean> e = it.next();
            if (e.getValue() != attackerSide) continue;
            NpcRecord r = Realms.alive(level, e.getKey());
            if (r == null) {
                it.remove();
                continue;
            }
            long got = Funds.withdraw(level, leader, null, MERC_PAY);
            r.addCoins(got);
            if (got < MERC_PAY) {
                it.remove(); // pas payé, il rentre chez lui
                short_ = true;
                tellPlayerLord(level, leader, Component.translatable("politics.colonie.merc_deserts", r.fullName()).withStyle(ChatFormatting.RED));
            }
        }
        if (attackerSide) w.unpaidA = short_ ? w.unpaidA + 1 : 0;
        else w.unpaidD = short_ ? w.unpaidD + 1 : 0;
    }

    /**
     * Le camp le plus faible engage des mercenaires dans les villes qui ont une guilde des aventuriers (jamais chez
     * l'ennemi) : des habitants sans atelier, payés d'avance avec l'argent du trésor.
     */
    private static void hire(ServerLevel level, Diplomacy d, Diplomacy.War w, ColonyData.Colony leader, boolean attackerSide) {
        double mine = Realms.strength(army(level, w, attackerSide)), theirs = Realms.strength(army(level, w, !attackerSide));
        int hired = 0;
        for (Boolean s : w.mercs.values()) if (s == attackerSide) hired++;
        for (int n = 0; n < 2 && mine < theirs && hired < MAX_MERCS && leader.treasury >= 60; n++) {
            NpcRecord r = recruit(level, d, w, attackerSide ? w.defender : w.attacker);
            if (r == null) return;
            long fee = Funds.withdraw(level, leader, null, Party.mercCost(r));
            r.addCoins(fee);
            w.mercs.put(r.id(), attackerSide);
            mine += Realms.strength(r);
            hired++;
            tellPlayerLord(level, leader, Component.translatable("politics.colonie.merc_hired", r.fullName(), fee).withStyle(ChatFormatting.GRAY));
        }
    }

    /** Un habitant prêt à se louer, dans une ville à guilde qui n'est pas chez l'ennemi. */
    @Nullable
    static NpcRecord recruit(ServerLevel level, Diplomacy d, Diplomacy.War w, BlockPos enemy) {
        WorldPlan plan = WorldPlan.get(level);
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        Boolean enemySide = w.sideOf(enemy);
        Map<BlockPos, Boolean> guild = new java.util.HashMap<>();
        List<NpcRecord> pool = new ArrayList<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() != NpcRecord.Status.VIVANT || r.hall() == null || (r.role() != NpcRole.NONE && r.role() != NpcRole.ADVENTURER)) continue;
            if (r.caravan() != 0 || r.clan() != 0 || r.companion() != null || r.hunting() != null) continue;
            if (r.stage(now) != NpcRecord.LifeStage.ADULTE || r.hut() != null || d.mercenary(r.id())) continue;
            if (r.job() == fr.colonie.colony.JobType.GUARD) continue; // les gardes servent leur ville
            ColonyData.Colony home = ColonyData.get(level).colony(r.hall());
            if (home == null || !home.npcOwned) continue;
            BlockPos sov = Realms.sovereign(level, r.hall());
            if (sov != null && enemySide != null && enemySide.equals(w.sideOf(sov))) continue; // pas chez l'ennemi
            if (!guild.computeIfAbsent(r.hall(), h -> {
                Site s = plan.byHall(h);
                return s != null && Caravans.hasGuild(level, s);
            })) continue;
            pool.add(r);
        }
        if (pool.isEmpty()) return null;
        pool.sort((a, b) -> Integer.compare(Ranks.level(b), Ranks.level(a)));
        return pool.get(0);
    }

    // ================================================================ batailles

    /**
     * Une bataille (sur le papier) : chaque camp pèse ses combattants ; le défenseur d'une ville assiégée se bat
     * derrière ses murs. Les joueurs volontaires présents sur le champ de bataille (ou devant la ville assiégée)
     * comptent, et sont payés par leur camp. Retourne vrai si l'attaquant l'emporte.
     */
    private static boolean battle(ServerLevel level, Diplomacy d, Diplomacy.War w, List<NpcRecord> armyA, List<NpcRecord> armyD) {
        BlockPos where = w.siege && w.siegeOf != null ? w.siegeOf : w.battlefield;
        double a = Realms.strength(armyA), b = Realms.strength(armyD) * (w.siege ? 1.5 : 1.0);
        List<ServerPlayer> heroesA = new ArrayList<>(), heroesD = new ArrayList<>();
        for (Map.Entry<UUID, Boolean> e : w.volunteers.entrySet()) {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(e.getKey());
            if (p == null || p.level() != level || p.blockPosition().distSqr(where) > 128 * 128) continue;
            double s = 10 + 4 * Math.max(0, PlayerData.get(p).advRank()) + p.experienceLevel / 3.0;
            if (e.getValue()) {
                a += s;
                heroesA.add(p);
            } else {
                b += s;
                heroesD.add(p);
            }
        }
        // les seigneurs joueurs qui se battent pour leur propre colonie, s'ils sont là
        for (ServerPlayer p : level.players()) {
            if (p.blockPosition().distSqr(where) > 128 * 128 || w.volunteers.containsKey(p.getUUID())) continue;
            ColonyData.Colony own = fr.colonie.colony.Recruitment.colonyOf(level, p);
            if (own == null) continue;
            BlockPos sov = Realms.sovereign(level, own.hall);
            if (sov == null) continue;
            Boolean side = w.sideOf(sov);
            if (side == null) continue;
            double s = 10 + 4 * Math.max(0, PlayerData.get(p).advRank()) + p.experienceLevel / 3.0;
            if (side) {
                a += s;
                heroesA.add(p);
            } else {
                b += s;
                heroesD.add(p);
            }
        }
        boolean won = level.random.nextDouble() < a / Math.max(1, a + b);
        int lostA = casualties(level, armyA, won ? 0.08 : 0.22);
        int lostD = casualties(level, armyD, won ? 0.22 : 0.08);
        w.deadA += lostA;
        w.deadD += lostD;
        w.battles++;
        for (NpcRecord r : armyA) if (r.status() == NpcRecord.Status.VIVANT) Ranks.fight(r, 40);
        for (NpcRecord r : armyD) if (r.status() == NpcRecord.Status.VIVANT) Ranks.fight(r, 40);
        ColonyData data = ColonyData.get(level);
        reward(level, heroesA, data.colony(w.attacker), won, w.defender);
        reward(level, heroesD, data.colony(w.defender), !won, w.attacker);
        BlockPos winner = won ? w.attacker : w.defender, loser = won ? w.defender : w.attacker;
        Component msg = Component.translatable(w.siege ? "politics.colonie.assault" : "politics.colonie.battle",
                Realms.name(level, winner), Realms.name(level, loser), place(level, where),
                won ? lostA : lostD, won ? lostD : lostA).withStyle(ChatFormatting.GOLD);
        Wanderers.news(level, where, msg);
        tellPlayerLord(level, data.colony(w.attacker), msg);
        tellPlayerLord(level, data.colony(w.defender), msg);
        Site goal = WorldPlan.get(level).byId(w.goal);
        if (!w.siege) w.battlefield = field(level, won ? w.attacker : w.defender, goal != null ? goal.center : w.defender);
        return won;
    }

    /** Une part de l'armée tombe. On choisit d'abord ceux qu'aucun joueur ne voit. */
    private static int casualties(ServerLevel level, List<NpcRecord> army, double share) {
        int n = (int) Math.ceil(army.size() * share * (0.6 + level.random.nextDouble() * 0.8));
        List<NpcRecord> pool = new ArrayList<>(army);
        Collections.shuffle(pool, new Random(level.random.nextLong()));
        int dead = 0;
        for (NpcRecord r : pool) {
            if (dead >= n) break;
            if (r.status() != NpcRecord.Status.VIVANT) continue;
            ColonistEntity body = Wanderers.body(level, r.id());
            if (body != null && !Wanderers.unseen(level, body)) continue;
            if (body != null) body.dieOf("death.colonie.war");
            else PopulationService.onDeath(level, r, "death.colonie.war");
            dead++;
        }
        return dead;
    }

    /** Les volontaires reçoivent leur part, prise au trésor de leur camp (une défaite paie peu). */
    private static void reward(ServerLevel level, List<ServerPlayer> heroes, @Nullable ColonyData.Colony payer, boolean won, BlockPos enemy) {
        ColonyData.Colony foe = ColonyData.get(level).colony(enemy);
        for (ServerPlayer p : heroes) {
            if (payer != null && payer.npcOwned) {
                long want = won ? 20 + 5L * Math.max(0, PlayerData.get(p).advRank()) : 5;
                long got = Funds.withdraw(level, payer, null, want);
                if (got > 0) Commerce.give(p, got);
                payer.addReputation(p.getUUID(), won ? 5 : 2);
                p.sendSystemMessage(Component.translatable(won ? "politics.colonie.hero_won" : "politics.colonie.hero_lost", got)
                        .withStyle(won ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
            }
            if (foe != null) foe.addReputation(p.getUUID(), -10);
        }
        ColonyData.get(level).markDirty();
    }

    // ================================================================ sièges et fin de guerre

    private static void besiege(ServerLevel level, Diplomacy d, Diplomacy.War w, long day) {
        Site goal = WorldPlan.get(level).byId(w.goal);
        BlockPos owner = goal == null ? null : Realms.sovereign(level, goal.hall);
        if (goal != null && owner == null) {
            victory(level, d, w, day); // une mine libre : le vainqueur l'occupe
            return;
        }
        w.siege = true;
        w.siegeDays = 0;
        w.siegeOf = goal != null && w.side(owner, false) ? goal.hall : w.defender;
        w.nextBattleDay = day + BATTLE_EVERY + 2; // on creuse les tranchées avant l'assaut
        announceAt(level, w.siegeOf, Component.translatable("politics.colonie.siege", place(level, w.siegeOf),
                Realms.name(level, w.attacker)).withStyle(ChatFormatting.RED));
        tellPlayerLord(level, ColonyData.get(level).colony(w.defender), Component.translatable("politics.colonie.siege",
                place(level, w.siegeOf), Realms.name(level, w.attacker)).withStyle(ChatFormatting.RED));
    }

    /** La ville assiégée n'a plus de quoi nourrir ses gens deux jours : elle se rend. */
    private static boolean famine(ServerLevel level, @Nullable BlockPos hall) {
        if (hall == null || !level.isLoaded(hall)) return false;
        Container granary = WorkSite.container(level, hall);
        if (granary == null) return false;
        int food = Economy.count(granary, JobRules::isFood);
        return food < WorkSite.members(level, hall).size() * 2;
    }

    /**
     * L'attaquant a gagné : il prend la mine ou le port disputé (ou la ville assiégée devient sa vassale) et en
     * pille le trésor (un quart, qui passe dans le sien).
     */
    private static void victory(ServerLevel level, Diplomacy d, Diplomacy.War w, long day) {
        ColonyData data = ColonyData.get(level);
        WorldPlan plan = WorldPlan.get(level);
        Site goal = plan.byId(w.goal);
        BlockPos taken = w.siegeOf != null ? w.siegeOf : goal != null ? goal.hall : null;
        ColonyData.Colony town = data.colony(taken);
        ColonyData.Colony winner = data.colony(w.attacker);
        long loot = 0;
        if (town != null && winner != null && !town.hall.equals(winner.hall)) {
            if (!town.hall.equals(w.defender) || town.npcOwned) {
                town.suzerain = winner.hall;
                Site ts = plan.byHall(town.hall), ws = plan.byHall(winner.hall);
                if (ts != null) {
                    ts.suzerain = ws != null ? ws.id : -1;
                    plan.markDirty();
                }
            }
            loot = town.treasury / 4;
            town.treasury -= loot;
            winner.treasury += loot;
            data.markDirty();
        }
        Component msg = Component.translatable("politics.colonie.victory", Realms.name(level, w.attacker), Realms.name(level, w.defender),
                town == null ? "?" : ColonyData.displayName(town), loot).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
        announce(level, w.attacker, w.defender, msg);
        end(level, d, w, day, msg);
    }

    /** L'attaquant est repoussé : il paie des réparations au défenseur (un quart de son trésor, au plus 150). */
    private static void defeat(ServerLevel level, Diplomacy d, Diplomacy.War w, long day) {
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony a = data.colony(w.attacker), b = data.colony(w.defender);
        long paid = 0;
        if (a != null && b != null) {
            paid = Math.min(150, a.treasury / 4);
            a.treasury -= paid;
            b.treasury += paid;
            data.markDirty();
        }
        Component msg = Component.translatable("politics.colonie.repelled", Realms.name(level, w.defender), Realms.name(level, w.attacker), paid)
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
        announce(level, w.attacker, w.defender, msg);
        end(level, d, w, day, msg);
    }

    /** Fin de la guerre : une trêve entre tous ceux qui se sont battus, les mercenaires rentrent chez eux. */
    static void end(ServerLevel level, Diplomacy d, Diplomacy.War w, long day, @Nullable Component msg) {
        d.wars.remove(w);
        List<BlockPos> as = new ArrayList<>(w.attackerAllies), ds = new ArrayList<>(w.defenderAllies);
        as.add(w.attacker);
        ds.add(w.defender);
        for (BlockPos x : as) for (BlockPos y : ds) if (!x.equals(y)) d.sign(x, y, Diplomacy.Treaty.TREVE, day + TRUCE_DAYS);
        for (UUID u : w.volunteers.keySet()) {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(u);
            if (p != null && msg != null) p.sendSystemMessage(msg);
        }
        d.setDirty();
    }

    // ================================================================ annonces

    /** Les hérauts crient la nouvelle dans les deux capitales : elle voyage ensuite comme toutes les nouvelles. */
    static void announce(ServerLevel level, BlockPos a, BlockPos b, Component msg) {
        announceAt(level, a, msg);
        announceAt(level, b, msg);
        ColonyData data = ColonyData.get(level);
        tellPlayerLord(level, data.colony(a), msg);
        tellPlayerLord(level, data.colony(b), msg);
    }

    static void announceAt(ServerLevel level, @Nullable BlockPos at, Component msg) {
        if (at != null) Wanderers.news(level, at, msg);
    }

    static void tellPlayerLord(ServerLevel level, @Nullable ColonyData.Colony c, Component msg) {
        if (c != null && !c.npcOwned) PopulationService.tellLord(level.getServer(), c, msg);
    }

    /** « près de Valbrune » : la ville la plus proche d'un endroit. */
    static String place(ServerLevel level, @Nullable BlockPos at) {
        if (at == null) return "?";
        Site best = null;
        double bd = Double.MAX_VALUE;
        for (Site s : WorldPlan.get(level).sites()) {
            double dd = s.center.distSqr(new BlockPos(at.getX(), s.center.getY(), at.getZ()));
            if (dd < bd) {
                bd = dd;
                best = s;
            }
        }
        return best == null ? at.toShortString() : best.name;
    }
}
