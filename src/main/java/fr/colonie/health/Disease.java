package fr.colonie.health;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Les maladies du monde. Chacune a sa contagion, sa durée, sa gravité, et son remède : de vraies herbes, cueillies
 * dans la nature ou achetées au marché, que le guérisseur prend dans son coffre (ou le joueur dans son sac). Le remède
 * est consommé : rien ne soigne de rien.
 * <ul>
 * <li><b>La fièvre</b> : l'hiver surtout, dans les villes serrées. Rarement mortelle, sauf pour les vieux et les
 * enfants. Remède : la camomille (marguerite) ou le pissenlit.</li>
 * <li><b>Le flux</b> (la dysenterie) : quand on mange mal ou trop peu. Remède : des baies (les myrtilles d'autrefois).</li>
 * <li><b>La peste</b> : elle n'apparaît que dans les ports, et voyage avec les caravanes. Très contagieuse, souvent
 * mortelle. Remède : la thériaque des guérisseurs, ail (allium), pavot et bleuet.</li>
 * </ul>
 */
public enum Disease {
    FEVER("fever", 0.10, 6, 3, 0.004, 90, 4, 5, Items.OXEYE_DAISY,
            List.of(new Need(List.of(Items.OXEYE_DAISY, Items.DANDELION), 2))),
    FLUX("flux", 0.07, 8, 4, 0.012, 120, 6, 3, Items.SWEET_BERRIES,
            List.of(new Need(List.of(Items.SWEET_BERRIES), 3))),
    PLAGUE("plague", 0.16, 10, 6, 0.06, 400, 12, 1, Items.ALLIUM,
            List.of(new Need(List.of(Items.ALLIUM), 1), new Need(List.of(Items.POPPY), 1), new Need(List.of(Items.AZURE_BLUET), 1)));

    /** Une part du remède : tant d'herbes, d'une de ces sortes. */
    public record Need(List<Item> items, int count) {
        public boolean matches(ItemStack s) {
            for (Item i : items) if (s.is(i)) return true;
            return false;
        }
    }

    public final String id;
    /** Chance de l'attraper par jour et par malade côtoyé de près (même maison). */
    public final double contagion;
    /** Durée de la maladie sans soin, et avec le remède (jours). */
    public final int days, treatedDays;
    /** Risque de mourir chaque jour, sans soin, pour un adulte en forme. */
    public final double deathPerDay;
    /** Après guérison, on ne la rattrape pas avant tant de jours. */
    public final int immunityDays;
    /** Le prix d'une consultation chez le guérisseur (pièces). */
    public final int fee;
    /** À partir de tant de malades, le maire met la ville en quarantaine. */
    public final int quarantineAt;
    /** L'herbe qui la représente (icône, message). */
    public final Item icon;
    public final List<Need> remedy;

    Disease(String id, double contagion, int days, int treatedDays, double deathPerDay, int immunityDays, int fee,
            int quarantineAt, Item icon, List<Need> remedy) {
        this.id = id;
        this.contagion = contagion;
        this.days = days;
        this.treatedDays = treatedDays;
        this.deathPerDay = deathPerDay;
        this.immunityDays = immunityDays;
        this.fee = fee;
        this.quarantineAt = quarantineAt;
        this.icon = icon;
        this.remedy = remedy;
    }

    public Component displayName() {
        return Component.translatable("disease.colonie." + id);
    }

    /** La clé de la cause de décès gravée sur la tombe. */
    public String deathKey() {
        return "death.colonie." + id;
    }

    /** Une herbe qui entre dans le remède de cette maladie ? */
    public boolean herb(ItemStack s) {
        for (Need n : remedy) if (n.matches(s)) return true;
        return false;
    }

    /** Une herbe qui entre dans un remède, quel qu'il soit (ce que le guérisseur garde et achète). */
    public static boolean anyHerb(ItemStack s) {
        for (Disease d : values()) if (d.herb(s)) return true;
        return false;
    }

    @Nullable
    public static Disease byId(String id) {
        for (Disease d : values()) if (d.id.equals(id)) return d;
        return null;
    }
}
