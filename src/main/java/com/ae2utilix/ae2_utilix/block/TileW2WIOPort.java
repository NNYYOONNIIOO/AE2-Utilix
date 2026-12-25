package com.ae2utilix.ae2_utilix.block;

import ae2.api.AECapabilities;
import ae2.api.config.RedstoneMode;
import ae2.api.config.Settings;
import ae2.api.features.IPlayerRegistry;
import ae2.api.networking.IGrid;
import ae2.api.networking.IGridNode;
import ae2.api.networking.IInWorldGridNodeHost;
import ae2.api.networking.energy.IEnergySource;
import ae2.api.orientation.BlockOrientation;
import ae2.api.upgrades.IUpgradeInventory;
import ae2.api.upgrades.IUpgradeableObject;
import ae2.api.upgrades.UpgradeInventories;
import ae2.api.util.AECableType;
import ae2.api.util.DimensionalBlockPos;
import ae2.api.util.IConfigManager;
import ae2.api.util.IConfigurableObject;
import ae2.block.IOwnerAwareTile;
import ae2.core.definitions.AEItems;
import ae2.core.settings.TickRates;
import ae2.tile.AEBaseTile;
import ae2.tile.ServerTickingTile;
import ae2.util.ConfigManager;
import ae2.util.Platform;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.Vec3i;
import net.minecraftforge.common.capabilities.Capability;

import java.util.Arrays;
import java.util.List;

