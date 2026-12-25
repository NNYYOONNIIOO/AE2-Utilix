package com.ae2utilix.ae2_utilix.block;

import ae2.api.config.Actionable;
import ae2.api.config.PowerMultiplier;
import ae2.api.networking.energy.IEnergySource;
import ae2.api.networking.security.IActionSource;
import ae2.api.networking.storage.IStorageService;
import ae2.api.stacks.AEItemKey;
import ae2.api.stacks.GenericStack;
import ae2.api.storage.MEStorage;
import ae2.api.storage.StorageHelper;
import net.minecraft.nbt.NBTTagCompound;

/** One outstanding delivery at most, even if several input/output pairs share the budget. */
final class W2WTransfer {
    private GenericStack pending;

    static int budget(int speedCards) {
        return 256 << Math.clamp(speedCards, 0, TileW2WIOPort.UPGRADE_SLOTS);
    }

    GenericStack pending() { return pending; }
    void clear() { pending = null; }

    void save(NBTTagCompound data) {
        if (pending != null) data.setTag("Pending", GenericStack.writeTag(pending));
        else data.removeTag("Pending");
    }

    void load(NBTTagCompound data) {
        var saved = data.hasKey("Pending", 10) ? GenericStack.readTag(data.getCompoundTag("Pending")) : null;
        pending = saved != null && saved.what() instanceof AEItemKey && saved.amount() > 0 ? saved : null;
    }

    int deliverPending(IEnergySource power, MEStorage output, IActionSource to, int limit) {
        long moved = StorageHelper.poweredInsert(power, output, pending.what(), Math.min(limit, pending.amount()), to);
        if (moved > 0) {
            long left = pending.amount() - moved;
            pending = left > 0 ? new GenericStack(pending.what(), left) : null;
        }
        return (int) moved;
    }

    int move(IEnergySource power, IStorageService source, IActionSource from,
             MEStorage output, IActionSource to, int limit) {
        MEStorage input = source.getInventory();
        if (input == output || pending != null || limit <= 0
                || power.extractAEPower(1, Actionable.SIMULATE, PowerMultiplier.CONFIG) <= 0) return 0;

        // The cached list can include fluids, craftable-only entries and stale counts.
        // Only a real extraction determines how much may be inserted or returned.
        var available = source.getCachedInventory();
        int moved = 0;
        while (moved < limit) {
            AEItemKey item = null;
            long amount = 0;
            for (var entry : available) {
                if (!(entry.getKey() instanceof AEItemKey key) || entry.getLongValue() <= 0) continue;
                long wanted = Math.min(limit - moved, entry.getLongValue());
                long accepted = StorageHelper.poweredInsert(power, output, key, wanted, to, Actionable.SIMULATE);
                if (accepted <= 0) continue;
                amount = input.extract(key, accepted, Actionable.SIMULATE, from);
                if (amount > 0) {
                    item = key;
                    break;
                }
            }
            if (item == null) break;
            // Drop the iterator before external storage callbacks can change the cache.
            long taken = input.extract(item, amount, Actionable.MODULATE, from);
            if (taken <= 0) break;
            long inserted = StorageHelper.poweredInsert(power, output, item, taken, to);
            moved += (int) inserted;
            if (inserted < taken) {
                long rest = taken - inserted;
                rest -= input.insert(item, rest, Actionable.MODULATE, from);
                if (rest > 0) pending = new GenericStack(item, rest);
                break;
            }
            if (power.extractAEPower(1, Actionable.SIMULATE, PowerMultiplier.CONFIG) <= 0) break;
        }
        return moved;
    }
}
