package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.Economy;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.social.Festivals;
import fr.colonie.social.SocialLife;
import fr.colonie.social.Taverns;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * La soirée : la taverne ou la fête.
 * <ul>
 * <li>Un soir de fête (fête du mois, noce), toute la ville, enfants compris, se retrouve devant l'hôtel de ville
 * jusqu'à 21 h : on danse, on cause, et chacun prend une portion du banquet au grenier (s'il en reste au-delà de la
 * réserve).</li>
 * <li>Les autres soirs, un habitant sur trois environ va à la taverne (l'atelier du cuisinier) jusqu'à 20 h. S'il a
 * faim et de quoi payer, il y soupe : une portion prise au coffre du tavernier, payée au tavernier. Le tavernier,
 * lui, reste derrière son comptoir.</li>
 * </ul>
 * On s'y lie d'amitié (l'affinité monte entre voisins de table), et les nouvelles s'y racontent : un joueur attablé
 * entend les rumeurs que connaît la ville.
 */
public class EveningAction extends Action {
    /** Un même joueur n'entend pas une rumeur plus d'une fois par minute. */
    private static final Map<UUID, Long> HEARD = new HashMap<>();

    @Nullable
    private BlockPos spot;
    private boolean feast;
    private boolean ate;

    public EveningAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public String key() {
        return "evening";
    }

    @Override
    public double score() {
        if (!(npc.level() instanceof ServerLevel sl) || npc.getTownHall() == null || npc.isDowned()) return 0;
        // malade, on reste au lit ; en quarantaine, la taverne est fermée et la fête remise
        if (npc.record().sick() || fr.colonie.health.Epidemics.quarantined(sl, npc.getTownHall())) return 0;
        if (Taverns.feastEvening(sl) && Festivals.tonight(sl, npc.getTownHall()) != null) return 0.9;
        if (!Taverns.evening(sl)) return 0;
        NpcRecord keeper = Taverns.keeper(sl, npc.getTownHall());
        if (keeper == null) return 0;
        if (keeper.id().equals(npc.getUUID())) return 0.85; // le tavernier tient son comptoir
        return Taverns.goesTonight(npc, day(sl)) ? 0.85 : 0;
    }

    private static long day(ServerLevel level) {
        return ColonieCalendar.get(level.getServer()).totalTicks() / ColonieCalendar.TICKS_PER_DAY;
    }

    @Override
    public void start() {
        spot = null;
        ate = false;
        if (!(npc.level() instanceof ServerLevel sl)) return;
        feast = Festivals.tonight(sl, npc.getTownHall()) != null && Taverns.feastEvening(sl);
        BlockPos centre;
        if (feast) {
            centre = npc.getTownHall();
        } else {
            NpcRecord keeper = Taverns.keeper(sl, npc.getTownHall());
            centre = keeper == null ? null : Taverns.place(keeper);
        }
        if (centre == null) return;
        // chacun sa place autour (pas tous sur la même case)
        int h = npc.getUUID().hashCode();
        int r = feast ? 6 : 3;
        spot = centre.offset(Math.floorMod(h, 2 * r + 1) - r, 0, Math.floorMod(h >> 8, 2 * r + 1) - r);
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel sl) || spot == null) return Status.FAILURE;
        if (feast ? !Taverns.feastEvening(sl) : !Taverns.evening(sl)) return Status.SUCCESS;
        if (!moveNear(spot, feast ? 3.0 : 2.5)) {
            return ticks > travelLimit(spot) ? Status.FAILURE : Status.RUNNING;
        }
        if (ticks % 40 == 0) mingle(sl);
        if (!ate && npc.record().food() < 18 && ticks % 100 == 0) ate = feast ? feastPortion(sl) : supper(sl);
        if (ticks % 300 == 0 && sl.random.nextFloat() < 0.35f) gossip(sl);
        return Status.RUNNING;
    }

    /** On regarde ses voisins, on trinque, on danse (un soir de fête), et l'on se lie d'amitié. */
    private void mingle(ServerLevel sl) {
        List<ColonistEntity> near = sl.getEntitiesOfClass(ColonistEntity.class, npc.getBoundingBox().inflate(4, 2, 4),
                e -> e != npc && e.isAlive() && !e.ephemeral());
        if (near.isEmpty()) return;
        ColonistEntity other = near.get(sl.random.nextInt(near.size()));
        npc.getLookControl().setLookAt(other, 30f, 30f);
        if (feast && npc.onGround() && sl.random.nextFloat() < 0.3f) npc.getJumpControl().jump();
        else if (sl.random.nextFloat() < 0.2f) npc.swing(InteractionHand.MAIN_HAND);
        if (sl.random.nextFloat() < 0.25f && !npc.isChild() && !other.isChild()) {
            NpcRecord a = npc.record(), b = other.record();
            if (a.personality().compatibility(b.personality()) > 0) {
                a.addAffinity(b.id(), 1);
                b.addAffinity(a.id(), 1);
            }
        }
    }

    /** À la taverne : une portion achetée au tavernier (payée), mangée sur place. */
    private boolean supper(ServerLevel sl) {
        NpcRecord keeper = Taverns.keeper(sl, npc.getTownHall());
        if (keeper == null || keeper.id().equals(npc.getUUID()) || keeper.chest() == null) return true;
        Container chest = WorkSite.container(sl, keeper.chest());
        if (chest == null || Economy.count(chest, JobRules::isFood) == 0) return true; // le garde-manger est vide : on cause
        WorkSite.Seller seller = new WorkSite.Seller(keeper.chest(), chest, keeper.id());
        fr.colonie.social.Trades.Offer menu = WorkSite.offer(sl, keeper, chest, JobRules::isFood);
        if (menu == null) return true;
        ItemStack sample = ItemStack.EMPTY;
        for (int i = 0; i < chest.getContainerSize() && sample.isEmpty(); i++) {
            if (menu.goods().test(chest.getItem(i))) sample = chest.getItem(i);
        }
        if (npc.record().coins() < WorkSite.askingPrice(sl, seller, sample)) return true; // pas de quoi payer : pas de souper
        if (WorkSite.buy(npc, seller, JobRules::isFood, 1) <= 0) return true;
        eatOne();
        return true;
    }

    /** À la fête : une portion du banquet, prise au grenier de la ville (au-delà de la réserve). */
    private boolean feastPortion(ServerLevel sl) {
        ItemStack s = Festivals.serve(sl, npc.getTownHall());
        if (s.isEmpty()) return true;
        npc.storeItem(s);
        eatOne();
        return true;
    }

    private void eatOne() {
        NpcRecord r = npc.record();
        for (int i = 0; i < npc.getInventory().getContainerSize(); i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (!JobRules.isFood(s)) continue;
            FoodProperties f = s.get(DataComponents.FOOD);
            r.setFood(Math.min(20, r.food() + (f == null ? 2 : f.nutrition())));
            s.shrink(1);
            npc.playSound(SoundEvents.GENERIC_EAT, 0.6f, 1.0f);
            return;
        }
    }

    /** Un joueur attablé tout près : on lui raconte une nouvelle que connaît la ville. */
    private void gossip(ServerLevel sl) {
        if (npc.isChild() || npc.getTownHall() == null) return;
        long now = sl.getGameTime();
        for (ServerPlayer p : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(npc.blockPosition()).inflate(8, 3, 8))) {
            if (p.isSpectator() || HEARD.getOrDefault(p.getUUID(), 0L) > now) continue;
            Component rumor = SocialLife.tell(sl, npc.getTownHall(), sl.random, SocialLife.lastTold(sl));
            if (rumor == null) return;
            HEARD.put(p.getUUID(), now + 1200);
            npc.getLookControl().setLookAt(p, 30f, 30f);
            p.sendSystemMessage(Component.translatable("talk.colonie.says",
                    Component.literal(npc.record().fullName()).withStyle(ChatFormatting.YELLOW), rumor));
            return;
        }
    }

    @Override
    public Component detail() {
        return Component.translatable(feast ? "evening.colonie.feast" : "evening.colonie.tavern");
    }
}