public final class TileW2WIOPort extends AEBaseTile implements IInWorldGridNodeHost, IOwnerAwareTile,
        ServerTickingTile, IUpgradeableObject, IConfigurableObject {
    public static final int UPGRADE_SLOTS = 5;
    public static final int POWER = 0, INPUT = 1, OUTPUT = 2;
    private static final int POWERED = 1 << 12;
    private static final int SIDE_COUNT = 6;
    private final W2WPortFace[] faces = new W2WPortFace[SIDE_COUNT];
    private final IGrid[] grids = new IGrid[SIDE_COUNT];
    private final IUpgradeInventory upgrades = UpgradeInventories.forMachine(
            Item.getItemFromBlock(BlockW2WIOPort.INSTANCE), UPGRADE_SLOTS, this::settingsChanged);
    private final ConfigManager config = new ConfigManager(this::settingsChanged);
    private final W2WTransfer transfer = new W2WTransfer();
    private NBTTagCompound savedNodes;
    private int ownerId = -1;
    private int modes, worldModes;
    private boolean powered, redstoneHigh, ready;
    private int cooldown, nextInput, nextOutput;
    private W2WPortFace supply;

    public TileW2WIOPort() {
        config.registerSetting(Settings.REDSTONE_CONTROLLED, RedstoneMode.IGNORE);
    }

    // Match the Forge GUI's view looking at the front: top, left, front, right, bottom, back.
    static EnumFacing worldFace(EnumFacing front, EnumFacing up, int button) {
        return switch (button) {
            case 0 -> up;
            case 2 -> front;
            case 4 -> up.getOpposite();
            case 5 -> front.getOpposite();
            case 1, 3 -> {
                Vec3i v = front.getDirectionVec().crossProduct(up.getDirectionVec());
                EnumFacing left = EnumFacing.getFacingFromVector(v.getX(), v.getY(), v.getZ());
                yield button == 1 ? left : left.getOpposite();
            }
            default -> throw new IllegalArgumentException("Invalid port face: " + button);
        };
    }

    public int mode(int button) { return (modes >>> (button * 2)) & 3; }
    int worldModes() { return worldModes; }
    public boolean isPowered() { return powered; }

    private void remapFaces() {
        int result = 0;
        for (int i = 0; i < SIDE_COUNT; i++) {
            result |= mode(i) << (worldFace(getForward(), getUp(), i).ordinal() * 2);
        }
        worldModes = result;
    }

    @Override
    public void setOrientation(EnumFacing forward, EnumFacing up) {
        super.setOrientation(forward, forward.getAxis().isVertical() ? up : EnumFacing.UP);
    }

    @Override
    protected void onOrientationChanged(BlockOrientation orientation) {
        remapFaces();
        wake();
    }

    public static int nextMode(int current, boolean reverse) {
        return (current + (reverse ? 2 : 1)) % 3;
    }

    public void cycleMode(int button, boolean reverse) {
        if (button < 0 || button >= SIDE_COUNT) return;
        int shift = button * 2;
        modes = (modes & ~(3 << shift)) | (nextMode(mode(button), reverse) << shift);
        remapFaces();
        settingsChanged();
    }

    @Override public ItemStack getItemFromTile() { return new ItemStack(BlockW2WIOPort.INSTANCE); }
    @Override public AECableType getCableConnectionType(EnumFacing side) { return AECableType.SMART; }
    @Override public IUpgradeInventory getUpgrades() { return upgrades; }
    @Override public IConfigManager getConfigManager() { return config; }
    public boolean hasRedstoneCard() { return upgrades.isInstalled(AEItems.REDSTONE_CARD.item()); }
    public RedstoneMode redstoneMode() { return config.getSetting(Settings.REDSTONE_CONTROLLED); }

    @Override
    public IGridNode getGridNode(EnumFacing side) {
        W2WPortFace face = side == null ? null : faces[side.ordinal()];
        return face == null ? null : face.node.getNode();
    }

    @Override
    public boolean hasCapability(Capability<?> cap, EnumFacing side) {
        return cap == AECapabilities.IN_WORLD_GRID_NODE_HOST || super.hasCapability(cap, side);
    }

    @Override
    public <T> T getCapability(Capability<T> cap, EnumFacing side) {
        return cap == AECapabilities.IN_WORLD_GRID_NODE_HOST
                ? AECapabilities.IN_WORLD_GRID_NODE_HOST.cast(this) : super.getCapability(cap, side);
    }

    @Override
    public void setOwner(EntityPlayer player) {
        if (player instanceof EntityPlayerMP owner) {
            ownerId = IPlayerRegistry.getPlayerId(owner);
            if (ready) for (var face : faces) face.node.setOwningPlayerId(ownerId);
            saveChanges();
        }
    }

    public boolean canConfigure(EntityPlayer player) {
        return !isInvalid() && player.world == world && world.getTileEntity(pos) == this
                && player.getDistanceSq(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) <= 64
                && (world.isRemote || (!player.isSpectator() && Platform.hasPermissions(new DimensionalBlockPos(this), player)));
    }

    @Override
    protected void clearRemoved() {
        super.clearRemoved();
        scheduleInit();
    }

    @Override
    public void onReady() {
        super.onReady();
        if (ready || world == null || world.isRemote || isInvalid()) return;
        remapFaces();
        // ManagedGridNode cannot be created a second time after destroy(). Rebuild only
        // on world entry, never when rotating or cycling an input/output setting.
        for (EnumFacing side : EnumFacing.VALUES) {
            var face = new W2WPortFace(this, side);
            faces[side.ordinal()] = face;
            if (savedNodes != null) face.node.loadFromNBT(savedNodes);
            else if (ownerId >= 0) face.node.setOwningPlayerId(ownerId);
            face.node.create(world, pos);
        }
        savedNodes = null;
        redstoneHigh = world.isBlockPowered(pos);
        ready = true;
        refreshBlockStateAfterReady();
        wake();
    }

    private NBTTagCompound saveNodes() {
        var data = new NBTTagCompound();
        for (var face : faces) face.node.saveToNBT(data);
        return data;
    }

    private void disconnect() {
        if (!ready) return;
        ready = false;
        selectSupply(null);
        savedNodes = saveNodes();
        for (var face : faces) face.node.destroy();
        Arrays.fill(faces, null);
    }

    @Override protected void setRemoved() { disconnect(); super.setRemoved(); }
    @Override protected void onChunkUnloaded() { disconnect(); super.onChunkUnloaded(); }

    void wake() { cooldown = 0; }

    private void settingsChanged() {
        if (!ready) return;
        wake();
        saveChanges();
        markForUpdate();
    }

    void redstoneChanged() {
        if (!ready) return;
        boolean high = world.isBlockPowered(pos);
        if (redstoneHigh == high) return;
        redstoneHigh = high;
        wake();
        if (high && hasRedstoneCard() && redstoneMode() == RedstoneMode.SIGNAL_PULSE) work(true);
    }

    @Override
    public void serverTick() {
        if (!ready || cooldown-- > 0) return;
        boolean moved = work(false);
        cooldown = Math.max(1, moved ? TickRates.IOPort.getMin() : TickRates.IOPort.getMax()) - 1;
    }

    private int role(int side) { return (worldModes >>> (side * 2)) & 3; }

    private void selectSupply(W2WPortFace face) {
        if (supply == face) return;
        if (supply != null) supply.node.setIdlePowerUsage(0);
        supply = face;
        if (supply != null) supply.node.setIdlePowerUsage(1);
    }

    static boolean enabled(RedstoneMode mode, boolean high, boolean pulse) {
        return switch (mode) {
            case IGNORE -> true;
            case HIGH_SIGNAL -> high;
            case LOW_SIGNAL -> !high;
            case SIGNAL_PULSE -> pulse;
        };
    }

    private boolean work(boolean pulse) {
        W2WPortFace power = null;
        for (int i = 0; i < SIDE_COUNT; i++) {
            if (role(i) == POWER && (power == null || faces[i] == supply) && faces[i].activeGrid() != null) {
                power = faces[i];
            }
        }
        selectSupply(power);
        if (powered != (power != null)) {
            powered = power != null;
            markForUpdate();
        }
        if (power == null || modes == 0 || (hasRedstoneCard() && !enabled(redstoneMode(), redstoneHigh, pulse))) {
            return false;
        }
        try {
            for (int i = 0; i < SIDE_COUNT; i++) grids[i] = role(i) == POWER ? null : faces[i].activeGrid();
            deduplicate(grids, worldModes);
            return transferItems(power.node.getGrid().getEnergyService());
        } finally {
            Arrays.fill(grids, null);
        }
    }

    // One cable loop is not a second inventory. Drop both roles if they lead to the same grid.
    static void deduplicate(IGrid[] grids, int roles) {
        for (int i = 0; i < grids.length; i++) {
            if (grids[i] == null) continue;
            boolean conflict = false;
            for (int j = i + 1; j < grids.length; j++) {
                if (grids[i] == grids[j]) {
                    conflict |= ((roles >>> (i * 2)) & 3) != ((roles >>> (j * 2)) & 3);
                    grids[j] = null;
                }
            }
            if (conflict) grids[i] = null;
        }
    }

    private boolean transferItems(IEnergySource energy) {
        int limit = W2WTransfer.budget(getInstalledUpgrades(AEItems.SPEED_CARD.item()));
        int remaining = limit;
        int startOutput = nextOutput, startInput = nextInput;
        for (int o = 0; o < SIDE_COUNT && remaining > 0; o++) {
            int out = (startOutput + o) % SIDE_COUNT;
            if (grids[out] == null || role(out) != OUTPUT) continue;
            var destination = grids[out].getStorageService().getInventory();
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
                int moved = transfer.move(energy, grids[in].getStorageService(), faces[in].source,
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

    @Override
    public void saveAdditional(NBTTagCompound data) {
        super.saveAdditional(data);
        data.setInteger("PortModes", modes);
        data.setInteger("PortOwner", ownerId);
        config.writeToNBT(data);
        upgrades.writeToNBT(data, "upgrades");
        if (ready) data.setTag("Jacks", saveNodes());
        else if (savedNodes != null) data.setTag("Jacks", savedNodes.copy());
        transfer.save(data);
    }

    @Override
    public void loadTag(NBTTagCompound data) {
        super.loadTag(data);
        modes = data.getInteger("PortModes") & 0xfff;
        ownerId = data.hasKey("PortOwner") ? data.getInteger("PortOwner") : -1;
        remapFaces();
        config.readFromNBT(data);
        upgrades.readFromNBT(data, "upgrades");
        if (!ready) savedNodes = data.hasKey("Jacks", 10) ? data.getCompoundTag("Jacks") : null;
        transfer.load(data);
    }

    @Override
    protected void writeToStream(ByteBuf data) {
        super.writeToStream(data);
        data.writeShort(modes | (powered ? POWERED : 0));
        data.writeByte(redstoneMode().ordinal());
    }

    @Override
    protected boolean readFromStream(ByteBuf data) {
        boolean rotated = super.readFromStream(data);
        if (data.readableBytes() < 3) return rotated;
        int before = modes | (powered ? POWERED : 0);
        int state = data.readUnsignedShort();
        modes = state & 0xfff;
        powered = (state & POWERED) != 0;
        remapFaces();
        int mode = data.readUnsignedByte();
        RedstoneMode[] values = RedstoneMode.values();
        if (mode < values.length) config.putSetting(Settings.REDSTONE_CONTROLLED, values[mode]);
        return rotated || before != state;
    }

    @Override
    public void addAdditionalDrops(List<ItemStack> drops) {
        super.addAdditionalDrops(drops);
        for (ItemStack card : upgrades) if (!card.isEmpty()) drops.add(card.copy());
        var pending = transfer.pending();
        if (pending != null) pending.what().addDrops(pending.amount(), drops, world, pos);
    }

    @Override
    public void clearContent() {
        super.clearContent();
        upgrades.clear();
        transfer.clear();
    }
}
