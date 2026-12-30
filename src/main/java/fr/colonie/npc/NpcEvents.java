package fr.colonie.npc;

import fr.colonie.colony.ColonyData;
import fr.colonie.ColonieMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;

import java.util.List;

/**
 * Ce que les PNJ remarquent : le joueur qui les défend contre un monstre, ou qui les agresse.
 * Les monstres (zombies, squelettes, illageois) s'en prennent aussi aux PNJ.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class NpcEvents {
    private NpcEvents() {}

    /** Distance à laquelle un PNJ remarque ce qui se passe. */
    public static final double WITNESS_RANGE = 16.0;
    private static final int AGGRESSION_COOLDOWN = 100;

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        Entity e = event.getEntity();
        // un âne de caravane revenu d'une vieille sauvegarde : sa caravane est ailleurs maintenant
        if (e.getTags().contains("colonie.caravan") && !fr.colonie.world.Caravans.isLiveDonkey(e.getUUID())) {
            event.setCanceled(true);
            return;
        }
        // une voiture de compagnie (ou son cheval) revenue d'une vieille sauvegarde : elle est rentrée à la remise
        if (e.getTags().contains("colonie.company") && !fr.colonie.transport.Coaches.isLive(e.getUUID())) {
            event.setCanceled(true);
            return;
        }
        // l'ancien corps d'un habitant parti (en caravane, au maquis) : il est ailleurs maintenant
        if (e instanceof ColonistEntity c && event.loadedFromDisk() && c.ephemeral()) {
            event.setCanceled(true);
            return;
        }
        if (e instanceof Zombie || e instanceof AbstractSkeleton || e instanceof AbstractIllager) {
            Mob mob = (Mob) e;
            mob.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(mob, ColonistEntity.class, true));
        }
    }

    /** Du rayon de la ville jusqu'au pied de ses portes (le mur du bourg est une vingtaine de blocs au-delà du rayon). */
    private static final int WATCHED = 30;

    /**
     * Une ville de PNJ est éclairée, murée et gardée : aucun monstre n'y naît de la nuit, ni au pied de ses portes. Il
     * peut toujours y entrer à pied, et les grottes en dessous restent dangereuses. Les colonies des joueurs suivent les
     * règles du jeu : à eux d'éclairer.
     */
    @SubscribeEvent
    public static void onSpawn(net.minecraftforge.event.entity.living.MobSpawnEvent.FinalizeSpawn event) {
        if (!(event.getEntity() instanceof Enemy) || !(event.getLevel().getLevel() instanceof ServerLevel sl) || sl != sl.getServer().overworld()) return;
        switch (event.getSpawnType()) {
            case NATURAL, CHUNK_GENERATION, REINFORCEMENT, PATROL, JOCKEY -> { }
            default -> { return; } // œuf, générateur, commande, donjon : voulus
        }
        ColonyData data = ColonyData.get(sl);
        for (net.minecraft.core.BlockPos hall : data.townHalls()) {
            double r = ColonyData.radius(hall) + WATCHED, dx = event.getX() - hall.getX(), dz = event.getZ() - hall.getZ();
            boolean town = dx * dx + dz * dz <= r * r && event.getY() >= hall.getY() - 10;
            if (!town && ColonyData.farmAt(hall, net.minecraft.core.BlockPos.containing(event.getX(), event.getY() + 10, event.getZ()), 24) == null) continue;
            ColonyData.Colony c = data.colony(hall);
            if (c == null || !c.npcOwned) continue;
            event.setSpawnCancelled(true);
            return;
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        // l'âne d'une caravane : son coffre tombe par terre, la caravane n'a plus rien à vendre
        if (victim.getTags().contains("colonie.caravan") && victim.level() instanceof ServerLevel sl) {
            fr.colonie.world.Caravans.donkeyDied(sl, victim.getUUID());
        }
        // le cheval d'une compagnie de transport : la compagnie devra en racheter un à l'éleveur
        if (victim.getTags().contains("colonie.company") && victim.level() instanceof ServerLevel sl2) {
            fr.colonie.transport.Coaches.horseDied(sl2, victim.getUUID());
        }
        boolean bandit = victim instanceof ColonistEntity c && c.isBandit();
        if (!(victim instanceof Enemy || bandit) || !(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        if (bandit) fr.colonie.player.Outlaw.goodDeed(player, 10); // un brigand de moins sur les routes
        LivingEntity target = victim instanceof Mob mob ? mob.getTarget() : null;
        List<ColonistEntity> saw = witnesses(player.serverLevel(), victim);
        for (ColonistEntity npc : saw) {
            TrustEvent e = npc == target ? TrustEvent.DEFENSE : TrustEvent.DEFENSE_TEMOIN;
            NpcInteractions.witness(player, npc, npc.record(), e);
        }
        // on parlera en ville de celui qui a défendu un habitant (pas de chaque monstre tué au loin)
        if (target instanceof ColonistEntity defended && !defended.isBandit()) {
            fr.colonie.social.Reputation.deed(player, victim.blockPosition(), defended.getTownHall(),
                    fr.colonie.social.Reputation.Deed.AIDE, net.minecraft.network.chat.Component.literal(defended.record().fullName()),
                    fr.colonie.social.Reputation.ids(saw));
        }
    }

    @SubscribeEvent
    public static void onDamage(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ColonistEntity victim)) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        if (victim.isBandit()) return; // frapper un brigand n'est pas une agression
        long now = victim.level().getGameTime();
        if (now - victim.lastAggressionTick() < AGGRESSION_COOLDOWN) return;
        victim.setLastAggressionTick(now);
        NpcInteractions.witness(player, victim, victim.record(), TrustEvent.AGRESSION);
        List<ColonistEntity> saw = witnesses(player.serverLevel(), victim);
        for (ColonistEntity npc : saw) {
            if (npc != victim) NpcInteractions.witness(player, npc, npc.record(), TrustEvent.AGRESSION_TEMOIN);
        }
        // la victime elle-même est témoin : elle ira le raconter
        java.util.Set<java.util.UUID> seen = fr.colonie.social.Reputation.ids(saw);
        seen.add(victim.getUUID());
        fr.colonie.social.Reputation.deed(player, victim.blockPosition(), victim.getTownHall(),
                fr.colonie.social.Reputation.Deed.AGRESSION, net.minecraft.network.chat.Component.literal(victim.record().fullName()), seen);
    }

    private static List<ColonistEntity> witnesses(ServerLevel level, LivingEntity around) {
        return level.getEntitiesOfClass(ColonistEntity.class, around.getBoundingBox().inflate(WITNESS_RANGE),
                npc -> npc.isAlive() && npc.hasLineOfSight(around));
    }
}
