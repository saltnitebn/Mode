package fr.colonie.player;

import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.core.network.OpenScreenPayload;
import fr.colonie.core.network.SystemNoticePayload;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;

/**
 * Le côté « jeu vidéo » du monde, comme dans les histoires de voyageurs venus d'ailleurs : niveau du
 * personnage, messages système (fenêtre bleue en haut de l'écran), don unique, titres, évaluation des
 * créatures.
 */
public final class Status {
    private Status() {}

    // ---------- messages système ----------

    /** Fenêtre « système » en haut de l'écran (et rien dans le chat). */
    public static void notice(ServerPlayer p, Component text, boolean big) {
        ColonieNetwork.toPlayer(p, new SystemNoticePayload(text, big));
    }

    /** Niveau du personnage monté : grande fenêtre, son, et les forces reviennent d'un coup. */
    static void heroLevelUp(ServerPlayer p, int level) {
        notice(p, Component.translatable("status.colonie.level_up", level), true);
        p.sendSystemMessage(Component.translatable("status.colonie.level_up.chat", level).withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1f, 0.8f);
        p.setHealth(p.getMaxHealth());
        PlayerProfile prof = PlayerData.get(p);
        prof.setMana(prof.maxMana());
    }

    // ---------- choix venus de l'écran ----------

    public static void choice(ServerPlayer p, String kind, String value) {
        PlayerProfile prof = PlayerData.get(p);
        switch (kind) {
            case "gift" -> {
                Gift g = Gift.byId(value);
                if (g == null || prof.gift() != null || prof.playerClass() == null) return;
                chooseGift(p, prof, g);
            }
            case "title" -> {
                Title t = Title.byId(value);
                if (t != null && !prof.hasTitle(t)) return;
                prof.setShownTitle(t);
                ProfileService.sync(p);
            }
            case "bag" -> {
                if (prof.hasGift(Gift.VOID_BAG)) GiftEffects.openBag(p);
                else p.displayClientMessage(Component.translatable("msg.colonie.bag.none"), true);
            }
            case "talk", "bye" -> {
                int id;
                try {
                    id = Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    return;
                }
                if (!(p.serverLevel().getEntity(id) instanceof fr.colonie.npc.ColonistEntity npc) || npc.distanceToSqr(p) > 10 * 10) return;
                if (kind.equals("talk")) npc.attention().talk(p);
                else npc.attention().goodbye(p);
            }
            default -> {
            }
        }
    }

