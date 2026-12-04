package fr.colonie.colony;

import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Simulation abstraite : quand un colon et son hôtel de ville ne sont pas chargés, sa production
 * est estimée (selon son métier et son efficacité) et mise de côté ; il la rangera (taxes comprises)
 * à son retour. Pas de déplacements, pas de calculs de chemin : ça ne coûte presque rien.
 */
public final class ColonySimulation {
    private ColonySimulation() {}

    /** Appelé toutes les minutes de jeu (1 200 ticks). */
    public static void run(MinecraftServer server) {
        ServerLevel level = server.overworld();
        ColonyData data = ColonyData.get(level);
        NpcRegistry reg = NpcRegistry.get(server);
        RandomSource rnd = level.random;
        data.expireRequests(level.getGameTime());
        fr.colonie.construction.Repairs.tick(level);
        // Guilde des bâtisseurs : les habitants des colonies des joueurs affichent leurs requêtes (une fois par jour)
        for (net.minecraft.core.BlockPos hall : new java.util.ArrayList<>(data.townHalls())) {
            ColonyData.Colony c = data.colony(hall);
            if (c != null && !c.npcOwned && level.isLoaded(hall)) fr.colonie.construction.Guild.dailyRequests(level, c);
        }
        data.releaseMissing(id -> {
            NpcRecord r = reg.find(id);
            return r != null && r.status() == NpcRecord.Status.VIVANT;
        });
        for (NpcRecord r : reg.all()) {
            if (r.status() != NpcRecord.Status.VIVANT || r.job() == null || r.hall() == null) continue;
            if (level.getEntity(r.id()) != null || level.isLoaded(r.hall())) continue;
            if (r.pending().size() >= 6) continue; // réserve pleine : il attend son retour
            double eff = r.skills().efficiency(r.job().skill()) * (r.hut() == null ? 0.5 : 1.0);
            switch (r.job()) {
                case LUMBERJACK -> add(r, new ItemStack(Items.OAK_LOG, amount(3 * eff, rnd)));
                case MINER -> {
                    add(r, new ItemStack(Items.COBBLESTONE, amount(6 * eff, rnd)));
                    if (rnd.nextDouble() < 0.25 * eff) add(r, new ItemStack(Items.RAW_IRON));
                    if (rnd.nextDouble() < 0.3 * eff) add(r, new ItemStack(Items.COAL));
                }
                // les champs suivent la saison : rien ne pousse dehors l'hiver, moins à l'automne
                case FARMER -> add(r, new ItemStack(Items.WHEAT, amount(3 * eff * fr.colonie.time.Season.current(server).growth, rnd)));
                case COOK -> add(r, new ItemStack(Items.BREAD, amount(eff, rnd)));
                default -> {
                    // forgeron, garde, bâtisseur : rien de produit sans la colonie chargée
                }
            }
        }
    }

    private static int amount(double expected, RandomSource rnd) {
        int whole = (int) expected;
        return whole + (rnd.nextDouble() < expected - whole ? 1 : 0);
    }

    private static void add(NpcRecord r, ItemStack stack) {
        if (stack.isEmpty()) return;
        for (ItemStack s : r.pending()) {
            if (ItemStack.isSameItemSameComponents(s, stack) && s.getCount() + stack.getCount() <= s.getMaxStackSize()) {
                s.grow(stack.getCount());
                return;
            }
        }
        r.pending().add(stack);
    }
}
