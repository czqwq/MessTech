package com.MessTech.common.mixin.late;

import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import com.MessTech.common.conduit.MTEnderEssentiaConduit;
import com.MessTech.common.conduit.MTEssentiaConduitNetwork;

import crazypants.enderio.conduit.IConduitBundle;
import crazypants.enderio.conduit.TileConduitBundle;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.IEssentiaTransport;

/** TC discovers adjacent transports by inspecting the bundle tile, not the conduit objects inside it. */
@Mixin(value = TileConduitBundle.class, remap = false)
public abstract class MixinConduitBundle_Essentia extends TileEntity implements IEssentiaTransport {

    @Unique
    private MTEnderEssentiaConduit messtech$essentia() {
        return ((IConduitBundle) this).getConduit(MTEnderEssentiaConduit.class);
    }

    @Override
    public boolean isConnectable(ForgeDirection face) {
        MTEnderEssentiaConduit conduit = messtech$essentia();
        return conduit != null && (conduit.accepts(face, true) || conduit.accepts(face, false));
    }

    @Override
    public boolean canInputFrom(ForgeDirection face) {
        MTEnderEssentiaConduit conduit = messtech$essentia();
        return conduit != null && conduit.inputEnabled(face);
    }

    @Override
    public boolean canOutputTo(ForgeDirection face) {
        MTEnderEssentiaConduit conduit = messtech$essentia();
        return conduit != null && conduit.accepts(face, false);
    }

    @Override
    public void setSuction(Aspect aspect, int amount) {}

    @Override
    public Aspect getSuctionType(ForgeDirection face) {
        MTEnderEssentiaConduit conduit = messtech$essentia();
        return conduit == null ? null : conduit.suctionType(face);
    }

    @Override
    public int getSuctionAmount(ForgeDirection face) {
        return canInputFrom(face) ? MTEnderEssentiaConduit.SUCTION : 0;
    }

    @Override
    public int getMinimumSuction() {
        return 0;
    }

    @Override
    public boolean renderExtendedTube() {
        return true;
    }

    @Override
    public int addEssentia(Aspect aspect, int amount, ForgeDirection face) {
        if (worldObj == null || worldObj.isRemote || !canInputFrom(face)) return 0;
        MTEnderEssentiaConduit conduit = messtech$essentia();
        MTEssentiaConduitNetwork network = conduit.essentiaNetwork();
        return network == null ? 0 : network.accept(conduit, face, aspect, amount);
    }

    @Override
    public int takeEssentia(Aspect aspect, int amount, ForgeDirection face) {
        if (worldObj == null || worldObj.isRemote || !canOutputTo(face)) return 0;
        MTEnderEssentiaConduit conduit = messtech$essentia();
        MTEssentiaConduitNetwork network = conduit.essentiaNetwork();
        return network == null ? 0 : network.take(conduit, face, aspect, amount);
    }

    @Override
    public Aspect getEssentiaType(ForgeDirection face) {
        if (worldObj == null || worldObj.isRemote || !canOutputTo(face)) return null;
        MTEnderEssentiaConduit conduit = messtech$essentia();
        MTEssentiaConduitNetwork network = conduit.essentiaNetwork();
        if (network == null) return null;
        IEssentiaTransport neighbour = conduit.neighbour(face);
        return network
            .available(conduit, face, neighbour == null ? null : neighbour.getSuctionType(face.getOpposite()));
    }

    @Override
    public int getEssentiaAmount(ForgeDirection face) {
        Aspect aspect = getEssentiaType(face);
        return aspect == null ? 0
            : messtech$essentia().essentiaNetwork()
                .stored(messtech$essentia(), face, aspect);
    }
}
