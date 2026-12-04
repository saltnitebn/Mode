package fr.colonie.colony;

import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRole;
import fr.colonie.skills.Skill;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Les niveaux des combattants (gardes et bandits) : le niveau de combat monte en s'entraînant à la caserne
 * (jusqu'au niveau {@link #TRAINING_CAP}), puis seulement en se battant pour de vrai. Il donne des points de
 * vie, de la force, un grade et un meilleur équipement.
 */
public final class Ranks {
    private Ranks() {}

    /** Au-delà, l'entraînement n'apprend plus rien : il faut des vrais combats. */
    public static final int TRAINING_CAP = 20;
    public static final int SERGEANT = 15, CAPTAIN = 30;

    public enum Rank {
        RECRUIT("recruit"), GUARD("guard"), SERGEANT("sergeant"), CAPTAIN("captain");

        public final String id;

        Rank(String id) {
            this.id = id;
        }
    }

    public static int level(NpcRecord r) {
        return r.skills().level(Skill.COMBAT);
    }

    public static Rank rank(NpcRecord r) {
        if (r.training() > 0) return Rank.RECRUIT;
        int l = level(r);
        return l >= CAPTAIN ? Rank.CAPTAIN : l >= SERGEANT ? Rank.SERGEANT : Rank.GUARD;
    }

    /** Un combattant : garde de la ville, ou bandit. */
    public static boolean fighter(NpcRecord r) {
        return r.job() == JobType.GUARD || r.role() == NpcRole.BANDIT || r.role() == NpcRole.BANDIT_CHIEF || r.companion() != null;
    }

    /** Ce qui suit le nom : « Sergent (niv. 17) », « Bandit (niv. 6) »… ou null pour les autres. */
    public static Component title(NpcRecord r) {
        if (r.role() == NpcRole.BANDIT || r.role() == NpcRole.BANDIT_CHIEF) {
            return Component.translatable("rank.colonie.level", r.role().displayName(r.female()), level(r));
        }
        if (r.companion() != null) return Component.translatable("rank.colonie.level", Component.translatable("rank.colonie.companion"), level(r));
        if (r.job() != JobType.GUARD || r.role() != NpcRole.NONE) return null;
        return Component.translatable("rank.colonie.level", Component.translatable("rank.colonie." + rank(r).id), level(r));
    }

    /** XP de combat ; l'entraînement ne fait plus progresser au-delà du plafond. Retourne le nouveau niveau ou 0. */
    public static int train(NpcRecord r, long xp) {
        if (level(r) >= TRAINING_CAP) return 0;
        return r.skills().addXp(Skill.COMBAT, xp);
    }

    public static int fight(NpcRecord r, long xp) {
        return r.skills().addXp(Skill.COMBAT, xp);
    }

    /** Points de vie et force selon le niveau (niveau 1 : 20 PV, 2 de force ; niveau 50 : 40 PV, 5 de force). */
    public static void applyStats(ColonistEntity e, int level) {
        double hp = 20 + 0.4 * (level - 1), dmg = 2 + 0.06 * (level - 1);
        AttributeInstance h = e.getAttribute(Attributes.MAX_HEALTH);
        if (h != null && Math.abs(h.getBaseValue() - hp) > 0.01) {
            boolean full = e.getHealth() >= h.getValue() - 0.01;
            h.setBaseValue(hp);
            if (full || e.getHealth() > hp) e.setHealth((float) hp);
        }
        AttributeInstance d = e.getAttribute(Attributes.ATTACK_DAMAGE);
        if (d != null && Math.abs(d.getBaseValue() - dmg) > 0.01) d.setBaseValue(dmg);
    }

    /** L'équipement d'un garde de la ville selon son grade (jamais perdu à sa mort). */
    public static void equipGuard(ColonistEntity e, Rank rank) {
        if (rank == Rank.RECRUIT) {
            e.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.WOODEN_SWORD));
            e.setDropChance(EquipmentSlot.MAINHAND, 0f);
            return;
        }
        boolean cap = rank == Rank.CAPTAIN, sgt = rank == Rank.SERGEANT;
        set(e, EquipmentSlot.MAINHAND, cap ? Items.DIAMOND_SWORD : Items.IRON_SWORD);
        set(e, EquipmentSlot.HEAD, Items.IRON_HELMET);
        set(e, EquipmentSlot.CHEST, cap || sgt ? Items.IRON_CHESTPLATE : Items.CHAINMAIL_CHESTPLATE);
        set(e, EquipmentSlot.LEGS, cap ? Items.IRON_LEGGINGS : sgt ? Items.CHAINMAIL_LEGGINGS : null);
        set(e, EquipmentSlot.FEET, cap ? Items.IRON_BOOTS : null);
    }

    private static void set(ColonistEntity e, EquipmentSlot slot, net.minecraft.world.item.Item item) {
        e.setItemSlot(slot, item == null ? ItemStack.EMPTY : new ItemStack(item));
        e.setDropChance(slot, 0f);
    }
}
