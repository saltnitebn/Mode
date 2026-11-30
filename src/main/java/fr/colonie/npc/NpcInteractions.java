package fr.colonie.npc;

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
        long day = today(level);
        ItemStack gift = held.copyWithCount(1);
        int money = moneyValue(gift);
        TrustEvent event;
        int delta;
        if (money > 0) {
            event = TrustEvent.ARGENT;
            record.addCoins(money);
            delta = record.applyTrust(player.getUUID(), event, Math.sqrt(money), day);
        } else {
            event = switch (record.personality().taste(gift)) {
                case AIME -> TrustEvent.CADEAU_AIME;
                case DETESTE -> TrustEvent.CADEAU_DETESTE;
                case NEUTRE -> TrustEvent.CADEAU;
            };
            delta = record.applyTrust(player.getUUID(), event, 1.0, day);
        }
        if (!player.getAbilities().instabuild) held.shrink(1);
        feedback(player, npc, record, event, delta);
        return event;
    }

    /** Discussion quotidienne : un peu de confiance, une fois par jour. */
    public static int chat(ServerPlayer player, NpcRecord record) {
        return record.applyTrust(player.getUUID(), TrustEvent.DISCUSSION, 1.0, today(player.serverLevel()));
    }

    /** Applique un événement « vu » (défense, agression…) et affiche un retour au joueur. */
    public static int witness(ServerPlayer player, LivingEntity npc, NpcRecord record, TrustEvent event) {
        int delta = record.applyTrust(player.getUUID(), event, 1.0, today(player.serverLevel()));
        feedback(player, npc, record, event, delta);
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
