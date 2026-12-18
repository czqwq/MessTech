package com.MessTech.common.conduit;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraftforge.common.util.ForgeDirection;

import com.enderio.core.common.util.DyeColor;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import crazypants.enderio.conduit.AbstractConduit;
import crazypants.enderio.conduit.AbstractConduitNetwork;
import crazypants.enderio.conduit.ConduitUtil;
import crazypants.enderio.conduit.ConnectionMode;
import crazypants.enderio.conduit.IConduit;
import crazypants.enderio.conduit.IConduitBundle;
import crazypants.enderio.conduit.RaytraceResult;
import crazypants.enderio.conduit.geom.CollidableComponent;
import crazypants.enderio.conduit.render.ConduitRenderer;
import crazypants.enderio.machine.RedstoneControlMode;
import crazypants.enderio.tool.ToolUtil;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.IEssentiaTransport;

/** Independent Ender IO conduit type. Buffered essentia and rate accounting survive network reconstruction. */
public class MTEnderEssentiaConduit extends AbstractConduit {

    public static final int MAX_EXTRACT_PER_TICK = 64;
    public static final int BUFFER_CAPACITY = 512;
    public static final int SUCTION = 128;

    final Map<DyeColor, Map<Aspect, Integer>> buffer = new EnumMap<>(DyeColor.class);
    long extractionTick = Long.MIN_VALUE;
    int extractedThisTick;
    private long removalTick = Long.MIN_VALUE;
    private MTEssentiaConduitNetwork network;
    private final EnumMap<ForgeDirection, MTEssentiaPortSettings> ports = new EnumMap<>(ForgeDirection.class);
    // A demand-driven provider queries our typed suction synchronously from getEssentiaType/Amount.
    private final EnumMap<ForgeDirection, Aspect> requests = new EnumMap<>(ForgeDirection.class);

    public MTEnderEssentiaConduit() {}

    @Override
    public Class<? extends IConduit> getBaseConduitType() {
        return MTEnderEssentiaConduit.class;
    }

    @Override
    protected ConnectionMode getDefaultConnectionMode() {
        return ConnectionMode.INPUT;
    }

    @Override
    public void onRemovedFromBundle() {
        // Ender IO detaches the bundle before it asks for the dropped stack.
        removalTick = bundle.getWorld()
            .getTotalWorldTime();
        super.onRemovedFromBundle();
    }

    @Override
    public ItemStack createItem() {
        ItemStack stack = new ItemStack(MTEssentiaConduits.item);
        long tick = bundle == null ? removalTick
            : bundle.getWorld()
                .getTotalWorldTime();
        if (!buffer.isEmpty() || (extractedThisTick > 0 && extractionTick == tick)) {
            NBTTagCompound storage = new NBTTagCompound();
            writeStorage(storage);
            stack.setTagCompound(storage);
        }
        return stack;
    }

    @Override
    public AbstractConduitNetwork<?, ?> getNetwork() {
        return network;
    }

    public MTEssentiaConduitNetwork essentiaNetwork() {
        return network;
    }

    @Override
    public boolean setNetwork(AbstractConduitNetwork<?, ?> value) {
        if (value != null && !(value instanceof MTEssentiaConduitNetwork)) return false;
        network = (MTEssentiaConduitNetwork) value;
        return true;
    }

    @Override
    public AbstractConduitNetwork<?, ?> createNetworkForType() {
        return new MTEssentiaConduitNetwork();
    }

    @Override
    public boolean canConnectToExternal(ForgeDirection dir, boolean ignoreDisabled) {
        return (ignoreDisabled || getConnectionMode(dir) != ConnectionMode.DISABLED) && neighbour(dir) != null;
    }

