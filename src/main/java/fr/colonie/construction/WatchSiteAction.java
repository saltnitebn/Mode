package fr.colonie.construction;

import fr.colonie.ai.Action;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.network.chat.Component;

/**
 * Un habitant qui passe à côté d'un chantier de la Guilde des bâtisseurs s'arrête 3 à 5 secondes pour regarder
 * (voir {@link SiteLife#onlookers}).
 */
public class WatchSiteAction extends Action {
    public WatchSiteAction(ColonistEntity npc) {
        super(npc);
    }

    private long[] watch() {
        return npc.brain().memory().get(SiteLife.WATCH) instanceof long[] w && w.length == 4 ? w : null;
    }

    @Override
    public double score() {
        long[] w = watch();
        return w != null && w[0] > npc.level().getGameTime() ? 0.9 : 0;
    }

    @Override
    public String key() {
        return "watch_site";
    }

    @Override
    public Component detail() {
        return Component.translatable("work.colonie.watch_site");
    }

    @Override
    protected Status tick() {
        long[] w = watch();
        if (w == null || w[0] <= npc.level().getGameTime()) {
            npc.brain().memory().remove(SiteLife.WATCH);
            return Status.SUCCESS;
        }
        npc.getNavigation().stop();
        npc.getLookControl().setLookAt(w[1] + 0.5, w[2] + 1.0, w[3] + 0.5);
        return Status.RUNNING;
    }
}
