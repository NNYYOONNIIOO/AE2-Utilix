package com.ae2utilix.ae2_utilix.block;

import ae2.api.networking.GridFlags;
import ae2.api.networking.GridHelper;
import ae2.api.networking.IGrid;
import ae2.api.networking.IGridNode;
import ae2.api.networking.IGridNodeListener;
import ae2.api.networking.IManagedGridNode;
import ae2.api.networking.security.IActionHost;
import ae2.api.networking.security.IActionSource;
import net.minecraft.util.EnumFacing;

import java.util.EnumSet;

/** Each jack is its own AE2S machine and action source. No links exist between the six nodes. */
final class W2WPortFace implements IActionHost {
    private static final IGridNodeListener<W2WPortFace> LISTENER = new IGridNodeListener<>() {
        @Override public void onSaveChanges(W2WPortFace face, IGridNode node) { face.tile.saveChanges(); }
        @Override public void onGridChanged(W2WPortFace face, IGridNode node) { face.tile.wake(); }
        @Override public void onInWorldConnectionChanged(W2WPortFace face, IGridNode node) { face.tile.wake(); }
        @Override public void onStateChanged(W2WPortFace face, IGridNode node, State state) { face.tile.wake(); }
    };

    private final TileW2WIOPort tile;
    final IManagedGridNode node;
    final IActionSource source;

    W2WPortFace(TileW2WIOPort tile, EnumFacing side) {
        this.tile = tile;
        node = GridHelper.createManagedNode(this, LISTENER)
                .setTagName("jack_" + side.getName())
                .setVisualRepresentation(tile.getItemFromTile())
                .setInWorldNode(true)
                .setExposedOnSides(EnumSet.of(side))
                .setFlags(GridFlags.CANNOT_CARRY)
                .setIdlePowerUsage(0);
        source = IActionSource.ofMachine(this);
    }

    IGrid activeGrid() {
        IGridNode current = node.getNode();
        return current != null && !current.getConnections().isEmpty() && current.isActive() ? current.grid() : null;
    }

    @Override public IGridNode getActionableNode() { return node.getNode(); }
}
