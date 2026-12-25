package com.ae2utilix.block;

import appeng.api.AEApi;
import appeng.api.config.RedstoneMode;
import appeng.api.config.SecurityPermissions;
import appeng.api.config.Settings;
import appeng.api.config.Upgrades;
import appeng.api.implementations.IUpgradeableHost;
import appeng.api.implementations.items.IUpgradeModule;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.channels.IItemStorageChannel;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.util.AECableType;
import appeng.api.util.AEPartLocation;
import appeng.api.util.IConfigManager;
import appeng.core.settings.TickRates;
import appeng.hooks.TickHandler;
import appeng.parts.automation.BlockUpgradeInventory;
import appeng.tile.AEBaseTile;
import appeng.util.ConfigManager;
import appeng.util.IConfigManagerHost;
import appeng.util.inv.IAEAppEngInventory;
import appeng.util.inv.InvOperation;
import appeng.util.inv.filter.IAEItemFilter;
import com.ae2utilix.AE2Utilix;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.World;
import net.minecraftforge.items.IItemHandler;

import java.io.IOException;
import java.util.List;

public final class TileW2WIOPort extends AEBaseTile implements IGridHost, ITickable, IUpgradeableHost,
        IAEAppEngInventory, IConfigManagerHost {
    public static final int UPGRADE_SLOTS = 5;
    public static final int POWER = 0, INPUT = 1, OUTPUT = 2;
    public static final int POWERED = 1 << 12;
    private static final int SIDE_COUNT = 6;
    private final W2WPortFace[] faces = new W2WPortFace[SIDE_COUNT];
    private final IGrid[] grids = new IGrid[SIDE_COUNT];
    private final BlockUpgradeInventory upgrades = new BlockUpgradeInventory(AE2Utilix.BLOCK_W2W_IO_PORT, this, UPGRADE_SLOTS);
    private final ConfigManager config = new ConfigManager(this);
    private final W2WTransfer transfer = new W2WTransfer();
    // Saved in GUI order: top, left, front, right, bottom, back. The physical jacks
    // never move or reconnect when a player changes a setting or rotates the block.
    private int modes;
    private int worldModes;
    private boolean powered;
    private boolean redstoneHigh;
    private boolean ready;
    private int cooldown;
    private int nextInput, nextOutput;
    private W2WPortFace supply;

    public TileW2WIOPort() {
        for (EnumFacing side : EnumFacing.VALUES) faces[side.ordinal()] = new W2WPortFace(this, side);
        config.registerSetting(Settings.REDSTONE_CONTROLLED, RedstoneMode.IGNORE);
        // The general Utilix filter also accepts interface-specific cards. This machine
        // must only accept the two AE2 upgrade types supported by an IO port.
        upgrades.setFilter(new IAEItemFilter() {
            @Override public boolean allowExtract(IItemHandler inv, int slot, int amount) { return true; }
            @Override public boolean allowInsert(IItemHandler inv, int slot, ItemStack stack) {
                if (stack.isEmpty() || !(stack.getItem() instanceof IUpgradeModule)) return false;
                Upgrades type = ((IUpgradeModule) stack.getItem()).getType(stack);
                return (type == Upgrades.SPEED || type == Upgrades.REDSTONE)
                        && getInstalledUpgrades(type) < upgrades.getMaxInstalled(type);
            }
        });
    }

    public EnumFacing worldFace(int button) {
        return worldFace(getForward(), getUp(), button);
    }

    static EnumFacing worldFace(EnumFacing front, EnumFacing up, int button) {
        switch (button) {
            case 0: return up;
            case 2: return front;
            case 4: return up.getOpposite();
            case 5: return front.getOpposite();
            case 1:
            case 3:
                Vec3i v = front.getDirectionVec().crossProduct(up.getDirectionVec());
                EnumFacing left = EnumFacing.getFacingFromVector(v.getX(), v.getY(), v.getZ());
                return button == 1 ? left : left.getOpposite();
            default: throw new IllegalArgumentException("Invalid port face: " + button);
        }
    }

    public int mode(int button) { return (modes >>> (button * 2)) & 3; }
    public int renderState() { return worldModes | (powered ? POWERED : 0); }
    public boolean isPowered() { return powered; }

    private void remapFaces() {
        int result = 0;
        for (int i = 0; i < SIDE_COUNT; i++) result |= mode(i) << (worldFace(i).ordinal() * 2);
        worldModes = result;
    }

    @Override
    public void setOrientation(EnumFacing forward, EnumFacing up) {
        super.setOrientation(forward, up);
        remapFaces();
        wake();
        saveChanges();
    }

    // Shared by the tooltip preview and the server handling the click.
    public static int nextMode(int current, boolean reverse) {
        return (current + (reverse ? 2 : 1)) % 3;
    }

    public void cycleMode(int button, boolean reverse) {
        if (button < 0 || button >= SIDE_COUNT) return;
        int shift = button * 2;
        modes = (modes & ~(3 << shift)) | (nextMode(mode(button), reverse) << shift);
        remapFaces();
        wake();
        saveChanges();
        markForUpdate();
    }

    @Override
    public IGridNode getGridNode(AEPartLocation dir) {
        return dir == null || dir == AEPartLocation.INTERNAL ? null : faces[dir.getFacing().ordinal()].proxy.getNode();
    }

    @Override public AECableType getCableConnectionType(AEPartLocation dir) { return AECableType.SMART; }

    @Override
    public void onPlacement(ItemStack item, EntityPlayer player, EnumFacing side) {
        super.onPlacement(item, player, side);
        for (W2WPortFace face : faces) face.proxy.setOwner(player);
    }

    @Override
    public void validate() {
        super.validate();
        TickHandler.INSTANCE.addInit(this);
    }

    @Override
    public void onReady() {
        super.onReady();
        if (ready || world == null || world.isRemote || isInvalid()) return;
        // The six proxies belong to jacks, not the orientable tile. Do the orientation
        // initialization a normal AE proxy performs, including for /setblock placement.
        super.setOrientation(getForward(), getUp());
        remapFaces();
        for (W2WPortFace face : faces) face.proxy.onReady();
        redstoneHigh = world.isBlockPowered(pos);
        ready = true;
        wake();
    }

    private void disconnect() {
        ready = false;
        selectSupply(null);
        for (W2WPortFace face : faces) face.proxy.invalidate();
    }

    @Override public void invalidate() { super.invalidate(); disconnect(); }
    @Override public void onChunkUnload() { super.onChunkUnload(); disconnect(); }

    public boolean canConfigure(EntityPlayer player) {
        if (isInvalid() || player.world != world || world.getTileEntity(pos) != this
                || player.getDistanceSq(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) > 64) return false;
        if (!world.isRemote) {
            for (W2WPortFace face : faces) {
                IGridNode node = face.proxy.getNode();
                if (node == null || node.getGrid() == null || node.getConnections().isEmpty()) continue;
                ISecurityGrid security = node.getGrid().getCache(ISecurityGrid.class);
                if (security != null && security.isAvailable() && !security.hasPermission(player, SecurityPermissions.BUILD)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override public int getInstalledUpgrades(Upgrades upgrade) { return upgrades.getInstalledUpgrades(upgrade); }
    @Override public IItemHandler getInventoryByName(String name) { return "upgrades".equals(name) ? upgrades : null; }
    @Override public IConfigManager getConfigManager() { return config; }

    public RedstoneMode redstoneMode() {
        return (RedstoneMode) config.getSetting(Settings.REDSTONE_CONTROLLED);
    }

    @Override
    public void updateSetting(IConfigManager manager, Enum name, Enum value) {
        if (ready) {
            wake();
            saveChanges();
            markForUpdate();
        }
    }

    @Override
    public void onChangeInventory(IItemHandler inv, int slot, InvOperation operation, ItemStack removed, ItemStack added) {
        wake();
        saveChanges();
    }

    void wake() { cooldown = 0; }

    public void redstoneChanged() {
        if (!ready) return;
        boolean high = world.isBlockPowered(pos);
        if (redstoneHigh == high) return;
        redstoneHigh = high;
        wake();
        if (high && getInstalledUpgrades(Upgrades.REDSTONE) > 0 && redstoneMode() == RedstoneMode.SIGNAL_PULSE) {
            work(true);
        }
    }

    @Override
    public void update() {
        if (!ready || world.isRemote || cooldown-- > 0) return;
        boolean moved = work(false);
        cooldown = Math.max(1, moved ? TickRates.IOPort.getMin() : TickRates.IOPort.getMax()) - 1;
    }

    private int role(int side) { return (worldModes >>> (side * 2)) & 3; }

    private void selectSupply(W2WPortFace face) {
        if (supply == face) return;
        if (supply != null) supply.proxy.setIdlePowerUsage(0);
        supply = face;
        // AE2's IO port has one 1 AE/t idle drain, not one drain per attached network.
        if (supply != null) supply.proxy.setIdlePowerUsage(1);
    }

    private boolean work(boolean pulse) {
        W2WPortFace power = null;
        for (int i = 0; i < SIDE_COUNT; i++) {
            if (role(i) == POWER && faces[i].activeGrid() != null && (power == null || faces[i] == supply)) {
                power = faces[i];
            }
        }
        selectSupply(power);
        if (powered != (power != null)) {
            powered = power != null;
            markForUpdate();
        }
        if (power == null || modes == 0) return false;
        if (getInstalledUpgrades(Upgrades.REDSTONE) > 0) {
            RedstoneMode mode = redstoneMode();
            if ((mode == RedstoneMode.HIGH_SIGNAL && !redstoneHigh)
                    || (mode == RedstoneMode.LOW_SIGNAL && redstoneHigh)
                    || (mode == RedstoneMode.SIGNAL_PULSE && !pulse)) return false;
        }

        IEnergyGrid energy = power.proxy.getNode().getGrid().getCache(IEnergyGrid.class);
        for (int i = 0; i < SIDE_COUNT; i++) grids[i] = role(i) == POWER ? null : faces[i].activeGrid();
        try {
            // A cable looping back to a second face is not a second inventory. Never
            // use a grid as both a source and a destination during the same pass.
            for (int i = 0; i < SIDE_COUNT; i++) {
                if (grids[i] == null) continue;
                boolean conflict = false;
                for (int j = i + 1; j < SIDE_COUNT; j++) {
                    if (grids[i] == grids[j]) {
                        conflict |= role(i) != role(j);
                        grids[j] = null;
                    }
                }
                SecurityPermissions action = role(i) == INPUT ? SecurityPermissions.EXTRACT : SecurityPermissions.INJECT;
                if (conflict || !faces[i].allows(grids[i], action)) grids[i] = null;
            }
            return transferItems(energy);
        } finally {
            // No retained references to disconnected grids, inventories or unloaded chunks.
            java.util.Arrays.fill(grids, null);
        }
    }

    private boolean transferItems(IEnergyGrid energy) {
        int limit = W2WTransfer.budget(getInstalledUpgrades(Upgrades.SPEED));
        int remaining = limit;
        int startOutput = nextOutput, startInput = nextInput;
        for (int o = 0; o < SIDE_COUNT && remaining > 0; o++) {
            int out = (startOutput + o) % SIDE_COUNT;
            if (grids[out] == null || role(out) != OUTPUT) continue;
            IMEMonitor<IAEItemStack> destination = items(grids[out]);
            if (transfer.pending() != null) {
                int delivered = transfer.deliverPending(energy, destination, faces[out].source, remaining);
                if (delivered > 0) {
                    remaining -= delivered;
                    saveChanges();
                    nextOutput = (out + 1) % SIDE_COUNT;
                }
                if (transfer.pending() != null) continue;
            }
            for (int i = 0; i < SIDE_COUNT && remaining > 0; i++) {
                int in = (startInput + i) % SIDE_COUNT;
                if (grids[in] == null || role(in) != INPUT) continue;
                int moved = transfer.move(energy, items(grids[in]), faces[in].source,
                        destination, faces[out].source, remaining);
                if (moved > 0) {
                    remaining -= moved;
                    nextInput = (in + 1) % SIDE_COUNT;
                    nextOutput = (out + 1) % SIDE_COUNT;
                }
                if (transfer.pending() != null) {
                    saveChanges();
                    return remaining < limit;
                }
            }
        }
        return remaining < limit;
    }

    private static IItemStorageChannel itemChannel() {
        return AEApi.instance().storage().getStorageChannel(IItemStorageChannel.class);
    }

    private static IMEMonitor<IAEItemStack> items(IGrid grid) {
        IStorageGrid storage = grid.getCache(IStorageGrid.class);
        return storage.getInventory(itemChannel());
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound data) {
        super.writeToNBT(data);
        data.setInteger("PortModes", modes);
        config.writeToNBT(data);
        upgrades.writeToNBT(data, "upgrades");
        for (W2WPortFace face : faces) face.proxy.writeToNBT(data);
        if (transfer.pending() != null) {
            NBTTagCompound tag = new NBTTagCompound();
            transfer.pending().writeToNBT(tag);
            data.setTag("Pending", tag);
        }
        return data;
    }

    @Override
    public void readFromNBT(NBTTagCompound data) {
        super.readFromNBT(data);
        modes = data.getInteger("PortModes") & 0xfff;
        remapFaces();
        config.readFromNBT(data);
        upgrades.readFromNBT(data, "upgrades");
        for (W2WPortFace face : faces) {
            if (!face.proxy.isReady()) face.proxy.readFromNBT(data);
        }
        transfer.restore(data.hasKey("Pending") ? itemChannel().createFromNBT(data.getCompoundTag("Pending")) : null);
    }

    @Override
    protected void writeToStream(ByteBuf data) throws IOException {
        super.writeToStream(data);
        data.writeShort(modes | (powered ? POWERED : 0));
        data.writeByte(redstoneMode().ordinal());
    }

    @Override
    protected boolean readFromStream(ByteBuf data) throws IOException {
        boolean rotated = super.readFromStream(data);
        int before = renderState();
        int state = data.readUnsignedShort();
        modes = state & 0xfff;
        powered = (state & POWERED) != 0;
        remapFaces();
        config.putSetting(Settings.REDSTONE_CONTROLLED, RedstoneMode.values()[data.readUnsignedByte()]);
        return rotated || before != renderState();
    }

    @Override
    public void getDrops(World world, BlockPos pos, List<ItemStack> drops) {
        super.getDrops(world, pos, drops);
        for (int i = 0; i < upgrades.getSlots(); i++) {
            ItemStack stack = upgrades.getStackInSlot(i);
            if (!stack.isEmpty()) drops.add(stack.copy());
        }
        if (transfer.pending() != null) {
            ItemStack item = transfer.pending().createItemStack();
            while (!item.isEmpty()) drops.add(item.splitStack(Math.max(1, item.getMaxStackSize())));
        }
    }
}
