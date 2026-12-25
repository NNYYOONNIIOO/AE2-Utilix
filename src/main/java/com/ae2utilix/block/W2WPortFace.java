package com.ae2utilix.block;

import appeng.api.config.SecurityPermissions;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.util.AECableType;
import appeng.api.util.AEPartLocation;
import appeng.api.util.DimensionalCoord;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.me.helpers.MachineSource;
import com.ae2utilix.AE2Utilix;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;

import java.util.EnumSet;

/** One physical jack, never a through-connection between two faces of the block. */
final class W2WPortFace implements IGridProxyable, IActionHost {
    private final TileW2WIOPort tile;
    private final EnumFacing side;
    final AENetworkProxy proxy;
    final IActionSource source = new MachineSource(this);

    W2WPortFace(TileW2WIOPort tile, EnumFacing side) {
        this.tile = tile;
        this.side = side;
        proxy = new AENetworkProxy(this, "jack_" + side.getName(), new ItemStack(AE2Utilix.BLOCK_W2W_IO_PORT), true);
        proxy.setFlags(GridFlags.CANNOT_CARRY);
        proxy.setValidSides(EnumSet.of(side));
        proxy.setIdlePowerUsage(0);
    }

    IGrid activeGrid() {
        IGridNode node = proxy.getNode();
        return node != null && !node.getConnections().isEmpty() && node.isActive() ? node.getGrid() : null;
    }

    boolean allows(IGrid grid, SecurityPermissions permission) {
        ISecurityGrid security = grid.getCache(ISecurityGrid.class);
        return security == null || !security.isAvailable()
                || security.hasPermission(proxy.getNode().getPlayerID(), permission);
    }

    @Override public AENetworkProxy getProxy() { return proxy; }
    @Override public IGridNode getActionableNode() { return proxy.getNode(); }
    @Override public IGridNode getGridNode(AEPartLocation dir) { return dir.getFacing() == side ? proxy.getNode() : null; }
    @Override public AECableType getCableConnectionType(AEPartLocation dir) { return AECableType.SMART; }
    @Override public DimensionalCoord getLocation() { return new DimensionalCoord(tile); }
    @Override public void securityBreak() { tile.securityBreak(); }
    @Override public void gridChanged() { tile.wake(); }
}
