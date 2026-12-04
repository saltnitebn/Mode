package fr.colonie.player;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;

/**
 * Le don unique reçu à l'arrivée dans ce monde (choisi une fois, après la classe). Les PNJ n'en ont pas :
 * c'est ce qui fait du joueur un « voyageur venu d'ailleurs ».
 */
public enum Gift {
    /** Voit le niveau, les PV, l'attaque et l'armure de toute créature visée, et la valeur des objets. */
    SAGE_EYE("sage_eye", Items.ENDER_EYE),
    /** Un sac personnel de 54 cases (touche Y), qui ne tombe jamais à la mort. */
    VOID_BAG("void_bag", Items.BUNDLE),
    /** Toute l'expérience de compétence est doublée. */
    FAST_GROWTH("fast_growth", Items.EXPERIENCE_BOTTLE),
    /** +6 PV, +15 % de dégâts au corps à corps, +2 armure. */
    HERO_BODY("hero_body", Items.GOLDEN_APPLE),
    /** Une chance sur quatre de doubler le butin des monstres, des minerais et des récoltes. */
    FORTUNE("fortune", Items.RABBIT_FOOT),
    /** Une fois par jour, un coup mortel laisse en vie (comme un totem). */
    SECOND_LIFE("second_life", Items.TOTEM_OF_UNDYING);

    private final String id;
    private final net.minecraft.world.item.Item icon;

    Gift(String id, net.minecraft.world.item.Item icon) {
        this.id = id;
        this.icon = icon;
    }

    public String id() {
        return id;
    }

    public ItemStack icon() {
        return new ItemStack(icon);
    }

    public Component displayName() {
        return Component.translatable("gift.colonie." + id);
    }

    public Component description() {
        return Component.translatable("gift.colonie." + id + ".desc");
    }

    @Nullable
    public static Gift byId(String id) {
        for (Gift g : values()) if (g.id.equals(id)) return g;
        return null;
    }
}
