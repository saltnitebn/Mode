package fr.colonie.dungeon;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent.ServerTickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * La vie des donjons autour des joueurs : on sait à quel étage on se trouve (fenêtre système), et un donjon
 * que personne ne visite se remplit de monstres jusqu'à déborder sur la ville la plus proche. Une descente
 * (ou un boss vaincu) remet les compteurs à zéro.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class DungeonLife {
    private DungeonLife() {}

    /** Jours sans visite avant l'alerte, puis avant le débordement. */
    public static final int WARN_DAYS = 7, BREAK_DAYS = 10;
    /** Distance maximale entre le donjon et la ville qu'il menace. */
    private static final int REACH = 450;

    /** Étage où se trouve chaque joueur (id du donjon × 100 + étage), pour annoncer les changements. */
    private static final Map<UUID, Integer> WHERE = new HashMap<>();
    private static long lastDay = -1;

    public static long today(ServerLevel level) {
        return ColonieCalendar.get(level.getServer()).totalTicks() / ColonieCalendar.TICKS_PER_DAY;
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        if (level.getGameTime() % 20 != 7) return;
        DungeonData data = DungeonData.get(level);
        long day = today(level);
        for (ServerPlayer p : level.players()) floorOf(level, data, p, day);
        if (day != lastDay) {
            boolean first = lastDay < 0;
            lastDay = day;
            if (!first) daily(level, data, day);
        }
    }

    // ---------- à quel étage ----------

    private static void floorOf(ServerLevel level, DungeonData data, ServerPlayer p, long day) {
        int here = 0;
        DungeonData.Instance in = null;
        for (DungeonData.Instance inst : data.all()) {
            if (inst.floorYs.isEmpty() || p.getY() > inst.entrance.getY() - 3) continue;
            double dx = p.getX() - inst.entrance.getX(), dz = p.getZ() - inst.entrance.getZ();
            if (dx * dx + dz * dz > 140 * 140) continue;
            for (int i = 0; i < inst.floorYs.size(); i++) {
                int fy = inst.floorYs.get(i);
                if (p.getY() >= fy && p.getY() < fy + DungeonGenerator.FLOOR_DEPTH) {
                    here = i + 1;
                    in = inst;
                }
            }
            if (in != null) break;
        }
        int key = in == null ? 0 : in.id * 100 + here;
        Integer before = WHERE.put(p.getUUID(), key);
        if (in == null || (before != null && before == key)) return;
        // nouvel étage pour ce joueur
        if (in.lastVisitDay != day || in.warned) {
            in.lastVisitDay = day;
            in.warned = false;
            data.markDirty();
        }
        DungeonDef def = DungeonLoader.get(in.def);
        boolean boss = DungeonService.isBossFloor(here, in.floors) && !(here < in.floor) && !in.cleared;
        fr.colonie.player.Status.notice(p, Component.translatable(boss ? "status.colonie.floor_boss" : "status.colonie.floor",
                in.name, here, in.floors), here == 1 || boss);
    }

    // ---------- débordement ----------

    private static void daily(ServerLevel level, DungeonData data, long day) {
        DungeonData.Instance worst = null;
        ColonyData.Colony worstTown = null;
        for (DungeonData.Instance inst : data.all()) {
            if (inst.cleared) continue;
            if (inst.lastVisitDay < 0) {
                inst.lastVisitDay = day;
                data.markDirty();
                continue;
            }
            long idle = day - inst.lastVisitDay;
            ColonyData.Colony town = nearestTown(level, inst.entrance);
            if (town == null) continue;
            if (idle >= BREAK_DAYS) {
                // un seul débordement par jour : le donjon délaissé depuis le plus longtemps
                if (worst == null || inst.lastVisitDay < worst.lastVisitDay) {
                    worst = inst;
                    worstTown = town;
                }
            } else if (idle >= WARN_DAYS && !inst.warned) {
                inst.warned = true;
                data.markDirty();
                for (ServerPlayer p : level.players()) {
                    p.sendSystemMessage(Component.translatable("msg.colonie.dungeon_warn", inst.name, ColonyData.displayName(town),
                            BREAK_DAYS - idle).withStyle(ChatFormatting.RED));
                }
            }
        }
        if (worst != null) {
            overflow(level, worst, worstTown);
            worst.lastVisitDay = day;
            worst.warned = false;
            data.markDirty();
        }
    }

    /** Commande de test : fait déborder un donjon tout de suite. */
    public static boolean forceOverflow(ServerLevel level, int id) {
        DungeonData.Instance inst = DungeonData.get(level).byId(id);
        if (inst == null) return false;
        ColonyData.Colony town = nearestTown(level, inst.entrance);
        if (town == null) return false;
        overflow(level, inst, town);
        return true;
    }

    @Nullable
    private static ColonyData.Colony nearestTown(ServerLevel level, BlockPos from) {
        ColonyData data = ColonyData.get(level);
        return data.townHalls().stream().map(data::colony)
                .filter(c -> c != null && c.npcOwned && c.hall.distSqr(from) < (double) REACH * REACH)
                .min(Comparator.comparingDouble(c -> c.hall.distSqr(from))).orElse(null);
    }

    /**
     * Le donjon déborde : une horde sort et marche sur la ville. Si quelqu'un est là pour la voir, elle arrive
     * vraiment aux portes (les gardes se battent) ; sinon, on apprend après coup ce qu'elle a pillé.
     */
    public static void overflow(ServerLevel level, DungeonData.Instance inst, ColonyData.Colony town) {
        DungeonDef def = DungeonLoader.get(inst.def);
        if (def == null) return;
        String townName = ColonyData.displayName(town);
        Vec3 dir = Vec3.atCenterOf(inst.entrance).subtract(Vec3.atCenterOf(town.hall));
        dir = new Vec3(dir.x, 0, dir.z);
        dir = dir.lengthSqr() < 1 ? new Vec3(1, 0, 0) : dir.normalize();
        int r = ColonyData.radius(town.hall) + 8;
        BlockPos gate = BlockPos.containing(town.hall.getX() + dir.x * r, town.hall.getY(), town.hall.getZ() + dir.z * r);
        boolean watched = level.isLoaded(gate) && level.isLoaded(town.hall)
                && !level.getPlayers(p -> p.distanceToSqr(Vec3.atCenterOf(town.hall)) < 160 * 160).isEmpty();
        if (watched) {
            int count = 5 + Math.min(6, inst.floor);
            for (int i = 0; i < count; i++) {
                boolean chief = i == 0;
                EntityType<?> type = chief ? def.boss().entity() : def.mobs().get(level.random.nextInt(def.mobs().size()));
                Entity e = type.create(level);
                if (!(e instanceof Mob mob)) continue;
                double a = i * Math.PI * 2 / count;
                int x = gate.getX() + (int) Math.round(Math.cos(a) * 4), z = gate.getZ() + (int) Math.round(Math.sin(a) * 4);
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                mob.moveTo(x + 0.5, y, z + 0.5, level.random.nextFloat() * 360, 0);
                mob.finalizeSpawn(level, level.getCurrentDifficultyAt(mob.blockPosition()), MobSpawnType.EVENT, null);
                if (mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
                for (EquipmentSlot slot : EquipmentSlot.values()) mob.setDropChance(slot, 0f);
                AttributeInstance follow = mob.getAttribute(Attributes.FOLLOW_RANGE);
                if (follow != null) follow.setBaseValue(64);
                if (chief) {
                    AttributeInstance hp = mob.getAttribute(Attributes.MAX_HEALTH);
                    if (hp != null) hp.setBaseValue(def.boss().health() * 0.5);
                    mob.setHealth(mob.getMaxHealth());
                    mob.setCustomName(Component.translatable("dungeon.colonie.horde_chief", inst.name).withStyle(ChatFormatting.DARK_RED));
                    mob.setCustomNameVisible(true);
                    mob.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 20 * 60 * 20, 0, false, false));
                }
                mob.setPersistenceRequired();
                // la horde vise les habitants
                List<ColonistEntity> prey = level.getEntitiesOfClass(ColonistEntity.class, new AABB(mob.blockPosition()).inflate(64),
                        c -> c.isAlive() && !c.isChild());
                prey.sort(Comparator.comparingDouble(c -> c.distanceToSqr(mob)));
                if (!prey.isEmpty()) mob.setTarget(prey.get(0));
                level.addFreshEntity(mob);
                level.sendParticles(ParticleTypes.LARGE_SMOKE, mob.getX(), mob.getY() + 1, mob.getZ(), 10, 0.4, 0.6, 0.4, 0.02);
            }
            level.playSound(null, gate, SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 4f, 0.8f);
            for (ServerPlayer p : level.players()) {
                p.sendSystemMessage(Component.translatable("msg.colonie.dungeon_break", inst.name, townName).withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
                if (p.distanceToSqr(Vec3.atCenterOf(town.hall)) < 200 * 200) {
                    fr.colonie.player.Status.notice(p, Component.translatable("status.colonie.dungeon_break", townName), true);
                }
            }
        } else {
            // personne pour voir : la horde pille les abords et repart dans le noir
            long lost = Math.min(town.treasury, Math.max(5, town.treasury / 6));
            town.treasury -= lost;
            ColonyData.get(level).markDirty();
            for (ServerPlayer p : level.players()) {
                p.sendSystemMessage(Component.translatable("msg.colonie.dungeon_break_far", inst.name, townName, lost).withStyle(ChatFormatting.RED));
            }
        }
        ColonieMod.LOGGER.info("Donjon {} « {} » : débordement sur {} ({})", inst.id, inst.name, townName, watched ? "horde" : "pillage");
    }
}
