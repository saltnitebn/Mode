package fr.colonie.npc;

import fr.colonie.player.ProfileService;
import fr.colonie.skills.Skill;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.UUID;

/** Logique serveur des interactions joueur ↔ PNJ qui font bouger la confiance. */
public final class NpcInteractions {
    private NpcInteractions() {}

    /** Valeur monétaire d'un objet (en pièces), 0 si ce n'est pas de l'argent. */
    public static int moneyValue(ItemStack stack) {
        if (stack.is(Items.GOLD_NUGGET)) return 1;
        if (stack.is(Items.GOLD_INGOT)) return 9;
        if (stack.is(Items.EMERALD)) return 10;
        if (stack.is(Items.GOLD_BLOCK)) return 81;
        return 0;
    }

    public static long today(ServerLevel level) {
        return ColonieCalendar.get(level.getServer()).totalTicks() / ColonieCalendar.TICKS_PER_DAY;
    }

    /**
     * Le joueur offre un exemplaire de l'objet tenu. Retourne l'événement appliqué.
     * L'objet est retiré de la main du joueur (sauf en créatif) ; l'argent va dans la bourse du PNJ.
     */
    public static TrustEvent giveGift(ServerPlayer player, LivingEntity npc, NpcRecord record, ItemStack held) {
        ServerLevel level = player.serverLevel();
        // un don pour son rêve : l'argent va dans son épargne, l'épée ou la cotte dans le paquetage du futur chevalier
        TrustEvent forDream = npc instanceof ColonistEntity ce ? fr.colonie.social.Ambitions.gift(player, ce, record, held) : null;
        if (forDream != null) return forDream;
        long day = today(level);
        ItemStack gift = held.copyWithCount(1);
        int money = moneyValue(gift);
        TrustEvent event;
        int delta;
        if (money > 0) {
            event = TrustEvent.ARGENT;
            record.addCoins(money);
            // le marchand sait se faire des amis avec son argent : ses dons comptent double
            double mag = Math.sqrt(money) * (fr.colonie.social.Commerce.isMerchant(player) ? 2 : 1);
            delta = apply(player, record, event, mag, day);
        } else {
            event = switch (record.personality().taste(gift)) {
                case AIME -> TrustEvent.CADEAU_AIME;
                case DETESTE -> TrustEvent.CADEAU_DETESTE;
                case NEUTRE -> TrustEvent.CADEAU;
            };
            delta = apply(player, record, event, 1.0, day);
            // le cadeau va dans son sac, il ne disparaît pas (une pioche offerte au mineur lui servira)
            if (npc instanceof ColonistEntity ce) ce.storeItem(gift.copy());
        }
        if (!player.getAbilities().instabuild) held.shrink(1);
        feedback(player, npc, record, event, delta);
        return event;
    }

    /** Discussion quotidienne : un peu de confiance, une fois par jour. */
    public static int chat(ServerPlayer player, NpcRecord record) {
        return apply(player, record, TrustEvent.DISCUSSION, 1.0, today(player.serverLevel()));
    }

    /** Applique un événement « vu » (défense, agression…) et affiche un retour au joueur. */
    public static int witness(ServerPlayer player, LivingEntity npc, NpcRecord record, TrustEvent event) {
        int delta = apply(player, record, event, 1.0, today(player.serverLevel()));
        feedback(player, npc, record, event, delta);
        return delta;
    }

    /**
     * Applique un événement venant d'un joueur : les gains sont amplifiés par sa persuasion
     * (et ses talents), et lui font gagner de l'XP de persuasion.
     */
    private static int apply(ServerPlayer player, NpcRecord record, TrustEvent event, double magnitude, long day) {
        if (event.base() > 0) magnitude *= ProfileService.trustMultiplier(player);
        int delta = record.applyTrust(player.getUUID(), event, magnitude, day);
        if (delta > 0) ProfileService.grantXp(player, Skill.PERSUASION, delta * 2L);
        return delta;
    }

    private static void feedback(ServerPlayer player, LivingEntity npc, NpcRecord record, TrustEvent event, int delta) {
        UUID id = player.getUUID();
        String sign = delta >= 0 ? "+" : "";
        player.displayClientMessage(Component.translatable("msg.colonie.trust_change", record.firstName(),
                event.displayName(), sign + delta, record.relation(id).level().displayName()), true);
        if (delta != 0) {
            player.serverLevel().sendParticles(delta > 0 ? ParticleTypes.HEART : ParticleTypes.ANGRY_VILLAGER,
                    npc.getX(), npc.getEyeY() + 0.4, npc.getZ(), delta > 0 ? 3 : 2, 0.3, 0.2, 0.3, 0.0);
        }
    }
}
