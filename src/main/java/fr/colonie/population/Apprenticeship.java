package fr.colonie.population;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.colony.ToolKind;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.Motivation;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.world.Wanderers;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Les apprentis et la transmission des ateliers.
 *
 * <p><b>L'apprentissage.</b> Un artisan confirmé (son atelier, son coffre de travail, et du savoir-faire) prend un
 * apprenti : son propre enfant d'abord, sinon un enfant de la ville d'au moins {@link #MIN_AGE} ans, sinon un jeune
 * sans atelier de son métier. Pendant les heures de travail, l'enfant apprenti passe la journée à l'atelier de son
 * maître (voir {@code IdleAction}). Chaque jour, il apprend : de l'expérience dans le métier du maître, d'autant
 * plus que le maître est habile, mais jamais au-delà de lui. Devenu adulte, l'apprenti sans métier prend celui
 * de son maître (il devient compagnon). L'apprenti ne reçoit pas de gages et n'en verse pas : aucune pièce ne bouge.
 *
 * <p><b>La transmission.</b> Un vieil artisan (60 ans et plus) dont l'apprenti est devenu un compagnon habile lui
 * cède son atelier et prend sa retraite ; s'il meurt avant, l'atelier va à son compagnon, sinon à un enfant
 * adulte sans atelier. <b>Rien n'est créé ni perdu</b> : l'atelier (le bâtiment), le coffre de travail et tout ce
 * qu'il contient, l'établi et le four <i>changent de main</i> (ce sont les mêmes blocs, le même stock). Ses outils
 * de métier passent de son sac au coffre de l'atelier, où le successeur les prend. Si le successeur avait déjà son
 * propre coffre, ce qu'il contient est versé dans celui de l'atelier (ce qui ne rentre pas reste dans le sien). La
 * bourse et les affaires personnelles du mort suivent toujours l'héritage ({@link Inheritance}).
 */
public final class Apprenticeship {
    private Apprenticeship() {
    }

    /** Âge minimum d'un apprenti (années). */
    public static final int MIN_AGE = 12;
    /** Un jeune adulte sans atelier peut encore entrer en apprentissage jusqu'à cet âge. */
    private static final int MAX_AGE = 25;
    /** Niveau de métier minimum pour prendre un apprenti. */
    private static final int MASTER_SKILL = 15;
    /** Niveau qu'il faut au compagnon pour reprendre l'atelier de son vieux maître. */
    private static final int HEIR_SKILL = 15;
    /** Chance par jour qu'un maître sans apprenti en prenne un, et qu'un vieux maître prêt passe la main. */
    private static final double TAKE_CHANCE = 0.1, RETIRE_CHANCE = 0.08;
    /** L'apprenti apprend au plus jusqu'à tant de niveaux sous son maître. */
    private static final int GAP = 2;

    // ================================================================ chaque jour

    /** Une fois par jour (depuis {@code SocialLife.tick}). Marche aussi pour les habitants qui ne sont pas chargés. */
    public static void daily(ServerLevel level, long day) {
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        List<NpcRecord> all = new ArrayList<>(reg.all());

        // qui a déjà un apprenti (un seul par maître)
        Map<UUID, NpcRecord> pupilOf = new HashMap<>();
        for (NpcRecord r : all) {
            if (r.status() != NpcRecord.Status.VIVANT || r.master() == null) continue;
            NpcRecord m = reg.find(r.master());
            if (m == null || m.status() != NpcRecord.Status.VIVANT || !canTeach(m, now) || !sameTown(m, r) || pupilOf.containsKey(m.id())) {
                r.setMaster(null); // maître mort, parti, sans atelier, ou ailleurs : l'apprenti est libre
                continue;
            }
            if (r.stage(now) != NpcRecord.LifeStage.ENFANT && r.hut() != null) {
                r.setMaster(null); // compagnon établi dans son propre atelier : son apprentissage est fini
                continue;
            }
            if (r.job() != null && r.job() != m.job()) {
                r.setMaster(null); // il a pris un autre métier (la garde l'a enrôlé, par exemple) : il quitte l'atelier
                continue;
            }
            pupilOf.put(m.id(), r);
        }

        for (NpcRecord m : all) {
            if (m.status() != NpcRecord.Status.VIVANT || !canTeach(m, now)) continue;
            NpcRecord pupil = pupilOf.get(m.id());
            if (pupil == null) {
                if (level.random.nextDouble() < TAKE_CHANCE) take(level, reg, all, pupilOf, m, now);
                continue;
            }
            if (away(pupil) || away(m)) continue;
            teach(level, m, pupil, now);
            // la retraite : le vieux maître passe la main à son compagnon devenu habile
            if (m.stage(now) == NpcRecord.LifeStage.ANCIEN && ready(m, pupil, now) && level.random.nextDouble() < RETIRE_CHANCE) {
                handOver(level, m, pupil, true);
            }
        }
    }

    /**
     * Le jour 1 : une ville qui vit là depuis des années a déjà ses apprentis. Chaque maître en état d'enseigner en a
     * un, une fois sur deux, choisi comme d'habitude (son enfant d'abord, la famille, ceux qu'il aime bien), avec déjà
     * quelques années d'atelier derrière lui. Rien n'est donné : seul le savoir-faire de l'apprenti avance. Appelé par
     * {@link Backstory#settle} une fois les métiers, ateliers et liens en place.
     */
    public static int seed(ServerLevel level, List<NpcRecord> people, net.minecraft.util.RandomSource random) {
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        Map<UUID, NpcRecord> pupilOf = new HashMap<>();
        int n = 0;
        for (NpcRecord m : people) {
            if (m.status() != NpcRecord.Status.VIVANT || !canTeach(m, now) || random.nextInt(2) != 0) continue;
            take(level, reg, people, pupilOf, m, now);
            NpcRecord pupil = pupilOf.get(m.id());
            if (pupil == null) continue;
            n++;
            // quelques années à l'atelier : un peu du savoir du maître, jamais tout
            int cap = Math.max(1, m.skills().level(m.job().skill()) - GAP);
            int years = Math.max(1, pupil.years(now) - MIN_AGE + 1);
            int lvl = Math.min(cap, 3 + years * 2 + random.nextInt(3));
            if (pupil.skills().level(m.job().skill()) < lvl) pupil.skills().setLevel(m.job().skill(), lvl);
        }
        return n;
    }

    /** Peut-il enseigner ? Un artisan adulte, avec un atelier ou un coffre de travail, et du savoir-faire. */
    private static boolean canTeach(NpcRecord m, long now) {
        JobType job = m.job();
        return job != null && job != JobType.GUARD && job != JobType.ENGINEER && m.role() == NpcRole.NONE && !m.retired()
                && m.stage(now) != NpcRecord.LifeStage.ENFANT && m.hall() != null && m.clan() == 0
                && (m.hut() != null || m.chest() != null) && m.skills().level(job.skill()) >= MASTER_SKILL;
    }

    private static boolean sameTown(NpcRecord a, NpcRecord b) {
        return a.hall() != null && a.hall().equals(b.hall());
    }

    private static boolean away(NpcRecord r) {
        return r.caravan() != 0 || r.companion() != null || r.hunting() != null || r.clan() != 0;
    }

    /** Le compagnon est-il prêt à reprendre l'atelier ? Adulte, sans atelier à lui, et habile. */
    private static boolean ready(NpcRecord m, NpcRecord pupil, long now) {
        return pupil.stage(now) != NpcRecord.LifeStage.ENFANT && pupil.hut() == null && pupil.role() == NpcRole.NONE
                && pupil.skills().level(m.job().skill()) >= HEIR_SKILL && (pupil.job() == null || pupil.job() == m.job());
    }

    // ================================================================ prendre un apprenti

    /** Le maître choisit son apprenti : son enfant d'abord, puis la famille, ceux qu'il aime bien, les plus doués. */
    private static void take(ServerLevel level, NpcRegistry reg, List<NpcRecord> all, Map<UUID, NpcRecord> pupilOf, NpcRecord m, long now) {
        JobType job = m.job();
        NpcRecord best = null;
        int bestScore = Integer.MIN_VALUE;
        java.util.Set<UUID> taken = new java.util.HashSet<>();
        for (NpcRecord p : pupilOf.values()) taken.add(p.id());
        for (NpcRecord c : all) {
            if (c == m || c.status() != NpcRecord.Status.VIVANT || !sameTown(m, c) || taken.contains(c.id())) continue;
            if (c.master() != null || c.retired() || c.role() != NpcRole.NONE || away(c) || c.fence()) continue;
            int years = c.years(now);
            if (years < MIN_AGE || years > MAX_AGE) continue;
            boolean child = c.stage(now) == NpcRecord.LifeStage.ENFANT;
            if (!child && c.hut() != null) continue; // un adulte déjà établi dans son atelier
            if (c.job() != null && c.job() != job) continue; // il a déjà un autre métier (garde, fermier…)
            int score = c.skills().level(job.skill()) * 2 + Math.max(-20, Math.min(30, m.affinity(c.id()) / 2));
            if (m.id().equals(c.mother()) || m.id().equals(c.father())) score += 100; // le métier se transmet de père (ou mère) en fils
            else if (m.familyName() != null && m.familyName().equals(c.familyName())) score += 40;
            if (!child) score -= 10; // on préfère les former jeunes
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        if (best == null) return;
        best.setMaster(m.id());
        pupilOf.put(m.id(), best);
        m.addAffinity(best.id(), 10);
        best.addAffinity(m.id(), 10);
        ColonieMod.LOGGER.debug("{} prend {} en apprentissage ({})", m.fullName(), best.fullName(), job.id());
        if (m.hall() != null) {
            tellTown(level, m.hall(), Component.translatable("apprentice.colonie.taken", m.fullName(), best.fullName(), job.displayName())
                    .withStyle(ChatFormatting.GRAY));
        }
    }

    // ================================================================ apprendre

    /**
     * Une journée à l'atelier : l'apprenti gagne de l'expérience dans le métier du maître (plus le maître est habile,
     * plus il apprend ; un apprenti studieux apprend mieux), sans jamais dépasser son maître. Devenu adulte sans
     * métier, il prend celui de son maître.
     */
    private static void teach(ServerLevel level, NpcRecord m, NpcRecord pupil, long now) {
        JobType job = m.job();
        int master = m.skills().level(job.skill());
        int cap = Math.max(1, master - GAP);
        int lvl = pupil.skills().level(job.skill());
        if (lvl < cap) {
            double zeal = 0.8 + pupil.personality().weight(Motivation.HONNEUR) * 0.4;
            long xp = (long) ((30 + master * 3) * zeal);
            long ceiling = fr.colonie.skills.Skill.xpForLevel(cap);
            long have = pupil.skills().xp(job.skill());
            pupil.skills().addXp(job.skill(), Math.min(xp, Math.max(0, ceiling - have)));
        }
        // à côté du maître, on parle : ils s'attachent
        if (level.random.nextInt(4) == 0) {
            m.addAffinity(pupil.id(), 1);
            pupil.addAffinity(m.id(), 1);
        }
        // le compagnon : devenu adulte, il exerce le métier appris
        if (pupil.job() == null && pupil.stage(now) != NpcRecord.LifeStage.ENFANT && pupil.role() == NpcRole.NONE) {
            if (level.getEntity(pupil.id()) instanceof ColonistEntity e) e.assignJob(job);
            else pupil.setJob(job);
            if (m.hall() != null) {
                tellTown(level, m.hall(), Component.translatable("apprentice.colonie.journeyman", pupil.fullName(), job.displayName(), m.fullName())
                        .withStyle(ChatFormatting.GRAY));
            }
        }
    }

    // ================================================================ transmettre

    /**
     * Appelé à la mort d'un habitant, après l'héritage. Ses apprentis sont libres ; son atelier, s'il en avait un, va
     * à son compagnon s'il est prêt, sinon à un enfant adulte sans atelier (de préférence du même métier). Sans
     * successeur, l'atelier reste libre comme avant (son coffre et son stock restent en place pour le suivant).
     */
    public static void onDeath(ServerLevel level, NpcRecord dead) {
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        NpcRecord heir = null;
        JobType job = dead.job();
        boolean workshop = job != null && job != JobType.GUARD && job != JobType.ENGINEER && (dead.hut() != null || dead.chest() != null);
        for (NpcRecord r : reg.all()) {
            if (!dead.id().equals(r.master())) continue;
            r.setMaster(null);
            if (workshop && r.status() == NpcRecord.Status.VIVANT && sameTown(dead, r) && !away(r) && ready(dead, r, now)) heir = r;
        }
        if (workshop && heir == null) {
            int best = -1;
            for (NpcRecord c : reg.all()) {
                if (c.status() != NpcRecord.Status.VIVANT || !sameTown(dead, c) || away(c) || c.retired()) continue;
                if (!dead.id().equals(c.mother()) && !dead.id().equals(c.father())) continue;
                if (c.stage(now) == NpcRecord.LifeStage.ENFANT || c.hut() != null || c.role() != NpcRole.NONE) continue;
                if (c.job() != null && c.job() != job && c.job() != JobType.ENGINEER) continue; // établi dans un autre métier
                int s = c.skills().level(job.skill()) + (c.job() == job ? 20 : 0);
                if (s > best) {
                    best = s;
                    heir = c;
                }
            }
        }
        if (heir != null) handOver(level, dead, heir, false);
    }

    /**
     * Le maître cède son atelier à {@code heir} : le bâtiment, le coffre et son stock, l'établi, le four, et (s'il est
     * là) ses outils de métier, rangés dans le coffre de l'atelier. Rien n'est copié : tout change de main.
     *
     * @param retire vrai : le maître est vivant et prend sa retraite ; faux : il est mort.
     */
    public static void handOver(ServerLevel level, NpcRecord from, NpcRecord heir, boolean retire) {
        JobType job = from.job();
        if (job == null) return;
        ColonyData data = ColonyData.get(level);
        BlockPos hut = from.hut(), workplace = from.workplace(), chest = from.chest(), table = from.table(), furnace = from.furnace();
        BlockPos oldChest = heir.chest();

        // 1. le maître quitte l'atelier
        ColonistEntity fromBody = level.getEntity(from.id()) instanceof ColonistEntity e ? e : null;
        List<ItemStack> tools = new ArrayList<>();
        if (retire) {
            if (fromBody != null) tools = takeTools(fromBody, job.tool());
            if (fromBody != null) fromBody.assignJob(null); // libère l'atelier dans les registres de la ville
            else {
                if (hut != null) data.release(hut, from.id());
                from.setHut(null);
                from.setJob(null);
                from.setWorkplace(null);
            }
            from.setRetired(true);
        } else if (hut != null) {
            data.release(hut, from.id());
        }
        from.setChest(null);
        from.setTable(null);
        from.setFurnace(null);
        if (!retire) {
            from.setHut(null);
            from.setWorkplace(null);
        }
        // le marchand laisse son âne à l'échoppe
        if (job == JobType.MERCHANT && from.packAnimal() != null && heir.packAnimal() == null) {
            heir.setPackAnimal(from.packAnimal());
            heir.setPackSeen(from.packSeen());
            from.setPackAnimal(null);
            from.setPackSeen(null);
        }

        // 2. le successeur s'y installe
        ColonistEntity heirBody = level.getEntity(heir.id()) instanceof ColonistEntity e ? e : null;
        if (heir.job() != job) {
            if (heirBody != null) heirBody.assignJob(job);
            else {
                if (heir.hut() != null) data.release(heir.hut(), heir.id());
                heir.setHut(null);
                heir.setJob(job);
                heir.setWorkplace(null);
            }
        }
        if (hut != null && data.claim(hut, heir.id())) {
            heir.setHut(hut);
            heir.setWorkplace(workplace != null ? workplace : hut);
        } else if (workplace != null && heir.workplace() == null) {
            heir.setWorkplace(workplace);
        }
        if (chest != null) {
            heir.setChest(chest);
            if (oldChest != null && !oldChest.equals(chest)) pour(level, oldChest, chest);
        }
        if (table != null) heir.setTable(table);
        if (furnace != null) heir.setFurnace(furnace);
        heir.setMaster(null);

        // 3. les outils : du sac du vieux maître au coffre de l'atelier (ou, faute de coffre, à ranger par le successeur)
        Container box = chest == null ? null : WorkSite.container(level, chest);
        for (ItemStack t : tools) {
            ItemStack rest = box == null ? t : Economy.insert(box, t);
            if (!rest.isEmpty()) heir.pending().add(rest);
        }
        if (box != null) box.setChanged();

        heir.addAffinity(from.id(), 15);
        from.addAffinity(heir.id(), 15);
        data.markDirty();
        if (heirBody != null) heirBody.refreshName();
        if (fromBody != null) fromBody.refreshName();
        ColonieMod.LOGGER.debug("Atelier de {} transmis à {} ({}, {} outil(s))", from.fullName(), heir.fullName(),
                retire ? "retraite" : "décès", tools.size());
        BlockPos at = hut != null ? hut : chest != null ? chest : from.hall();
        if (at != null) {
            Component msg = Component.translatable(retire ? "apprentice.colonie.retired" : "apprentice.colonie.inherited",
                    from.fullName(), heir.fullName(), job.displayName()).withStyle(ChatFormatting.GOLD);
            Wanderers.news(level, at, msg);
            ColonyData.Colony c = from.hall() == null ? null : data.colony(from.hall());
            if (c != null) PopulationService.tellLord(level.getServer(), c, msg);
        }
    }

    /** Retire du sac (et de la main) les outils du métier. */
    private static List<ItemStack> takeTools(ColonistEntity body, ToolKind kind) {
        List<ItemStack> out = new ArrayList<>();
        if (kind == ToolKind.NONE) return out;
        if (kind.matches(body.getMainHandItem())) {
            out.add(body.getMainHandItem().copy());
            body.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }
        Container inv = body.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (kind.matches(inv.getItem(i))) out.add(inv.removeItemNoUpdate(i));
        }
        inv.setChanged();
        return out;
    }

    /** Verse le contenu d'un coffre dans un autre ; ce qui ne rentre pas reste dans le premier. */
    private static void pour(ServerLevel level, BlockPos fromPos, BlockPos toPos) {
        Container src = WorkSite.container(level, fromPos), dst = WorkSite.container(level, toPos);
        if (src == null || dst == null || src == dst) return;
        for (int i = 0; i < src.getContainerSize(); i++) {
            ItemStack s = src.getItem(i);
            if (s.isEmpty()) continue;
            src.setItem(i, Economy.insert(dst, s.copy()));
        }
        src.setChanged();
        dst.setChanged();
    }

    // ================================================================ affichage

    /** Les lignes de la fiche : apprenti de qui, maître de qui, retraité. */
    public static void infoLines(ServerPlayer p, ColonistEntity npc, List<Component> lines) {
        if (!(npc.level() instanceof ServerLevel sl)) return;
        NpcRecord r = npc.record();
        NpcRegistry reg = NpcRegistry.get(sl.getServer());
        if (r.master() != null) {
            NpcRecord m = reg.find(r.master());
            if (m != null && m.job() != null) {
                lines.add(Component.translatable("apprentice.colonie.line.pupil", m.fullName(), m.job().displayName(),
                        r.skills().level(m.job().skill())).withStyle(ChatFormatting.DARK_AQUA));
            }
        }
        if (r.retired()) lines.add(Component.translatable("apprentice.colonie.line.retired").withStyle(ChatFormatting.GRAY));
        for (NpcRecord o : reg.all()) {
            if (r.id().equals(o.master()) && o.status() == NpcRecord.Status.VIVANT) {
                lines.add(Component.translatable("apprentice.colonie.line.master", o.fullName()).withStyle(ChatFormatting.DARK_AQUA));
                break;
            }
        }
    }

    /** Pour {@code IdleAction} : l'atelier du maître, où l'enfant apprenti passe ses journées, ou null. */
    @Nullable
    public static BlockPos workshopOf(ServerLevel level, NpcRecord pupil) {
        if (pupil.master() == null) return null;
        NpcRecord m = NpcRegistry.get(level.getServer()).find(pupil.master());
        if (m == null || m.status() != NpcRecord.Status.VIVANT || away(m) || !sameTown(m, pupil)) return null;
        return m.workplace() != null ? m.workplace() : m.hut() != null ? m.hut() : m.chest();
    }

    /** Les nouvelles de la ville, pour les joueurs qui s'y trouvent. */
    private static void tellTown(ServerLevel level, BlockPos hall, Component msg) {
        for (ServerPlayer p : level.players()) {
            if (p.blockPosition().distSqr(hall) < 120 * 120) p.sendSystemMessage(msg);
        }
    }
}
