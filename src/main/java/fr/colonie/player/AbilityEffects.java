package fr.colonie.player;

import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.ItemCategory;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.TrustEvent;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.Mule;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Implémentation (serveur) des compétences actives. */
public final class AbilityEffects {
    private AbilityEffects() {}

    // ================= outils =================

    /** Ennemi : monstre, ou créature qui cible le joueur. */
    static boolean isEnemy(ServerPlayer p, Entity e) {
        if (!(e instanceof LivingEntity le) || !le.isAlive() || e == p) return false;
        return e instanceof Enemy || (e instanceof Mob m && m.getTarget() == p);
    }

    /** Allié : autre joueur, PNJ, villageois, animal apprivoisé du joueur. */
    static boolean isAlly(ServerPlayer p, Entity e) {
        if (!(e instanceof LivingEntity le) || !le.isAlive() || e == p) return false;
        return e instanceof Player || e instanceof ColonistEntity || e instanceof AbstractVillager
                || (e instanceof TamableAnimal t && t.isOwnedBy(p));
    }

    static List<LivingEntity> around(ServerPlayer p, double radius, Predicate<Entity> filter) {
        return p.serverLevel().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(radius),
                e -> filter.test(e) && e.distanceToSqr(p) <= radius * radius);
    }

    static List<LivingEntity> enemies(ServerPlayer p, double radius) {
        return around(p, radius, e -> isEnemy(p, e));
    }

    /** Le joueur et ses alliés proches. */
    static List<LivingEntity> selfAndAllies(ServerPlayer p, double radius) {
        List<LivingEntity> out = new ArrayList<>(around(p, radius, e -> isAlly(p, e)));
        out.add(p);
        return out;
    }

    /** L'entité visée (dans l'axe du regard), ou null. */
    @Nullable
    static Entity lookTarget(ServerPlayer p, double range, Predicate<Entity> filter) {
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getLookAngle().scale(range));
        AABB box = p.getBoundingBox().expandTowards(p.getLookAngle().scale(range)).inflate(1.0);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(p, eye, end, box, e -> e != p && filter.test(e), range * range);
        return hit == null ? null : hit.getEntity();
    }

    static void effect(LivingEntity e, Holder<MobEffect> effect, int ticks, int amplifier) {
        e.addEffect(new MobEffectInstance(effect, ticks, amplifier));
    }

    static void fx(ServerPlayer p, ParticleOptions particle, int count, double spread, SoundEvent sound) {
        ServerLevel level = p.serverLevel();
        level.sendParticles(particle, p.getX(), p.getY() + 1, p.getZ(), count, spread, 0.5, spread, 0.05);
        level.playSound(null, p.blockPosition(), sound, SoundSource.PLAYERS, 1f, 1f);
    }

    static void hurt(ServerPlayer p, LivingEntity target, double amount) {
        target.hurt(p.damageSources().playerAttack(p), (float) amount);
    }

    static void knockback(ServerPlayer p, LivingEntity target, double strength) {
        target.knockback(strength, p.getX() - target.getX(), p.getZ() - target.getZ());
    }

    static void say(ServerPlayer p, String key, Object... args) {
        p.displayClientMessage(Component.translatable(key, args), true);
    }

    // ================= Épéiste =================

    static boolean charge(ServerPlayer p, PlayerProfile prof, double power) {
        Vec3 look = p.getLookAngle().multiply(1, 0, 1).normalize();
        p.setDeltaMovement(look.x * 1.8, 0.25, look.z * 1.8);
        p.hurtMarked = true;
        AABB path = p.getBoundingBox().expandTowards(look.scale(5)).inflate(0.6);
        for (LivingEntity e : p.serverLevel().getEntitiesOfClass(LivingEntity.class, path, e -> isEnemy(p, e))) {
            hurt(p, e, 4 * power);
            knockback(p, e, 1.0);
        }
        fx(p, ParticleTypes.CLOUD, 12, 0.4, SoundEvents.PLAYER_ATTACK_KNOCKBACK);
        return true;
    }

    static boolean parry(ServerPlayer p, PlayerProfile prof, double power) {
        effect(p, MobEffects.DAMAGE_RESISTANCE, (int) (60 * power), 2);
        fx(p, ParticleTypes.CRIT, 10, 0.5, SoundEvents.SHIELD_BLOCK);
        return true;
    }

    static boolean warcry(ServerPlayer p, PlayerProfile prof, double power) {
        int t = (int) (200 * power);
        for (LivingEntity e : selfAndAllies(p, 8)) {
            effect(e, MobEffects.DAMAGE_BOOST, t, 0);
            effect(e, MobEffects.MOVEMENT_SPEED, t, 0);
        }
        for (LivingEntity e : enemies(p, 8)) effect(e, MobEffects.WEAKNESS, t, 0);
        fx(p, ParticleTypes.ANGRY_VILLAGER, 8, 1.0, SoundEvents.RAVAGER_ROAR);
        return true;
    }

    static boolean whirlwind(ServerPlayer p, PlayerProfile prof, double power) {
        for (LivingEntity e : enemies(p, 3.5)) {
            hurt(p, e, 5 * power);
            knockback(p, e, 0.6);
        }
        fx(p, ParticleTypes.SWEEP_ATTACK, 8, 1.5, SoundEvents.PLAYER_ATTACK_SWEEP);
        return true;
    }

    // ================= Archer =================

    private static void shoot(ServerPlayer p, float yawOffset, double damage, float speed) {
        Arrow arrow = new Arrow(p.serverLevel(), p, new ItemStack(Items.ARROW), p.getMainHandItem());
        arrow.shootFromRotation(p, p.getXRot(), p.getYRot() + yawOffset, 0f, speed, 0.5f);
        arrow.setBaseDamage(damage);
        arrow.setCritArrow(true);
        arrow.pickup = AbstractArrow.Pickup.CREATIVE_ONLY;
        p.serverLevel().addFreshEntity(arrow);
    }

    static boolean powerShot(ServerPlayer p, PlayerProfile prof, double power) {
        shoot(p, 0, 5 * power, 4.0f);
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.CROSSBOW_SHOOT, SoundSource.PLAYERS, 1f, 0.8f);
        return true;
    }

    static boolean volley(ServerPlayer p, PlayerProfile prof, double power) {
        for (int i = -2; i <= 2; i++) shoot(p, i * 6f, 2.5 * power, 3.0f);
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 1f, 1f);
        return true;
    }

    static boolean trap(ServerPlayer p, PlayerProfile prof, double power) {
        Vec3 eye = p.getEyePosition();
        HitResult hit = p.level().clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(20)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        Vec3 pos = hit.getType() == HitResult.Type.MISS ? p.position().add(p.getLookAngle().scale(4)) : hit.getLocation();
        // Les ennemis dans la zone sont entravés (le lanceur et ses alliés ne sont pas touchés)
        AABB zone = new AABB(pos, pos).inflate(3.5, 2, 3.5);
        int caught = 0;
        for (LivingEntity e : p.serverLevel().getEntitiesOfClass(LivingEntity.class, zone, e -> isEnemy(p, e))) {
            effect(e, MobEffects.MOVEMENT_SLOWDOWN, (int) (200 * power), 3);
            caught++;
        }
        p.serverLevel().sendParticles(ParticleTypes.CRIT, pos.x, pos.y + 0.2, pos.z, 40, 2.5, 0.1, 2.5, 0.0);
        say(p, "msg.colonie.trapped", caught);
        p.serverLevel().playSound(null, BlockPos.containing(pos), SoundEvents.TRIPWIRE_ATTACH, SoundSource.PLAYERS, 1f, 1f);
        return true;
    }

    static boolean tracking(ServerPlayer p, PlayerProfile prof, double power) {
        List<LivingEntity> found = enemies(p, 32);
        for (LivingEntity e : found) effect(e, MobEffects.GLOWING, (int) (200 * power), 0);
        say(p, "msg.colonie.tracked", found.size());
        return true;
    }

    // ================= Mage =================

    static boolean fireball(ServerPlayer p, PlayerProfile prof, double power) {
        Vec3 look = p.getLookAngle();
        int count = power >= 1.5 ? 2 : 1;
        for (int i = 0; i < count; i++) {
            SmallFireball fb = new SmallFireball(p.level(), p, look.scale(1.0));
            Vec3 start = p.getEyePosition().add(look.scale(1.2)).add(0, -0.2 + i * 0.4, 0);
            fb.setPos(start.x, start.y, start.z);
            p.level().addFreshEntity(fb);
        }
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1f, 1f);
        return true;
    }

    static boolean barrier(ServerPlayer p, PlayerProfile prof, double power) {
        effect(p, MobEffects.ABSORPTION, 200, Math.min(4, (int) (power * 1.5)));
        effect(p, MobEffects.DAMAGE_RESISTANCE, 200, 0);
        fx(p, ParticleTypes.ENCHANT, 30, 0.8, SoundEvents.ILLUSIONER_PREPARE_MIRROR);
        return true;
    }

    static boolean light(ServerPlayer p, PlayerProfile prof, double power) {
        effect(p, MobEffects.NIGHT_VISION, (int) (2400 * power), 0);
        for (LivingEntity e : enemies(p, 16)) effect(e, MobEffects.GLOWING, 100, 0);
        fx(p, ParticleTypes.END_ROD, 20, 0.8, SoundEvents.AMETHYST_BLOCK_CHIME);
        return true;
    }

    static boolean blink(ServerPlayer p, PlayerProfile prof, double power) {
        double range = 8 + 4 * (power - 1);
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        HitResult hit = p.level().clip(new ClipContext(eye, eye.add(look.scale(range)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        Vec3 dest = hit.getLocation().subtract(look.scale(0.7)).subtract(0, p.getEyeHeight(), 0);
        for (int dy = 0; dy <= 2; dy++) {
            Vec3 cand = dest.add(0, dy, 0);
            AABB box = p.getBoundingBox().move(cand.subtract(p.position()));
            if (p.level().noCollision(p, box)) {
                p.serverLevel().sendParticles(ParticleTypes.PORTAL, p.getX(), p.getY() + 1, p.getZ(), 30, 0.3, 0.6, 0.3, 0.2);
                p.teleportTo(cand.x, cand.y, cand.z);
                p.resetFallDistance();
                fx(p, ParticleTypes.PORTAL, 30, 0.3, SoundEvents.ENDERMAN_TELEPORT);
                return true;
            }
        }
        say(p, "msg.colonie.no_room");
        return false;
    }

    // ================= Prêtre =================

    static boolean heal(ServerPlayer p, PlayerProfile prof, double power) {
        Entity t = lookTarget(p, 10, e -> e instanceof LivingEntity && (!isEnemy(p, e) || e instanceof ColonistEntity));
        LivingEntity target = t instanceof LivingEntity le ? le : p;
        boolean wasHurt = target.getHealth() < target.getMaxHealth();
        if (target instanceof ColonistEntity downed && downed.isDowned()) {
            downed.revive();
            wasHurt = true;
        }
        target.heal((float) (6 * power));
        p.serverLevel().sendParticles(ParticleTypes.HEART, target.getX(), target.getY() + 1.5, target.getZ(), 5, 0.4, 0.4, 0.4, 0);
        p.serverLevel().playSound(null, target.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1f, 1.4f);
        if (wasHurt && target instanceof ColonistEntity npc) {
            NpcInteractions.witness(p, npc, npc.record(), TrustEvent.SOIN);
        }
        return true;
    }

    static boolean blessing(ServerPlayer p, PlayerProfile prof, double power) {
        for (LivingEntity e : selfAndAllies(p, 8)) effect(e, MobEffects.REGENERATION, (int) (200 * power), 1);
        fx(p, ParticleTypes.HAPPY_VILLAGER, 20, 2.0, SoundEvents.BEACON_POWER_SELECT);
        return true;
    }

    static boolean purify(ServerPlayer p, PlayerProfile prof, double power) {
        for (LivingEntity e : selfAndAllies(p, 8)) {
            List<Holder<MobEffect>> bad = new ArrayList<>();
            for (MobEffectInstance inst : e.getActiveEffects()) {
                if (inst.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) bad.add(inst.getEffect());
            }
            bad.forEach(e::removeEffect);
            e.clearFire();
        }
        for (LivingEntity e : around(p, 8, e -> e.getType().is(EntityTypeTags.UNDEAD))) {
            e.hurt(p.damageSources().indirectMagic(p, p), (float) (6 * power));
            e.igniteForSeconds(3);
        }
        fx(p, ParticleTypes.END_ROD, 30, 2.0, SoundEvents.BEACON_ACTIVATE);
        return true;
    }

    static boolean grace(ServerPlayer p, PlayerProfile prof, double power) {
        for (LivingEntity e : selfAndAllies(p, 10)) {
            e.heal((float) (10 * power));
            effect(e, MobEffects.ABSORPTION, 600, 0);
        }
        fx(p, ParticleTypes.TOTEM_OF_UNDYING, 40, 2.0, SoundEvents.TOTEM_USE);
        return true;
    }

    // ================= Voleur =================

    static boolean vanish(ServerPlayer p, PlayerProfile prof, double power) {
        effect(p, MobEffects.INVISIBILITY, (int) (200 * power), 0);
        effect(p, MobEffects.MOVEMENT_SPEED, (int) (200 * power), 0);
        fx(p, ParticleTypes.SMOKE, 20, 0.4, SoundEvents.ILLUSIONER_CAST_SPELL);
        return true;
    }

    static boolean backstab(ServerPlayer p, PlayerProfile prof, double power) {
        prof.setBackstabUntil(p.level().getGameTime() + 100);
        say(p, "msg.colonie.backstab_ready");
        return true;
    }

    static boolean pickpocket(ServerPlayer p, PlayerProfile prof, double power) {
        Entity t = lookTarget(p, 3.5, e -> e instanceof ColonistEntity);
        if (!(t instanceof ColonistEntity npc)) {
            say(p, "msg.colonie.no_target");
            return false;
        }
        NpcRecord r = npc.record();
        double chance = 0.35 + 0.01 * (prof.level(Skill.FURTIVITE) - 1);
        if (p.getRandom().nextDouble() < chance) {
            int amount = (int) Math.min(r.coins(), 3 + prof.level(Skill.FURTIVITE) / 5);
            r.addCoins(-amount);
            if (amount > 0) {
                ItemStack loot = new ItemStack(Items.GOLD_NUGGET, amount);
                if (!p.getInventory().add(loot)) p.drop(loot, false);
            }
            say(p, "msg.colonie.pickpocket_ok", amount, r.firstName());
        } else {
            NpcInteractions.witness(p, npc, r, TrustEvent.VOL);
            for (LivingEntity w : around(p, 16, e -> e instanceof ColonistEntity && e != npc)) {
                ColonistEntity other = (ColonistEntity) w;
                if (other.hasLineOfSight(p)) NpcInteractions.witness(p, other, other.record(), TrustEvent.VOL_TEMOIN);
            }
            p.sendSystemMessage(Component.translatable("msg.colonie.pickpocket_caught", r.firstName()).withStyle(ChatFormatting.RED));
        }
        return true;
    }

    static boolean smoke(ServerPlayer p, PlayerProfile prof, double power) {
        for (LivingEntity e : enemies(p, 6)) {
            effect(e, MobEffects.BLINDNESS, (int) (100 * power), 0);
            effect(e, MobEffects.MOVEMENT_SLOWDOWN, (int) (100 * power), 1);
            if (e instanceof Mob m && m.getTarget() == p) m.setTarget(null);
        }
        effect(p, MobEffects.INVISIBILITY, 60, 0);
        fx(p, ParticleTypes.CAMPFIRE_COSY_SMOKE, 40, 2.0, SoundEvents.FIRE_EXTINGUISH);
        return true;
    }

    // ================= Marchand =================

    static boolean appraise(ServerPlayer p, PlayerProfile prof, double power) {
        Entity t = lookTarget(p, 16, e -> e instanceof ColonistEntity);
        if (!(t instanceof ColonistEntity npc)) {
            say(p, "msg.colonie.no_target");
            return false;
        }
        NpcRecord r = npc.record();
        p.sendSystemMessage(Component.translatable("msg.colonie.appraise", r.fullName(), r.coins(),
                list(r.personality().likes()), list(r.personality().dislikes()), r.personality().main().displayName())
                .withStyle(ChatFormatting.GOLD));
        return true;
    }

    private static Component list(java.util.Set<ItemCategory> cats) {
        var out = Component.empty();
        boolean first = true;
        for (ItemCategory c : cats) {
            if (!first) out.append(", ");
            out.append(c.displayName());
            first = false;
        }
        return out;
    }

    static boolean bargain(ServerPlayer p, PlayerProfile prof, double power) {
        effect(p, MobEffects.HERO_OF_THE_VILLAGE, 1200, power >= 1.5 ? 1 : 0);
        fx(p, ParticleTypes.HAPPY_VILLAGER, 15, 0.6, SoundEvents.VILLAGER_YES);
        return true;
    }

    static boolean eloquence(ServerPlayer p, PlayerProfile prof, double power) {
        prof.setEloquenceUntil(p.level().getGameTime() + (long) (1200 * power));
        say(p, "msg.colonie.eloquence");
        fx(p, ParticleTypes.NOTE, 10, 0.6, SoundEvents.VILLAGER_CELEBRATE);
        return true;
    }

    static boolean caravan(ServerPlayer p, PlayerProfile prof, double power) {
        Mule mule = EntityType.MULE.create(p.serverLevel());
        if (mule == null) return false;
        mule.moveTo(p.getX() + 1, p.getY(), p.getZ() + 1, p.getYRot(), 0);
        mule.setTamed(true);
        mule.setOwnerUUID(p.getUUID());
        mule.setChest(true);
        mule.setCustomName(Component.translatable("item.colonie.kit.mule"));
        p.serverLevel().addFreshEntity(mule);
        fx(p, ParticleTypes.HAPPY_VILLAGER, 10, 1.0, SoundEvents.MULE_AMBIENT);
        return true;
    }

    // ================= Forgeron =================

    static boolean repair(ServerPlayer p, PlayerProfile prof, double power) {
        ItemStack s = p.getMainHandItem();
        if (!s.isDamageableItem() || !s.isDamaged()) {
            say(p, "msg.colonie.nothing_to_repair");
            return false;
        }
        int amount = (int) (s.getMaxDamage() * 0.25 * power);
        s.setDamageValue(Math.max(0, s.getDamageValue() - amount));
        fx(p, ParticleTypes.CRIT, 10, 0.3, SoundEvents.ANVIL_USE);
        return true;
    }

    static boolean sharpen(ServerPlayer p, PlayerProfile prof, double power) {
        ItemStack s = p.getMainHandItem();
        if (!(s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES))) {
            say(p, "msg.colonie.need_weapon");
            return false;
        }
        Holder<Enchantment> sharp = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS);
        int current = net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(sharp, s);
        int max = power >= 1.5 ? 4 : 3;
        if (current >= max) {
            say(p, "msg.colonie.already_sharp");
            return false;
        }
        s.enchant(sharp, current + 1);
        fx(p, ParticleTypes.ENCHANT, 20, 0.4, SoundEvents.GRINDSTONE_USE);
        return true;
    }

    static boolean ironSkin(ServerPlayer p, PlayerProfile prof, double power) {
        effect(p, MobEffects.DAMAGE_RESISTANCE, (int) (300 * power), 1);
        fx(p, ParticleTypes.CRIT, 15, 0.5, SoundEvents.ARMOR_EQUIP_IRON.value());
        return true;
    }

    static boolean hammerBlow(ServerPlayer p, PlayerProfile prof, double power) {
        for (LivingEntity e : enemies(p, 4)) {
            hurt(p, e, 4 * power);
            effect(e, MobEffects.MOVEMENT_SLOWDOWN, 60, 3);
            knockback(p, e, 0.8);
        }
        fx(p, ParticleTypes.EXPLOSION, 3, 1.0, SoundEvents.ANVIL_LAND);
        return true;
    }

    // ================= Paysan =================

    static boolean greenThumb(ServerPlayer p, PlayerProfile prof, double power) {
        ServerLevel level = p.serverLevel();
        int r = 4 + (int) (power * 2) - 2;
        int grown = 0;
        for (BlockPos pos : BlockPos.betweenClosed(p.blockPosition().offset(-r, -1, -r), p.blockPosition().offset(r, 1, r))) {
            BlockState st = level.getBlockState(pos);
            Block b = st.getBlock();
            if (!(b instanceof CropBlock || b instanceof StemBlock || b instanceof SaplingBlock)) continue;
            if (b instanceof BonemealableBlock bb && bb.isValidBonemealTarget(level, pos, st)) {
                bb.performBonemeal(level, level.random, pos.immutable(), st);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 3, 0.3, 0.3, 0.3, 0);
                grown++;
            }
        }
        if (grown == 0) {
            say(p, "msg.colonie.no_crops");
            return false;
        }
        level.playSound(null, p.blockPosition(), SoundEvents.BONE_MEAL_USE, SoundSource.PLAYERS, 1f, 1f);
        return true;
    }

    static boolean harvest(ServerPlayer p, PlayerProfile prof, double power) {
        ServerLevel level = p.serverLevel();
        int r = 6;
        int count = 0;
        for (BlockPos pos : BlockPos.betweenClosed(p.blockPosition().offset(-r, -1, -r), p.blockPosition().offset(r, 1, r))) {
            BlockState st = level.getBlockState(pos);
            if (st.getBlock() instanceof CropBlock cb && cb.isMaxAge(st)) {
                Block.dropResources(st, level, pos, null, p, p.getMainHandItem());
                level.setBlock(pos, cb.getStateForAge(0), 3);
                count++;
            }
        }
        if (count == 0) {
            say(p, "msg.colonie.no_crops");
            return false;
        }
        say(p, "msg.colonie.harvested", count);
        level.playSound(null, p.blockPosition(), SoundEvents.CROP_BREAK, SoundSource.PLAYERS, 1f, 1f);
        return true;
    }

    static boolean endurance(ServerPlayer p, PlayerProfile prof, double power) {
        effect(p, MobEffects.SATURATION, 2, (int) power);
        effect(p, MobEffects.DIG_SPEED, (int) (600 * power), 0);
        fx(p, ParticleTypes.HAPPY_VILLAGER, 10, 0.5, SoundEvents.GENERIC_EAT);
        return true;
    }

    static boolean companion(ServerPlayer p, PlayerProfile prof, double power) {
        List<TamableAnimal> pets = p.serverLevel().getEntitiesOfClass(TamableAnimal.class, p.getBoundingBox().inflate(24),
                a -> a.isOwnedBy(p) && a.isAlive());
        if (pets.isEmpty()) {
            say(p, "msg.colonie.no_companion");
            return false;
        }
        for (TamableAnimal a : pets) {
            a.heal(a.getMaxHealth());
            effect(a, MobEffects.DAMAGE_BOOST, (int) (600 * power), 0);
            effect(a, MobEffects.REGENERATION, 200, 0);
        }
        fx(p, ParticleTypes.HEART, 10, 1.0, SoundEvents.WOLF_AMBIENT);
        return true;
    }

    // ================= Barde =================

    static boolean charm(ServerPlayer p, PlayerProfile prof, double power) {
        Entity t = lookTarget(p, 8, e -> e instanceof ColonistEntity);
        if (!(t instanceof ColonistEntity npc)) {
            say(p, "msg.colonie.no_target");
            return false;
        }
        NpcInteractions.witness(p, npc, npc.record(), TrustEvent.CHARME);
        return true;
    }

    static boolean inspiration(ServerPlayer p, PlayerProfile prof, double power) {
        int t = (int) (400 * power);
        for (LivingEntity e : selfAndAllies(p, 10)) {
            effect(e, MobEffects.MOVEMENT_SPEED, t, 0);
            effect(e, MobEffects.DIG_SPEED, t, 0);
            effect(e, MobEffects.DAMAGE_BOOST, t, 0);
        }
        fx(p, ParticleTypes.NOTE, 20, 2.0, SoundEvents.NOTE_BLOCK_HARP.value());
        return true;
    }

    static boolean lullaby(ServerPlayer p, PlayerProfile prof, double power) {
        for (LivingEntity e : enemies(p, 6)) {
            effect(e, MobEffects.MOVEMENT_SLOWDOWN, (int) (120 * power), 4);
            effect(e, MobEffects.WEAKNESS, (int) (120 * power), 1);
        }
        fx(p, ParticleTypes.NOTE, 20, 3.0, SoundEvents.NOTE_BLOCK_FLUTE.value());
        return true;
    }

    static boolean rumors(ServerPlayer p, PlayerProfile prof, double power) {
        List<LivingEntity> people = around(p, 64, e -> e instanceof ColonistEntity || e instanceof AbstractVillager);
        for (LivingEntity e : people) effect(e, MobEffects.GLOWING, (int) (200 * power), 0);
        say(p, "msg.colonie.rumors", people.size());
        return true;
    }

    // ================= Brigand =================

    /** Fin de l'embuscade en cours (temps de jeu), par joueur : le premier coup porté la déclenche. */
    private static final java.util.Map<java.util.UUID, Long> AMBUSH_UNTIL = new java.util.HashMap<>();

    static boolean ambush(ServerPlayer p, PlayerProfile prof, double power) {
        int t = (int) (160 * power);
        effect(p, MobEffects.INVISIBILITY, t, 0);
        AMBUSH_UNTIL.put(p.getUUID(), p.level().getGameTime() + t);
        fx(p, ParticleTypes.SMOKE, 12, 0.4, SoundEvents.SWEET_BERRY_BUSH_PLACE);
        say(p, "msg.colonie.ambush_ready");
        return true;
    }

    /** Le coup qui sort de l'embuscade : dégâts doublés, la victime reste sonnée ; le brigand se montre. */
    public static float ambushStrike(ServerPlayer p, LivingEntity target, float amount) {
        Long until = AMBUSH_UNTIL.get(p.getUUID());
        if (until == null) return amount;
        AMBUSH_UNTIL.remove(p.getUUID());
        if (p.level().getGameTime() > until) return amount;
        p.removeEffect(MobEffects.INVISIBILITY);
        effect(target, MobEffects.MOVEMENT_SLOWDOWN, 60, 2);
        effect(target, MobEffects.CONFUSION, 80, 0);
        p.serverLevel().playSound(null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1f, 0.8f);
        return amount * 2;
    }

    static boolean holdUp(ServerPlayer p, PlayerProfile prof, double power) {
        Entity t = lookTarget(p, 10, e -> e instanceof ColonistEntity c && c.record().role() == fr.colonie.npc.NpcRole.TRADER);
        if (!(t instanceof ColonistEntity merchant)) {
            say(p, "msg.colonie.holdup_no_target");
            return false;
        }
        double strength = prof.level(Skill.COMBAT) * power;
        fx(p, ParticleTypes.ANGRY_VILLAGER, 6, 0.6, SoundEvents.VINDICATOR_CELEBRATE);
        return fr.colonie.world.Caravans.holdUp(p, merchant, strength);
    }

    static boolean knockout(ServerPlayer p, PlayerProfile prof, double power) {
        Entity t = lookTarget(p, 3.5, e -> e instanceof LivingEntity && e.isAlive());
        if (!(t instanceof LivingEntity target)) {
            say(p, "msg.colonie.no_target");
            return false;
        }
        hurt(p, target, 3 * power);
        int d = (int) (60 * power);
        effect(target, MobEffects.MOVEMENT_SLOWDOWN, d, 3);
        effect(target, MobEffects.WEAKNESS, d, 1);
        effect(target, MobEffects.BLINDNESS, d, 0);
        if (target instanceof Mob m) m.setTarget(null);
        p.serverLevel().sendParticles(ParticleTypes.CRIT, target.getX(), target.getEyeY(), target.getZ(), 12, 0.3, 0.2, 0.3, 0.1);
        p.serverLevel().playSound(null, target.blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.5f, 1.6f);
        return true;
    }

    static boolean terror(ServerPlayer p, PlayerProfile prof, double power) {
        int t = (int) (160 * power);
        // monstres, et tous ceux qui pourraient vous tenir tête (gardes, escortes) ; les brigands sont de votre bord
        for (LivingEntity e : around(p, 8, e -> isEnemy(p, e)
                || (e instanceof ColonistEntity c && c.isAlive() && !c.isBandit() && !c.isChild()))) {
            effect(e, MobEffects.WEAKNESS, t, 1);
            effect(e, MobEffects.MOVEMENT_SLOWDOWN, t, 0);
        }
        effect(p, MobEffects.DAMAGE_BOOST, t, 0);
        fx(p, ParticleTypes.ANGRY_VILLAGER, 10, 1.2, SoundEvents.RAVAGER_ROAR);
        return true;
    }
}
