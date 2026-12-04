package fr.colonie.dungeon;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Nobility;
import fr.colonie.colony.Recruitment;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.TickEvent.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Vie des donjons : création, apparition du boss quand un joueur entre dans sa salle, barre de vie, phases
 * (renforts à mi-vie, rage au quart), victoire (coffre, renommée, quêtes).
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class DungeonService {
    private DungeonService() {}

    public static final String BOSS_TAG = "colonie_dungeon";
    private static final String PHASE_TAG = "colonie_boss_phase";

    private static final Map<Integer, ServerBossEvent> BARS = new HashMap<>();
    /** Dernier tick où un joueur était près du boss (sinon il se soigne). */
    private static final Map<Integer, Long> LAST_SEEN = new HashMap<>();
    /** Ticks pendant lesquels le boss attendu est introuvable alors que sa salle est chargée. */
    private static final Map<Integer, Integer> MISSING = new HashMap<>();

    /** Crée un donjon près de {@code origin} et renvoie son instance. */
    public static DungeonData.Instance create(ServerLevel level, DungeonDef def, BlockPos origin, @Nullable UUID owner) {
        BlockPos site = DungeonGenerator.findSite(level, origin, def.minDistance(), def.maxDistance(), level.random);
        return createAt(level, def, site, owner);
    }

    public static DungeonData.Instance createAt(ServerLevel level, DungeonDef def, BlockPos site, @Nullable UUID owner) {
        // combien d'étages tiennent sous terre (un tous les FLOOR_DEPTH blocs, sans toucher le fond du monde)
        int minY = level.getMinBuildHeight() + 3;
        int depth = Math.max(0, Math.min(def.depth(), site.getY() - 1 - minY - 1));
        int firstFloorY = site.getY() - depth - 1;
        int room = Math.max(0, firstFloorY - (level.getMinBuildHeight() + 8));
        int floors = Math.max(1, Math.min(def.floors(), 1 + room / DungeonGenerator.FLOOR_DEPTH));
        boolean boss = isBossFloor(1, floors);
        DungeonGenerator.Layout layout = DungeonGenerator.generate(level, def, site, level.random, boss, boss ? def.rooms() : 3);
        DungeonData data = DungeonData.get(level);
        DungeonData.Instance inst = data.add(def.id(), def.name(), layout.entrance(), layout.bossCenter());
        inst.floors = floors;
        inst.floorYs.add(layout.bossCenter().getY() - 1);
        inst.lastVisitDay = DungeonLife.today(level);
        inst.owner = owner;
        data.markDirty();
        ColonieMod.LOGGER.info("Donjon {} « {} » créé en {}", inst.id, def.name(), layout.entrance().toShortString());
        return inst;
    }

    /** Boussole qui mène à l'entrée du donjon. */
    public static ItemStack compass(ServerLevel level, DungeonData.Instance inst) {
        ItemStack s = new ItemStack(Items.COMPASS);
        s.set(DataComponents.LODESTONE_TRACKER, new LodestoneTracker(Optional.of(GlobalPos.of(level.dimension(), inst.entrance)), false));
        s.set(DataComponents.CUSTOM_NAME, Component.translatable("item.colonie.dungeon_compass", inst.name)
                .withStyle(ChatFormatting.GOLD));
        return s;
    }

    // ---------------- boss ----------------

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        if (level.getGameTime() % 20 != 0) return;
        DungeonData data = DungeonData.get(level);
        for (DungeonData.Instance inst : data.all()) {
            if (inst.cleared || !level.isLoaded(inst.bossCenter)) {
                removeBar(inst.id);
                continue;
            }
            DungeonDef def = DungeonLoader.get(inst.def);
            if (def == null) continue;
            List<ServerPlayer> near = level.getPlayers(p -> !p.isSpectator() && p.distanceToSqr(inst.bossCenter.getCenter()) < 40 * 40);
            if (!inst.bossSpawned) {
                boolean entered = near.stream().anyMatch(p -> p.distanceToSqr(inst.bossCenter.getCenter()) < 8 * 8
                        && Math.abs(p.getY() - inst.bossCenter.getY()) < 5);
                if (entered) {
                    if (isBossFloor(inst.floor, inst.floors)) spawnBoss(level, inst, def, near);
                    else openNext(level, inst, def, near);
                }
                continue;
            }
            Entity e = inst.boss == null ? null : level.getEntity(inst.boss);
            if (!(e instanceof LivingEntity boss) || !boss.isAlive()) {
                // boss disparu sans mourir (commande, bug) : il réapparaîtra au prochain passage
                int m = MISSING.merge(inst.id, 1, Integer::sum);
                if (m > 10) {
                    inst.bossSpawned = false;
                    inst.boss = null;
                    data.markDirty();
                    MISSING.remove(inst.id);
                    removeBar(inst.id);
                }
                continue;
            }
            MISSING.remove(inst.id);
            ServerBossEvent bar = BARS.computeIfAbsent(inst.id, id -> newBar(boss.getDisplayName()));
            Set<ServerPlayer> keep = new HashSet<>(near);
            for (ServerPlayer p : List.copyOf(bar.getPlayers())) if (!keep.contains(p)) bar.removePlayer(p);
            for (ServerPlayer p : near) bar.addPlayer(p);
            float ratio = boss.getHealth() / boss.getMaxHealth();
            bar.setProgress(Math.max(0, Math.min(1, ratio)));
            long now = level.getGameTime();
            if (!near.isEmpty()) LAST_SEEN.put(inst.id, now);
            else if (now - LAST_SEEN.getOrDefault(inst.id, now) > 1200 && boss.getHealth() < boss.getMaxHealth()) {
                boss.setHealth(boss.getMaxHealth()); // personne depuis une minute : il récupère
            }
            phases(level, inst, def, boss, ratio, near);
        }
    }

    private static ServerBossEvent newBar(Component name) {
        ServerBossEvent bar = new ServerBossEvent(name, BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_10);
        bar.setDarkenScreen(true);
        return bar;
    }

    private static void removeBar(int id) {
        ServerBossEvent bar = BARS.remove(id);
        if (bar != null) bar.removeAllPlayers();
    }

    static void spawnBoss(ServerLevel level, DungeonData.Instance inst, DungeonDef def, List<ServerPlayer> near) {
        Entity e = def.boss().entity().create(level);
        if (!(e instanceof Mob boss)) {
            ColonieMod.LOGGER.error("Le boss de {} n'est pas une créature", def.id());
            return;
        }
        boss.moveTo(inst.bossCenter.getX() + 0.5, inst.bossCenter.getY(), inst.bossCenter.getZ() + 0.5, 0, 0);
        boss.finalizeSpawn(level, level.getCurrentDifficultyAt(inst.bossCenter), MobSpawnType.EVENT, null);
        DungeonDef.Boss b = def.boss();
        double m = scale(inst.floor);
        set(boss, Attributes.MAX_HEALTH, b.health() * m);
        set(boss, Attributes.ATTACK_DAMAGE, b.damage() * (1 + (m - 1) * 0.6));
        set(boss, Attributes.ARMOR, Math.min(30, b.armor() * (1 + (m - 1) * 0.5)));
        set(boss, Attributes.MOVEMENT_SPEED, b.speed());
        set(boss, Attributes.FOLLOW_RANGE, 40);
        set(boss, Attributes.KNOCKBACK_RESISTANCE, 0.6);
        boss.setHealth(boss.getMaxHealth());
        if (b.weapon() != null) boss.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(b.weapon()));
        boss.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET)); // couronne (et pas de brûlure au soleil)
        for (EquipmentSlot slot : EquipmentSlot.values()) boss.setDropChance(slot, 0f);
        boss.setCustomName(bossName(inst, def).copy().withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
        boss.setCustomNameVisible(true);
        boss.setPersistenceRequired();
        boss.getPersistentData().putInt(BOSS_TAG, inst.id);
        level.addFreshEntity(boss);
        inst.bossSpawned = true;
        inst.boss = boss.getUUID();
        DungeonData.get(level).markDirty();
        level.playSound(null, inst.bossCenter, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 1f, 0.8f);
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, boss.getX(), boss.getY() + 1, boss.getZ(), 40, 0.6, 1, 0.6, 0.02);
        for (ServerPlayer p : near) {
            p.sendSystemMessage(Component.translatable("msg.colonie.boss_appears", bossName(inst, def), inst.name).withStyle(ChatFormatting.RED));
        }
    }

    /** Un boss tous les 5 étages, et toujours au dernier. */
    public static boolean isBossFloor(int floor, int floors) {
        return floor >= floors || floor % 5 == 0;
    }

    /** Force des boss selon l'étage : ×1 au 5e, ×1,8 au 10e… */
    private static double scale(int floor) {
        return floor < 5 ? 1 : 1 + 0.8 * (floor / 5 - 1);
    }

    /** Le nom du boss ; plus bas, c'est son aîné qui attend. */
    public static Component bossName(DungeonData.Instance inst, DungeonDef def) {
        return inst.floor >= 10 ? Component.translatable("dungeon.colonie.elder_boss", def.boss().name())
                : Component.literal(def.boss().name());
    }

    /** Le bout d'un étage atteint (ou son boss vaincu) : le sol s'ouvre sur l'étage suivant. */
    static void openNext(ServerLevel level, DungeonData.Instance inst, DungeonDef def, List<ServerPlayer> near) {
        if (inst.floor >= inst.floors) return;
        boolean boss = isBossFloor(inst.floor + 1, inst.floors);
        DungeonGenerator.Layout l = DungeonGenerator.nextFloor(level, def, inst.bossCenter, level.random, boss, boss ? def.rooms() : 3);
        inst.floor++;
        inst.floorYs.add(l.bossCenter().getY() - 1);
        inst.bossCenter = l.bossCenter();
        inst.bossSpawned = false;
        inst.boss = null;
        DungeonData.get(level).markDirty();
        level.playSound(null, l.entrance(), SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 1f, 0.5f);
        level.playSound(null, l.entrance(), SoundEvents.ZOMBIE_VILLAGER_CONVERTED, SoundSource.HOSTILE, 0.6f, 0.6f);
        for (ServerPlayer p : near) {
            p.sendSystemMessage(Component.translatable(boss ? "msg.colonie.floor_open_boss" : "msg.colonie.floor_open", inst.floor, inst.floors)
                    .withStyle(ChatFormatting.GOLD));
        }
    }

    private static void set(LivingEntity e, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr, double v) {
        AttributeInstance a = e.getAttribute(attr);
        if (a != null) a.setBaseValue(v);
    }

    private static void phases(ServerLevel level, DungeonData.Instance inst, DungeonDef def, LivingEntity boss, float ratio,
                               List<ServerPlayer> near) {
        int phase = boss.getPersistentData().getInt(PHASE_TAG);
        DungeonDef.Boss b = def.boss();
        if (phase < 1 && ratio <= 0.5f) {
            boss.getPersistentData().putInt(PHASE_TAG, 1);
            if (b.minions() != null) {
                for (int i = 0; i < b.minionCount(); i++) {
                    Entity m = b.minions().create(level);
                    if (m instanceof Mob mob) {
                        double a = i * Math.PI * 2 / b.minionCount();
                        mob.moveTo(boss.getX() + Math.cos(a) * 3, boss.getY(), boss.getZ() + Math.sin(a) * 3, 0, 0);
                        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(mob.blockPosition()), MobSpawnType.EVENT, null);
                        mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
                        level.addFreshEntity(mob);
                        level.sendParticles(ParticleTypes.LARGE_SMOKE, mob.getX(), mob.getY() + 1, mob.getZ(), 10, 0.3, 0.5, 0.3, 0.01);
                    }
                }
            }
            for (ServerPlayer p : near) p.sendSystemMessage(Component.translatable("msg.colonie.boss_minions", b.name()).withStyle(ChatFormatting.RED));
        }
        if (phase < 2 && ratio <= 0.25f) {
            boss.getPersistentData().putInt(PHASE_TAG, 2);
            boss.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 20 * 600, 0));
            boss.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 20 * 600, 0));
            level.playSound(null, boss.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1f, 1f);
            for (ServerPlayer p : near) p.sendSystemMessage(Component.translatable("msg.colonie.boss_rage", b.name()).withStyle(ChatFormatting.DARK_RED));
        }
    }

    /** Un boss d'étage vaincu (pas le dernier) : coffre, gloire, quêtes, et le passage vers l'étage suivant. */
    private static void midBoss(ServerLevel level, DungeonData.Instance inst, DungeonDef def) {
        BlockPos chestPos = inst.bossCenter;
        DungeonGenerator.chest(level, chestPos, def.bossLoot(), level.random);
        level.playSound(null, chestPos, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1f, 1f);
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, chestPos.getX() + 0.5, chestPos.getY() + 1, chestPos.getZ() + 0.5, 40, 1, 1, 1, 0.3);
        List<ServerPlayer> heroes = level.getPlayers(p -> p.distanceToSqr(chestPos.getCenter()) < 48 * 48);
        Set<BlockPos> rewarded = new HashSet<>();
        for (ServerPlayer p : heroes) {
            p.sendSystemMessage(Component.translatable("msg.colonie.floor_boss_down", bossName(inst, def), inst.floor, inst.name)
                    .withStyle(ChatFormatting.GOLD));
            fr.colonie.player.Status.notice(p, Component.translatable("status.colonie.floor_cleared", inst.floor), true);
            ColonyData.Colony c = Recruitment.colonyOf(level, p);
            if (c != null && rewarded.add(c.hall)) Nobility.addRenown(level, c, def.renown(), "renown.colonie.dungeon");
            fr.colonie.quest.QuestService.onDungeonCleared(p, inst); // le premier boss suffit pour les contrats
            fr.colonie.player.PlayerData.get(p).addBossKill();
            fr.colonie.player.Status.checkTitles(p);
        }
        inst.lastVisitDay = DungeonLife.today(level);
        inst.warned = false;
        // le passage s'ouvre depuis le pied du coffre
        openNext(level, inst, def, heroes);
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (!(dead.level() instanceof ServerLevel level) || !dead.getPersistentData().contains(BOSS_TAG)) return;
        DungeonData data = DungeonData.get(level);
        DungeonData.Instance inst = data.byId(dead.getPersistentData().getInt(BOSS_TAG));
        if (inst == null || inst.cleared) return;
        removeBar(inst.id);
        DungeonDef def = DungeonLoader.get(inst.def);
        if (def != null && inst.floor < inst.floors) {
            midBoss(level, inst, def);
            return;
        }
        inst.cleared = true;
        data.markDirty();
        BlockPos chestPos = inst.bossCenter;
        DungeonGenerator.chest(level, chestPos, def != null ? def.bossLoot() : net.minecraft.world.level.storage.loot.BuiltInLootTables.SIMPLE_DUNGEON, level.random);
        level.playSound(null, chestPos, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1f, 1f);
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, chestPos.getX() + 0.5, chestPos.getY() + 1, chestPos.getZ() + 0.5, 60, 1, 1, 1, 0.3);
        List<ServerPlayer> heroes = level.getPlayers(p -> p.distanceToSqr(chestPos.getCenter()) < 48 * 48);
        level.getServer().getPlayerList().broadcastSystemMessage(Component.translatable("msg.colonie.dungeon_cleared",
                inst.name, heroes.isEmpty() ? "?" : heroes.get(0).getGameProfile().getName()).withStyle(ChatFormatting.GOLD), false);
        Set<BlockPos> rewarded = new HashSet<>();
        for (ServerPlayer p : heroes) {
            ColonyData.Colony c = Recruitment.colonyOf(level, p);
            if (c != null && rewarded.add(c.hall)) {
                Nobility.addRenown(level, c, def != null ? def.renown() : 40, "renown.colonie.dungeon");
            }
            fr.colonie.quest.QuestService.onDungeonCleared(p, inst);
            fr.colonie.player.PlayerProfile prof = fr.colonie.player.PlayerData.get(p);
            prof.addBossKill();
            prof.addDungeon();
            fr.colonie.player.Status.notice(p, Component.translatable("status.colonie.dungeon_cleared", inst.name), true);
            fr.colonie.player.Status.checkTitles(p);
        }
    }
}
