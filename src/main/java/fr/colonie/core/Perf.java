package fr.colonie.core;

import fr.colonie.ColonieMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.TickEvent.ServerTickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Ce que coûte chaque partie du mod, pour savoir d'où vient une saccade : {@code /colonie fluidite}. Le relevé
 * lui-même ne coûte presque rien (deux lectures d'horloge par section).
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class Perf {
    private Perf() {}

    /** Une saccade : un tick qui dépasse le double du temps normal. */
    private static final long SLOW = 100_000_000L;
    /** Durée du relevé : la dernière minute. */
    private static final int WINDOW = 1200;

    private static final Map<String, Long> NOW = new HashMap<>();
    private static final Map<String, Long> TOTAL = new HashMap<>();
    private static final long[] TICKS = new long[WINDOW];
    private static int count;
    private static final Map<String, Long> LAST_TOTAL = new HashMap<>();
    private static final List<Slow> SLOWEST = new ArrayList<>();
    private static long start;

    private record Slow(long nanos, String line) {}

    /** Exécute une partie du mod en comptant son temps. */
    public static void time(String section, Runnable body) {
        long t0 = System.nanoTime();
        try {
            body.run();
        } finally {
            add(section, System.nanoTime() - t0);
        }
    }

    public static void add(String section, long nanos) {
        NOW.merge(section, nanos, Long::sum);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onStart(ServerTickEvent.Pre event) {
        if (count == 0) NOW.clear(); // la création du monde ne compte pas
        start = System.nanoTime();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEnd(ServerTickEvent.Post event) {
        if (start == 0) return;
        long took = System.nanoTime() - start;
        TICKS[count % WINDOW] = took;
        if (took > SLOW) {
            String line = "tick de " + took / 1_000_000 + " ms : " + top(NOW, 1, 4);
            ColonieMod.LOGGER.debug(line);
            // les pires, depuis le lancement
            SLOWEST.add(new Slow(took, line));
            SLOWEST.sort(java.util.Comparator.comparingLong(Slow::nanos).reversed());
            if (SLOWEST.size() > 8) SLOWEST.removeLast();
        }
        NOW.forEach((k, v) -> TOTAL.merge(k, v, Long::sum));
        NOW.clear();
        if (++count % WINDOW == 0) {
            LAST_TOTAL.clear();
            LAST_TOTAL.putAll(TOTAL);
            TOTAL.clear();
        }
    }

    private static String top(Map<String, Long> m, int ticks, int n) {
        List<String> out = new ArrayList<>();
        m.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(n)
                .forEach(e -> out.add(e.getKey() + " " + String.format("%.2f", e.getValue() / 1e6 / ticks) + " ms"));
        return out.isEmpty() ? "rien du mod" : String.join(", ", out);
    }

    /** /colonie fluidite */
    static int report(CommandSourceStack src) {
        int n = Math.min(count, WINDOW);
        if (n == 0) return 0;
        long[] t = java.util.Arrays.copyOf(TICKS, n);
        java.util.Arrays.sort(t);
        long sum = 0;
        for (long x : t) sum += x;
        List<String> lines = new ArrayList<>();
        lines.add(String.format("Dernière minute : %.1f ms par tick en moyenne, %.1f pour les 5 %% les plus lents, %.1f au pire (fluide sous 50)",
                sum / 1e6 / n, t[n * 95 / 100] / 1e6, t[n - 1] / 1e6));
        boolean full = !LAST_TOTAL.isEmpty();
        lines.add("Par tick : " + top(full ? LAST_TOTAL : TOTAL, full ? WINDOW : Math.max(1, count % WINDOW), 8));
        for (Slow s : SLOWEST) lines.add("Saccade, " + s.line);
        for (String l : lines) src.sendSuccess(() -> Component.literal(l), false);
        return 1;
    }
}
