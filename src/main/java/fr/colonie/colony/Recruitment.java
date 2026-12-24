package fr.colonie.colony;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import fr.colonie.core.ColonieConfig;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.TrustLevel;
import fr.colonie.population.PopulationService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import javax.annotation.Nullable;

/**
 * Recrutement : accroupi + clic main vide sur un PNJ qui n'est pas de sa colonie.
 * <ul>
 *   <li>Villageois du jeu de base : il faut une bonne réputation auprès de lui (commerce, guérison…).
 *       Son métier est repris quand il existe (maçon → bâtisseur, fermier → fermier…).</li>
 *   <li>Colon d'une autre colonie : il faut sa confiance au niveau « Ami ».</li>
 * </ul>
 * La recrue part s'installer à l'hôtel de ville de la colonie (ou du camp) du joueur, à pied : elle ne se volatilise
 * pas. De tout près, elle y va sous nos yeux ; de loin, elle prend la route et arrive au bout du trajet.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class Recruitment {
    private Recruitment() {}

    /** À moins de tant de blocs de l'hôtel de ville, la recrue s'y rend simplement à pied. */
    private static final int WALK_THERE = 64;

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof Villager villager) || event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!event.getEntity().isShiftKeyDown() || !event.getItemStack().isEmpty()) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getEntity() instanceof ServerPlayer sp && sp.level() instanceof ServerLevel level) {
            recruitVillager(level, sp, villager);
        }
    }

    /** La colonie (ou le camp) du joueur la plus proche de lui, ou null. */
    @Nullable
    public static ColonyData.Colony colonyOf(ServerLevel level, ServerPlayer player) {
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos hall : data.townHalls()) {
            ColonyData.Colony c = data.colony(hall);
            if (c == null || !player.getUUID().equals(c.owner)) continue;
            double d = hall.distSqr(player.blockPosition());
            if (d < bestDist) {
                bestDist = d;
                best = c;
            }
        }
        return best;
    }

    private static boolean full(ServerLevel level, ColonyData.Colony c, ServerPlayer player) {
        if (WorkSite.members(level, c.hall).size() < ColonieConfig.MAX_COLONISTS.get()) return false;
        player.sendSystemMessage(Component.translatable("msg.colonie.recruit_full"));
        return true;
    }

    static void recruitVillager(ServerLevel level, ServerPlayer player, Villager villager) {
        if (villager.isBaby()) {
            player.displayClientMessage(Component.translatable("msg.colonie.recruit_child"), true);
            return;
        }
        ColonyData.Colony c = colonyOf(level, player);
        if (c == null) {
            player.sendSystemMessage(Component.translatable("msg.colonie.recruit_no_colony"));
            return;
        }
        int rep = villager.getPlayerReputation(player);
        int needed = ColonieConfig.RECRUIT_VILLAGER_REPUTATION.get();
        if (rep < needed) {
            player.sendSystemMessage(Component.translatable("msg.colonie.recruit_villager_refuse", rep, needed));
            return;
        }
        if (full(level, c, player)) return;
        ColonistEntity npc = PopulationService.spawnNewcomer(level, c);
        if (npc == null) return;
        JobType job = jobFor(villager.getVillagerData().getProfession());
        if (job != null) npc.assignJob(job);
        // il part : le village perd son habitant
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, villager.getX(), villager.getY() + 1, villager.getZ(), 12, 0.4, 0.5, 0.4, 0);
        level.playSound(null, villager.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1f, 1f);
        villager.releasePoi(net.minecraft.world.entity.ai.memory.MemoryModuleType.HOME);
        villager.releasePoi(net.minecraft.world.entity.ai.memory.MemoryModuleType.JOB_SITE);
        villager.releasePoi(net.minecraft.world.entity.ai.memory.MemoryModuleType.POTENTIAL_JOB_SITE);
        villager.releasePoi(net.minecraft.world.entity.ai.memory.MemoryModuleType.MEETING_POINT);
        villager.discard();
        announce(player, npc);
    }

    /** Vrai si ce colon n'est pas déjà dans la colonie du joueur et que le joueur a une colonie. */
    public static boolean canTryRecruit(ServerPlayer player, ColonistEntity npc) {
        if (!(player.level() instanceof ServerLevel level)) return false;
        ColonyData.Colony mine = colonyOf(level, player);
        return mine != null && !mine.hall.equals(npc.getTownHall()) && npc.record().role() == fr.colonie.npc.NpcRole.NONE;
    }

    public static void recruitColonist(ServerPlayer player, ColonistEntity npc) {
        ServerLevel level = (ServerLevel) player.level();
        ColonyData.Colony c = colonyOf(level, player);
        if (c == null) return;
        NpcRecord r = npc.record();
        long now = fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks();
        if (r.stage(now) == NpcRecord.LifeStage.ENFANT) {
            player.displayClientMessage(Component.translatable("msg.colonie.recruit_child"), true);
            return;
        }
        TrustLevel trust = TrustLevel.of(r.trust(player.getUUID()));
        // qui cherche du travail suit volontiers un seigneur aimable ; les autres veulent lui faire confiance
        TrustLevel needed = r.job() == null ? TrustLevel.AMICAL : TrustLevel.CONFIANCE;
        if (trust.ordinal() < needed.ordinal()) {
            player.sendSystemMessage(Component.translatable("msg.colonie.recruit_colonist_refuse",
                    r.firstName(), trust.displayName(), needed.displayName()));
            return;
        }
        join(player, npc);
    }

    /**
     * L'habitant rejoint la colonie du joueur (la confiance a déjà été vérifiée, ou sa prime payée) : il quitte tout,
     * métier, atelier, logement, installations. Faux si le joueur n'a pas de colonie ou si elle est pleine.
     */
    public static boolean join(ServerPlayer player, ColonistEntity npc) {
        ServerLevel level = (ServerLevel) player.level();
        ColonyData.Colony c = colonyOf(level, player);
        if (c == null) {
            player.sendSystemMessage(Component.translatable("msg.colonie.recruit_no_colony"));
            return false;
        }
        long now = fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks();
        if (npc.record().stage(now) == NpcRecord.LifeStage.ENFANT) {
            player.displayClientMessage(Component.translatable("msg.colonie.recruit_child"), true);
            return false;
        }
        if (full(level, c, player)) return false;
        NpcRecord r = npc.record();
        // il quitte tout : métier, atelier, logement, installations
        npc.assignJob(null);
        r.setHome(null);
        r.setChest(null);
        r.setTable(null);
        r.setFurnace(null);
        npc.setTownHall(c.hall);
        r.setHall(c.hall);
        npc.getNavigation().stop();
        double dist = Math.sqrt(npc.blockPosition().distSqr(c.hall));
        announce(player, npc);
        if (dist > WALK_THERE || !level.isLoaded(c.hall)) {
            fr.colonie.world.Caravans.walkHome(level, r, npc.blockPosition());
            int minutes = (int) Math.max(1, Math.round(dist / fr.colonie.world.Caravans.SPEED / 60));
            player.sendSystemMessage(Component.translatable("msg.colonie.recruit_road", r.firstName(), minutes)
                    .withStyle(ChatFormatting.YELLOW));
        }
        return true;
    }

    @Nullable
    static JobType jobFor(VillagerProfession p) {
        if (p == VillagerProfession.MASON) return JobType.BUILDER;
        if (p == VillagerProfession.FARMER) return JobType.FARMER;
        if (p == VillagerProfession.BUTCHER) return JobType.COOK;
        if (p == VillagerProfession.ARMORER || p == VillagerProfession.WEAPONSMITH || p == VillagerProfession.TOOLSMITH) return JobType.SMITH;
        return null;
    }

    private static void announce(ServerPlayer player, ColonistEntity npc) {
        player.sendSystemMessage(Component.translatable("msg.colonie.recruited", npc.record().fullName(), npc.jobName())
                .withStyle(ChatFormatting.GREEN));
    }
}
