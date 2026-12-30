package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.colony.block.TownHallBlock;
import fr.colonie.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.level.BlockEvent;

import javax.annotation.Nullable;

/**
 * Les villages de PNJ ne sont pas à piller : leurs blocs essentiels (hôtel de ville, ateliers, cimetière)
 * sont incassables, et chaque dégât fait baisser la réputation du joueur auprès d'eux.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class NpcColonyProtection {
    private NpcColonyProtection() {}

    @Nullable
    public static ColonyData.Colony npcColonyAt(ServerLevel level, BlockPos pos) {
        ColonyData data = ColonyData.get(level);
        BlockPos farm = ColonyData.farmHall(pos, 0); // une ferme hors les murs est encore la ville
        BlockPos hall = farm != null ? farm : data.nearestTownHall(pos, ColonyData.maxRadius());
        ColonyData.Colony c = data.colony(hall);
        if (c == null || !c.npcOwned || !ColonyData.inColony(c.hall, pos)) return null;
        return c;
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getPlayer() instanceof ServerPlayer p)) return;
        if (p.isCreative() && p.hasPermissions(2)) return;
        ColonyData.Colony c = npcColonyAt(level, event.getPos());
        if (c == null) return;
        BlockState s = event.getState();
        if (s.getBlock() instanceof TownHallBlock || s.getBlock() instanceof HutBlock || s.is(Reg.TRADE_COUNTER.get()) || s.is(Reg.CEMETERY.get()) || s.is(Reg.GRAVE.get())) {
            event.setCanceled(true);
            p.displayClientMessage(Component.translatable("msg.colonie.protected_block", ColonyData.displayName(c)), true);
            return;
        }
        if (level.random.nextInt(3) == 0) {
            c.addReputation(p.getUUID(), -1);
            ColonyData.get(level).markDirty();
            p.displayClientMessage(Component.translatable("msg.colonie.reputation_vandal", ColonyData.displayName(c),
                    c.reputationOf(p.getUUID())), true);
        }
    }
}
