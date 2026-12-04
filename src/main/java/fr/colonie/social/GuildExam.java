package fr.colonie.social;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import fr.colonie.player.Status;
import fr.colonie.player.Title;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent.ServerTickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * L'examen de rang de la guilde des aventuriers : quand l'aventurier a les points, le maître de guilde lui fait
 * passer l'épreuve. Des adversaires à la mesure du rang visé attendent hors des murs ; il faut tous les vaincre
 * en dix minutes, sans tomber. Réussi : on monte d'un rang (F, E, D, C, B, A, S). Raté : on peut retenter plus tard.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class GuildExam {
    private GuildExam() {}

    public static final String TAG = "colonie_exam";
    private static final int DURATION = 20 * 60 * 10;
    private static final int RETRY_DELAY = 20 * 60 * 5;

    private static final class Exam {
        final int target;
        final BlockPos arena;
        final long deadline;
        final List<UUID> foes = new ArrayList<>();
        final ServerBossEvent bar;
        int total;

        Exam(int target, BlockPos arena, long deadline) {
            this.target = target;
            this.arena = arena;
            this.deadline = deadline;
            this.bar = new ServerBossEvent(Component.empty(), BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.PROGRESS);
        }
    }

    private static final Map<UUID, Exam> EXAMS = new HashMap<>();
    private static final Map<UUID, Long> RETRY = new HashMap<>();

    public static boolean running(ServerPlayer p) {
        return EXAMS.containsKey(p.getUUID());
    }

    /** Les adversaires de l'épreuve, selon le rang visé. */
    private static List<EntityType<?>> foes(int target) {
        return switch (target) {
            case 1 -> List.of(EntityType.ZOMBIE, EntityType.ZOMBIE, EntityType.ZOMBIE);
            case 2 -> List.of(EntityType.SKELETON, EntityType.SKELETON, EntityType.SPIDER, EntityType.SPIDER);
            case 3 -> List.of(EntityType.VINDICATOR, EntityType.VINDICATOR, EntityType.PILLAGER, EntityType.PILLAGER);
            case 4 -> List.of(EntityType.VINDICATOR, EntityType.VINDICATOR, EntityType.VINDICATOR, EntityType.WITCH);
            case 5 -> List.of(EntityType.RAVAGER, EntityType.PILLAGER, EntityType.PILLAGER, EntityType.VINDICATOR);
            default -> List.of(EntityType.WITHER_SKELETON, EntityType.WITHER_SKELETON, EntityType.EVOKER, EntityType.RAVAGER);
        };
    }

    public static void start(ServerPlayer p, ColonistEntity master) {
        PlayerProfile prof = PlayerData.get(p);
        if (running(p) || !Guilds.examReady(prof)) return;
        ServerLevel level = p.serverLevel();
        long now = level.getGameTime();
        Long retry = RETRY.get(p.getUUID());
        if (retry != null && now < retry) {
            p.sendSystemMessage(Component.translatable("msg.colonie.exam_wait", (retry - now) / 1200 + 1).withStyle(ChatFormatting.YELLOW));
            return;
        }
        BlockPos arena = arena(level, master);
        int target = prof.advRank() + 1;
        Exam exam = new Exam(target, arena, now + DURATION);
        List<EntityType<?>> list = foes(target);
        for (int i = 0; i < list.size(); i++) {
            Entity e = list.get(i).create(level);
            if (!(e instanceof Mob mob)) continue;
            double a = i * Math.PI * 2 / list.size();
            BlockPos spot = ground(level, arena.offset((int) Math.round(Math.cos(a) * 3), 0, (int) Math.round(Math.sin(a) * 3)));
            mob.moveTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, level.random.nextFloat() * 360, 0);
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(spot), MobSpawnType.EVENT, null);
            if (target >= 6 && i == 0) champion(mob);
            mob.setItemSlot(EquipmentSlot.HEAD, mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty()
                    ? new ItemStack(Items.LEATHER_HELMET) : mob.getItemBySlot(EquipmentSlot.HEAD));
            for (EquipmentSlot slot : EquipmentSlot.values()) mob.setDropChance(slot, 0f);
            mob.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, DURATION, 0, false, false));
            mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, DURATION, 0, false, false));
            AttributeInstance follow = mob.getAttribute(Attributes.FOLLOW_RANGE);
            if (follow != null) follow.setBaseValue(48);
            mob.setCustomName(Component.translatable("exam.colonie.foe", Guilds.letter(target)).withStyle(ChatFormatting.GOLD));
            mob.setPersistenceRequired();
            mob.getPersistentData().putUUID(TAG, p.getUUID());
            level.addFreshEntity(mob);
            exam.foes.add(mob.getUUID());
        }
        exam.total = exam.foes.size();
        EXAMS.put(p.getUUID(), exam);
        exam.bar.addPlayer(p);
        update(exam, now);
        // la boussole qui mène à l'épreuve
        ItemStack compass = new ItemStack(Items.COMPASS);
        compass.set(DataComponents.LODESTONE_TRACKER, new LodestoneTracker(Optional.of(GlobalPos.of(level.dimension(), arena)), false));
        compass.set(DataComponents.CUSTOM_NAME, Component.translatable("exam.colonie.compass").withStyle(ChatFormatting.GOLD));
        if (!p.getInventory().add(compass)) p.drop(compass, false);
        Component say = Component.translatable("exam.colonie.start", Guilds.letter(target), exam.total, dist(p, arena));
        p.sendSystemMessage(Component.translatable("talk.colonie.says", Component.literal(master.record().fullName()).withStyle(ChatFormatting.YELLOW), say));
        Status.notice(p, Component.translatable("status.colonie.exam_start", Guilds.letter(target)), true);
        level.playSound(null, p.blockPosition(), SoundEvents.RAID_HORN.value(), SoundSource.PLAYERS, 0.7f, 1.2f);
    }

    private static String dist(ServerPlayer p, BlockPos pos) {
        return String.valueOf((int) Math.sqrt(p.blockPosition().distSqr(pos)));
    }

    /** Le champion de l'épreuve du rang S : un adversaire bien plus solide que les autres. */
    private static void champion(Mob mob) {
        set(mob, Attributes.MAX_HEALTH, 160);
        set(mob, Attributes.ATTACK_DAMAGE, 12);
        set(mob, Attributes.ARMOR, 10);
        mob.setHealth(mob.getMaxHealth());
        mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
    }

    private static void set(Mob mob, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr, double v) {
        AttributeInstance a = mob.getAttribute(attr);
        if (a != null) a.setBaseValue(v);
    }

    /** Hors des murs, du côté du maître de guilde : un terrain où l'on se bat sans gêner les habitants. */
    private static BlockPos arena(ServerLevel level, ColonistEntity master) {
        BlockPos hall = master.getTownHall();
        BlockPos from = hall != null ? hall : master.blockPosition();
        Vec3 dir = master.position().subtract(Vec3.atCenterOf(from));
        if (dir.horizontalDistanceSqr() < 1) dir = new Vec3(1, 0, 0);
        dir = new Vec3(dir.x, 0, dir.z).normalize();
        int r = ColonyData.radius(hall) + 20;
        return ground(level, BlockPos.containing(from.getX() + dir.x * r, from.getY(), from.getZ() + dir.z * r));
    }

    private static BlockPos ground(ServerLevel level, BlockPos p) {
        level.getChunk(p.getX() >> 4, p.getZ() >> 4);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ());
        return new BlockPos(p.getX(), y, p.getZ());
    }

    private static void update(Exam exam, long now) {
        int left = exam.foes.size();
        long secs = Math.max(0, (exam.deadline - now) / 20);
        exam.bar.setName(Component.translatable("exam.colonie.bar", Guilds.letter(exam.target), left, secs / 60, String.format("%02d", secs % 60)));
        exam.bar.setProgress(exam.total == 0 ? 0 : left / (float) exam.total);
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (EXAMS.isEmpty()) return;
        ServerLevel level = event.getServer().overworld();
        long now = level.getGameTime();
        if (now % 20 != 0) return;
        for (var it = EXAMS.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            Exam exam = en.getValue();
            ServerPlayer p = event.getServer().getPlayerList().getPlayer(en.getKey());
            exam.foes.removeIf(id -> !(level.getEntity(id) instanceof Mob m) || !m.isAlive());
            if (p == null || !p.isAlive() || now > exam.deadline) {
                fail(level, p, exam);
                it.remove();
            } else if (exam.foes.isEmpty()) {
                pass(p, exam);
                it.remove();
            } else {
                update(exam, now);
            }
        }
    }

    private static void fail(ServerLevel level, ServerPlayer p, Exam exam) {
        exam.bar.removeAllPlayers();
        for (UUID id : exam.foes) {
            Entity e = level.getEntity(id);
            if (e != null) {
                level.sendParticles(ParticleTypes.POOF, e.getX(), e.getY() + 1, e.getZ(), 10, 0.3, 0.5, 0.3, 0.02);
                e.discard();
            }
        }
        if (p != null) {
            RETRY.put(p.getUUID(), level.getGameTime() + RETRY_DELAY);
            p.sendSystemMessage(Component.translatable("exam.colonie.failed", Guilds.letter(exam.target)).withStyle(ChatFormatting.RED));
            Status.notice(p, Component.translatable("status.colonie.exam_failed"), false);
        }
    }

    private static void pass(ServerPlayer p, Exam exam) {
        exam.bar.removeAllPlayers();
        PlayerProfile prof = PlayerData.get(p);
        prof.setAdvRank(exam.target);
        String letter = Guilds.letter(exam.target);
        Status.notice(p, Component.translatable("status.colonie.rank_up", letter), true);
        p.sendSystemMessage(Component.translatable("exam.colonie.passed", Guilds.rankName(Guilds.ADVENTURER, exam.target))
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1f, 1f);
        p.serverLevel().sendParticles(ParticleTypes.TOTEM_OF_UNDYING, p.getX(), p.getY() + 1, p.getZ(), 40, 0.5, 1, 0.5, 0.3);
        if (exam.target >= 5) {
            p.server.getPlayerList().broadcastSystemMessage(Component.translatable("exam.colonie.broadcast",
                    p.getGameProfile().getName(), letter).withStyle(ChatFormatting.GOLD), false);
        }
        if (exam.target >= Guilds.ADV_MAX) Status.grantTitle(p, Title.LEGEND);
        GuildCard.refresh(p);
        fr.colonie.player.ProfileService.sync(p);
    }
}