    @Override
    public boolean onBlockActivated(EntityPlayer player, RaytraceResult hit, List<RaytraceResult> all) {
        if (hit == null || hit.component == null || !ToolUtil.isToolEquipped(player)) return false;
        if (bundle.getWorld().isRemote) return true;
        ForgeDirection direction = hit.component.dir;
        ForgeDirection face = ForgeDirection.getOrientation(hit.movingObjectPosition.sideHit);
        if (direction == ForgeDirection.UNKNOWN || direction == face) {
            if (getConnectionMode(face) == ConnectionMode.DISABLED) {
                setConnectionMode(face, getDefaultConnectionMode());
                ConduitUtil.joinConduits(this, face);
                return true;
            }
            return ConduitUtil.joinConduits(this, face);
        }
        if (containsConduitConnection(direction)) {
            ConduitUtil.disconectConduits(this, direction);
            return true;
        }
        return false;
    }

    public IEssentiaTransport neighbour(ForgeDirection dir) {
        if (bundle == null || dir == null || dir == ForgeDirection.UNKNOWN) return null;
        TileEntity self = bundle.getEntity();
        int x = self.xCoord + dir.offsetX;
        int y = self.yCoord + dir.offsetY;
        int z = self.zCoord + dir.offsetZ;
        if (!bundle.getWorld()
            .blockExists(x, y, z)) return null;
        TileEntity tile = bundle.getWorld()
            .getTileEntity(x, y, z);
        // Adjacent bundles are joined by Ender IO, never by the external TC bridge.
        if (tile instanceof IConduitBundle || !(tile instanceof IEssentiaTransport)) return null;
        IEssentiaTransport transport = (IEssentiaTransport) tile;
        return transport.isConnectable(dir.getOpposite()) ? transport : null;
    }

    public boolean accepts(ForgeDirection face, boolean input) {
        if (face == null || face == ForgeDirection.UNKNOWN) return false;
        return input ? getConnectionMode(face).acceptsInput() : getConnectionMode(face).acceptsOutput();
    }

    public MTEssentiaPortSettings port(ForgeDirection face) {
        return ports.computeIfAbsent(face, key -> new MTEssentiaPortSettings());
    }

    public void setPort(ForgeDirection face, MTEssentiaPortSettings settings) {
        ports.put(face, settings);
    }

    public boolean inputEnabled(ForgeDirection face) {
        if (!accepts(face, true) || bundle == null) return false;
        MTEssentiaPortSettings settings = port(face);
        if (settings.redstone == RedstoneControlMode.IGNORE) return true;
        if (settings.redstone == RedstoneControlMode.NEVER) return false;
        int signal = ConduitUtil.getInternalSignalForColor(bundle, settings.signalColor);
        if (signal == 0 && settings.signalColor == DyeColor.RED) {
            signal = MTLoadedRedstone.strongestPower(bundle.getEntity());
        }
        return RedstoneControlMode.isConditionMet(settings.redstone, signal);
    }

    public boolean allows(ForgeDirection face, Aspect aspect, boolean input) {
        return (input ? inputEnabled(face) : accepts(face, false)) && port(face).allows(aspect, input);
    }

    void request(ForgeDirection face, Aspect aspect) {
        if (aspect == null) requests.remove(face);
        else requests.put(face, aspect);
    }

    public Aspect suctionType(ForgeDirection face) {
        if (!inputEnabled(face)) return null;
        Aspect active = requests.get(face);
        return active != null ? active : network == null ? null : network.requested(this, face);
    }

    @Override
    protected void writeTypeSettingsToNbt(ForgeDirection dir, NBTTagCompound tag) {
        tag.setTag("essentiaPort", port(dir).write());
    }

    @Override
    protected void readTypeSettings(ForgeDirection dir, NBTTagCompound tag) {
        setPort(dir, MTEssentiaPortSettings.read(tag.getCompoundTag("essentiaPort")));
    }

    int space() {
        int stored = 0;
        for (Map<Aspect, Integer> channel : buffer.values()) {
            for (int amount : channel.values()) stored += amount;
        }
        return Math.max(0, BUFFER_CAPACITY - stored);
    }

