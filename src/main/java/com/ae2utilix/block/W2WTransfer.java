package com.ae2utilix.block;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.security.IActionSource;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.util.Platform;

/** A single machine-wide item budget, including any delivery left over from a previous tick. */
final class W2WTransfer {
    private IAEItemStack pending;

    static int budget(int speedCards) {
        return 256 << Math.min(TileW2WIOPort.UPGRADE_SLOTS, Math.max(0, speedCards));
    }

    IAEItemStack pending() { return pending; }
    void restore(IAEItemStack stack) { pending = stack; }

    int deliverPending(IEnergySource power, IMEMonitor<IAEItemStack> output, IActionSource to, int limit) {
        long count = Math.min(limit, pending.getStackSize());
        IAEItemStack rest = Platform.poweredInsert(power, output, pending.copy().setStackSize(count), to);
        int moved = (int) (count - amount(rest));
        pending.decStackSize(moved);
        if (pending.getStackSize() <= 0) pending = null;
        return moved;
    }

    int move(IEnergySource power, IMEMonitor<IAEItemStack> input, IActionSource from,
             IMEMonitor<IAEItemStack> output, IActionSource to, int limit) {
        if (input == output || pending != null) return 0;
        int moved = 0;
        while (moved < limit) {
            // Once the supply is exhausted, trying every item type cannot make progress.
            if (power.extractAEPower(1, Actionable.SIMULATE, PowerMultiplier.CONFIG) <= 0) break;
            // AE2UEL invalidates an ItemList iterator as soon as its network is changed.
            // Select a candidate before mutating either network, then obtain a fresh iterator.
            IAEItemStack request = null;
            for (IAEItemStack entry : input.getStorageList()) {
                if (entry.getStackSize() <= 0) continue; // craftable-only entries
                long wanted = Math.min(limit - moved, entry.getStackSize());
                IAEItemStack candidate = entry.copy().setStackSize(wanted).setCraftable(false);
                long accepted = wanted - amount(Platform.poweredInsert(power, output, candidate, to, Actionable.SIMULATE));
                if (accepted <= 0) continue;
                request = input.extractItems(candidate.setStackSize(accepted), Actionable.SIMULATE, from);
                if (amount(request) > 0) break;
                request = null;
            }
            if (request == null) break;
            IAEItemStack taken = input.extractItems(request, Actionable.MODULATE, from);
            if (amount(taken) <= 0) break;
            long extracted = taken.getStackSize();
            IAEItemStack rest = Platform.poweredInsert(power, output, taken.setCraftable(false), to);
            moved += (int) (extracted - amount(rest));
            if (amount(rest) > 0) {
                // A storage bus can accept a simulation but reject the real write. If even
                // the source is now full/extract-only, keep the undelivered items on disk.
                IAEItemStack rejected = input.injectItems(rest, Actionable.MODULATE, from);
                if (amount(rejected) > 0) pending = rejected;
                break;
            }
        }
        return moved;
    }

    private static long amount(IAEItemStack stack) {
        return stack == null ? 0 : stack.getStackSize();
    }
}
