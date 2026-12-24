package fr.colonie.colony;

import fr.colonie.ColonieMod;
import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkSite;
import fr.colonie.npc.NpcRecord;
import fr.colonie.time.Season;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

/**
 * Les saisons dans le monde : la nature (pousse des cultures) et le marché (prix de la nourriture).
 * <p>
 * Rien n'est créé ni détruit ici. L'hiver, les cultures à ciel ouvert ne poussent plus (une serre, sous un toit
 * de verre, continue) ; à l'automne elles ralentissent. Moins de récoltes, donc moins de nourriture sur les
 * étals : le prix monte tout seul, parce qu'il suit le rapport entre les stocks réels de la ville (grenier +
 * échoppes) et ce dont ses habitants ont besoin pour la saison. À l'automne, ce besoin double : les familles
 * font leurs provisions (voir {@link fr.colonie.ai.actions.ProvisionAction}) et la ville garde son grain.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class Seasons {
    private Seasons() {}

    @Nullable
    private static Season last;

    /** Toutes les minutes de jeu : annonce le changement de saison. */
    public static void tick(MinecraftServer server) {
        Season now = Season.current(server);
        if (last == null) {
            last = now; // au démarrage : pas d'annonce
            return;
        }
        if (now == last) return;
        last = now;
        Component msg = Component.translatable("season.colonie.arrives." + now.name().toLowerCase(java.util.Locale.ROOT))
                .withStyle(now == Season.HIVER ? ChatFormatting.AQUA : ChatFormatting.GREEN);
        for (var p : server.getPlayerList().getPlayers()) p.sendSystemMessage(msg);
        CACHE.clear();
    }

    // ---------------------------------------------------------------- la nature

    /** Les cultures dehors suivent la saison ; sous un toit (serre), sous l'eau ou hors de la surface, rien ne change. */
    @SubscribeEvent
    public static void onCropGrow(BlockEvent.CropGrowEvent.Pre event) {
        LevelAccessor la = event.getLevel();
        if (!(la instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        if (!outdoors(level, event.getPos())) return;
        double g = Season.current(level.getServer()).growth;
        if (g >= 1.0) return;
        if (g <= 0.0 || level.random.nextDouble() >= g) event.setResult(Event.Result.DENY);
    }

    /** Une culture exposée au ciel (pas dans une serre ni sous l'eau). */
    public static boolean outdoors(ServerLevel level, BlockPos pos) {
        return level.canSeeSky(pos) && level.getFluidState(pos).isEmpty();
    }

    /** La saison laisse-t-elle pousser (semer, soigner) une culture à cet endroit ? */
    public static boolean growingSeason(ServerLevel level, BlockPos pos) {
        return Season.current(level.getServer()) != Season.HIVER || level.dimension() != Level.OVERWORLD || !outdoors(level, pos);
    }

    // ---------------------------------------------------------------- le marché

    private record Cached(long minute, double factor, int stock, int need) {}

    private static final Map<BlockPos, Cached> CACHE = new HashMap<>();

    /**
     * Ce que vaut la nourriture dans cette ville par rapport à d'habitude (1 : normal), selon l'offre et la demande :
     * l'offre, c'est la nourriture au grenier et sur les étals ; la demande, ce que les habitants veulent avoir
     * en réserve à cette saison. Abondance : jusqu'à -30 % ; disette : jusqu'à +60 %.
     */
    public static double foodFactor(ServerLevel level, @Nullable BlockPos hall) {
        Cached c = cached(level, hall);
        return c == null ? 1.0 : c.factor;
    }

    /** Le cours d'un objet dans cette ville, pour la saison (seule la nourriture en dépend). */
    public static double factor(ServerLevel level, @Nullable BlockPos hall, ItemStack sample) {
        return JobRules.isFood(sample) ? foodFactor(level, hall) : 1.0;
    }

    /** La même chose quand on ne connaît qu'un endroit de la ville (une échoppe, un coffre). */
    public static double factorAt(ServerLevel level, BlockPos where, ItemStack sample) {
        if (!JobRules.isFood(sample)) return 1.0;
        BlockPos hall = ColonyData.get(level).nearestTownHall(where, ColonyData.maxRadius());
        return foodFactor(level, hall);
    }

    /** La part de ses stocks de nourriture qu'une ville garde (ne vend pas aux caravanes) : plus avant l'hiver. */
    public static double reserveFactor(MinecraftServer server) {
        return switch (Season.current(server)) {
            case AUTOMNE -> 2.0;
            case HIVER -> 1.6;
            default -> 1.0;
        };
    }

    /** La ligne « réserves pour la saison » d'une ville (fiche du marché). */
    public static Component stockLine(ServerLevel level, @Nullable BlockPos hall) {
        Cached c = cached(level, hall);
        Season s = Season.current(level.getServer());
        if (c == null) return Component.translatable("season.colonie.now", s.displayName()).withStyle(ChatFormatting.GRAY);
        int pct = (int) Math.round((c.factor - 1) * 100);
        return Component.translatable("season.colonie.stock", s.displayName(), c.stock, c.need, (pct >= 0 ? "+" : "") + pct)
                .withStyle(c.factor > 1.05 ? ChatFormatting.RED : c.factor < 0.95 ? ChatFormatting.GREEN : ChatFormatting.GRAY);
    }

    @Nullable
    private static Cached cached(ServerLevel level, @Nullable BlockPos hall) {
        if (hall == null || !fr.colonie.core.ColonieConfig.SEASONS.get()) return null;
        long minute = level.getGameTime() / 1200;
        Cached c = CACHE.get(hall);
        if (c != null && c.minute == minute) return c;
        if (CACHE.size() > 256) CACHE.clear();
        int people = 0;
        int stock = 0;
        Container granary = WorkSite.container(level, hall);
        if (granary != null) stock += Economy.count(granary, JobRules::isFood);
        for (NpcRecord r : WorkSite.members(level, hall)) {
            people++;
            if (fr.colonie.social.Trades.shopkeeper(r) && level.isLoaded(r.chest())) { // l'épicier et le cuisinier
                Container stall = WorkSite.container(level, r.chest());
                if (stall != null) stock += Economy.count(stall, JobRules::isFood);
            }
        }
        int need = Math.max(8, people * Season.current(level.getServer()).rationsPerHead);
        double ratio = Math.min(2.0, stock / (double) need);
        double factor = Math.max(0.7, Math.min(1.6, 1.0 + 0.6 * (1.0 - ratio)));
        c = new Cached(minute, factor, stock, need);
        CACHE.put(hall.immutable(), c);
        return c;
    }
}
