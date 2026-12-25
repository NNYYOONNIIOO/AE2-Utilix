package com.ae2utilix.gui;

import appeng.api.config.RedstoneMode;
import appeng.api.config.Settings;
import appeng.api.config.Upgrades;
import com.ae2utilix.block.TileW2WIOPort;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.SlotItemHandler;

public final class ContainerW2WIOPort extends Container {
    static final int REVERSE_OFFSET = 6, REDSTONE_BUTTON = 2 * REVERSE_OFFSET;
    private final TileW2WIOPort port;

    public ContainerW2WIOPort(InventoryPlayer inventory, TileW2WIOPort port) {
        this.port = port;
        IItemHandler cards = port.getInventoryByName("upgrades");
        for (int i = 0; i < TileW2WIOPort.UPGRADE_SLOTS; i++) {
            addSlotToContainer(new SlotItemHandler(cards, i, 187, 8 + 18 * i) {
                @Override public boolean isItemValid(ItemStack stack) {
                    return !stack.isEmpty() && cards.isItemValid(getSlotIndex(), stack);
                }
                @Override public int getItemStackLimit(ItemStack stack) { return 1; }
            });
        }
        for (int i = 0; i < 27; i++) {
            addSlotToContainer(new Slot(inventory, i + 9, 8 + (i % 9) * 18, 84 + (i / 9) * 18));
        }
        for (int i = 0; i < 9; i++) addSlotToContainer(new Slot(inventory, i, 8 + i * 18, 142));
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) { return port.canConfigure(player); }

    // Vanilla checks the window ID before dispatching this button to the server thread.
    @Override
    public boolean enchantItem(EntityPlayer player, int id) {
        if (player.world.isRemote || player.openContainer != this || !canInteractWith(player)) return false;
        if (id >= 0 && id < REDSTONE_BUTTON) {
            port.cycleMode(id % REVERSE_OFFSET, id >= REVERSE_OFFSET);
            return true;
        }
        if (id == REDSTONE_BUTTON && port.getInstalledUpgrades(Upgrades.REDSTONE) > 0) {
            RedstoneMode[] modes = RedstoneMode.values();
            port.getConfigManager().putSetting(Settings.REDSTONE_CONTROLLED,
                    modes[(port.redstoneMode().ordinal() + 1) % modes.length]);
            return true;
        }
        return false;
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        if (index < 0 || index >= inventorySlots.size()) return ItemStack.EMPTY;
        Slot slot = inventorySlots.get(index);
        if (!slot.getHasStack()) return ItemStack.EMPTY;
        ItemStack stack = slot.getStack();
        ItemStack original = stack.copy();
        int end = TileW2WIOPort.UPGRADE_SLOTS;
        if (index < end ? !mergeItemStack(stack, end, inventorySlots.size(), true)
                : !mergeItemStack(stack, 0, end, false)) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.putStack(ItemStack.EMPTY);
        else slot.onSlotChanged();
        slot.onTake(player, stack);
        return original;
    }
}
