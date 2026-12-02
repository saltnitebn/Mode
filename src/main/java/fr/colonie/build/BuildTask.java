package fr.colonie.build;

import net.minecraft.server.level.ServerLevel;

/** Un morceau de chantier, exécuté par petites étapes. {@link #step} renvoie vrai quand il est fini. */
@FunctionalInterface
public interface BuildTask {
    boolean step(ServerLevel level);
}
