package fr.colonie.npc;

import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Construit la fiche lisible d'un PNJ (composants traduisibles). Utilisée par l'écran
 * d'information côté client et par la commande {@code /colonie pnj … info}.
 */
public final class NpcDescriber {
    private NpcDescriber() {}

    private static final int SHOWN_MEMORIES = 5;

    public static List<Component> describe(NpcRecord r, long now, Component job, @Nullable UUID viewer) {
        return describe(r, now, job, viewer, null);
    }

    /** Fiche pour l'écran : lignes « à propos », XP de chaque compétence (ordre de {@link Skill#values()}), souvenirs. */
    public record Sheet(List<Component> about, List<Long> skillXp, List<Component> memories) {}

    public static Sheet sheet(NpcRecord r, long now, Component job, @Nullable UUID viewer, @Nullable ColonistEntity entity) {
        List<Long> xp = new ArrayList<>();
        for (Skill s : Skill.values()) xp.add(r.skills().xp(s));
        return new Sheet(about(r, now, job, viewer, entity, false), xp, memories(r, viewer));
    }

    public static List<Component> describe(NpcRecord r, long now, Component job, @Nullable UUID viewer,
                                           @Nullable ColonistEntity entity) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal(r.fullName()).withStyle(ChatFormatting.BOLD, ChatFormatting.GOLD));
        lines.addAll(about(r, now, job, viewer, entity, true));

        lines.add(Component.translatable("npc.colonie.skills").withStyle(ChatFormatting.UNDERLINE));
        List<Skill> skills = new ArrayList<>(Arrays.asList(Skill.values()));
        skills.sort(Comparator.comparingLong((Skill s) -> r.skills().xp(s)).reversed());
        for (Skill s : skills) {
            int level = r.skills().level(s);
            long xp = r.skills().xp(s);
            long next = Skill.xpForLevel(level + 1);
            lines.add(Component.translatable("npc.colonie.skill_line", s.displayName(), level, xp, next)
                    .withStyle(level >= 10 ? ChatFormatting.WHITE : ChatFormatting.GRAY));
        }
        List<Component> mem = memories(r, viewer);
        if (!mem.isEmpty()) {
            lines.add(Component.translatable("npc.colonie.memories").withStyle(ChatFormatting.UNDERLINE));
            lines.addAll(mem);
        }
        return lines;
    }

    /** Identité, travail, logement, famille, personnalité ; {@code full} ajoute la faim et la confiance (texte). */
    private static List<Component> about(NpcRecord r, long now, Component job, @Nullable UUID viewer,
                                         @Nullable ColonistEntity entity, boolean full) {
        List<Component> lines = new ArrayList<>();
        Component stage = Component.translatable("npc.colonie.stage." + r.stage(now).name().toLowerCase());
        Component sex = Component.translatable(r.female() ? "npc.colonie.female" : "npc.colonie.male");
        lines.add(Component.translatable("npc.colonie.age", r.years(now), stage, sex));
        lines.add(Component.translatable("npc.colonie.job", job));
        if (entity != null && r.job() != null) {
            lines.add(Component.translatable("npc.colonie.work", entity.brain().describe(),
                    Component.translatable(r.hut() != null ? "npc.colonie.workshop_yes" : "npc.colonie.workshop_no"),
                    Math.round(entity.workEfficiency() * 100)));
        }
        if (full) {
            lines.add(Component.translatable("npc.colonie.food", Math.round(r.food()), 20)
                    .withStyle(r.food() < 6 ? ChatFormatting.RED : ChatFormatting.WHITE));
        }
        if (r.status() == NpcRecord.Status.VIVANT) {
            lines.add(Component.translatable("npc.colonie.home_line",
                    Component.translatable(homeKey(entity, r)),
                    Component.translatable("wealth.colonie." + r.wealthClass())));
        }
        if (entity != null && entity.isDowned()) {
            lines.add(Component.translatable("npc.colonie.downed").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
        }
        NpcRegistry reg = entity != null && entity.level() instanceof net.minecraft.server.level.ServerLevel sl
                ? NpcRegistry.get(sl.getServer()) : null;
        if (reg != null) {
            if (r.partner() != null && reg.find(r.partner()) != null) {
                lines.add(Component.translatable("npc.colonie.partner", reg.find(r.partner()).fullName()));
            }
            NpcRecord mo = r.mother() == null ? null : reg.find(r.mother());
            NpcRecord fa = r.father() == null ? null : reg.find(r.father());
            if (mo != null || fa != null) {
                lines.add(Component.translatable("npc.colonie.parents", mo == null ? "?" : mo.fullName(), fa == null ? "?" : fa.fullName()));
            }
            // sa vie d'avant : deuils, héritages, mariage, brouilles (voir population.Chronicle)
            for (String l : r.past()) lines.add(fr.colonie.population.Chronicle.text(l).withStyle(ChatFormatting.GRAY));
            NpcRecord rival = r.rival() == null ? null : reg.find(r.rival());
            if (rival != null && rival.status() == NpcRecord.Status.VIVANT) {
                lines.add(Component.translatable("npc.colonie.rival", rival.fullName()).withStyle(ChatFormatting.GOLD));
            }
            NpcRecord lender = r.creditor() == null ? null : reg.find(r.creditor());
            if (lender != null && r.debt() > 0) {
                lines.add(Component.translatable("npc.colonie.debt", r.debt(), lender.fullName()).withStyle(ChatFormatting.GRAY));
            }

            if (r.pregnant()) {
                long term = fr.colonie.core.ColonieConfig.minutesToTicks(fr.colonie.core.ColonieConfig.PREGNANCY_MINUTES.get());
                lines.add(Component.translatable("npc.colonie.pregnant", Math.min(100, (now - r.pregnantSince()) * 100 / Math.max(1, term)))
                        .withStyle(ChatFormatting.LIGHT_PURPLE));
            }
        }
        if (r.status() != NpcRecord.Status.VIVANT) {
            lines.add(Component.translatable("npc.colonie.status." + r.status().name().toLowerCase()).withStyle(ChatFormatting.DARK_GRAY));
        }

        Personality p = r.personality();
        lines.add(Component.translatable("npc.colonie.motivation", p.main().displayName()));
        lines.add(Component.translatable("npc.colonie.tastes", join(p.likes().stream().map(ItemCategory::displayName).toList()),
                join(p.dislikes().stream().map(ItemCategory::displayName).toList())));
        lines.add(Component.translatable("npc.colonie.coins", r.coins()));

        if (full && viewer != null) {
            Relation rel = r.relation(viewer);
            lines.add(Component.translatable("npc.colonie.trust", rel.trust(), rel.level().displayName()));
        }
        return lines;
    }

    private static List<Component> memories(NpcRecord r, @Nullable UUID viewer) {
        List<Component> lines = new ArrayList<>();
        if (viewer == null) return lines;
        for (Relation.Memory m : r.relation(viewer).memories()) {
            if (lines.size() >= SHOWN_MEMORIES) break;
            String sign = m.delta() >= 0 ? "+" : "";
            lines.add(Component.translatable("npc.colonie.memory_line", m.day() + 1, m.event().displayName(), sign + m.delta())
                    .withStyle(m.delta() >= 0 ? ChatFormatting.GREEN : ChatFormatting.RED));
        }
        return lines;
    }

    private static Component join(List<Component> parts) {
        MutableComponent out = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) out.append(", ");
            out.append(parts.get(i));
        }
        return parts.isEmpty() ? Component.literal("–") : out;
    }

    /** Où vit le colon : chez lui en famille, au refuge, dans un lit hors des maisons, ou sans abri. */
    private static String homeKey(@javax.annotation.Nullable ColonistEntity entity, NpcRecord r) {
        if (r.house() != null && entity != null && entity.level() instanceof net.minecraft.server.level.ServerLevel sl) {
            var h = fr.colonie.population.Households.houseAt(sl, r.house());
            if (h != null) return h.refuge() ? "npc.colonie.sheltered" : "npc.colonie.at_home";
        }
        return r.home() != null ? "npc.colonie.housed" : "npc.colonie.homeless";
    }
}
