package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.core.MaterialData;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 質量上限と入れ子禁止を強制する運搬箱・修復保管箱の共通インベントリ＆メニュー。
 */
public final class CrateInventory implements Container {
    private final NonNullList<ItemStack> items;
    private final double maxMassKg;
    private final Runnable onChanged;
    private final BooleanSupplier validCheck;

    public CrateInventory(int slots, double maxMassKg, Runnable onChanged, BooleanSupplier validCheck) {
        this.items = NonNullList.withSize(slots, ItemStack.EMPTY);
        this.maxMassKg = maxMassKg;
        this.onChanged = onChanged;
        this.validCheck = validCheck;
    }

    public static double unitMassKg(ItemStack stack) {
        if (stack.isEmpty()) return 0.0;
        return MaterialData.get(stack.getItem()).map(MaterialData::massKg).orElse(0.0);
    }

    public static boolean isNestedCrate(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return stack.is(LogisticsContent.item("wooden_crate"))
                || stack.is(RelicContent.item("damaged_storage_crate"));
    }

    public double maxMassKg() {
        return maxMassKg;
    }

    public double totalMassKg() {
        double sum = 0.0;
        for (ItemStack stack : items) {
            if (!stack.isEmpty()) {
                sum += unitMassKg(stack) * stack.getCount();
            }
        }
        return sum;
    }

    public NonNullList<ItemStack> rawItems() {
        return items;
    }

    public List<ItemStack> nonEmptyCopies() {
        return items.stream().filter(s -> !s.isEmpty()).map(ItemStack::copy).toList();
    }

    /** 搬送窓口からの搬入（質量上限・入れ子禁止を適用し、入り切らなかった残余を返す）。 */
    public ItemStack insert(ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || isNestedCrate(stack)) return stack.copy();
        double unitMass = unitMassKg(stack);
        int allowed = LogisticsMath.maxFitByMass(totalMassKg(), maxMassKg, unitMass, stack.getCount());
        if (allowed <= 0) return stack.copy();

        int remainingToInsert = allowed;
        int unacceptedByMass = stack.getCount() - allowed;

