package fr.colonie.health;

import fr.colonie.colony.ColonyData;
import fr.colonie.core.ColonieConfig;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.population.PopulationService;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.time.Season;
import fr.colonie.world.Site;
import fr.colonie.world.SiteKind;
import fr.colonie.world.Wanderers;
import fr.colonie.world.WorldPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Les épidémies.
 * <p>
 * <b>D'où viennent les maladies.</b> La fièvre naît l'hiver dans les villes serrées ; le flux, quand une ville mange
 * mal ; la peste, seulement dans les ports (les bateaux), d'où les caravanes l'emportent de ville en ville. Une
 * caravane qui part d'une ville malade emporte souvent la maladie avec elle, et la donne à la ville où elle arrive.
 * <p>
 * <b>Comment elles se propagent.</b> Une fois par jour, chaque habitant en bonne santé risque d'attraper la maladie de
 * ceux qu'il côtoie : beaucoup s'il vit sous le même toit qu'un malade, un peu s'il croise des malades en ville (à la
 * taverne, au marché). La faim et l'hiver aident la maladie. Après guérison, on est immunisé un temps.
 * <p>
 * <b>Le soin.</b> Le guérisseur de la ville soigne les malades avec de vraies herbes prises dans son coffre (voir
 * {@link Disease}), contre le prix de la consultation, payé de la bourse du malade à la sienne (un pauvre paie ce
 * qu'il peut). Un malade soigné guérit deux fois plus vite et risque bien moins de mourir. Le joueur peut aussi
 * soigner un malade s'il a le remède dans son sac.
 * <p>
 * <b>La quarantaine.</b> Quand les malades sont trop nombreux (un seul suffit pour la peste), le maire ferme la ville :
 * les caravanes n'y entrent plus et n'en sortent plus, la taverne ferme, et les malades restent chez eux (ils ne
 * contaminent plus que leur maison). Trois jours sans malade, et la quarantaine est levée.
 */
public class Epidemics extends SavedData {
    private static final String NAME = "colonie_epidemics";
    /** Jours sans malade avant de lever la quarantaine. */
    private static final int QUIET_DAYS = 3;

    /** Une épidémie dans une ville. */
    static final class Outbreak {
        Disease disease;
        long since;
        boolean quarantine;
        int quiet;

        Outbreak(Disease disease, long since) {
            this.disease = disease;
            this.since = since;
        }
    }

    private final Map<BlockPos, Outbreak> outbreaks = new HashMap<>();
    /** Les caravanes qui emportent une maladie (identifiant de la caravane → maladie). */
    private final Map<Integer, Disease> carriers = new HashMap<>();
    private long lastDay = -1;

    public static Epidemics get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(Epidemics::new, Epidemics::load, null), NAME);
    }

    static long today(MinecraftServer server) {
        return ColonieCalendar.get(server).totalTicks() / ColonieCalendar.TICKS_PER_DAY;
    }

    private static boolean enabled() {
        return ColonieConfig.EPIDEMICS.get();
    }

    // ================================================================ questions des autres systèmes

    /** La ville est-elle en quarantaine ? */
    public static boolean quarantined(ServerLevel level, @Nullable BlockPos hall) {
        if (hall == null || !enabled()) return false;
        Outbreak o = get(level).outbreaks.get(hall);
        return o != null && o.quarantine;
    }

    /** La maladie qui sévit dans la ville (null : aucune). */
    @Nullable
    public static Disease outbreak(ServerLevel level, @Nullable BlockPos hall) {
        if (hall == null) return null;
        Outbreak o = get(level).outbreaks.get(hall);
        return o == null ? null : o.disease;
    }

    @Nullable
    public static Disease illness(NpcRecord r) {
        return r.sick() ? Disease.byId(r.illness()) : null;
    }

    /** Un malade qui attend encore son remède. */
    public static boolean needsCare(NpcRecord r) {
        return r.sick() && !r.treated() && r.status() == NpcRecord.Status.VIVANT;
    }

    // ================================================================ caravanes

    /**
     * Une caravane veut partir de {@code from} vers {@code to}. Refusé (false) si l'une des deux villes est en
     * quarantaine : elle attend au marché. Sinon, si sa ville de départ est malade, elle emporte peut-être la maladie.
     */
    public static boolean caravanLeaves(ServerLevel level, int caravan, @Nullable BlockPos from, @Nullable BlockPos to) {
        if (!enabled()) return true;
        if (quarantined(level, from) || quarantined(level, to)) return false;
        Epidemics e = get(level);
        Outbreak o = from == null ? null : e.outbreaks.get(from);
        if (o != null && level.random.nextFloat() < 0.5f) {
            e.carriers.put(caravan, o.disease);
            e.setDirty();
        }
        return true;
    }

    /** La caravane arrive : si elle porte une maladie, un habitant de la ville l'attrape (au marché). */
    public static void caravanArrives(ServerLevel level, int caravan, @Nullable BlockPos hall) {
        Epidemics e = get(level);
        Disease d = e.carriers.remove(caravan);
        if (d == null) return;
        e.setDirty();
        if (hall == null || !enabled()) return;
        long day = today(level.getServer());
        List<NpcRecord> healthy = new ArrayList<>();
        for (NpcRecord r : residents(level, hall)) if (!r.sick() && !r.immune(d.id, day)) healthy.add(r);
        if (healthy.isEmpty()) return;
        NpcRecord first = healthy.get(level.random.nextInt(healthy.size()));
        e.infect(level, hall, first, d, day, "epidemic.colonie.by_caravan");
    }

    /** La caravane a disparu (pillée, dissoute) : la maladie qu'elle portait disparaît avec elle. */
    public static void forgetCaravan(ServerLevel level, int caravan) {
        Epidemics e = get(level);
        if (e.carriers.remove(caravan) != null) e.setDirty();
    }

    // ================================================================ le temps qui passe

    /** Chaque minute : les symptômes des malades qu'on voit ; une fois par jour, la maladie avance. */
    public static void tick(MinecraftServer server) {
        if (!enabled()) return;
        ServerLevel level = server.overworld();
        Epidemics e = get(level);
        long day = today(server);
        if (e.lastDay < 0) e.lastDay = day;
        if (day != e.lastDay) {
            e.lastDay = day;
            e.setDirty();
            e.daily(level, day);
        }
        symptoms(level);
    }

    /** On voit qui est malade : il traîne la jambe, tousse, éternue. */
    private static void symptoms(ServerLevel level) {
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (!r.sick() || r.status() != NpcRecord.Status.VIVANT) continue;
            if (!(level.getEntity(r.id()) instanceof ColonistEntity npc) || !npc.isAlive()) continue;
            npc.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 1300, 0, true, false));
            if (!r.treated()) npc.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 1300, 0, true, false));
            level.sendParticles(ParticleTypes.SNEEZE, npc.getX(), npc.getEyeY(), npc.getZ(), 4, 0.2, 0.1, 0.2, 0.01);
        }
    }

    /** Les habitants d'une ville (sans les gens de passage). */
    static List<NpcRecord> residents(ServerLevel level, BlockPos hall) {
        List<NpcRecord> out = new ArrayList<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() != NpcRecord.Status.VIVANT || !hall.equals(r.hall())) continue;
            if (r.caravan() != 0 || r.clan() != 0 || r.hunting() != null || r.companion() != null) continue;
            out.add(r);
        }
        return out;
    }

    private void daily(ServerLevel level, long day) {
        ColonyData data = ColonyData.get(level);
        // les habitants de chaque ville, en une seule passe
        Map<BlockPos, List<NpcRecord>> towns = new HashMap<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() != NpcRecord.Status.VIVANT || r.hall() == null) continue;
            if (r.caravan() != 0 || r.clan() != 0 || r.hunting() != null || r.companion() != null) continue;
            towns.computeIfAbsent(r.hall(), k -> new ArrayList<>()).add(r);
        }
        for (BlockPos hall : new ArrayList<>(data.townHalls())) {
            ColonyData.Colony c = data.colony(hall);
            // une ville que personne ne voit dort, comme le reste de sa vie (la maladie reprend quand on revient)
            if (c == null || !level.isLoaded(hall)) continue;
            List<NpcRecord> people = towns.getOrDefault(hall, List.of());
            if (people.isEmpty()) continue;
            progress(level, c, people, day);
            spread(level, hall, people, day);
            if (!outbreaks.containsKey(hall)) outbreakChance(level, c, people, day);
            quarantine(level, c, people);
        }
        outbreaks.keySet().removeIf(h -> data.colony(h) == null); // ville disparue
        setDirty();
    }

    /** La maladie suit son cours : on guérit, ou l'on meurt. */
    private void progress(ServerLevel level, ColonyData.Colony c, List<NpcRecord> people, long day) {
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        RandomSource rnd = level.random;
        for (NpcRecord r : people) {
            Disease d = illness(r);
            if (d == null) {
                if (r.sick()) r.recover(day); // maladie inconnue (ancienne version) : guéri
                continue;
            }
            long days = day - r.sickSince();
            double risk = d.deathPerDay;
            NpcRecord.LifeStage stage = r.stage(now);
            if (stage != NpcRecord.LifeStage.ADULTE) risk *= d == Disease.FEVER ? 4 : 2; // les vieux et les petits
            if (r.food() < 6) risk *= 2.5; // le ventre vide
            if (r.treated()) risk *= 0.25;
            // on ne meurt que sous les yeux du monde : l'habitant doit être là (son corps chargé)
            if (rnd.nextDouble() < risk && level.getEntity(r.id()) instanceof ColonistEntity npc && npc.isAlive()) {
                npc.dieOf(d.deathKey());
                continue;
            }
            if (days >= (r.treated() ? d.treatedDays : d.days)) {
                r.recover(day + d.immunityDays);
                PopulationService.tellLord(level.getServer(), c,
                        Component.translatable(PopulationService.gendered("epidemic.colonie.recovered", r.female()), r.fullName(), d.displayName()).withStyle(ChatFormatting.GRAY));
            }
        }
    }

    /** Ceux qui vivent sous le même toit. */
    private static boolean sameRoof(NpcRecord a, NpcRecord b) {
        if (a.house() != null && a.house().equals(b.house())) return true;
        if (a.home() != null && a.home().equals(b.home())) return true;
        return a.isFamilyOf(b) || b.id().equals(a.partner());
    }

    /** La contagion du jour. */
    private void spread(ServerLevel level, BlockPos hall, List<NpcRecord> people, long day) {
        List<NpcRecord> sick = new ArrayList<>();
        for (NpcRecord r : people) if (r.sick()) sick.add(r);
        if (sick.isEmpty()) return;
        Outbreak o = outbreaks.get(hall);
        boolean closed = o != null && o.quarantine;
        Season season = Season.current(level.getServer());
        double crowd = 4.0 / Math.max(8, people.size()); // croiser un malade en ville
        Map<NpcRecord, Disease> got = new HashMap<>();
        for (NpcRecord r : people) {
            if (r.sick()) continue;
            for (NpcRecord s : sick) {
                Disease d = illness(s);
                if (d == null || r.immune(d.id, day)) continue;
                double exposure = sameRoof(r, s) ? 1.0 : closed ? 0.0 : crowd;
                if (exposure <= 0) continue;
                double p = d.contagion * exposure;
                if (season == Season.HIVER && d == Disease.FEVER) p *= 1.5;
                if (r.food() < 6) p *= 1.5;
                if (s.treated()) p *= 0.5; // soigné, il contamine moins
                if (level.random.nextDouble() < p) {
                    got.put(r, d);
                    break;
                }
            }
        }
        // après le tirage (sinon un malade du jour contaminerait déjà les autres le même jour)
        for (Map.Entry<NpcRecord, Disease> en : got.entrySet()) en.getKey().fallSick(en.getValue().id, day);
        if (!got.isEmpty() && o == null) outbreaks.put(hall.immutable(), new Outbreak(got.values().iterator().next(), day));
    }

    /** Une maladie naît-elle aujourd'hui dans cette ville ? */
    private void outbreakChance(ServerLevel level, ColonyData.Colony c, List<NpcRecord> people, long day) {
        if (people.size() < 4) return; // un hameau de quelques âmes ne fait pas d'épidémie
        RandomSource rnd = level.random;
        Season season = Season.current(level.getServer());
        double crowd = Math.min(2.0, people.size() / 20.0);
        int hungry = 0;
        for (NpcRecord r : people) if (r.food() < 6) hungry++;
        Disease d = null;
        double fever = (season == Season.HIVER ? 1 / 40.0 : season == Season.AUTOMNE ? 1 / 120.0 : 1 / 400.0) * crowd;
        double flux = (hungry >= people.size() * 0.3 ? 1 / 25.0 : 1 / 600.0) * crowd;
        Site site = WorldPlan.get(level).byId(c.siteId);
        double plague = site != null && site.kind == SiteKind.PORT ? 1 / 1500.0 : 0;
        double roll = rnd.nextDouble();
        if (roll < plague) d = Disease.PLAGUE;
        else if (roll < plague + flux) d = Disease.FLUX;
        else if (roll < plague + flux + fever) d = Disease.FEVER;
        if (d == null) return;
        List<NpcRecord> healthy = new ArrayList<>();
        for (NpcRecord r : people) if (!r.immune(d.id, day)) healthy.add(r);
        if (healthy.isEmpty()) return;
        infect(level, c.hall, healthy.get(rnd.nextInt(healthy.size())), d, day,
                d == Disease.PLAGUE ? "epidemic.colonie.by_ship" : "epidemic.colonie.born");
    }

    /** Le premier malade d'une ville : la nouvelle se répand (témoins, rumeur). */
    private void infect(ServerLevel level, BlockPos hall, NpcRecord first, Disease d, long day, String how) {
        first.fallSick(d.id, day);
        Outbreak o = outbreaks.get(hall);
        if (o == null) outbreaks.put(hall.immutable(), new Outbreak(d, day));
        else if (d.ordinal() > o.disease.ordinal()) o.disease = d; // on retient la plus grave
        setDirty();
        ColonyData.Colony c = ColonyData.get(level).colony(hall);
        if (c == null) return;
        Component msg = Component.translatable(how.equals("epidemic.colonie.by_caravan") ? how : PopulationService.gendered(how, first.female()), d.displayName(), ColonyData.displayName(c), first.fullName())
                .withStyle(ChatFormatting.DARK_GREEN);
        Wanderers.news(level, hall, msg);
        PopulationService.tellLord(level.getServer(), c, msg);
    }

    /** Le maire ferme la ville, ou la rouvre. */
    private void quarantine(ServerLevel level, ColonyData.Colony c, List<NpcRecord> people) {
        Outbreak o = outbreaks.get(c.hall);
        if (o == null) return;
        int sick = 0;
        Disease worst = null;
        for (NpcRecord r : people) {
            Disease d = illness(r);
            if (d == null) continue;
            sick++;
            if (worst == null || d.ordinal() > worst.ordinal()) worst = d;
        }
        if (worst != null) o.disease = worst;
        if (sick == 0) {
            if (++o.quiet < QUIET_DAYS) return;
            outbreaks.remove(c.hall);
            Component msg = Component.translatable(o.quarantine ? "epidemic.colonie.lifted" : "epidemic.colonie.over",
                    ColonyData.displayName(c)).withStyle(ChatFormatting.GREEN);
            Wanderers.news(level, c.hall, msg);
            PopulationService.tellLord(level.getServer(), c, msg);
            return;
        }
        o.quiet = 0;
        if (!o.quarantine && sick >= o.disease.quarantineAt) {
            o.quarantine = true;
            Component msg = Component.translatable("epidemic.colonie.quarantine", ColonyData.displayName(c), o.disease.displayName(), sick)
                    .withStyle(ChatFormatting.GOLD);
            Wanderers.news(level, c.hall, msg);
            PopulationService.tellLord(level.getServer(), c, msg);
        }
    }

    // ================================================================ le remède

    /** Le remède est-il là, en entier ? {@code count} compte ce qu'on a d'une sorte d'herbe. */
    public static boolean hasRemedy(Disease d, java.util.function.ToIntFunction<Predicate<ItemStack>> count) {
        for (Disease.Need n : d.remedy) if (count.applyAsInt(n::matches) < n.count()) return false;
        return true;
    }

    /** Le remède est-il dans ce coffre ? */
    public static boolean hasRemedy(Disease d, @Nullable Container c) {
        return c != null && hasRemedy(d, p -> fr.colonie.colony.Economy.count(c, p));
    }

    /** Prend le remède dans un coffre et le met dans le sac du guérisseur (rien ne se perd en route). */
    public static boolean takeRemedy(Disease d, Container from, ColonistEntity into) {
        if (!hasRemedy(d, from)) return false;
        for (Disease.Need n : d.remedy) {
            int left = n.count();
            while (left > 0) {
                ItemStack got = fr.colonie.colony.Economy.take(from, n::matches, left);
                if (got.isEmpty()) break;
                left -= got.getCount();
                into.storeItem(got);
            }
        }
        return true;
    }

    /** Le guérisseur donne le remède qu'il porte : les herbes sont consommées. */
    public static boolean useRemedy(Disease d, ColonistEntity healer) {
        if (!hasRemedy(d, healer::count)) return false;
        for (Disease.Need n : d.remedy) healer.remove(n::matches, n.count());
        return true;
    }

    /** Le joueur soigne avec ce qu'il a dans son sac. */
    public static boolean useRemedy(Disease d, Inventory inv) {
        java.util.function.ToIntFunction<Predicate<ItemStack>> count = p -> {
            int k = 0;
            for (int i = 0; i < inv.getContainerSize(); i++) if (p.test(inv.getItem(i))) k += inv.getItem(i).getCount();
            return k;
        };
        if (!hasRemedy(d, count)) return false;
        for (Disease.Need n : d.remedy) {
            int left = n.count();
            for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
                ItemStack s = inv.getItem(i);
                if (!n.matches(s)) continue;
                int k = Math.min(left, s.getCount());
                s.shrink(k);
                left -= k;
            }
        }
        inv.setChanged();
        return true;
    }

    /**
     * Le malade est soigné. Il paie la consultation au guérisseur (ce qu'il peut, jusqu'au prix) : l'argent passe
     * d'une bourse à l'autre. Sans guérisseur (le joueur soigne), rien n'est payé.
     */
    public static long treat(NpcRecord patient, @Nullable NpcRecord healer) {
        Disease d = illness(patient);
        if (d == null) return 0;
        patient.setTreated(true);
        if (healer == null || healer == patient) return 0;
        long pay = Math.min(d.fee, patient.coins());
        patient.addCoins(-pay);
        healer.addCoins(pay);
        healer.skills().addXp(fr.colonie.skills.Skill.SOIN, 20);
        return pay;
    }

    // ================================================================ sauvegarde

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        outbreaks.forEach((hall, o) -> {
            CompoundTag t = new CompoundTag();
            t.putLong("hall", hall.asLong());
            t.putString("disease", o.disease.id);
            t.putLong("since", o.since);
            t.putBoolean("quarantine", o.quarantine);
            t.putInt("quiet", o.quiet);
            list.add(t);
        });
        tag.put("outbreaks", list);
        CompoundTag car = new CompoundTag();
        carriers.forEach((id, d) -> car.putString(Integer.toString(id), d.id));
        tag.put("carriers", car);
        tag.putLong("lastDay", lastDay);
        return tag;
    }

    public static Epidemics load(CompoundTag tag, HolderLookup.Provider registries) {
        Epidemics e = new Epidemics();
        for (Tag raw : tag.getList("outbreaks", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            Disease d = Disease.byId(t.getString("disease"));
            if (d == null) continue;
            Outbreak o = new Outbreak(d, t.getLong("since"));
            o.quarantine = t.getBoolean("quarantine");
            o.quiet = t.getInt("quiet");
            e.outbreaks.put(BlockPos.of(t.getLong("hall")), o);
        }
        CompoundTag car = tag.getCompound("carriers");
        for (String k : car.getAllKeys()) {
            Disease d = Disease.byId(car.getString(k));
            try {
                if (d != null) e.carriers.put(Integer.parseInt(k), d);
            } catch (NumberFormatException ignored) {
                // clé invalide
            }
        }
        e.lastDay = tag.contains("lastDay") ? tag.getLong("lastDay") : -1;
        return e;
    }

    /** Pour les commandes de test : la ville tombe malade tout de suite. */
    public static boolean strike(ServerLevel level, BlockPos hall, Disease d) {
        long day = today(level.getServer());
        List<NpcRecord> people = residents(level, hall);
        if (people.isEmpty()) return false;
        get(level).infect(level, hall, people.get(level.random.nextInt(people.size())), d, day, "epidemic.colonie.born");
        return true;
    }
}
