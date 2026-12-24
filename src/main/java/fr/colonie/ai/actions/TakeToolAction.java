package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.Economy;
import fr.colonie.colony.ToolKind;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * Un meilleur outil l'attend dans son coffre (le joueur l'y a déposé, par exemple) : il va le prendre et laisse
 * l'ancien à la place. Rien ne se perd : l'ancien outil reste dans le coffre, ou sur lui si le coffre est plein.
 */
public class TakeToolAction extends Action {
    private final ToolKind kind;

    public TakeToolAction(ColonistEntity npc, ToolKind kind) {
        super(npc);
        this.kind = kind;
    }

    @Override
    public String key() {
        return "take_tool";
    }

    /** La qualité du meilleur outil du coffre, s'il vaut mieux que ceux qu'il porte ; -1 sinon. */
    private int better() {
        Container chest = WorkSite.ownChest(npc);
        if (chest == null) return -1;
        int best = -1;
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack s = chest.getItem(i);
            if (kind.matches(s)) best = Math.max(best, ToolKind.quality(s));
        }
        return best > npc.bestTool(kind) ? best : -1;
    }

    @Override
    public double score() {
        return better() >= 0 ? 0.72 : 0;
    }

    @Override
    protected Status tick() {
        BlockPos at = WorkSite.utility(npc, WorkSite.Utility.CHEST);
        if (at == null) return Status.FAILURE;
        if (!moveNear(at, 2.5)) return ticks > travelLimit(at) ? Status.FAILURE : Status.RUNNING;
        Container chest = WorkSite.ownChest(npc);
        int q = better();
        if (chest == null || q < 0) return Status.FAILURE;
        ItemStack tool = Economy.take(chest, s -> kind.matches(s) && ToolKind.quality(s) == q, 1);
        if (tool.isEmpty()) return Status.FAILURE;
        // les anciens d'abord : la place du nouveau est libre dans le coffre
        if (kind.matches(npc.getMainHandItem())) {
            npc.setItemSlot(EquipmentSlot.MAINHAND, Economy.insert(chest, npc.getMainHandItem()));
        }
        for (int i = 0; i < npc.getInventory().getContainerSize(); i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (kind.matches(s)) npc.getInventory().setItem(i, Economy.insert(chest, s));
        }
        npc.storeItem(tool);
        npc.equipBest(kind);
        npc.playSound(SoundEvents.BARREL_OPEN, 0.6f, 1.0f);
        return Status.SUCCESS;
    }
}
