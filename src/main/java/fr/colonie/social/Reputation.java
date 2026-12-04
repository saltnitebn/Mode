package fr.colonie.social;

import fr.colonie.colony.ColonyData;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.TrustEvent;
import fr.colonie.npc.TrustLevel;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * La mémoire des villes : ce que les habitants savent du joueur, et ce qu'ils en font.
 * <p>
 * <b>Un acte vu.</b> Quand le joueur aide, soigne, agresse, vole ou tue un habitant <i>devant témoins</i>, chaque
 * témoin s'en souvient (sa confiance bouge, voir {@link TrustEvent}). Ce qui n'a été vu par personne n'existe pas
 * pour la ville : un vol réussi sans témoin ne coûte aucune réputation.
 * <p>
 * <b>On en parle.</b> L'acte devient une rumeur de {@link SocialLife} qui naît dans la ville la plus proche (ou dans
 * la ville de la victime). La ville entière l'apprend : sa réputation change, et chaque habitant qui n'a pas été
 * témoin « a entendu dire » (un souvenir plus faible). Puis la rumeur voyage comme les autres, par les caravanes et
 * le bouche-à-oreille : la ville qui l'apprend plus tard réagit à son tour, à moitié (c'est de seconde main).
 * Rien n'arrive par magie : une ville lointaine ne sait rien tant que personne ne lui a raconté.
 * <p>
 * <b>Ce que ça change.</b> Les prix des échoppes (voir {@link Commerce#discount}), l'accueil quand on parle à un
 * habitant ({@link #greet}), le refus de commercer avec un homme haï ({@link #refuses}), et l'accueil du maire.
 */
public final class Reputation {
    private Reputation() {}

    /** Ce que la ville retient d'un acte. */
    public enum Deed {
        //   id          ville  oui-dire  jours  délai entre deux (ticks)
        AIDE("help", 2, 1.0, 20, 24000),
        SOIN("heal", 3, 1.0, 20, 12000),
        AGRESSION("assault", -5, 1.0, 30, 1200),
        VOL("theft", -8, 1.5, 45, 1200),
        MEURTRE("murder", -25, 3.0, 120, 0);

        final String id;
        /** Variation de la réputation dans la ville où c'est arrivé (moitié dans les villes qui l'apprennent ensuite). */
        final int town;
        /** Force du souvenir « j'ai entendu dire » chez les habitants qui n'ont pas vu. */
        final double hearsay;
        /** Combien de jours on en parle. */
        final int days;
        /** Le même acte, dans la même ville, ne refait pas parler avant ce délai (pas de rumeur par zombie tué). */
        final int cooldown;

        Deed(String id, int town, double hearsay, int days, int cooldown) {
            this.id = id;
            this.town = town;
            this.hearsay = hearsay;
            this.days = days;
            this.cooldown = cooldown;
        }

        public boolean good() {
            return town > 0;
        }

        @Nullable
        static Deed byId(String id) {
            for (Deed d : values()) if (d.id.equals(id)) return d;
            return null;
        }
    }

    /** Une bonne action ne porte pas la réputation d'une ville au-delà de ça : la suite se gagne par des quêtes. */
    private static final int GOOD_DEEDS_CAP = 40;
    /** Distance à laquelle une ville a vent de ce qui se passe. */
    private static final int TOWN_RANGE = 640;
    /** Sous ce seuil de réputation, la ville ne commerce plus avec vous. */
    public static final int SHUNNED = -60;
    /** Sous ce seuil, le maire ne vous souhaite plus la bienvenue. */
    public static final int COLD = -30;

    /** Dernière fois que tel acte de tel joueur a fait parler telle ville (en mémoire seulement). */
    private static final Map<String, Long> LAST = new HashMap<>();

    // ================================================================ un acte vu

    /**
     * Un acte du joueur, vu par {@code witnesses} (des habitants). Sans témoin, rien. {@code town} force la ville qui
     * en parle (la ville de la victime) ; sinon, la ville la plus proche de {@code at}.
     */
    public static void deed(ServerPlayer p, BlockPos at, @Nullable BlockPos town, Deed d, Component victim,
                            Collection<UUID> witnesses) {
        if (witnesses.isEmpty()) return; // personne n'a rien vu
        ServerLevel level = p.serverLevel();
        ColonyData data = ColonyData.get(level);
        if (town == null || data.colony(town) == null) town = data.nearestTownHall(at, TOWN_RANGE);
        if (town == null) return; // en pleine nature : les témoins s'en souviennent, mais aucune ville n'en parle
        ColonyData.Colony c = data.colony(town);
        if (c == null || p.getUUID().equals(c.owner)) return; // dans sa propre colonie, le seigneur a ses propres comptes
        String key = p.getUUID() + "|" + d.id + "|" + town.asLong();
        long now = level.getGameTime();
        Long last = LAST.get(key);
        if (last != null && now - last < d.cooldown) return;
        LAST.put(key, now);

        Component msg = Component.translatable("reputation.colonie.rumor." + d.id, p.getDisplayName(), victim,
                ColonyData.displayName(c)).withStyle(d.good() ? ChatFormatting.GREEN : ChatFormatting.RED);
        Set<UUID> seen = new HashSet<>(witnesses);
        // la ville où c'est arrivé : tout le monde le sait le soir même
        SocialLife.rumorAbout(level, town, msg, p.getUUID(), d.id, d.days, seen);
        p.sendSystemMessage(Component.translatable(d.good() ? "reputation.colonie.known_good" : "reputation.colonie.known_bad",
                ColonyData.displayName(c)).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
    }

    /** Les habitants (corps chargés) qui voient {@code around}, pour les actes vus de loin. */
    public static List<ColonistEntity> witnesses(ServerLevel level, LivingEntity around, double range) {
        return level.getEntitiesOfClass(ColonistEntity.class, around.getBoundingBox().inflate(range),
                npc -> npc.isAlive() && npc != around && !npc.isBandit() && !npc.isDowned() && npc.hasLineOfSight(around));
    }

    public static Set<UUID> ids(Collection<? extends LivingEntity> list) {
        Set<UUID> out = new HashSet<>();
        for (LivingEntity e : list) out.add(e.getUUID());
        return out;
    }

    // ================================================================ une ville l'apprend

    /**
     * Une ville vient d'apprendre un acte du joueur (appelé par {@link SocialLife} quand la rumeur arrive).
     * {@code origin} : c'est la ville où c'est arrivé (réputation pleine), sinon on le sait de seconde main.
     */
    static void heard(ServerLevel level, BlockPos town, UUID player, String deedId, boolean origin, Set<UUID> witnesses) {
        Deed d = Deed.byId(deedId);
        if (d == null) return;
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony c = data.colony(town);
        if (c == null || player.equals(c.owner)) return;
        int delta = origin ? d.town : (d.town > 0 ? Math.max(1, d.town / 2) : Math.min(-1, d.town / 2));
        int before = c.reputationOf(player);
        if (delta > 0) delta = Math.max(0, Math.min(delta, GOOD_DEEDS_CAP - before));
        if (delta != 0) {
            c.addReputation(player, delta);
            data.setDirty();
        }
        // chaque habitant qui ne l'a pas vu de ses yeux l'a entendu dire
        TrustEvent ev = d.good() ? TrustEvent.OUI_DIRE_BIEN : TrustEvent.OUI_DIRE_MAL;
        double mag = origin ? d.hearsay : d.hearsay / 2;
        long day = NpcInteractions.today(level);
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() != NpcRecord.Status.VIVANT || !town.equals(r.hall()) || witnesses.contains(r.id())) continue;
            r.applyTrust(player, ev, mag, day);
        }
    }

    // ================================================================ ce que ça change

    /** Réputation du joueur dans la ville de cet habitant (0 s'il n'a pas de ville). */
    public static int townOf(ServerLevel level, NpcRecord r, UUID player) {
        if (r.hall() == null) return 0;
        ColonyData.Colony c = ColonyData.get(level).colony(r.hall());
        return c == null ? 0 : c.reputationOf(player);
    }

    /**
     * Ce que la réputation ajoute à la remise (négatif = plus cher) : la renommée de la ville (±12 % au plus)
     * et la méfiance personnelle du vendeur.
     */
    public static double priceShift(ServerPlayer p, NpcRecord seller) {
        double d = townOf(p.serverLevel(), seller, p.getUUID()) * 0.0012;
        int trust = seller.trust(p.getUUID());
        if (trust < TrustLevel.NEUTRE.min()) d -= 0.10; // méfiant : il vous fait payer le risque
        return d;
    }

    /** Il ne veut pas commercer avec vous : il vous hait, ou toute sa ville vous a banni. */
    public static boolean refuses(ServerPlayer p, NpcRecord r) {
        return r.trust(p.getUUID()) < TrustLevel.MEFIANT.min() || townOf(p.serverLevel(), r, p.getUUID()) <= SHUNNED;
    }

    /** Le message de refus, à afficher au joueur. */
    public static Component refusal(NpcRecord r) {
        return Component.translatable("reputation.colonie.refuse_trade", r.firstName()).withStyle(ChatFormatting.RED);
    }

    /**
     * L'accueil quand on parle à un habitant. Retourne false s'il refuse de parler (il vous hait) : la discussion
     * ne rapporte alors aucune confiance.
     */
    public static boolean greet(ServerPlayer p, NpcRecord r) {
        int trust = r.trust(p.getUUID());
        int town = townOf(p.serverLevel(), r, p.getUUID());
        String key;
        if (trust < TrustLevel.MEFIANT.min()) key = "reputation.colonie.greet.hostile";
        else if (trust < TrustLevel.NEUTRE.min() || town <= COLD) key = "reputation.colonie.greet.wary";
        else if (trust >= TrustLevel.AMI.min()) key = "reputation.colonie.greet.friend";
        else if (town >= 25) key = "reputation.colonie.greet.famous";
        else return true;
        p.displayClientMessage(Component.translatable(key, r.firstName()), true);
        return trust >= TrustLevel.MEFIANT.min();
    }
}
