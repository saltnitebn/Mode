package fr.colonie.social;

import fr.colonie.ColonieMod;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/**
 * Les dettes entre habitants : l'ardoise à la taverne, la hache prise à crédit chez le forgeron, le sac de
 * semences avancé par le marchand. Une dette n'est pas de l'argent, seulement une promesse : rien ne se crée.
 * Chaque jour, le débiteur qui a de quoi rembourse un peu (de sa bourse à celle du créancier, pièce pour pièce),
 * en gardant de quoi vivre : une petite échéance ({@link #INSTALMENT} pièces au plus), pas tout d'un coup, si bien
 * qu'une vieille ardoise se voit encore quelques jours ou semaines après l'arrivée du joueur. À sa mort, le créancier est payé sur l'héritage avant les héritiers. Si le
 * créancier meurt ou s'en va, la dette s'éteint avec lui.
 */
public final class Debts {
    /** Ce que le débiteur garde toujours pour manger avant de rembourser. */
    public static final long KEEP = 16;
    /** Ce qu'il rembourse au plus par jour. */
    public static final long INSTALMENT = 2;

    private Debts() {
    }

    /** Une fois par jour, pour les habitants d'une ville. */
    public static void daily(ServerLevel level, List<NpcRecord> people) {
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        for (NpcRecord r : people) {
            if (r.creditor() == null || r.debt() <= 0) continue;
            NpcRecord creditor = reg.find(r.creditor());
            if (creditor == null || creditor.status() != NpcRecord.Status.VIVANT) {
                r.setDebt(null, 0); // le créancier n'est plus là : la dette s'éteint
                continue;
            }
            long spare = r.coins() - KEEP;
            if (spare <= 0) continue;
            long pay = Math.min(r.debt(), Math.max(1, Math.min(INSTALMENT, spare / 10)));
            r.addCoins(-pay);
            creditor.addCoins(pay);
            r.setDebt(r.creditor(), r.debt() - pay);
            if (r.debt() <= 0) {
                ColonieMod.LOGGER.debug("{} a fini de rembourser {}", r.fullName(), creditor.fullName());
            }
        }
    }

    /** À la mort du débiteur : le créancier est payé sur ce qu'il laisse. Renvoie ce qui a été prélevé. */
    public static long settleEstate(ServerLevel level, NpcRecord dead) {
        if (dead.creditor() == null || dead.debt() <= 0) return 0;
        NpcRecord creditor = NpcRegistry.get(level.getServer()).find(dead.creditor());
        long pay = 0;
        if (creditor != null && creditor.status() == NpcRecord.Status.VIVANT) {
            pay = Math.min(dead.debt(), dead.coins());
            dead.addCoins(-pay);
            creditor.addCoins(pay);
        }
        dead.setDebt(null, 0); // le reste est perdu pour le créancier : c'était une promesse, pas de l'argent
        return pay;
    }
}