    int stored(Aspect aspect, DyeColor color) {
        Map<Aspect, Integer> channel = buffer.get(color);
        return channel == null ? 0 : channel.getOrDefault(aspect, 0);
    }

    int store(Aspect aspect, int amount, DyeColor color) {
        if (aspect == null) return 0;
        int accepted = Math.min(Math.max(0, amount), space());
        if (accepted > 0) {
            Map<Aspect, Integer> channel = buffer.computeIfAbsent(color, key -> new LinkedHashMap<>());
            channel.put(aspect, channel.getOrDefault(aspect, 0) + accepted);
            dirtyStorage();
        }
        return accepted;
    }

    int remove(Aspect aspect, int amount, DyeColor color) {
        Map<Aspect, Integer> channel = buffer.get(color);
        if (channel == null) return 0;
        int removed = Math.min(Math.max(0, amount), channel.getOrDefault(aspect, 0));
        if (removed > 0) {
            int remaining = channel.get(aspect) - removed;
            if (remaining == 0) channel.remove(aspect);
            else channel.put(aspect, remaining);
            if (channel.isEmpty()) buffer.remove(color);
            dirtyStorage();
        }
        return removed;
    }

    void dirtyStorage() {
        if (bundle != null) bundle.getEntity()
            .markDirty();
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        writeStorage(tag);
        for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) tag.setTag("port." + dir.name(), port(dir).write());
    }

    private void writeStorage(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (Map.Entry<DyeColor, Map<Aspect, Integer>> channel : buffer.entrySet()) {
            for (Map.Entry<Aspect, Integer> entry : channel.getValue()
                .entrySet()) {
                NBTTagCompound row = new NBTTagCompound();
                row.setString(
                    "aspect",
                    entry.getKey()
                        .getTag());
                row.setInteger("amount", entry.getValue());
                row.setInteger(
                    "color",
                    channel.getKey()
                        .ordinal());
                list.appendTag(row);
            }
        }
        tag.setTag("essentia", list);
        tag.setLong("extractionTick", extractionTick);
        tag.setInteger("extractedThisTick", extractedThisTick);
    }

    @Override
    public void readFromNBT(NBTTagCompound tag, short version) {
        super.readFromNBT(tag, version);
        readStorage(tag);
        ports.clear();
        requests.clear();
        for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
            setPort(dir, MTEssentiaPortSettings.read(tag.getCompoundTag("port." + dir.name())));
        }
    }

    public void readStorage(NBTTagCompound tag) {
        if (tag == null) return;
        buffer.clear();
        NBTTagList list = tag.getTagList("essentia", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound row = list.getCompoundTagAt(i);
            Aspect aspect = Aspect.getAspect(row.getString("aspect"));
            int color = row.getInteger("color");
            DyeColor channel = row.hasKey("color") && color >= 0 && color < DyeColor.VALUES.length
                ? DyeColor.VALUES[color]
                : DyeColor.GREEN;
            store(aspect, row.getInteger("amount"), channel);
        }
        extractionTick = tag.hasKey("extractionTick") ? tag.getLong("extractionTick") : Long.MIN_VALUE;
        extractedThisTick = Math.max(0, Math.min(MAX_EXTRACT_PER_TICK, tag.getInteger("extractedThisTick")));
        if (network != null) network.invalidateAllowance();
    }

    @Override
    @SideOnly(Side.CLIENT)
    public ConduitRenderer getRenderer() {
        return MTEssentiaConduitRenderer.INSTANCE.get();
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getTextureForState(CollidableComponent component) {
        return component.dir == ForgeDirection.UNKNOWN ? MTEssentiaConduitClient.core : MTEssentiaConduitClient.pipe;
    }

    @Override
    public IIcon getTransmitionTextureForState(CollidableComponent component) {
        return null;
    }
}