    static void chooseGift(ServerPlayer p, PlayerProfile prof, Gift g) {
        prof.setGift(g);
        ProfileService.refreshAttributes(p);
        if (g == Gift.HERO_BODY) p.setHealth(p.getMaxHealth());
        // titre à l'écran, comme une bénédiction
        p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 70, 20));
        p.connection.send(new ClientboundSetSubtitleTextPacket(g.displayName().copy().withStyle(ChatFormatting.AQUA)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.translatable("gift.colonie.granted").withStyle(ChatFormatting.GOLD)));
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1f, 1.2f);
        p.sendSystemMessage(Component.translatable("gift.colonie.granted.chat", g.displayName(), g.description()).withStyle(ChatFormatting.AQUA));
        if (g == Gift.VOID_BAG) p.sendSystemMessage(Component.translatable("gift.colonie.void_bag.tip").withStyle(ChatFormatting.GRAY));
        p.sendSystemMessage(Component.translatable("status.colonie.tip").withStyle(ChatFormatting.GRAY));
        ProfileService.sync(p);
    }

    /** Ouvre le choix du don si le joueur a sa classe mais pas encore de don. */
    public static void offerGift(ServerPlayer p) {
        PlayerProfile prof = PlayerData.get(p);
        if (prof.playerClass() != null && prof.gift() == null) ColonieNetwork.toPlayer(p, new OpenScreenPayload("gift"));
    }

    // ---------- titres ----------

    /** Donne les titres mérités qui manquent encore. */
    public static void checkTitles(ServerPlayer p) {
        PlayerProfile prof = PlayerData.get(p);
        boolean any = false;
        for (Title t : Title.values()) {
            if (!prof.hasTitle(t) && t.earned(prof)) {
                award(p, prof, t);
                any = true;
            }
        }
        if (any) ProfileService.refreshAttributes(p);
    }

    /** Donne un titre (s'il ne l'a pas déjà) et l'annonce. */
    public static void grantTitle(ServerPlayer p, Title t) {
        PlayerProfile prof = PlayerData.get(p);
        if (prof.hasTitle(t)) return;
        award(p, prof, t);
        ProfileService.refreshAttributes(p);
    }

    private static void award(ServerPlayer p, PlayerProfile prof, Title t) {
        prof.addTitle(t);
        notice(p, Component.translatable("status.colonie.title_gained", t.displayName()), true);
        p.sendSystemMessage(Component.translatable("status.colonie.title_gained.chat", t.displayName(), t.bonus()).withStyle(ChatFormatting.LIGHT_PURPLE));
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.7f, 1.2f);
    }

    // ---------- évaluation ----------

    /** Attaque d'une créature (sa valeur réelle côté serveur ; celle de son espèce côté client). */
    public static double attack(LivingEntity e) {
        AttributeInstance a = e.getAttribute(Attributes.ATTACK_DAMAGE);
        if (a != null && !e.level().isClientSide) return a.getValue();
        if (a != null && a.getBaseValue() > 0) return a.getValue();
        try {
            @SuppressWarnings("unchecked")
            var sup = DefaultAttributes.getSupplier((net.minecraft.world.entity.EntityType<? extends LivingEntity>) e.getType());
            return sup.hasAttribute(Attributes.ATTACK_DAMAGE) ? sup.getValue(Attributes.ATTACK_DAMAGE) : 0;
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    /**
     * Niveau d'une créature d'après sa vie, son attaque et son armure : un zombie est niveau 3, un enderman 5,
     * un ravageur 11, un boss de donjon autour de 15, le gardien des profondeurs près de 50.
     */
    public static int creatureLevel(LivingEntity e) {
        if (e instanceof ColonistEntity npc && !e.level().isClientSide) {
            NpcRecord r = npc.record();
            if (fr.colonie.colony.Ranks.fighter(r)) return Math.max(1, fr.colonie.colony.Ranks.level(r));
            return Math.max(1, (r.skills().level(Skill.COMBAT) + r.skills().level(r.skills().best())) / 4);
        }
        if (e instanceof ColonistEntity && e.getCustomName() != null) {
            // côté client : le niveau d'un combattant est écrit dans son nom (« Sergent (niv. 17) »)
            Integer shown = levelInName(e.getCustomName());
            if (shown != null) return Math.max(1, shown);
        }
        double v = e.getMaxHealth() + attack(e) * 3 + e.getArmorValue() * 2;
        return (int) Math.max(1, Math.min(99, Math.round(v / 12.0)));
    }

    @javax.annotation.Nullable
    private static Integer levelInName(Component c) {
        if (c.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t && t.getKey().equals("rank.colonie.level")
                && t.getArgs().length > 1) {
            Object a = t.getArgs()[1];
            if (a instanceof Integer i) return i;
            if (a instanceof Component ac) try {
                return Integer.parseInt(ac.getString().trim());
            } catch (NumberFormatException ignored) {
            }
            try {
                return Integer.parseInt(String.valueOf(a).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        for (Component sib : c.getSiblings()) {
            Integer v = levelInName(sib);
            if (v != null) return v;
        }
        return null;
    }

    /** Fiche d'évaluation d'une créature, dans le chat (pouvoir « Estimer »). */
    public static void appraiseCreature(ServerPlayer p, LivingEntity e) {
        int lvl = creatureLevel(e);
        int mine = PlayerData.get(p).heroLevel();
        ChatFormatting danger = lvl >= mine + 10 ? ChatFormatting.DARK_RED : lvl > mine + 3 ? ChatFormatting.RED
                : lvl >= mine - 3 ? ChatFormatting.YELLOW : ChatFormatting.GREEN;
        p.sendSystemMessage(Component.translatable("status.colonie.appraise.head", e.getDisplayName(), lvl).withStyle(ChatFormatting.AQUA));
        p.sendSystemMessage(Component.translatable("status.colonie.appraise.stats", Math.round(e.getHealth()), Math.round(e.getMaxHealth()),
                String.format("%.1f", attack(e)), e.getArmorValue()).withStyle(ChatFormatting.GRAY));
        String verdict = lvl >= mine + 10 ? "deadly" : lvl > mine + 3 ? "strong" : lvl >= mine - 3 ? "even" : "weak";
        p.sendSystemMessage(Component.translatable("status.colonie.appraise." + verdict).withStyle(danger));
    }

    // ---------- arrivée ----------

    /** Le titre affiché, ou null. */
    public static Component titleOf(PlayerProfile p) {
        return p.shownTitle() == null ? null : p.shownTitle().displayName();
    }
}
