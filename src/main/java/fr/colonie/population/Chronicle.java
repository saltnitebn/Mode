package fr.colonie.population;

import fr.colonie.ColonieMod;
import fr.colonie.build.Blueprint;
import fr.colonie.build.Placer;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.core.Reg;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * L'histoire d'une ville avant le jour 1. Quand une ville de PNJ est peuplée, on rejoue à grands traits les années
 * qui ont précédé l'arrivée du joueur :
 * <ul>
 *     <li><b>mariages</b> : chaque couple s'est marié il y a quelques années ;</li>
 *     <li><b>naissances</b> : les jeunes couples ont des enfants (de vrais PNJ, qui grandiront) ;</li>
 *     <li><b>familles</b> : les adultes du même nom sont frères et sœurs, les vieux couples ont des enfants établis
 *     ailleurs en ville ;</li>
 *     <li><b>deuils</b> : les parents des adultes, les conjoints des veufs, les enfants perdus en bas âge, une
 *     épidémie qui a marqué la ville ; chacun a sa fiche, sa cause de décès et sa tombe au cimetière ;</li>
 *     <li><b>héritages</b> : une part de la bourse d'un orphelin ou d'un veuf vient du mort, et le fils qui a le même
 *     métier que son père a repris son atelier ;</li>
 *     <li><b>rancunes</b> : quelques familles sont brouillées (héritage, champ, mouton, fiançailles rompues, rixe) ;
 *     elles ne se fréquentent pas et ne se marient pas entre elles ;</li>
 *     <li><b>bâtiments</b> : la fondation, l'église, le cimetière… sont datés dans la chronique de la ville.</li>
 * </ul>
 * <p>Rien ne naît de rien : les enfants n'ont pas de bourse à eux (ils vivent de celle de leurs parents et du
 * garde-manger, rempli ensuite selon les bouches), les morts n'ont plus rien (leur bien est déjà partagé : c'est
 * une part de ce que les héritiers possèdent, on ne leur ajoute rien), et les pierres tombales des anciens font
 * partie de la dot de départ du monde, comme les maisons elles-mêmes.
 * <p>Les « années » sont celles des PNJ (l'échelle de leur âge) : un mort « il y a 12 ans » est mort quand l'enfant
 * qui a aujourd'hui 12 ans venait de naître.
 */
public final class Chronicle {
    /** Années d'enfance (l'âge adulte des PNJ). */
    private static final int ADULT = 18;
    /** Causes des morts d'avant, hors vieillesse, avec leur poids. */
    private static final String[] CAUSES = {"death.colonie.fever", "death.colonie.fever", "death.colonie.flux",
            "death.colonie.accident", "death.colonie.accident", "death.colonie.wounds", "death.colonie.war"};
    private static final String[] EPIDEMICS = {"death.colonie.fever", "death.colonie.flux", "death.colonie.plague"};
    private static final String[] FEUDS = {"feud.colonie.inheritance", "feud.colonie.field", "feud.colonie.sheep",
            "feud.colonie.engagement", "feud.colonie.brawl"};
    private static final JobType[] OLD_TRADES = {JobType.FARMER, JobType.FARMER, JobType.LUMBERJACK, JobType.MINER};
    /** Les bâtiments qui comptent dans l'histoire d'une ville. */
    private static final Set<Blueprint.Use> NOTABLE = EnumSet.of(Blueprint.Use.CHURCH, Blueprint.Use.CEMETERY,
            Blueprint.Use.CASTLE, Blueprint.Use.TAVERN, Blueprint.Use.MARKET, Blueprint.Use.BARRACKS, Blueprint.Use.DOCK,
            Blueprint.Use.MINE, Blueprint.Use.WELL, Blueprint.Use.GUILD_MERCHANT, Blueprint.Use.GUILD_ADVENTURER,
            Blueprint.Use.DORMITORY);

    private final ServerLevel level;
    private final BlockPos hall;
    private final long now;
    private final RandomSource random;
    private final NpcRegistry reg;
    private final long adultTicks = NpcRecord.adulthoodTicks();
    private final long yearTicks = NpcRecord.adultYearTicks();
    /** Les lignes de la chronique : il y a combien d'années, et la ligne codée. */
    private final List<Entry> entries = new ArrayList<>();
    /** Les morts d'avant, à enterrer. */
    private final List<NpcRecord> dead = new ArrayList<>();
    /** Depuis combien d'années chaque couple est marié (clé : la femme). */
    private final Map<UUID, Integer> married = new HashMap<>();
    /** Le conjoint défunt de chaque veuf (clé : le veuf). */
    private final Map<UUID, NpcRecord> lateSpouse = new HashMap<>();
    /** L'épidémie dont la ville se souvient : il y a combien d'années, et laquelle. */
    private final int plagueAgo;
    private final String plague;
    private int plagueVictims;
    int kids, graves;

    private record Entry(int ago, String line) {
    }

    Chronicle(ServerLevel level, BlockPos hall, long now, RandomSource random) {
        this.level = level;
        this.hall = hall;
        this.now = now;
        this.random = random;
        this.reg = NpcRegistry.get(level.getServer());
        this.plagueAgo = 6 + random.nextInt(20);
        this.plague = EPIDEMICS[random.nextInt(EPIDEMICS.length)];
    }

    // ================= le temps =================

    /** Il y a combien d'« années » (échelle d'âge des PNJ : un enfant né à ce tick aurait cet âge). */
    private int ago(long tick) {
        long dt = Math.max(0, now - tick);
        if (dt < adultTicks) return (int) (ADULT * dt / Math.max(1, adultTicks));
        return (int) (ADULT + (dt - adultTicks) / yearTicks);
    }

    /** Le tick d'il y a {@code years} années (même échelle). */
    private long ticksAgo(double years) {
        if (years <= ADULT) return now - (long) (adultTicks * years / ADULT);
        return now - adultTicks - (long) ((years - ADULT) * yearTicks);
    }

    private void note(int ago, String key, Object... args) {
        StringBuilder sb = new StringBuilder(key);
        for (Object a : args) sb.append('|').append(String.valueOf(a).replace('|', '/'));
        entries.add(new Entry(Math.max(0, ago), sb.toString()));
    }

    // ================= 1. mariages et naissances (avant les foyers) =================

    /**
     * Les couples se sont mariés il y a quelques années, et les jeunes couples ont eu des enfants : ils naissent ici,
     * dans la maison de leurs parents. Renvoie les enfants, déjà ajoutés au monde.
     */
    List<ColonistEntity> births(List<ColonistEntity> people) {
        Map<UUID, ColonistEntity> byId = new HashMap<>();
        for (ColonistEntity e : people) byId.put(e.getUUID(), e);
        List<ColonistEntity> born = new ArrayList<>();
        int cap = Math.max(2, people.size() / 2);
        for (ColonistEntity me : people) {
            NpcRecord mother = me.record();
            if (!mother.female() || mother.partner() == null || mother.stage(now) == NpcRecord.LifeStage.ENFANT) continue;
            ColonistEntity fe = byId.get(mother.partner());
            if (fe == null) continue;
            NpcRecord father = fe.record();
            int my = mother.years(now), younger = Math.min(my, father.years(now));
            // mariés entre 18 et 28 ans (le plus jeune des deux)
            int since = Math.max(1, younger - (ADULT + random.nextInt(11)));
            int oldest = 0;
            int max = Math.min(mother.role() == NpcRole.NONE ? 3 : 2, (since + 2) / 3);
            // pas plus d'enfants que de lits pour eux dans la maison des parents (ils y sont nés, devant leur lit)
            Households.House house = Households.houseAt(level, me.blockPosition());
            max = Math.min(max, house == null || house.refuge() ? 0 : house.beds().size() - 2);
            int n = max <= 0 ? 0 : 1 + random.nextInt(max);
            for (int k = 0; k < n && kids < cap; k++) {
                int age = 1 + random.nextInt(Math.min(ADULT - 1, since));
                int motherThen = my - age;
                if (motherThen < ADULT || motherThen > 42) continue;
                ColonistEntity child = spawnChild(me, mother, father, age);
                if (child == null) continue;
                born.add(child);
                kids++;
                oldest = Math.max(oldest, age);
                note(age, "chronicle.colonie.birth", child.record().fullName(), mother.fullName(), father.fullName());
            }
            since = Math.max(since, oldest + 1);
            married.put(mother.id(), since);
            mother.addPast("past.colonie.married", father.fullName(), since);
            father.addPast("past.colonie.married", mother.fullName(), since);
            note(since, "chronicle.colonie.wedding", father.fullName(), mother.fullName());
        }
        return born;
    }

    @Nullable
    private ColonistEntity spawnChild(ColonistEntity at, NpcRecord mother, NpcRecord father, int age) {
        ColonistEntity baby = Reg.COLONIST.get().create(level);
        if (baby == null) return null;
        NpcRecord child = NpcRecord.child(baby.getUUID(), random, ticksAgo(age), mother, father);
        child.waivePurse(); // il vit de la bourse de ses parents
        reg.register(child);
        baby.moveTo(at.getX(), at.getY(), at.getZ(), random.nextFloat() * 360f, 0f);
        baby.setTownHall(hall);
        level.addFreshEntity(baby);
        baby.initName();
        return baby;
    }

    // ================= 2. le reste du passé (après les foyers, les métiers et les bourses) =================

    void past(List<ColonistEntity> people, List<Placer.Placed> placed) {
        List<NpcRecord> adults = new ArrayList<>();
        for (ColonistEntity e : people) {
            NpcRecord r = e.record();
            if (r.stage(now) != NpcRecord.LifeStage.ENFANT) adults.add(r);
        }
        widows(adults);
        siblings(adults);
        lostChildren(adults);
        for (NpcRecord d : dead) {
            reg.register(d);
            note(ago(d.deathTick()), "chronicle.colonie.death", d.fullName(), d.years(now), "#" + PopulationService.causeKey(d.causeOfDeath(), d.female()));
        }
        bury(placed);
        feuds(adults);
        buildings(placed, adults);
        write();
    }

    /** Un mort d'avant : sa fiche, née et morte aux dates dites (la vieillesse fixe sa durée de vie). */
    private NpcRecord ancestor(boolean female, String family, long birth, long death, String cause, @Nullable JobType job) {
        NpcRecord d = NpcRecord.ancestor(UUID.randomUUID(), random, female, family);
        d.setBirthTick(birth);
        if (cause.equals("death.colonie.old_age")) d.setLifespanTicks(death - birth);
        else d.setLifespanTicks(Math.max(d.lifespanTicks(), death - birth + yearTicks));
        d.setDied(death, cause, false);
        d.setHall(hall);
        d.setJob(job);
        if (cause.equals(plague) && ago(death) == plagueAgo) plagueVictims++;
        dead.add(d);
        return d;
    }

    /**
     * Quand est mort quelqu'un né à {@code birth}, au plus tôt à {@code earliest} et au plus tard il y a un an : de
     * vieillesse si sa vie s'est achevée avant, sinon d'une cause tirée au sort (parfois la grande épidémie).
     * Renvoie {tick, cause} ou null s'il n'a pas pu mourir dans cet intervalle.
     */
    @Nullable
    private Object[] death(long birth, long lifespan, long earliest) {
        long latest = ticksAgo(1);
        if (birth + lifespan <= latest && birth + lifespan >= earliest) {
            return new Object[]{birth + lifespan, "death.colonie.old_age"};
        }
        if (latest <= earliest) return null;
        long plagueTick = ticksAgo(plagueAgo + 0.5);
        if (plagueTick >= earliest && plagueTick <= latest && random.nextInt(3) == 0) {
            return new Object[]{plagueTick, plague};
        }
        long t = earliest + (long) (random.nextDouble() * (latest - earliest));
        return new Object[]{t, CAUSES[random.nextInt(CAUSES.length)]};
    }

    private int shareOf(NpcRecord heir, int heirs) {
        return (int) Math.max(0, heir.coins() * (0.15 + random.nextDouble() * 0.2) / Math.max(1, heirs));
    }

    // ---------- les veufs ----------

    /** Un ancien qui vit seul a perdu son conjoint ; les enfants qu'il a eus de lui sont aussi les siens. */
    private void widows(List<NpcRecord> adults) {
        for (NpcRecord w : adults) {
            if (w.partner() != null || w.role() != NpcRole.NONE || w.years(now) < 50 || random.nextInt(10) >= 7) continue;
            long spouseBirth = w.birthTick() + (long) ((random.nextInt(9) - 4) * yearTicks);
            NpcRecord probe = NpcRecord.ancestor(UUID.randomUUID(), random, !w.female(), w.familyName()); // sa durée de vie
            // mariés vers 22 ans : il est mort après
            long earliest = w.birthTick() + w.ticksForYears(22);
            // ses enfants vivants (sans second parent) : le défunt était leur père ou leur mère
            List<NpcRecord> kids = new ArrayList<>();
            for (NpcRecord r : reg.all()) {
                if (r.status() != NpcRecord.Status.VIVANT) continue;
                boolean mine = w.id().equals(r.mother()) || w.id().equals(r.father());
                if (mine && (r.mother() == null || r.father() == null)) {
                    kids.add(r);
                    earliest = Math.max(earliest, r.birthTick());
                }
            }
            Object[] d = death(spouseBirth, probe.lifespanTicks(), earliest);
            if (d == null) continue;
            JobType job = w.job() != null && random.nextBoolean() ? w.job() : OLD_TRADES[random.nextInt(OLD_TRADES.length)];
            NpcRecord s = ancestor(!w.female(), w.familyName(), spouseBirth, (long) d[0], (String) d[1], job);
            for (NpcRecord k : kids) k.setParents(w.female() ? w.id() : s.id(), w.female() ? s.id() : w.id());
            bereave(w, s);
        }
    }

    /** Le veuf se souvient de son conjoint, et une part de sa bourse est ce qu'il lui a laissé. */
    private void bereave(NpcRecord w, NpcRecord s) {
        lateSpouse.put(w.id(), s);
        w.addPast("past.colonie.widow", s.fullName(), ago(s.deathTick()), "#" + PopulationService.causeKey(s.causeOfDeath(), s.female()));
        int share = shareOf(w, 1);
        if (share > 0) w.addPast("past.colonie.inherit", share, s.fullName());
    }

    // ---------- frères et sœurs, parents disparus ----------

    /**
     * Les adultes sans parents connus et du même nom (fils, filles non mariées) sont frères et sœurs. Un vieux
     * couple du même nom est leur père et leur mère ; sinon leurs parents sont morts (ou l'un des deux, l'autre
     * vivant seul : le veuf). Les filles mariées ont pris le nom de leur mari : leurs parents à elles sont morts ou
     * vivent ailleurs.
     */
    private void siblings(List<NpcRecord> adults) {
        Map<String, List<NpcRecord>> families = new LinkedHashMap<>();
        for (NpcRecord r : adults) {
            if (r.mother() != null || r.father() != null || r.role() != NpcRole.NONE) continue;
            if (r.female() && r.partner() != null) continue; // elle porte le nom de son mari
            families.computeIfAbsent(r.familyName(), k -> new ArrayList<>()).add(r);
        }
        for (Map.Entry<String, List<NpcRecord>> f : families.entrySet()) {
            String name = f.getKey();
            List<NpcRecord> group = new ArrayList<>(f.getValue());
            group.sort(Comparator.comparingLong(NpcRecord::birthTick));
            NpcRecord fa = null, mo = null;
            // 1. un parent vivant dans le groupe : le plus âgé (un vieux mari, une veuve, un veuf), si tous les autres
            //    sont nés quand il avait entre 20 et 44 ans
            NpcRecord elder = group.get(0);
            List<NpcRecord> rest = new ArrayList<>(group.subList(1, group.size()));
            boolean fits = !rest.isEmpty() && elder.years(now) >= 44;
            for (NpcRecord r : rest) {
                if (r.birthTick() < elder.birthTick() + elder.ticksForYears(20)
                        || r.birthTick() > elder.birthTick() + elder.ticksForYears(44)) fits = false;
            }
            if (fits) {
                group = rest;
                NpcRecord other = elder.partner() != null ? reg.find(elder.partner()) : lateSpouse.get(elder.id());
                long lastBirth = group.get(group.size() - 1).birthTick(), firstBirth = group.get(0).birthTick();
                if (other != null && ((other.status() == NpcRecord.Status.MORT && other.deathTick() < lastBirth)
                        || other.birthTick() + other.ticksForYears(ADULT) > firstBirth)) {
                    other = null; // un autre mariage : ce ne sont pas les enfants de ce conjoint-là
                }
                if (other == null && elder.partner() == null && !lateSpouse.containsKey(elder.id())) {
                    // veuf de leur père ou de leur mère, mort après la naissance du dernier
                    NpcRecord pr = NpcRecord.ancestor(UUID.randomUUID(), random, !elder.female(), name);
                    long birth = elder.birthTick() + (long) ((random.nextInt(7) - 3) * yearTicks);
                    Object[] d = death(birth, pr.lifespanTicks(), lastBirth);
                    if (d != null) {
                        other = ancestor(!elder.female(), name, birth, (long) d[0], (String) d[1],
                                elder.female() ? OLD_TRADES[random.nextInt(OLD_TRADES.length)] : null);
                        bereave(elder, other);
                    }
                }
                fa = elder.female() ? other : elder;
                mo = elder.female() ? elder : other;
            } else {
                // 2. pas de parent en ville : frères et sœurs (ou enfant unique) dont les parents sont morts
                group.removeIf(r -> r.years(now) < 22);
                if (group.isEmpty() || (group.size() == 1 && random.nextInt(3) == 0)) continue; // ils vivent ailleurs
                long firstBirth = group.get(0).birthTick(), lastBirth = group.get(group.size() - 1).birthTick();
                NpcRecord pf = NpcRecord.ancestor(UUID.randomUUID(), random, false, name);
                long fBirth = firstBirth - pf.ticksForYears(22 + random.nextInt(13));
                Object[] fd = death(fBirth, pf.lifespanTicks(), lastBirth);
                if (fd == null) continue;
                NpcRecord eldest = group.get(0);
                JobType trade = eldest.job() != null && !eldest.female() && random.nextBoolean() ? eldest.job()
                        : OLD_TRADES[random.nextInt(OLD_TRADES.length)];
                fa = ancestor(false, name, fBirth, (long) fd[0], (String) fd[1], trade);
                if (random.nextInt(3) > 0) {
                    NpcRecord pm = NpcRecord.ancestor(UUID.randomUUID(), random, true, name);
                    long mBirth = fBirth + (long) ((random.nextInt(7) - 2) * yearTicks);
                    Object[] md = death(mBirth, pm.lifespanTicks(), lastBirth);
                    if (md != null) {
                        mo = ancestor(true, name, mBirth, (long) md[0], (String) md[1], null);
                        mo.addPast("past.colonie.maiden", fr.colonie.npc.NpcNames.familyName(random));
                    }
                }
            }
            for (NpcRecord r : group) {
                r.setParents(mo == null ? null : mo.id(), fa == null ? null : fa.id());
                int heirs = group.size() + (fa != null && mo != null && (fa.status() == NpcRecord.Status.VIVANT
                        || mo.status() == NpcRecord.Status.VIVANT) ? 1 : 0);
                for (NpcRecord p : new NpcRecord[]{fa, mo}) {
                    if (p == null) continue;
                    if (p.status() == NpcRecord.Status.MORT) {
                        r.addPast(p.female() ? "past.colonie.mother_dead" : "past.colonie.father_dead", p.fullName(),
                                ago(p.deathTick()), "#" + PopulationService.causeKey(p.causeOfDeath(), p.female()));
                        int share = shareOf(r, heirs);
                        if (share > 0) r.addPast("past.colonie.inherit", share, p.fullName());
                        if (p.job() != null && p.job() == r.job()) {
                            r.addPast("past.colonie.took_over", p.fullName(), "#job.colonie." + p.job().id());
                        }
                    } else {
                        r.addAffinity(p.id(), 30);
                        p.addAffinity(r.id(), 30);
                    }
                }
                // des années côte à côte : frères et sœurs s'aiment (ou se supportent)
                for (NpcRecord o : group) if (o != r) r.addAffinity(o.id(), 20 + random.nextInt(20));
            }
        }
    }

    // ---------- les enfants perdus ----------

    /** Un couple sur quatre a perdu un petit, de la fièvre ou du flux, dans ses premières années. */
    private void lostChildren(List<NpcRecord> adults) {
        for (NpcRecord mother : adults) {
            Integer since = married.get(mother.id());
            if (since == null || since < 2 || random.nextInt(4) > 0) continue;
            NpcRecord father = reg.find(mother.partner());
            if (father == null) continue;
            int born = 1 + random.nextInt(since);
            long birth = ticksAgo(born);
            if (birth < mother.birthTick() + mother.ticksForYears(ADULT)) continue;
            long died = birth + (long) (adultTicks * random.nextDouble() * 4 / ADULT);
            if (died >= ticksAgo(0.5)) continue;
            String cause = random.nextBoolean() ? "death.colonie.fever" : "death.colonie.flux";
            if (ago(died) == plagueAgo) cause = plague;
            NpcRecord c = ancestor(random.nextBoolean(), father.familyName(), birth, died, cause, null);
            c.setParents(mother.id(), father.id());
            int ago = ago(died);
            mother.addPast("past.colonie.child_lost", c.firstName(), c.years(now), ago);
            father.addPast("past.colonie.child_lost", c.firstName(), c.years(now), ago);
        }
    }

    // ================= les tombes =================

    /** Les morts d'avant reposent au cimetière, du plus ancien au plus récent, en rangées devant la croix. */
    private void bury(List<Placer.Placed> placed) {
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony c = data.colony(hall);
        if (c == null) return;
        if (c.cemetery == null) {
            // la croix a pu être posée avant que la ville ne soit enregistrée : on la retrouve sur le plan
            for (Placer.Placed p : placed) {
                if (p.blueprint().use != Blueprint.Use.CEMETERY) continue;
                BlockPos cross = p.world(new BlockPos(5, 1, 5));
                if (level.getBlockState(cross).is(Reg.CEMETERY.get())) {
                    c.cemetery = cross;
                    data.markDirty();
                }
                break;
            }
        }
        dead.sort(Comparator.comparingLong(NpcRecord::deathTick));
        for (NpcRecord d : dead) {
            if (c.cemetery == null) {
                d.setBuried(true); // enterré au cimetière de la paroisse voisine
                continue;
            }
            BlockPos spot = PopulationService.graveSpot(level, c.cemetery);
            if (spot == null) {
                d.setBuried(true); // les plus anciennes tombes ont disparu sous l'herbe
                continue;
            }
            level.setBlockAndUpdate(spot, Reg.GRAVE.get().defaultBlockState().setValue(GraveBlock.FACING, Direction.NORTH));
            if (level.getBlockEntity(spot) instanceof GraveBlockEntity g) {
                g.engravePast(d.fullName(), d.years(now), d.job() == null ? "" : "job.colonie." + d.job().id(),
                        d.causeOfDeath(), Math.max(1, ago(d.deathTick())), d.female());
            }
            d.setBuried(true);
            graves++;
        }
    }

    // ================= les rancunes =================

    /**
     * Quelques familles sont brouillées depuis des années : elles ne se parlent plus (aucune affinité entre leurs
     * membres) et ne se marient pas entre elles.
     */
    private void feuds(List<NpcRecord> adults) {
        Map<String, List<NpcRecord>> families = new LinkedHashMap<>();
        for (NpcRecord r : adults) {
            if (r.role() != NpcRole.NONE || r.house() == null) continue;
            families.computeIfAbsent(r.familyName(), k -> new ArrayList<>()).add(r);
        }
        List<String> names = new ArrayList<>(families.keySet());
        int n = names.size() < 4 ? 0 : Math.min(3, 1 + names.size() / 6);
        for (int i = 0; i < n; i++) {
            String a = names.get(random.nextInt(names.size())), b = names.get(random.nextInt(names.size()));
            if (a.equals(b)) continue;
            String why = FEUDS[random.nextInt(FEUDS.length)];
            int ago = 2 + random.nextInt(15);
            for (NpcRecord x : families.get(a)) {
                for (NpcRecord y : families.get(b)) {
                    if (x.id().equals(y.partner())) continue; // un couple ne se brouille pas avec lui-même
                    x.addAffinity(y.id(), -100);
                    y.addAffinity(x.id(), -100);
                }
            }
            for (NpcRecord x : families.get(a)) {
                x.addFeud(b, why);
                x.addPast("past.colonie.feud", b, "#" + why, ago);
            }
            for (NpcRecord y : families.get(b)) {
                y.addFeud(a, why);
                y.addPast("past.colonie.feud", a, "#" + why, ago);
            }
            note(ago, "chronicle.colonie.feud", a, b, "#" + why);
        }
    }

    // ================= la ville =================

    /** La fondation et les grands bâtiments, datés d'après les plus vieux souvenirs. */
    private void buildings(List<Placer.Placed> placed, List<NpcRecord> adults) {
        ColonyData.Colony c = ColonyData.get(level).colony(hall);
        int oldest = 0;
        String founders = null;
        long firstBirth = Long.MAX_VALUE;
        for (NpcRecord d : dead) {
            oldest = Math.max(oldest, ago(d.deathTick()));
            if (d.birthTick() < firstBirth) {
                firstBirth = d.birthTick();
                founders = d.familyName();
            }
        }
        for (NpcRecord r : adults) {
            oldest = Math.max(oldest, r.years(now) - 25);
            if (r.birthTick() < firstBirth) {
                firstBirth = r.birthTick();
                founders = r.familyName();
            }
        }
        int founded = Math.max(15, Math.min(90, oldest + 2 + random.nextInt(8)));
        String name = c == null || c.name.isEmpty() ? "?" : c.name;
        note(founded, "chronicle.colonie.founded", name, founders == null ? "?" : founders);
        int houses = 0;
        Set<Blueprint.Use> seen = EnumSet.noneOf(Blueprint.Use.class);
        int firstDeath = 0;
        for (NpcRecord d : dead) firstDeath = Math.max(firstDeath, ago(d.deathTick()));
        for (Placer.Placed p : placed) {
            Blueprint.Use use = p.blueprint().use;
            if (use == Blueprint.Use.HOUSE) houses++;
            if (!NOTABLE.contains(use) || !seen.add(use)) continue;
            int ago = use == Blueprint.Use.CEMETERY ? Math.min(founded, Math.max(firstDeath, 1 + random.nextInt(founded)))
                    : 1 + random.nextInt(founded);
            note(ago, "chronicle.colonie.built", "#chronicle.colonie.use." + use.name().toLowerCase(java.util.Locale.ROOT));
        }
        if (houses > 0) note(founded - 1, "chronicle.colonie.houses", houses);
        if (plagueVictims >= 2) note(plagueAgo, "chronicle.colonie.epidemic",
                "#chronicle.colonie.sickness." + plague.substring("death.colonie.".length()), plagueVictims);
    }

    /** La chronique de la ville, de la fondation au jour 1. */
    private void write() {
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony c = data.colony(hall);
        if (c == null) return;
        entries.sort(Comparator.comparingInt(Entry::ago).reversed());
        c.chronicle.clear();
        for (Entry e : entries) c.chronicle.add(e.ago() + "|" + e.line());
        data.markDirty();
        ColonieMod.LOGGER.debug("Chronique de {} : {} lignes, {} morts d'avant, {} enfants", c.name, entries.size(), dead.size(), kids);
    }

    // ================= affichage =================

    /** Une ligne codée « clé|arg|… » en texte ({@code #clé} : argument à traduire). */
    public static MutableComponent text(String line) {
        String[] parts = line.split("\\|");
        Object[] args = new Object[parts.length - 1];
        for (int i = 1; i < parts.length; i++) {
            String a = parts[i];
            args[i - 1] = a.startsWith("#") ? Component.translatable(a.substring(1)) : a;
        }
        return Component.translatable(parts[0], args);
    }

    /** Une ligne de la chronique de la ville (« il y a N ans|clé|… »). */
    public static MutableComponent chronicleLine(String line) {
        int bar = line.indexOf('|');
        if (bar < 0) return Component.literal(line);
        String ago = line.substring(0, bar);
        if (ago.equals("1")) return Component.translatable("chronicle.colonie.line_one", text(line.substring(bar + 1)));
        return Component.translatable("chronicle.colonie.line", ago, text(line.substring(bar + 1)));
    }
}