        // 1. 既存の同種スタックへマージ
        for (int i = 0; i < items.size() && remainingToInsert > 0; i++) {
            ItemStack existing = items.get(i);
            if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, stack)) {
                int space = existing.getMaxStackSize() - existing.getCount();
                if (space > 0) {
                    int move = Math.min(space, remainingToInsert);
                    if (!simulate) {
                        existing.grow(move);
                    }
                    remainingToInsert -= move;
                }
            }
        }

        // 2. 空きスロットへ配置
        for (int i = 0; i < items.size() && remainingToInsert > 0; i++) {
            if (items.get(i).isEmpty()) {
                int move = Math.min(stack.getMaxStackSize(), remainingToInsert);
                if (!simulate) {
                    ItemStack placed = stack.copy();
                    placed.setCount(move);
                    items.set(i, placed);
                }
                remainingToInsert -= move;
            }
        }

        int totalMoved = allowed - remainingToInsert;
        if (!simulate && totalMoved > 0) {
            setChanged();
        }
        int totalLeftover = unacceptedByMass + remainingToInsert;
        if (totalLeftover <= 0) return ItemStack.EMPTY;
        ItemStack leftover = stack.copy();
        leftover.setCount(totalLeftover);
        return leftover;
    }

    /** 搬送窓口からの搬出（最初の非空スロットから最大maxCount個を取り出す）。 */
    public ItemStack extract(int maxCount, boolean simulate) {
        if (maxCount <= 0) return ItemStack.EMPTY;
        for (int i = 0; i < items.size(); i++) {
            ItemStack existing = items.get(i);
            if (!existing.isEmpty()) {
                int take = Math.min(maxCount, existing.getCount());
                ItemStack result = existing.copy();
                result.setCount(take);
                if (!simulate) {
                    existing.shrink(take);
                    if (existing.isEmpty()) {
                        items.set(i, ItemStack.EMPTY);
                    }
                    setChanged();
                }
                return result;
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public int getContainerSize() {
        return items.size();
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack s : items) {
            if (!s.isEmpty()) return false;
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot >= 0 && slot < items.size() ? items.get(slot) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack existing = getItem(slot);
        if (existing.isEmpty() || amount <= 0) return ItemStack.EMPTY;
        ItemStack removed = existing.split(amount);
        if (existing.isEmpty()) {
            items.set(slot, ItemStack.EMPTY);
        }
        if (!removed.isEmpty()) {
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        ItemStack existing = getItem(slot);
        if (existing.isEmpty()) return ItemStack.EMPTY;
        items.set(slot, ItemStack.EMPTY);
        return existing;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot < 0 || slot >= items.size()) return;
        items.set(slot, stack);
        if (stack.getCount() > getMaxStackSize(stack)) {
            stack.setCount(getMaxStackSize(stack));
        }
        setChanged();
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (isNestedCrate(stack)) return false;
        double currentExcludingSlot = totalMassKg() - unitMassKg(getItem(slot)) * getItem(slot).getCount();
        return LogisticsMath.maxFitByMass(currentExcludingSlot, maxMassKg, unitMassKg(stack), 1) >= 1;
    }

    @Override
    public void setChanged() {
        onChanged.run();
    }

    @Override
    public boolean stillValid(Player player) {
        return validCheck.getAsBoolean();
    }

    @Override
    public void clearContent() {
        for (int i = 0; i < items.size(); i++) {
            items.set(i, ItemStack.EMPTY);
        }
        setChanged();
    }

    /** 質量上限・入れ子禁止をGUI操作（クリック・Shift移動・スワップ・ドラッグ）で強制するChestMenu派生。 */
    public static final class CrateMenu extends ChestMenu {
        private final CrateInventory crate;
        private final int containerSlots;

        public CrateMenu(int id, Inventory playerInv, CrateInventory crate) {
            super(crate.getContainerSize() <= 9 ? MenuType.GENERIC_9x1 : MenuType.GENERIC_9x2,
                    id, playerInv, crate, crate.getContainerSize() <= 9 ? 1 : 2);
            this.crate = crate;
            this.containerSlots = crate.getContainerSize();
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, Player player) {
            // ドラッグ配置（QUICK_CRAFT）は質量超過をすり抜けやすいため、箱内スロットでは個別クリックのみ許可する
            if (clickType == ClickType.QUICK_CRAFT) {
                super.clicked(slotId, button, clickType, player);
                enforceMassLimitAfterEdit(player);
                return;
            }
            if (slotId >= 0 && slotId < containerSlots) {
                if (clickType == ClickType.SWAP) {
                    ItemStack incoming = (button >= 0 && button < 9)
                            ? player.getInventory().getItem(button)
                            : (button == 40 ? player.getOffhandItem() : ItemStack.EMPTY);
                    if (!canReplaceSlot(slotId, incoming, player)) return;
                } else if (clickType == ClickType.PICKUP) {
                    ItemStack carried = getCarried();
                    if (!carried.isEmpty()) {
                        if (isNestedCrate(carried)) {
                            notifyReject(player, "logistics.ashen_frontier.crate.no_nesting");
                            return;
                        }
                        int want = (button == 1) ? 1 : carried.getCount();
                        ItemStack existing = crate.getItem(slotId);
                        double baseMass = crate.totalMassKg();
                        boolean swappingDifferent = !existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing, carried);
                        if (swappingDifferent) {
                            baseMass -= unitMassKg(existing) * existing.getCount();
                            int fit = LogisticsMath.maxFitByMass(baseMass, crate.maxMassKg(), unitMassKg(carried), carried.getCount());
                            if (fit < carried.getCount()) {
                                notifyReject(player, "logistics.ashen_frontier.crate.mass_limit");
                                return;
                            }
                        } else {
                            int space = existing.isEmpty() ? carried.getMaxStackSize() : (existing.getMaxStackSize() - existing.getCount());
                            int actualWant = Math.min(want, space);
                            if (actualWant > 0) {
                                int fit = LogisticsMath.maxFitByMass(baseMass, crate.maxMassKg(), unitMassKg(carried), actualWant);
                                if (fit <= 0) {
                                    notifyReject(player, "logistics.ashen_frontier.crate.mass_limit");
                                    return;
                                }
                                if (fit < actualWant) {
                                    // 一部のみ質量上限まで収容
                                    if (existing.isEmpty()) {
                                        ItemStack placed = carried.copy();
                                        placed.setCount(fit);
                                        crate.setItem(slotId, placed);
                                    } else {
                                        existing.grow(fit);
                                        crate.setChanged();
                                    }
                                    carried.shrink(fit);
                                    notifyReject(player, "logistics.ashen_frontier.crate.mass_limit");
                                    broadcastChanges();
                                    return;
                                }
                            }
                        }
                    }
                }
            }
            super.clicked(slotId, button, clickType, player);
            enforceMassLimitAfterEdit(player);
        }

        private boolean canReplaceSlot(int slotId, ItemStack incoming, Player player) {
            if (incoming.isEmpty()) return true;
            if (isNestedCrate(incoming)) {
                notifyReject(player, "logistics.ashen_frontier.crate.no_nesting");
                return false;
            }
            ItemStack existing = crate.getItem(slotId);
            double baseMass = crate.totalMassKg() - unitMassKg(existing) * existing.getCount();
            int fit = LogisticsMath.maxFitByMass(baseMass, crate.maxMassKg(), unitMassKg(incoming), incoming.getCount());
            if (fit < incoming.getCount()) {
                notifyReject(player, "logistics.ashen_frontier.crate.mass_limit");
                return false;
            }
            return true;
        }

        private void enforceMassLimitAfterEdit(Player player) {
            if (player.level().isClientSide) return;
            // 入れ子または質量超過が万一発生した場合はサーバー側でプレイヤー所持品へ戻す
            for (int i = containerSlots - 1; i >= 0; i--) {
                ItemStack s = crate.getItem(i);
                if (s.isEmpty()) continue;
                if (isNestedCrate(s)) {
                    crate.setItem(i, ItemStack.EMPTY);
                    if (!player.getInventory().add(s)) player.drop(s, false);
                    notifyReject(player, "logistics.ashen_frontier.crate.no_nesting");
                }
            }
            while (crate.totalMassKg() > crate.maxMassKg() + 1e-6) {
                boolean popped = false;
                for (int i = containerSlots - 1; i >= 0; i--) {
                    ItemStack s = crate.getItem(i);
                    if (!s.isEmpty() && unitMassKg(s) > 0.0) {
                        ItemStack one = crate.removeItem(i, 1);
                        if (!player.getInventory().add(one)) player.drop(one, false);
                        popped = true;
                        break;
                    }
                }
                if (!popped) break;
                notifyReject(player, "logistics.ashen_frontier.crate.mass_limit");
            }
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            Slot slot = this.slots.get(index);
            if (!slot.hasItem()) return ItemStack.EMPTY;
            ItemStack source = slot.getItem();
            ItemStack originalCopy = source.copy();

            if (index < containerSlots) {
                // 箱 -> プレイヤーインベントリ
                if (!this.moveItemStackTo(source, containerSlots, this.slots.size(), true)) {
                    return ItemStack.EMPTY;
                }
            } else {
                // プレイヤーインベントリ -> 箱（入れ子禁止・質量上限付き部分移動）
                if (isNestedCrate(source)) {
                    notifyReject(player, "logistics.ashen_frontier.crate.no_nesting");
                    return ItemStack.EMPTY;
                }
                ItemStack leftover = crate.insert(source, false);
                int moved = source.getCount() - leftover.getCount();
                if (moved <= 0) {
                    notifyReject(player, "logistics.ashen_frontier.crate.mass_limit");
                    return ItemStack.EMPTY;
                }
                source.setCount(leftover.getCount());
                if (leftover.getCount() > 0) {
                    notifyReject(player, "logistics.ashen_frontier.crate.mass_limit");
                }
            }

            if (source.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
            slot.onTake(player, source);
            return originalCopy;
        }

        private static void notifyReject(Player player, String key) {
            if (player instanceof ServerPlayer serverPlayer) {
                serverPlayer.displayClientMessage(Component.translatable(key), true);
            }
        }
    }
}
