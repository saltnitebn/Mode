package fr.colonie.player;

import fr.colonie.ColonieMod;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

/** Enregistrement du profil RPG attaché à chaque joueur. */
public final class PlayerData {
    private PlayerData() {}

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, ColonieMod.MODID);

    public static final Supplier<AttachmentType<PlayerProfile>> PROFILE = ATTACHMENTS.register("profile",
            () -> AttachmentType.builder(PlayerProfile::new)
                    .serialize(new IAttachmentSerializer<CompoundTag, PlayerProfile>() {
                        @Override
                        public PlayerProfile read(IAttachmentHolder holder, CompoundTag tag, HolderLookup.Provider provider) {
                            return PlayerProfile.load(tag);
                        }

                        @Override
                        public CompoundTag write(PlayerProfile profile, HolderLookup.Provider provider) {
                            return profile.save();
                        }
                    })
                    .copyOnDeath()
                    .build());

    public static PlayerProfile get(Player player) {
        return player.getData(PROFILE);
    }
}
