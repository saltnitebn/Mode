package fr.colonie.player;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.JobType;
import fr.colonie.colony.Ranks;
import fr.colonie.colony.Recruitment;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.npc.TrustLevel;
import fr.colonie.social.Commerce;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.world.Caravans;
import fr.colonie.world.Wanderers;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent.ServerTickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Le groupe d'aventuriers : jusqu'à trois habitants qui quittent un temps leur ville pour suivre le joueur.
 * Ce sont de vraies personnes (leur fiche, leur famille, leur maison les attendent) : on les convainc par
 * l'amitié, ou on engage à la guilde un habitant qui cherche l'aventure. Ils se battent à vos côtés, gagnent
 * des niveaux, tombent à terre comme tout le monde, et rentrent chez eux quand on les renvoie.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class Party {
    private Party() {}

    public static final int MAX = 3;
    /** Prime d'engagement d'un aventurier à la guilde (pour lui), par niveau de combat en plus d'une base. */
    public static final int MERC_BASE = 20, MERC_PER_LEVEL = 2;

    @Nullable
    public static ServerPlayer owner(ColonistEntity npc) {
        if (!(npc.level() instanceof ServerLevel sl)) return null;
        UUID o = npc.record().companion();
        return o == null ? null : sl.getServer().getPlayerList().getPlayer(o);
    }

    public static boolean isMember(ServerPlayer p, ColonistEntity npc) {
        return p.getUUID().equals(npc.record().companion());
    }

    // ================================================================ qui peut venir

    /** Un habitant qu'on peut inviter : adulte, vivant, sans rang ni voyage en cours, pas déjà en route avec quelqu'un. */
    public static boolean canInvite(ServerPlayer p, ColonistEntity npc) {
        NpcRecord r = npc.record();
        long now = ColonieCalendar.get(p.getServer()).totalTicks();
        return r.status() == NpcRecord.Status.VIVANT && (r.role() == NpcRole.NONE || r.role() == NpcRole.ADVENTURER) && r.companion() == null
                && r.caravan() == 0 && r.clan() == 0 && r.hunting() == null && !r.fence() && !npc.isDowned()
                && r.stage(now) == NpcRecord.LifeStage.ADULTE;
    }

    /** Inviter un habitant : il faut sa confiance (simple amitié pour qui n'a pas de travail ou vit dans votre colonie). */
    public static void invite(ServerPlayer p, ColonistEntity npc) {
        if (!canInvite(p, npc) || full(p)) return;
        NpcRecord r = npc.record();
        TrustLevel trust = TrustLevel.of(r.trust(p.getUUID()));
        var mine = Recruitment.colonyOf(p.serverLevel(), p);
        boolean easy = r.job() == null || (mine != null && mine.hall.equals(r.hall()));
        TrustLevel needed = easy ? TrustLevel.AMICAL : TrustLevel.CONFIANCE;
        if (trust.ordinal() < needed.ordinal()) {
            p.sendSystemMessage(Component.translatable("msg.colonie.party_refuse", r.firstName(), trust.displayName(), needed.displayName())
                    .withStyle(ChatFormatting.RED));
            return;
        }
        join(p, npc);
    }

    /** La guilde présente un habitant de la ville qui cherche l'aventure : on paie sa prime, il part avec vous. */
    public static void hire(ServerPlayer p, ColonistEntity master) {
        if (full(p)) return;
        ServerLevel level = p.serverLevel();
        BlockPos hall = master.getTownHall();
        if (hall == null) return;
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        ColonistEntity best = null;
        int bestLvl = -1;
        for (NpcRecord r : WorkSite.members(level, hall)) {
            if (r.id().equals(master.getUUID())) continue;
            if (!(level.getEntity(r.id()) instanceof ColonistEntity body) || !canInvite(p, body)) continue;
            // les gardes et les sans-travail ; jamais un artisan qui tient son atelier
            if (r.job() != null && r.job() != JobType.GUARD && r.hut() != null) continue;
            if (r.stage(now) != NpcRecord.LifeStage.ADULTE) continue;
            int lvl = Ranks.level(r);
            if (lvl > bestLvl) {
                bestLvl = lvl;
                best = body;
            }
        }
        if (best == null) {
            p.sendSystemMessage(Component.translatable("msg.colonie.party_nobody").withStyle(ChatFormatting.YELLOW));
            return;
        }
        int cost = mercCost(best.record());
        if (!Commerce.pay(p, cost)) {
            p.sendSystemMessage(Component.translatable("msg.colonie.stall.no_money", cost, Commerce.wallet(p)).withStyle(ChatFormatting.RED));
            return;
        }
        best.record().addCoins(cost); // la prime est pour lui
        join(p, best);
    }

    public static int mercCost(NpcRecord r) {
        return MERC_BASE + MERC_PER_LEVEL * Ranks.level(r);
    }

    private static boolean full(ServerPlayer p) {
        prune(p);
        if (PlayerData.get(p).party().size() < MAX) return false;
        p.sendSystemMessage(Component.translatable("msg.colonie.party_full", MAX).withStyle(ChatFormatting.YELLOW));
        return true;
    }

    private static void join(ServerPlayer p, ColonistEntity npc) {
        NpcRecord r = npc.record();
        PlayerProfile prof = PlayerData.get(p);
        r.setCompanion(p.getUUID());
        prof.party().add(r.id());
        prof.markDirty();
        npc.setTownHall(null);
        npc.clearRestriction();
        npc.brain().interrupt();
        npc.getNavigation().stop();
        equip(npc);
        npc.refreshName();
        ServerLevel level = p.serverLevel();
        level.playSound(null, npc.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.7f, 1.4f);
        Status.notice(p, Component.translatable("status.colonie.party_join", r.fullName(), Ranks.level(r)), true);
        p.sendSystemMessage(Component.translatable("msg.colonie.party_join", r.fullName()).withStyle(ChatFormatting.GREEN));
    }

    /** Renvoyer un compagnon : il rentre chez lui à pied, et reprend sa vie. */
    public static void dismiss(ServerPlayer p, NpcRecord r) {
        PlayerProfile prof = PlayerData.get(p);
        prof.party().remove(r.id());
        prof.markDirty();
        if (!p.getUUID().equals(r.companion())) return;
        r.setCompanion(null);
        ServerLevel level = p.serverLevel();
        ColonistEntity body = Wanderers.body(level, r.id());
        if (body != null) {
            // il rend les armes du voyage (un garde garde les siennes : la ville les lui rendra)
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (slot.getType() == EquipmentSlot.Type.HUMANOID_ARMOR || slot == EquipmentSlot.MAINHAND) body.setItemSlot(slot, ItemStack.EMPTY);
            }
            body.setTarget(null);
        }
        boolean atHome = body != null && r.hall() != null
                && body.blockPosition().distSqr(r.hall()) < Math.pow(fr.colonie.colony.ColonyData.radius(r.hall()) + 16, 2);
        if (atHome) {
            body.setTownHall(r.hall()); // déjà chez lui : il reprend sa vie sur place
            body.refreshName();
        } else if (r.hall() != null) {
            Caravans.walkHome(level, r, body == null ? p.blockPosition() : body.blockPosition());
            if (body != null) body.refreshName();
        } else if (body != null) {
            body.refreshName();
        }
        p.sendSystemMessage(Component.translatable("msg.colonie.party_leave", r.fullName()).withStyle(ChatFormatting.YELLOW));
    }

    /** Retire du groupe ceux qui ne sont plus là (morts, partis, repris par un autre). */
    private static void prune(ServerPlayer p) {
        PlayerProfile prof = PlayerData.get(p);
        NpcRegistry reg = NpcRegistry.get(p.getServer());
        prof.party().removeIf(id -> {
            NpcRecord r = reg.find(id);
            if (r != null && r.status() == NpcRecord.Status.VIVANT && p.getUUID().equals(r.companion())) return false;
            if (r != null && r.status() != NpcRecord.Status.VIVANT) {
                if (p.getUUID().equals(r.companion())) r.setCompanion(null);
                p.sendSystemMessage(Component.translatable("msg.colonie.party_dead", r.fullName()).withStyle(ChatFormatting.DARK_RED));
            }
            prof.markDirty();
            return true;
        });
    }

    // ================================================================ équipement, niveaux

    /** Les compagnons partent avec leurs armes : meilleures à mesure qu'ils s'aguerrissent. */
    public static void equip(ColonistEntity e) {
        int lvl = Ranks.level(e.record());
        set(e, EquipmentSlot.MAINHAND, lvl >= 30 ? Items.DIAMOND_SWORD : lvl >= 12 ? Items.IRON_SWORD : Items.STONE_SWORD);
        set(e, EquipmentSlot.CHEST, lvl >= 20 ? Items.IRON_CHESTPLATE : lvl >= 8 ? Items.CHAINMAIL_CHESTPLATE : Items.LEATHER_CHESTPLATE);
        set(e, EquipmentSlot.HEAD, lvl >= 15 ? Items.IRON_HELMET : Items.LEATHER_HELMET);
        set(e, EquipmentSlot.LEGS, lvl >= 25 ? Items.IRON_LEGGINGS : lvl >= 10 ? Items.CHAINMAIL_LEGGINGS : null);
        set(e, EquipmentSlot.FEET, lvl >= 30 ? Items.IRON_BOOTS : Items.LEATHER_BOOTS);
        Ranks.applyStats(e, Math.max(1, lvl));
    }

    private static void set(ColonistEntity e, EquipmentSlot slot, @Nullable Item item) {
        ItemStack now = e.getItemBySlot(slot);
        if (item == null ? now.isEmpty() : now.is(item)) return;
        e.setItemSlot(slot, item == null ? ItemStack.EMPTY : new ItemStack(item));
        e.setDropChance(slot, 0f);
    }

    public static void levelUp(ServerLevel level, ColonistEntity npc, int up) {
        ServerPlayer p = owner(npc);
        if (p == null) return;
        equip(npc);
        npc.refreshName();
        Status.notice(p, Component.translatable("status.colonie.party_level", npc.record().firstName(), up), false);
        level.playSound(null, npc.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.6f, 1.2f);
    }

    public static void downed(ServerLevel level, ColonistEntity npc) {
        ServerPlayer p = owner(npc);
        if (p == null) return;
        Status.notice(p, Component.translatable("status.colonie.party_downed", npc.record().firstName()), true);
        p.sendSystemMessage(Component.translatable("msg.colonie.party_downed", npc.record().fullName()).withStyle(ChatFormatting.RED));
    }

    /** On ne blesse pas les siens : ni le joueur ses compagnons, ni les compagnons entre eux. */
    public static boolean friendlyFire(ColonistEntity npc, DamageSource source) {
        UUID o = npc.record().companion();
        if (o == null) return false;
        Entity a = source.getEntity();
        if (a instanceof Player pl && pl.getUUID().equals(o)) return true;
        return a instanceof ColonistEntity c && c != npc && o.equals(c.record().companion());
    }

    /** … ni les compagnons le joueur qu'ils suivent. */
    @SubscribeEvent
    public static void onAttack(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (event.getSource().getEntity() instanceof ColonistEntity c && p.getUUID().equals(c.record().companion())) event.setCanceled(true);
    }

    /** Ce que le joueur abat, son groupe en apprend aussi un peu. */
    @SubscribeEvent
    public static void onKill(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer p) || !(event.getEntity() instanceof Enemy)) return;
        if (event.getEntity() instanceof ColonistEntity) return;
        ServerLevel level = p.serverLevel();
        for (UUID id : PlayerData.get(p).party()) {
            ColonistEntity body = Wanderers.body(level, id);
            if (body == null || body.distanceToSqr(p) > 32 * 32 || body.isDowned()) continue;
            int up = Ranks.fight(body.record(), 12);
            if (up > 0) {
                Ranks.applyStats(body, up);
                levelUp(level, body, up);
            }
        }
    }

    // ================================================================ en route

    private static final java.util.Map<UUID, Integer> STUCK = new java.util.HashMap<>();
    private static final java.util.Map<UUID, Double> LAST_DIST = new java.util.HashMap<>();

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 11) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PlayerProfile prof = PlayerData.get(p);
            if (prof.party().isEmpty()) continue;
            prune(p);
            if (p.isSpectator() || !p.isAlive()) continue;
            ServerLevel level = p.serverLevel();
            NpcRegistry reg = NpcRegistry.get(server);
            for (UUID id : new ArrayList<>(prof.party())) {
                NpcRecord r = reg.find(id);
                if (r == null) continue;
                // un corps resté dans un autre monde s'efface : il nous rejoint ici
                for (ServerLevel l : server.getAllLevels()) {
                    if (l != level && l.getEntity(id) instanceof ColonistEntity other) other.vanish();
                }
                ColonistEntity body = Wanderers.body(level, id);
                if (body == null) {
                    body = Wanderers.spawn(level, r, spotNear(level, p.blockPosition()));
                    if (body != null) {
                        equip(body);
                        body.refreshName();
                    }
                    continue;
                }
                if (body.isDowned()) continue;
                double d = body.distanceToSqr(p);
                if (body.getTarget() != null && d > 18 * 18) body.setTarget(null); // on ne s'éloigne pas de son chef
                // coincé (un mur, une porte fermée) : il ne se rapproche plus depuis 4 secondes
                double prev = LAST_DIST.getOrDefault(id, Double.MAX_VALUE);
                int stuck = d > 8 * 8 && body.getTarget() == null && d > prev - 1 ? STUCK.getOrDefault(id, 0) + 1 : 0;
                STUCK.put(id, stuck);
                LAST_DIST.put(id, d);
                if (d > 28 * 28 || stuck >= 4) {
                    BlockPos s = spotNear(level, p.blockPosition());
                    body.getNavigation().stop();
                    body.teleportTo(s.getX() + 0.5, s.getY(), s.getZ() + 0.5);
                    STUCK.remove(id);
                    LAST_DIST.remove(id);
                }
            }
        }
    }

    /** Le joueur s'en va : ses compagnons attendent « sur le papier » et le rejoindront à son retour. */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        for (UUID id : PlayerData.get(p).party()) {
            ColonistEntity body = Wanderers.body(p.serverLevel(), id);
            if (body != null) body.vanish();
        }
    }

    /** Un endroit où se tenir à côté du joueur (sol ferme, place pour un corps), sinon sa position. */
    private static BlockPos spotNear(ServerLevel level, BlockPos at) {
        for (int i = 0; i < 16; i++) {
            int dx = level.random.nextInt(5) - 2, dz = level.random.nextInt(5) - 2;
            if (dx == 0 && dz == 0) continue;
            for (int dy = 2; dy >= -3; dy--) {
                BlockPos f = at.offset(dx, dy, dz);
                if (level.getBlockState(f.below()).isFaceSturdy(level, f.below(), net.minecraft.core.Direction.UP)
                        && level.getBlockState(f).getCollisionShape(level, f).isEmpty()
                        && level.getBlockState(f.above()).getCollisionShape(level, f.above()).isEmpty()
                        && level.getFluidState(f).isEmpty()) {
                    return f;
                }
            }
        }
        return at;
    }

    // ================================================================ IA

    /** Suivre le joueur quand on ne se bat pas. */
    public static final class FollowGoal extends Goal {
        private final ColonistEntity npc;
        private int recalc;

        public FollowGoal(ColonistEntity npc) {
            this.npc = npc;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (npc.getTarget() != null || npc.isDowned() || !npc.isCompanion()) return false;
            ServerPlayer p = owner(npc);
            return p != null && p.level() == npc.level();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            ServerPlayer p = owner(npc);
            if (p == null) return;
            npc.getLookControl().setLookAt(p, 10f, npc.getMaxHeadXRot());
            if (--recalc > 0) return;
            recalc = 10;
            double d = npc.distanceToSqr(p);
            if (d > 4 * 4) npc.getNavigation().moveTo(p, d > 12 * 12 ? 1.3 : 1.0);
            else npc.getNavigation().stop();
        }

        @Override
        public void stop() {
            npc.getNavigation().stop();
        }
    }

    /** Choisir qui frapper : qui s'en prend au joueur, ce que le joueur attaque, les monstres qui rôdent près de lui. */
    public static final class TargetGoal extends Goal {
        private final ColonistEntity npc;
        private LivingEntity pick;
        private int cooldown;

        public TargetGoal(ColonistEntity npc) {
            this.npc = npc;
            setFlags(EnumSet.of(Flag.TARGET));
        }

        @Override
        public boolean canUse() {
            if (--cooldown > 0 || npc.getTarget() != null || npc.isDowned() || !npc.isCompanion()) return false;
            cooldown = 5; // un coup d'œil toutes les dix ticks (l'IA ne se pose la question qu'un tick sur deux)
            ServerPlayer p = owner(npc);
            if (p == null || p.level() != npc.level()) return false;
            pick = choose(p);
            return pick != null;
        }

        @Override
        public void start() {
            npc.setTarget(pick);
        }

        @Override
        public boolean canContinueToUse() {
            return false;
        }

        private LivingEntity choose(ServerPlayer p) {
            LivingEntity a = p.getLastHurtByMob();
            if (valid(p, a, true) && a.distanceToSqr(p) < 20 * 20) return a;
            LivingEntity b = p.getLastHurtMob();
            if (valid(p, b, false) && p.tickCount - p.getLastHurtMobTimestamp() < 200 && b.distanceToSqr(p) < 20 * 20) return b;
            List<LivingEntity> near = npc.level().getEntitiesOfClass(LivingEntity.class, new AABB(p.blockPosition()).inflate(12),
                    e -> e instanceof Enemy && !(e instanceof Creeper) && valid(p, e, false) && npc.hasLineOfSight(e));
            return near.stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(npc))).orElse(null);
        }

        private boolean valid(ServerPlayer p, @Nullable LivingEntity e, boolean attacker) {
            if (e == null || !e.isAlive() || e == p || e == npc) return false;
            if (e.getPersistentData().contains(fr.colonie.social.GuildExam.TAG)) return false; // l'épreuve se passe seul
            if (e instanceof ColonistEntity c) return c.isBandit() && !c.isDowned();
            if (e instanceof Player) return attacker; // un autre joueur : seulement s'il a frappé le premier
            if (e instanceof OwnableEntity own && p.getUUID().equals(own.getOwnerUUID())) return false;
            return e instanceof Enemy || attacker;
        }
    }
}
