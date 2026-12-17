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
 * à son retour. Rien n'y naît de rien : le bûcheron, le mineur et le fermier prennent à la nature (arbres, roche,
 * champs selon la saison), le cuisinier ne cuit qu'avec du vrai blé mis de côté. Pas de déplacements, pas de calculs de chemin : ça ne coûte presque rien.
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
                // les champs suivent la saison : rien ne pousse dehors l'hiver, moins à l'automne ; sans champ, pas de récolte
                case FARMER -> {
                    if (r.hut() != null) add(r, new ItemStack(Items.WHEAT, amount(3 * eff * fr.colonie.time.Season.current(server).growth, rnd)));
                }
                // le pain ne naît pas de rien : 3 blés pour 1 pain, pris à sa propre réserve ou à celle d'un fermier
                // de la même ville (qui est payé), comme au moulin
                case COOK -> bake(reg, r, amount(eff, rnd));
                default -> {
                    // forgeron, garde, bâtisseur : rien de produit sans la colonie chargée
                }
            }
        }
    }

    /** Le cuisinier cuit jusqu'à {@code loaves} pains avec du vrai blé mis de côté (le sien, puis celui des fermiers de sa ville). */
    private static void bake(NpcRegistry reg, NpcRecord cook, int loaves) {
        int unit = Math.max(1, Economy.price(new ItemStack(Items.WHEAT)));
        for (int i = 0; i < loaves; i++) {
            int got = takeWheat(cook, 3);
            if (got < 3) {
                // il achète le blé qui lui manque à un fermier de sa ville, en pièces
                for (NpcRecord f : reg.all()) {
                    if (got >= 3) break;
                    if (f == cook || f.status() != NpcRecord.Status.VIVANT || f.job() != JobType.FARMER
                            || !cook.hall().equals(f.hall())) continue;
                    int want = 3 - got;
                    if (cook.coins() < (long) want * unit) want = (int) (cook.coins() / unit);
                    if (want <= 0) break;
                    int n = takeWheat(f, want);
                    cook.addCoins(-(long) n * unit);
                    f.addCoins((long) n * unit);
                    got += n;
                }
                // pas assez pour un pain : le blé réuni reste dans sa réserve
                if (got < 3) {
                    if (got > 0) add(cook, new ItemStack(Items.WHEAT, got));
                    return;
                }
            }
            add(cook, new ItemStack(Items.BREAD));
        }
    }

    /** Retire jusqu'à {@code n} blés de la réserve d'un colon ; retourne ce qui a été pris. */
    private static int takeWheat(NpcRecord r, int n) {
        int got = 0;
        for (java.util.Iterator<ItemStack> it = r.pending().iterator(); it.hasNext() && got < n; ) {
            ItemStack s = it.next();
            if (!s.is(Items.WHEAT)) continue;
            int k = Math.min(n - got, s.getCount());
            s.shrink(k);
            got += k;
            if (s.isEmpty()) it.remove();
        }
        return got;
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
